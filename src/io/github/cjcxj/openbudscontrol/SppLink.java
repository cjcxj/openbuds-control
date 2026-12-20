package io.github.cjcxj.openbudscontrol;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bluetooth Classic RFCOMM (SPP) transport.
 *
 * A daemon connect thread opens the socket, a daemon reader thread delivers
 * incoming bytes, and a single-thread executor serializes outgoing writes.
 * Each connect() call owns one Connection whose AtomicBooleans guarantee that
 * the disconnect callback is delivered only once.
 */
public final class SppLink {
    private static final UUID SPP_UUID =
            UUID.fromString("0cf12d31-fac3-4553-bd80-d6832e7b3931");
    private static final int READ_CHUNK = 1024;

    private final Context appContext;
    private final LinkListener listener;
    private final Object lock = new Object();

    private long sessionCounter;
    private Connection current;

    public SppLink(Context context, LinkListener listener) {
        Context app = context.getApplicationContext();
        this.appContext = app == null ? context : app;
        this.listener = listener;
    }

    public void connect(String address) {
        // Tear down any previous session before starting a new one.
        disconnect();

        final Connection connection;
        final Thread connector;
        synchronized (lock) {
            connection = new Connection(++sessionCounter);
            current = connection;
            connector = new Thread(new Runnable() {
                @Override
                public void run() {
                    doConnect(connection, address);
                }
            }, "spp-connect-" + connection.id);
            connector.setDaemon(true);
            connection.connector = connector;
        }
        connector.start();
    }

    public void disconnect() {
        final Connection connection;
        synchronized (lock) {
            connection = current;
            if (connection != null) {
                current = null;
                connection.cancelled = true;
                connection.connected = false;
            }
        }
        if (connection == null) {
            return;
        }
        closeConnection(connection);
        notifyDisconnected(connection, "SPP 本地断开");
    }

