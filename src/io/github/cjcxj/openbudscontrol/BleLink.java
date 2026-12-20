package io.github.cjcxj.openbudscontrol;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * BLE GATT transport for the RoseLink control channel.
 *
 * Writes are serialized through a chunk queue. Each chunk waits for its
 * onCharacteristicWrite callback; a watchdog releases the queue if a callback
 * is lost. The incoming byte stream is delivered unchanged.
 */
@SuppressWarnings("deprecation")
public final class BleLink {
    private static final UUID SERVICE_UUID =
            UUID.fromString("000000fe-0000-1000-8000-00805f9b34fb");
    private static final UUID WRITE_UUID =
            UUID.fromString("000000f1-0000-1000-8000-00805f9b34fb");
    private static final UUID NOTIFY_UUID =
            UUID.fromString("000000f2-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD_UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final int DEFAULT_MTU = 23;
    private static final int REQUESTED_MTU = 247;
    private static final long DISCOVER_DELAY_MS = 300L;
    private static final long WRITE_WATCHDOG_MS = 600L;

    private final Context appContext;
    private final LinkListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private final ArrayDeque<byte[]> txQueue = new ArrayDeque<byte[]>();

    private long sessionCounter;
    private long activeSession;

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic txCharacteristic;
    private BluetoothGattCharacteristic rxCharacteristic;
    private UUID preferredServiceUuid = SERVICE_UUID;
    private UUID preferredWriteUuid = WRITE_UUID;
    private UUID preferredNotifyUuid = NOTIFY_UUID;
    private int mtu = DEFAULT_MTU;
    private int writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
    private boolean ready;
    private boolean disconnectReported;

    private boolean writing;
    private byte[] currentFrame;
    private int currentOffset;
    private int currentChunkLength;
    private long writeToken;
    private Runnable writeWatchdog;

    public BleLink(Context context, LinkListener listener) {
        Context app = context.getApplicationContext();
        this.appContext = app == null ? context : app;
        this.listener = listener;
    }

    public void connect(String address) {
        synchronized (lock) {
            preferredServiceUuid = SERVICE_UUID;
            preferredWriteUuid = WRITE_UUID;
            preferredNotifyUuid = NOTIFY_UUID;
        }
        connectInternal(address);
    }

    /**
     * Connects using model-specific GATT UUIDs. Each null, empty, or invalid
     * UUID string falls back to its default independently; no exception is
     * thrown for malformed input.
     */
    public void connectWithUuids(String address, String serviceUuid, String writeUuid,
                                 String notifyUuid) {
        final UUID service = parseUuidOrDefault(serviceUuid, SERVICE_UUID);
        final UUID write = parseUuidOrDefault(writeUuid, WRITE_UUID);
        final UUID notify = parseUuidOrDefault(notifyUuid, NOTIFY_UUID);
        synchronized (lock) {
            preferredServiceUuid = service;
            preferredWriteUuid = write;
            preferredNotifyUuid = notify;
        }
        connectInternal(address);
    }

    private void connectInternal(String address) {
        if (address == null || address.trim().length() == 0) {
            listener.onError("BLE 蓝牙地址为空");
            return;
        }

        final BluetoothDevice device;
        try {
            BluetoothManager manager =
                    (BluetoothManager) appContext.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null) {
                listener.onError("BLE 蓝牙适配器不可用");
                return;
            }
            if (!adapter.isEnabled()) {
                listener.onError("BLE 蓝牙未开启");
                return;
            }
            device = adapter.getRemoteDevice(address);
        } catch (SecurityException e) {
            listener.onError("BLE 缺少蓝牙权限: " + concise(e));
            return;
        } catch (IllegalArgumentException e) {
            listener.onError("BLE 蓝牙地址无效: " + address);
            return;
        } catch (RuntimeException e) {
            listener.onError("BLE 初始化失败: " + concise(e));
            return;
        }

        // Replacing an existing link ends its session first.
        disconnect();

        final long session;
        final BluetoothGatt created;
        String failure = null;
        boolean notifyStartFailure = false;
        synchronized (lock) {
            session = ++sessionCounter;
            activeSession = session;
            disconnectReported = false;
            ready = false;
            gatt = null;
            txCharacteristic = null;
            rxCharacteristic = null;
            mtu = DEFAULT_MTU;
            abortTxLocked();

            SessionCallback callback = new SessionCallback(
                    session, preferredServiceUuid, preferredWriteUuid, preferredNotifyUuid);
            BluetoothGatt g = null;
            try {
                g = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE);
            } catch (SecurityException e) {
                failure = "BLE 连接失败: 缺少蓝牙权限 (" + concise(e) + ")";
            } catch (RuntimeException e) {
                failure = "BLE 连接失败: " + concise(e);
            }
            if (g == null && failure == null) {
                failure = "BLE 连接启动失败";
            }
            created = g;
            if (created != null) {
                gatt = created;
            }
            if (failure != null) {
                notifyStartFailure = endSessionLocked(false);
            }
        }

