package io.github.cjcxj.openbudscontrol;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 3.2.1 OpusController.processMessage receives the value of each V2 LTV. */
final class OpusTransfer implements Closeable {
    static final int STORAGE = 0xe0, LIST = 0xe1, DATA = 0xe3, OPERATION = 0xe4;
    static final int MAX_BYTES = 100 * 1024 * 1024;

    static String side(int value) {
        return value == 0 ? "左耳" : value == 1 ? "右耳" : "耳侧 " + value;
    }

    static String storage(byte[] value) {
        if (value.length < 6) throw new IllegalArgumentException("存储信息不完整");
        String[] modes = {"空闲", "音视频录音", "现场录音", "通话录音"};
        int mode = value[4] & 255;
        return "左耳 " + (value[0] & 255) + "/" + (value[1] & 255) + " 分钟    右耳 "
                + (value[2] & 255) + "/" + (value[3] & 255) + " 分钟\n"
                + (mode < modes.length ? modes[mode] : "状态 " + mode) + " · " + side(value[5] & 255);
    }

    static final class Entry {
        final String name;
        final int seconds, side, type;
        final long timestamp;

        Entry(byte[] id, ByteBuffer b) {
            name = ProtocolCodec.toHex(id).replace(" ", "");
            seconds = b.getShort() & 0xffff;
            side = b.get() & 255;
            type = b.get() & 255;
            timestamp = (b.getInt() & 0xffffffffL) * 1000L;
        }
    }

    static List<Entry> entries(byte[] value) {
        // _handleFileList reads hexadecimal substrings directly, unlike the E3 offset.
        if (value.length % 16 != 0) throw new IllegalArgumentException("录音列表不完整");
        List<Entry> list = new ArrayList<>();
        ByteBuffer b = ByteBuffer.wrap(value);
        while (b.hasRemaining() && b.getLong(b.position()) != 0) {
            byte[] id = new byte[8];
            b.get(id);
            list.add(new Entry(id, b));
        }
        return list;
    }

    // Ranges are disjoint and non-adjacent. The payload stays on disk even for large files.
    private final TreeMap<Integer, Integer> ranges = new TreeMap<>();
    private final File directory;
    private File partial;
    private RandomAccessFile output;
    private int received;
    private boolean ended;

    OpusTransfer(File directory) {
        this.directory = directory;
    }

    int received() {
        return received;
    }

    boolean ended() {
        return ended;
    }

    /** A completed raw file belongs to this transfer until close(). */
    File accept(byte[] value) throws IOException {
        if (ended || value.length == 0) throw new IOException("无效的传输状态");
        switch (value[0] & 255) {
            case 0: // Detail bytes have no established length or file identifier layout.
                if (received != 0) throw new IOException("上一段录音尚未完成");
                return null;
            case 1:
                if (value.length <= 5 || value.length > 254) throw new IOException("无效的录音分片");
                int start = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN).getInt(1);
                if (start < 0 || start > MAX_BYTES - (value.length - 5)) throw new IOException("分片位置超出限制");
                if (output == null) {
                    partial = File.createTempFile("opus-", ".part", directory);
                    output = new RandomAccessFile(partial, "rw");
                }
                insert(start, value);
                return null;
            case 2:
                ended = true;
                if (received == 0 || ranges.size() != 1 || ranges.firstKey() != 0
                        || received % OpusFiles.PACKET != 0) throw new IOException("录音缺少数据");
                output.close();
                output = null;
                return partial;
            default:
                throw new IOException("未知的录音传输状态");
        }
    }

    private void insert(int start, byte[] value) throws IOException {
        int end = start + value.length - 5;
        int left = start, right = end;
        Map.Entry<Integer, Integer> range = ranges.floorEntry(start);
        if (range == null || range.getValue() < start) range = ranges.ceilingEntry(start);
        while (range != null && range.getKey() <= end) {
            int a = range.getKey(), b = range.getValue();
            int overlap = Math.max(a, start);
            if (overlap < Math.min(b, end)) {
                output.seek(overlap);
                for (int i = overlap; i < Math.min(b, end); i++) {
                    if (output.read() != (value[5 + i - start] & 255)) throw new IOException("重复分片内容不一致");
                }
            }
            left = Math.min(a, left);
            right = Math.max(b, right);
            received -= b - a;
            ranges.remove(a);
            range = ranges.ceilingEntry(a);
        }
        if (ranges.size() >= 4096) throw new IOException("录音缺失分片过多");
        output.seek(start);
        output.write(value, 5, value.length - 5);
        ranges.put(left, right);
        received += right - left;
    }

    @Override public void close() {
        ended = true;
        if (output != null) {
            try { output.close(); } catch (IOException ignored) { }
        }
        if (partial != null) partial.delete();
        partial = null;
        output = null;
    }
}
