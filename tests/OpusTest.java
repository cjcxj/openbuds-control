package io.github.cjcxj.openbudscontrol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

final class OpusTest {
    private static int checks;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }

    private interface Action { void run() throws IOException; }

    private static void reject(Action action, String name) {
        try {
            action.run();
            throw new AssertionError("accepted " + name);
        } catch (IOException | IllegalArgumentException expected) {
            checks++;
        }
    }

    private static void metadata() {
        String report = OpusTransfer.storage(ProtocolCodec.hex("01 FF 03 80 02 00"));
        check(report.contains("左耳 1/255") && report.contains("右耳 3/128"), "storage unsigned");
        check(report.endsWith("现场录音 · 左耳"), "status");
        check(OpusTransfer.storage(ProtocolCodec.hex("00000000FF01")).endsWith("状态 255 · 右耳"), "unknown mode");
        reject(() -> OpusTransfer.storage(new byte[5]), "truncated storage");
        String entry = "01020304050607FF 1234 01 02 FEDCBA98";
        List<OpusTransfer.Entry> list = OpusTransfer.entries(ProtocolCodec.hex(entry
                + " 1122334455667788 0001 00 00 00000000 " + "00".repeat(16) + entry));
        check(list.size() == 2, "zero id terminates list");
        OpusTransfer.Entry e = list.get(0);
        check(e.name.equals("01020304050607FF") && e.seconds == 4660, "id and seconds");
        check(e.side == 1 && e.type == 2 && e.timestamp == 0xfedcba98L * 1000, "entry fields");
        check(list.get(1).timestamp == 0, "unknown time");
        check(OpusTransfer.entries(new byte[16]).isEmpty(), "empty list");
        reject(() -> OpusTransfer.entries(new byte[17]), "partial record");
    }

    private static byte[] part(int offset, byte[] contents) {
        return ByteBuffer.allocate(5 + contents.length).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 1).putInt(offset).put(contents).array();
    }

    private static byte[] packets(int count) {
        byte[] bytes = new byte[count * 80];
        for (int i = 0; i < bytes.length; i++) bytes[i] = i % 80 == 0 ? 0x48 : (byte) i;
        return bytes;
    }

    private static void transfer(File dir) throws Exception {
        File temporary;
        byte[] original = packets(5);
        try (OpusTransfer t = new OpusTransfer(dir)) {
            check(t.accept(new byte[]{0, 1, 2}) == null, "file details");
            t.accept(part(256, Arrays.copyOfRange(original, 256, 400)));
            t.accept(part(0, Arrays.copyOfRange(original, 0, 160)));
            t.accept(part(0, Arrays.copyOfRange(original, 0, 160)));
            check(t.received() == 304, "out-of-order duplicate");
            t.accept(part(128, Arrays.copyOfRange(original, 128, 280)));
            check(t.received() == 400, "bridge two ranges");
            temporary = t.accept(new byte[]{2});
            check(Arrays.equals(Files.readAllBytes(temporary.toPath()), original), "little endian offset and contents");
            reject(() -> t.accept(new byte[]{2}), "double finish");
        }
        check(!temporary.exists(), "cleanup on success");
        try (OpusTransfer t = new OpusTransfer(dir)) {
            reject(() -> t.accept(new byte[0]), "absent status");
            reject(() -> t.accept(new byte[]{3}), "unknown status");
            reject(() -> t.accept(new byte[]{1, 0, 0, 0, 0}), "empty packet");
            reject(() -> t.accept(part(-1, packets(1))), "unsigned offset");
            reject(() -> t.accept(part(OpusTransfer.MAX_BYTES - 79, packets(1))), "size overrun");
            reject(() -> t.accept(part(0, new byte[250])), "oversize LTV");
            reject(() -> t.accept(new byte[]{2}), "empty transfer");
        }
        try (OpusTransfer t = new OpusTransfer(dir)) {
            t.accept(part(0, packets(1)));
            reject(() -> t.accept(part(32, new byte[16])), "conflicting overlap");
        }
        try (OpusTransfer t = new OpusTransfer(dir)) {
            t.accept(part(0, packets(1)));
            t.accept(part(160, packets(1)));
            reject(() -> t.accept(new byte[]{2}), "missing packet");
        }
        try (OpusTransfer t = new OpusTransfer(dir)) {
            t.accept(part(80, packets(1)));
            reject(() -> t.accept(new byte[]{2}), "missing start");
        }
        try (OpusTransfer t = new OpusTransfer(dir)) {
            t.accept(part(0, new byte[79]));
            reject(() -> t.accept(new byte[]{2}), "incomplete Opus packet");
        }
        check(dir.list().length == 0, "cleanup on failure");
    }

    private static byte[] wrap(byte[] raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        OpusFiles.wrap(new ByteArrayInputStream(raw), raw.length, out);
        return out.toByteArray();
    }

    private static void container() throws IOException {
        byte[] raw = packets(51);
        byte[] ogg = wrap(raw);
        ByteBuffer b = ByteBuffer.wrap(ogg).order(ByteOrder.LITTLE_ENDIAN);
        ByteArrayOutputStream recovered = new ByteArrayOutputStream();
        int pos = 0;
        for (int page = 0; page < 4; page++) {
            check("OggS".equals(new String(ogg, pos, 4, StandardCharsets.US_ASCII)), "capture pattern");
            check(b.getInt(pos + 18) == page && b.getInt(pos + 14) == b.getInt(14), "page sequence");
            check(ogg[pos + 5] == (page == 0 ? 2 : page == 3 ? 4 : 0), "BOS/EOS");
            int count = ogg[pos + 26] & 255;
            int start = pos + 27 + count, end = start;
            for (int i = 0; i < count; i++) end += ogg[pos + 27 + i] & 255;
            int crc = 0;
            for (int i = pos; i < end; i++) {
                if (i < pos + 22 || i >= pos + 26) crc ^= ogg[i] << 24;
                for (int bit = 0; bit < 8; bit++) crc = (crc << 1) ^ (crc < 0 ? 0x04c11db7 : 0);
            }
            check(crc == b.getInt(pos + 22), "page CRC");
            if (page == 0) {
                check(new String(ogg, start, 8, StandardCharsets.US_ASCII).equals("OpusHead"), "Opus header");
                check(ogg[start + 9] == 1 && b.getInt(start + 12) == 16000, "mono 16 kHz input");
            } else if (page == 1) {
                check(new String(ogg, start, 8, StandardCharsets.US_ASCII).equals("OpusTags"), "comment header");
            } else {
                recovered.write(ogg, start, end - start);
                check(b.getLong(pos + 6) == (page == 2 ? 50 : 51) * 960, "48 kHz granule");
            }
            pos = end;
        }
        check(pos == ogg.length && Arrays.equals(recovered.toByteArray(), raw), "lossless packet repackaging");
        reject(() -> wrap(new byte[0]), "empty input");
        reject(() -> wrap(new byte[81]), "partial input");
        reject(() -> OpusFiles.wrap(new ByteArrayInputStream(new byte[79]), 80, new ByteArrayOutputStream()), "short read");
        byte[] malformed = packets(1);
        malformed[0] = 0x4c;
        reject(() -> wrap(malformed), "stereo");
        malformed[0] = 0x50;
        reject(() -> wrap(malformed), "over 320 samples");
        malformed[0] = (byte) 0x83;
        malformed[1] = 0x42;
        malformed[2] = (byte) 255;
        reject(() -> wrap(malformed), "padding overrun");
        malformed[1] = (byte) 0x82;
        reject(() -> wrap(malformed), "VBR frame overrun");
        malformed[1] = 4;
        reject(() -> wrap(malformed), "unequal CBR frames");
        malformed[1] = 2;
        byte[] twoFrames = wrap(malformed);
        check(ByteBuffer.wrap(twoFrames).order(ByteOrder.LITTLE_ENDIAN).getLong(47 + 44 + 6) == 240,
                "two 2.5 ms frames");
    }

    private static void local(File dir) throws Exception {
        OpusFiles files = new OpusFiles(dir);
        File temp = files.temporary();
        check(files.list().isEmpty(), "hidden partial");
        reject(() -> files.publish(temp, "导入", "empty"), "empty publish");
        byte[] data = packets(1);
        Files.write(temp.toPath(), data);
        File published = files.publish(temp, "导入", "../a\\b\n音频.opus");
        check(published.getParentFile().equals(dir), "confined name");
        OpusFiles.Item item = files.list().get(0);
        check(item.source.equals("导入") && item.title.endsWith("音频.opus") && item.size == 80, "source and title");
        File device = files.savePackets(published, "设备", "录音.opus");
        check(files.list().size() == 2 && device.length() > 80, "private device file");
        File wav = OpusFiles.wavFor(device);
        Files.write(wav.toPath(),data);
        check(files.list().size() == 2, "companion is not listed twice");
        check(OpusFiles.remove(new OpusFiles.Item(device)) && !wav.exists() && !device.exists()
                && published.exists(), "delete both formats, preserve unrelated import");
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        check(OpusFiles.copy(new ByteArrayInputStream(data), target, 80) == 80 && Arrays.equals(data, target.toByteArray()), "limit inclusive");
        reject(() -> OpusFiles.copy(new ByteArrayInputStream(data), target, 79), "over limit");
        reject(() -> OpusFiles.copy(null, target, 80), "missing SAF stream");
        reject(() -> OpusFiles.copy(new ByteArrayInputStream(new byte[0]), target, 80), "empty SAF stream");
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--wrap")) {
            System.out.write(wrap(System.in.readAllBytes()));
            System.out.flush();
            return;
        }
        File dir = Files.createTempDirectory("lt-opus-test-").toFile();
        try {
            metadata();
            transfer(dir);
            container();
            local(dir);
            System.out.println("OpusTest PASS: " + checks + " checks");
        } finally {
            for (File f : dir.listFiles()) Files.deleteIfExists(f.toPath());
            Files.delete(dir.toPath());
        }
    }
}