        if (failure != null) {
            listener.onError(failure);
            if (notifyStartFailure) {
                listener.onDisconnected("BLE 连接失败");
            }
            return;
        }

        if (created == null) {
            listener.onError("BLE 连接启动失败");
            listener.onDisconnected("BLE 连接失败");
        }
    }

    public void disconnect() {
        boolean notify;
        synchronized (lock) {
            notify = endSessionLocked(true);
        }
        if (notify) {
            listener.onDisconnected("BLE 本地断开");
        }
    }

    public void send(byte[] frame) {
        if (frame == null || frame.length == 0) {
            return;
        }
        final byte[] copy = Arrays.copyOf(frame, frame.length);
        String error = null;
        synchronized (lock) {
            if (!ready || gatt == null || txCharacteristic == null) {
                return;
            }
            txQueue.addLast(copy);
            error = pumpTxLocked();
        }
        if (error != null) {
            listener.onError(error);
        }
    }

    // ------------------------------------------------------------ lifecycle

    private final class SessionCallback extends BluetoothGattCallback {
        private final long session;
        private final UUID serviceUuid;
        private final UUID writeUuid;
        private final UUID notifyUuid;

        SessionCallback(long session, UUID serviceUuid, UUID writeUuid, UUID notifyUuid) {
            this.session = session;
            this.serviceUuid = serviceUuid;
            this.writeUuid = writeUuid;
            this.notifyUuid = notifyUuid;
        }

        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                boolean current;
                synchronized (lock) {
                    current = isCurrentLocked(session, g);
                    if (current) {
                        mtu = DEFAULT_MTU;
                    }
                }
                if (!current) {
                    return;
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failActiveSession(session, "BLE 连接失败 status=" + status, true);
                    return;
                }

                requestMtu(g);
                mainHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        discoverServices(session, g);
                    }
                }, DISCOVER_DELAY_MS);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                // Keep notifications already posted by this GATT ahead of its disconnect.
                mainHandler.post(() -> {
                    boolean notify;
                    synchronized (lock) {
                        if (!isCurrentLocked(session, g)) return;
                        notify = endSessionLocked(false);
                    }
                    if (notify) listener.onDisconnected(status == BluetoothGatt.GATT_SUCCESS
                            ? "BLE 连接已断开"
                            : "BLE 连接已断开 status=" + status);
                });
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failActiveSession(session, "BLE 服务发现失败 status=" + status, true);
                return;
            }

            boolean current;
            boolean found;
            BluetoothGattCharacteristic tx = null;
            BluetoothGattCharacteristic rx = null;
            int selectedWriteType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
            synchronized (lock) {
                current = isCurrentLocked(session, g);
                if (!current) {
                    return;
                }

                BluetoothGattService service = g.getService(serviceUuid);
                if (service != null) {
                    tx = service.getCharacteristic(writeUuid);
                    rx = service.getCharacteristic(notifyUuid);
                }
                found = isWritable(tx) && canNotify(rx);

                if (!found) {
                    tx = null;
                    rx = null;
                    List<BluetoothGattService> services = g.getServices();
                    if (services != null) {
                        for (BluetoothGattService candidateService : services) {
                            if (candidateService == null) {
                                continue;
                            }
                            // A control-channel fallback must never send init queries to OTA.
                            String uuid = candidateService.getUuid().toString();
                            if (uuid.equals("66666666-6666-6666-6666-666666666666")
                                    || uuid.equals("0000ff12-0000-1000-8000-00805f9b34fb")
                                    || uuid.equals("0000ae00-0000-1000-8000-00805f9b34fb")) continue;
                            BluetoothGattCharacteristic candidateTx = null;
                            BluetoothGattCharacteristic candidateRx = null;
                            List<BluetoothGattCharacteristic> chars =
                                    candidateService.getCharacteristics();
                            if (chars == null) {
                                continue;
                            }
                            for (BluetoothGattCharacteristic c : chars) {
                                if (c == null) {
                                    continue;
                                }
                                int p = c.getProperties();
                                if (candidateTx == null
                                        && ((p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                                        || (p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)) {
                                    candidateTx = c;
                                }
                                if (candidateRx == null
                                        && ((p & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                                        || (p & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0)) {
                                    candidateRx = c;
                                }
                            }
                            if (candidateTx != null && candidateRx != null) {
                                tx = candidateTx;
                                rx = candidateRx;
                                break;
                            }
                        }
                    }
                    found = tx != null && rx != null;
                }

                if (found) {
                    txCharacteristic = tx;
                    rxCharacteristic = rx;
                    selectedWriteType =
                            (tx.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                                    ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                                    : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
                    writeType = selectedWriteType;
                }
            }

            if (!current) {
                return;
            }
            if (!found) {
                failActiveSession(session, "BLE 未找到可写/通知特征", true);
                return;
            }

            enableNotifications(session, g, rx);
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor,
                                      int status) {
            if (descriptor == null || !CCCD_UUID.equals(descriptor.getUuid())) {
                return;
            }
            boolean current;
            synchronized (lock) {
                current = isCurrentLocked(session, g) && !ready;
            }
            if (!current) {
                return;
            }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                markReady(session, null);
            } else {
                listener.onError("BLE 启用通知失败 status=" + status);
                markReady(session, "BLE 通知未启用，已就绪但可能收不到通知");
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic characteristic,
                                          int status) {
            String error = null;
            synchronized (lock) {
                if (!isCurrentLocked(session, g)) {
                    return;
                }
                if (!writing || txCharacteristic == null || characteristic == null) {
                    return;
                }
                if (!txCharacteristic.getUuid().equals(characteristic.getUuid())) {
                    return;
                }

                cancelWriteWatchdogLocked();
                writeToken++;
                writing = false;

                if (status != BluetoothGatt.GATT_SUCCESS) {
                    abortTxLocked();
                    error = "BLE 写入失败 status=" + status;
                } else {
                    advanceCurrentChunkLocked();
                    error = pumpTxLocked();
                }
            }
            if (error != null) {
                listener.onError(error);
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic characteristic) {
            byte[] value = characteristic == null ? null : characteristic.getValue();
            deliverNotification(session, g, characteristic, value);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic characteristic,
                                            byte[] value) {
            deliverNotification(session, g, characteristic, value);
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int newMtu, int status) {
            synchronized (lock) {
                if (!isCurrentLocked(session, g)) {
                    return;
                }
                if (status == BluetoothGatt.GATT_SUCCESS && newMtu >= DEFAULT_MTU) {
                    mtu = newMtu;
                }
            }
        }

        private void deliverNotification(long session, BluetoothGatt g,
                                         BluetoothGattCharacteristic characteristic, byte[] value) {
            if (value == null || value.length == 0) {
                return;
            }
            final byte[] copy = Arrays.copyOf(value, value.length);
            boolean current;
            synchronized (lock) {
                if (!isCurrentLocked(session, g) || rxCharacteristic == null) {
                    return;
                }
                current = characteristic == null
                        || rxCharacteristic.getUuid().equals(characteristic.getUuid());
            }
            if (current) {
                listener.onData(copy);
            }
        }
    }

    private void requestMtu(BluetoothGatt g) {
        try {
            g.requestMtu(REQUESTED_MTU);
        } catch (SecurityException e) {
            listener.onError("BLE 请求 MTU 失败: 缺少蓝牙权限");
        } catch (RuntimeException e) {
            listener.onError("BLE 请求 MTU 失败: " + concise(e));
        }
    }

    private void discoverServices(long session, BluetoothGatt g) {
        synchronized (lock) {
            if (!isCurrentLocked(session, g)) {
                return;
            }
        }
        boolean started;
        try {
            started = g.discoverServices();
        } catch (SecurityException e) {
            failActiveSession(session, "BLE 服务发现失败: 缺少蓝牙权限", true);
            return;
        } catch (RuntimeException e) {
            failActiveSession(session, "BLE 服务发现失败: " + concise(e), true);
            return;
        }
        if (!started) {
            failActiveSession(session, "BLE 服务发现启动失败", true);
        }
    }

    private void enableNotifications(final long session, BluetoothGatt g,
                                     BluetoothGattCharacteristic rx) {
        boolean localNotify;
        try {
            localNotify = g.setCharacteristicNotification(rx, true);
        } catch (SecurityException e) {
            listener.onError("BLE 启用通知失败: 缺少蓝牙权限");
            markReady(session, "BLE 通知未启用，已就绪但可能收不到通知");
            return;
        } catch (RuntimeException e) {
            listener.onError("BLE 启用通知失败: " + concise(e));
            markReady(session, "BLE 通知未启用，已就绪但可能收不到通知");
            return;
        }
        if (!localNotify) {
            markReady(session, "BLE 本地通知启用失败，已就绪但可能收不到通知");
            return;
        }

        BluetoothGattDescriptor cccd = rx.getDescriptor(CCCD_UUID);
        if (cccd == null) {
            markReady(session, "BLE 未找到 CCCD，已就绪但可能收不到通知");
            return;
        }

        int properties = rx.getProperties();
        byte[] value = (properties & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
        try {
            cccd.setValue(value);
            boolean started = g.writeDescriptor(cccd);
            if (!started) {
                markReady(session, "BLE CCCD 写入未启动，已就绪但可能收不到通知");
            }
        } catch (SecurityException e) {
            listener.onError("BLE 启用通知失败: 缺少蓝牙权限");
            markReady(session, "BLE 通知未启用，已就绪但可能收不到通知");
        } catch (RuntimeException e) {
            listener.onError("BLE 启用通知失败: " + concise(e));
            markReady(session, "BLE 通知未启用，已就绪但可能收不到通知");
        }
    }

    private void markReady(long session, String warning) {
        boolean notifyReady = false;
        synchronized (lock) {
            if (session != activeSession || gatt == null) {
                return;
            }
            if (!ready) {
                ready = true;
                notifyReady = true;
            }
        }
        if (!notifyReady) {
            return;
        }
        if (warning != null) {
            listener.onStatus(warning);
        }
        listener.onReady("BLE");
    }

    private void failActiveSession(long session, String message, boolean callGattDisconnect) {
        boolean notify;
        synchronized (lock) {
            if (session != activeSession) {
                return;
            }
            notify = endSessionLocked(callGattDisconnect);
        }
        listener.onError(message);
        if (notify) {
            listener.onDisconnected(message);
        }
    }

    /**
     * Ends the active session and invalidates its callbacks/watchdogs.
     * Must be called while holding {@link #lock}. Returns true when the
     * disconnect callback still has to be delivered.
     */
    private boolean endSessionLocked(boolean callGattDisconnect) {
        if (activeSession == 0 && gatt == null) {
            return false;
        }
        BluetoothGatt g = gatt;
        activeSession = 0;
        boolean notify = !disconnectReported;
        disconnectReported = true;
        ready = false;
        writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        mtu = DEFAULT_MTU;
        txCharacteristic = null;
        rxCharacteristic = null;
        gatt = null;
        abortTxLocked();

        if (g != null) {
            if (callGattDisconnect) {
                try {
                    g.disconnect();
                } catch (RuntimeException ignored) {
                    // Closing below is sufficient.
                }
            }
            try {
                g.close();
            } catch (RuntimeException ignored) {
                // The session is already invalidated.
            }
        }
        return notify;
    }

    private boolean isCurrentLocked(long session, BluetoothGatt g) {
        if (session != activeSession || g == null) {
            return false;
        }
        if (gatt == null) {
            // The connection callback raced with connectGatt() returning.
            gatt = g;
        }
        return gatt == g;
    }

    private static UUID parseUuidOrDefault(String value, UUID fallback) {
        if (value == null || value.length() != 36) {
            return fallback;
        }
        for (int i = 0; i < 36; i++) {
            char c = value.charAt(i);
            boolean hyphen = i == 8 || i == 13 || i == 18 || i == 23;
            if (hyphen ? c != '-' : Character.digit(c, 16) < 0) {
                return fallback;
            }
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static boolean isWritable(BluetoothGattCharacteristic c) {
        if (c == null) {
            return false;
        }
        int p = c.getProperties();
        return (p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                || (p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0;
    }

    private static boolean canNotify(BluetoothGattCharacteristic c) {
        if (c == null) {
            return false;
        }
        int p = c.getProperties();
        return (p & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                || (p & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0;
    }

    // ------------------------------------------------------------------ TX

    /** Starts the next chunk if the channel is idle. Returns an error message or null. */
    private String pumpTxLocked() {
        if (!ready || gatt == null || txCharacteristic == null || writing) {
            return null;
        }

        while (currentFrame == null || currentOffset >= currentFrame.length) {
            currentFrame = txQueue.pollFirst();
            currentOffset = 0;
            currentChunkLength = 0;
            if (currentFrame == null) {
                return null;
            }
        }

        final BluetoothGatt g = gatt;
        final BluetoothGattCharacteristic c = txCharacteristic;
        final int maxChunk = Math.max(20, mtu - 3);
        final int chunkLength = Math.min(maxChunk, currentFrame.length - currentOffset);
        final byte[] chunk = Arrays.copyOfRange(currentFrame, currentOffset,
                currentOffset + chunkLength);
        final int selectedWriteType = writeType;
        final long token = ++writeToken;

        writing = true;
        currentChunkLength = chunkLength;
        cancelWriteWatchdogLocked();

        final Runnable watchdog = new Runnable() {
            @Override
            public void run() {
                String error = null;
                synchronized (lock) {
                    if (token != writeToken || !writing || !ready || gatt == null) {
                        return;
                    }
                    writeWatchdog = null;
                    writing = false;
                    writeToken++;
                    // Skip only the unconfirmed chunk; retrying could duplicate bytes.
                    advanceCurrentChunkLocked();
                    error = pumpTxLocked();
                }
                if (error != null) {
                    listener.onError(error);
                }
            }
        };
        writeWatchdog = watchdog;
        mainHandler.postDelayed(watchdog, WRITE_WATCHDOG_MS);

        boolean ok;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ok = g.writeCharacteristic(c, chunk, selectedWriteType)
                        == BluetoothStatusCodes.SUCCESS;
            } else {
                c.setWriteType(selectedWriteType);
                c.setValue(chunk);
                ok = g.writeCharacteristic(c);
            }
        } catch (SecurityException e) {
            abortTxLocked();
            return "BLE 写入失败: 缺少蓝牙权限";
        } catch (RuntimeException e) {
            abortTxLocked();
            return "BLE 写入失败: " + concise(e);
        }
        if (!ok) {
            abortTxLocked();
            return "BLE 写入失败";
        }
        return null;
    }

    private void advanceCurrentChunkLocked() {
        if (currentFrame == null) {
            currentOffset = 0;
            currentChunkLength = 0;
            return;
        }
        currentOffset += currentChunkLength;
        if (currentOffset >= currentFrame.length) {
            currentFrame = null;
            currentOffset = 0;
            currentChunkLength = 0;
        }
    }

    private void abortTxLocked() {
        writeToken++;
        writing = false;
        txQueue.clear();
        currentFrame = null;
        currentOffset = 0;
        currentChunkLength = 0;
        cancelWriteWatchdogLocked();
    }

    private void cancelWriteWatchdogLocked() {
        if (writeWatchdog != null) {
            mainHandler.removeCallbacks(writeWatchdog);
            writeWatchdog = null;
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
}