    public void send(byte[] frame) {
        if (frame == null || frame.length == 0) {
            return;
        }
        final byte[] copy = Arrays.copyOf(frame, frame.length);
        final Connection connection;
        final OutputStream out;
        final ExecutorService writer;
        synchronized (lock) {
            connection = current;
            if (connection == null || connection.cancelled || !connection.connected) {
                return;
            }
            out = connection.output;
            writer = connection.writer;
            if (out == null || writer == null) {
                return;
            }
        }
        try {
            writer.execute(new Runnable() {
                @Override
                public void run() {
                    writeFrame(connection, out, copy);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Teardown raced with this send.
        }
    }

    // ------------------------------------------------------------ connection

    private void doConnect(Connection c, String address) {
        if (!isActive(c)) {
            return;
        }
        if (address == null || address.trim().length() == 0) {
            endConnection(c, "SPP 蓝牙地址为空", "SPP 连接失败");
            return;
        }

        try {
            BluetoothManager manager =
                    (BluetoothManager) appContext.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null) {
                endConnection(c, "SPP 蓝牙适配器不可用", "SPP 连接失败");
                return;
            }
            if (!adapter.isEnabled()) {
                endConnection(c, "SPP 蓝牙未开启", "SPP 连接失败");
                return;
            }
            adapter.cancelDiscovery();
            if (!isActive(c)) {
                return;
            }

            BluetoothDevice device = adapter.getRemoteDevice(address);
            BluetoothSocket socket = openSocket(c, device);
            if (socket == null || !isActive(c)) {
                closeQuietly(socket);
                return;
            }

            InputStream input;
            OutputStream output;
            try {
                input = socket.getInputStream();
                output = socket.getOutputStream();
            } catch (IOException e) {
                endConnection(c, "SPP 获取数据流失败: " + concise(e), "SPP 连接失败");
                return;
            }

            final ExecutorService writer = Executors.newSingleThreadExecutor(
                    new ThreadFactory() {
                        @Override
                        public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "spp-write-" + c.id);
                            t.setDaemon(true);
                            return t;
                        }
                    });

            boolean accepted = false;
            synchronized (lock) {
                if (current == c && !c.cancelled) {
                    c.input = input;
                    c.output = output;
                    c.writer = writer;
                    c.connected = true;
                    accepted = true;
                }
            }
            if (!accepted) {
                writer.shutdownNow();
                closeQuietly(input);
                closeQuietly(output);
                closeQuietly(socket);
                return;
            }

            synchronized (lock) {
                if (current != c || c.cancelled) {
                    return;
                }
            }

            listener.onReady("SPP");

            final InputStream readStream = input;
            synchronized (lock) {
                if (current != c || c.cancelled || !c.connected) {
                    return;
                }
                Thread reader = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        readLoop(c, readStream);
                    }
                }, "spp-read-" + c.id);
                reader.setDaemon(true);
                c.reader = reader;
                reader.start();
            }
        } catch (SecurityException e) {
            endConnection(c, "SPP 连接失败: 缺少蓝牙权限", "SPP 连接失败");
        } catch (IllegalArgumentException e) {
            endConnection(c, "SPP 蓝牙地址无效", "SPP 连接失败");
        } catch (IOException e) {
            endConnection(c, "SPP 连接失败: " + concise(e), "SPP 连接失败");
        } catch (RuntimeException e) {
            endConnection(c, "SPP 连接失败: " + concise(e), "SPP 连接失败");
        }
    }

    /**
     * Tries the secure SPP socket first. If creating or connecting it fails,
     * closes it and retries with the insecure socket.
     */
    private BluetoothSocket openSocket(Connection c, BluetoothDevice device) throws IOException {
        BluetoothSocket socket = null;
        try {
            socket = device.createRfcommSocketToServiceRecord(SPP_UUID);
            c.socket = socket;
            if (!isActive(c)) {
                closeQuietly(socket);
                return null;
            }
            socket.connect();
            return socket;
        } catch (IOException e) {
            c.socket = null;
            closeQuietly(socket);
            if (!isActive(c)) {
                return null;
            }
        }

        try {
            socket = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
            c.socket = socket;
            if (!isActive(c)) {
                closeQuietly(socket);
                return null;
            }
            socket.connect();
            return socket;
        } catch (IOException e) {
            c.socket = null;
            closeQuietly(socket);
            throw e;
        }
    }

    private void readLoop(Connection c, InputStream input) {
        byte[] buffer = new byte[READ_CHUNK];
        while (!c.cancelled && c.connected) {
            int count;
            try {
                count = input.read(buffer);
            } catch (IOException e) {
                if (!isActive(c)) {
                    return;
                }
                endConnection(c, "SPP 读取失败: " + concise(e), "SPP 读取异常");
                return;
            } catch (SecurityException e) {
                if (!isActive(c)) {
                    return;
                }
                endConnection(c, "SPP 读取失败: 缺少蓝牙权限", "SPP 读取异常");
                return;
            }
            if (count < 0) {
                if (!isActive(c)) {
                    return;
                }
                endConnection(c, null, "SPP 对端断开");
                return;
            }
            if (count == 0) {
                continue;
            }
            final byte[] chunk = Arrays.copyOf(buffer, count);
            listener.onData(chunk);
        }
    }

    private void writeFrame(Connection c, OutputStream out, byte[] data) {
        try {
            synchronized (out) {
                if (!c.connected || c.cancelled) {
                    return;
                }
                out.write(data);
                out.flush();
            }
        } catch (IOException e) {
            endConnection(c, "SPP 写入失败: " + concise(e), "SPP 写入异常");
        } catch (SecurityException e) {
            endConnection(c, "SPP 写入失败: 缺少蓝牙权限", "SPP 写入异常");
        } catch (RuntimeException e) {
            endConnection(c, "SPP 写入失败: " + concise(e), "SPP 写入异常");
        }
    }

    // -------------------------------------------------------------- teardown

    /**
     * Ends a connection and reports its error (if any) and disconnect exactly
     * once. Stale reader/writer threads that lost the race only clean up.
     */
    private void endConnection(Connection c, String error, String reason) {
        boolean wasCurrent;
        synchronized (lock) {
            wasCurrent = current == c;
            if (wasCurrent) {
                current = null;
            }
            c.cancelled = true;
            c.connected = false;
        }
        closeConnection(c);
        if (wasCurrent && error != null && c.errorReported.compareAndSet(false, true)) {
            listener.onError(error);
        }
        notifyDisconnected(c, reason);
    }

    private void notifyDisconnected(Connection c, String reason) {
        if (c.disconnectReported.compareAndSet(false, true)) {
            listener.onDisconnected(reason);
        }
    }

    private void closeConnection(Connection c) {
        BluetoothSocket socket;
        InputStream input;
        OutputStream output;
        ExecutorService writer;
        synchronized (lock) {
            c.connected = false;
            socket = c.socket;
            input = c.input;
            output = c.output;
            writer = c.writer;
            c.socket = null;
            c.input = null;
            c.output = null;
            c.writer = null;
        }

        if (writer != null) {
            try {
                writer.shutdownNow();
            } catch (RuntimeException ignored) {
            }
        }
        closeQuietly(input);
        closeQuietly(output);
        closeQuietly(socket);

        Thread reader = c.reader;
        if (reader != null && reader != Thread.currentThread()) {
            try {
                reader.interrupt();
            } catch (SecurityException ignored) {
            }
        }
        Thread connector = c.connector;
        if (connector != null && connector != Thread.currentThread()) {
            try {
                connector.interrupt();
            } catch (SecurityException ignored) {
            }
        }
    }

    private boolean isActive(Connection c) {
        synchronized (lock) {
            return current == c && !c.cancelled;
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static void closeQuietly(OutputStream out) {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignored) {
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static void closeQuietly(BluetoothSocket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static String concise(Throwable t) {
        if (t instanceof SecurityException) {
            return "缺少蓝牙权限";
        }
        String message = t.getMessage();
        if (message == null || message.trim().length() == 0) {
            return t.getClass().getSimpleName();
        }
        return message;
    }

    private static final class Connection {
        final long id;
        final AtomicBoolean disconnectReported = new AtomicBoolean(false);
        final AtomicBoolean errorReported = new AtomicBoolean(false);
        volatile boolean cancelled;
        volatile boolean connected;
        volatile BluetoothSocket socket;
        volatile InputStream input;
        volatile OutputStream output;
        volatile ExecutorService writer;
        volatile Thread reader;
        volatile Thread connector;

        Connection(long id) {
            this.id = id;
        }
    }
}
