package io.github.cjcxj.openbudscontrol;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class OpusFiles {
    static final int PACKET = 80;
    static final long IMPORT_LIMIT = 256L * 1024 * 1024;
    private final File directory;

    OpusFiles(File directory) {
        this.directory = directory;
    }

    File temporary() throws IOException {
        Files.createDirectories(directory.toPath());
        return File.createTempFile("rec-", ".part", directory);
    }

    static String clean(String name) {
        if (name == null) return "音频";
        String safe = name.replaceAll("[^\\p{L}\\p{N}_.() -]", "_").replaceFirst("^[. ]+", "").trim();
        if (safe.isEmpty()) return "音频";
        if (safe.length() > 60) safe = safe.substring(0, 40) + safe.substring(safe.length() - 16);
        return safe;
    }

    File publish(File temp, String source, String name) throws IOException {
        if (temp.length() == 0) throw new IOException("文件为空");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
        File target = new File(directory, source + "_" + stamp + "_" + clean(name));
        Files.move(temp.toPath(), target.toPath());
        return target;
    }

    static final class Item {
        final File file;
        final String title, source;
        final long size, modified;

        Item(File file) {
            this.file = file;
            String[] parts = file.getName().split("_", 3);
            source = parts[0];
            title = parts[2];
            size = file.length();
            modified = file.lastModified();
        }
    }

    List<Item> list() throws IOException {
        Files.createDirectories(directory.toPath());
        File[] files = directory.listFiles();
        if (files == null) throw new IOException("无法读取录音目录");
        List<Item> result = new ArrayList<>();
        for (File f : files) {
            if (f.isFile() && f.getName().matches("(手机|设备|导入)_[0-9-]+_.+")) result.add(new Item(f));
        }
        result.sort(Comparator.comparingLong((Item i) -> i.modified).reversed());
        return result;
    }

    static long copy(InputStream in, OutputStream out, long limit) throws IOException {
        if (in == null || out == null) throw new IOException("无法打开文件");
        byte[] buffer = new byte[32768];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (n == 0 || total + n > limit) throw new IOException("文件过大或读取中断");
            out.write(buffer, 0, n);
            total += n;
        }
        if (total == 0) throw new IOException("文件为空");
        return total;
    }

    File savePackets(File raw, String source, String title) throws IOException {
        File temp = temporary();
        try {
            try (InputStream in = new BufferedInputStream(new FileInputStream(raw));
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
                wrap(in, raw.length(), out);
            }
            return publish(temp, source, title);
        } finally {
            temp.delete();
        }
    }

    // A private companion to a device recording. The user sees one recording, with two formats.
    static File wavFor(File opus) {
        return new File(opus.getParentFile(), "." + opus.getName() + ".wav");
    }

    static boolean remove(Item item) {
        File wav = wavFor(item.file);
        if (wav.exists() && !wav.delete()) return false;
        return item.file.delete();
    }

    // opus_to_wav.dart passes tagged Smis 160/640 (80 bytes, 320 samples).
    // Android plugin g2.a creates a 16 kHz mono decoder. Preserve those packets for
    // Android's Ogg Opus decoder. RFC 7845 granule positions always count at 48 kHz.
    static void wrap(InputStream in, long length, OutputStream out) throws IOException {
        if (length <= 0 || length % PACKET != 0 || length > OpusTransfer.MAX_BYTES)
            throw new IOException("设备录音长度不符合 80 字节分包格式");
        ByteBuffer head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN);
        head.put("OpusHead".getBytes(StandardCharsets.US_ASCII)).put((byte) 1).put((byte) 1)
                .putShort((short) 0).putInt(16000).putShort((short) 0).put((byte) 0);
        ByteBuffer tags = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
        tags.put("OpusTags".getBytes(StandardCharsets.US_ASCII)).putInt(0).putInt(0);
        int serial = java.util.concurrent.ThreadLocalRandom.current().nextInt();
        page(out, serial, 0, 2, 0, head.array(), 1, 19);
        page(out, serial, 1, 0, 0, tags.array(), 1, 16);
        byte[] packets = new byte[50 * PACKET];
        int sequence = 2;
        long granule = 0;
        while (length > 0) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int size = (int) Math.min(length, packets.length);
            for (int read = 0; read < size;) {
                int n = in.read(packets, read, size - read);
                if (n <= 0) throw new IOException("设备录音被截断");
                read += n;
            }
            for (int i = 0; i < size; i += PACKET) granule += samples(packets, i);
            length -= size;
            page(out, serial, sequence++, length == 0 ? 4 : 0, granule, packets, size / PACKET, PACKET);
        }
    }

    // RFC 6716 §3.1. A packet may contain multiple frames.
    private static int samples(byte[] packets, int pos) throws IOException {
        int toc = packets[pos] & 255, config = toc >>> 3, code = toc & 3;
        int frame = config >= 16 ? 120 << (config & 3) : config >= 12 ? 480 << (config & 1)
                : (config & 3) == 3 ? 2880 : 480 << (config & 3);
        int count = code == 0 ? 1 : code == 3 ? packets[pos + 1] & 63 : 2;
        // Two equal-length frames cannot fit the odd 79 bytes after a one-byte TOC.
        if ((toc & 4) != 0 || count == 0 || frame * count > 960 || code == 1
                || (code == 2 && (packets[pos + 1] & 255) > PACKET - 2))
            throw new IOException("不支持的设备 Opus 分包格式");
        if (code == 3) {
            int flags = packets[pos + 1] & 255;
            int cursor = pos + 2, end = pos + PACKET;
            // At 80 bytes, neither a padding continuation nor a multi-byte
            // frame length can fit. Account for all frame lengths before muxing.
            if ((flags & 64) != 0) end -= packets[cursor++] & 255;
            if (cursor > end) throw new IOException("Opus 填充长度异常");
            if ((flags & 128) == 0) {
                if ((end - cursor) % count != 0) throw new IOException("Opus 等长帧不完整");
            } else {
                for (int i = 1; i < count; i++) {
                    if (cursor >= end) throw new IOException("Opus 帧长信息不完整");
                    end -= packets[cursor++] & 255;
                }
                if (cursor > end) throw new IOException("Opus 帧长度异常");
            }
        }
        return frame * count;
    }

    private static final int[] CRC = new int[256];
    static {
        for (int n = 0; n < CRC.length; n++) {
            int v = n << 24;
            for (int bit = 0; bit < 8; bit++) v = (v << 1) ^ (v < 0 ? 0x04c11db7 : 0);
            CRC[n] = v;
        }
    }

    private static void page(OutputStream out, int serial, int seq, int flags, long granule,
                             byte[] data, int count, int size) throws IOException {
        ByteBuffer header = ByteBuffer.allocate(27 + count).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x5367674f).put((byte) 0).put((byte) flags).putLong(granule)
                .putInt(serial).putInt(seq).putInt(0).put((byte) count);
        for (int i = 0; i < count; i++) header.put((byte) size);
        int crc = 0;
        for (byte b : header.array()) crc = (crc << 8) ^ CRC[((crc >>> 24) ^ b) & 255];
        for (int i = 0; i < count * size; i++) crc = (crc << 8) ^ CRC[((crc >>> 24) ^ data[i]) & 255];
        header.putInt(22, crc);
        out.write(header.array());
        out.write(data, 0, count * size);
    }
}
