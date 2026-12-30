package io.github.cjcxj.openbudscontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static io.github.cjcxj.openbudscontrol.ProtocolCodec.hex;

final class LegacyTest {
    private static int checks;
    private static final byte[] F8_BATTERY = hex("00 27 01 00 01 01 00 C5 3D 19");
    private static final byte[] ZT_BATTERY = zt(0x0101, "00 00 41 3D 01 00 19");
    private static final byte[] ZT_SINGLE = zt(0x0103, "28");

    private interface Receiver {
        int read(byte[] bytes, ProtocolParser.State state, List<String> messages);
    }

    private static void expect(Object actual, Object expected, String label) {
        checks++;
        if (!Objects.equals(actual, expected)) {
            throw new AssertionError(label + " expected " + expected + ", got " + actual);
        }
    }

    private static byte[] join(byte[]... chunks) {
        int size = 0;
        for (byte[] chunk : chunks) size += chunk.length;
        byte[] all = new byte[size];
        int p = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, all, p, chunk.length);
            p += chunk.length;
        }
        return all;
    }

    private static byte[] zt(int type, String data) {
        return ztFrame(hex("09 FF 00 00 01"), type, data);
    }

    private static byte[] ztApp(int type, String data) {
        return ztFrame(hex("08 EE 00 00 00"), type, data);
    }

    private static byte[] ztFrame(byte[] header, int type, String data) {
        byte[] frame = join(header, new byte[4], hex(data), new byte[1]);
        frame[5] = (byte) (type >> 8);
        frame[6] = (byte) type;
        frame[7] = (byte) frame.length;
        frame[8] = (byte) (frame.length >> 8);
        for (int i = 0; i < frame.length - 1; i++) frame[frame.length - 1] += frame[i];
        return frame;
    }

    // Mirror feed's caller-owned tail, including a split immediately before the marker.
    private static void splits(Receiver receiver, byte[] frame, String label) {
        for (int cut = 0; cut < frame.length; cut++) {
            ProtocolParser.State st = new ProtocolParser.State();
            List<String> out = new ArrayList<>();
            byte[] prefix = Arrays.copyOf(frame, cut);
            int used = receiver.read(prefix, st, out);
            expect(used, 0, label + " consumed partial at " + cut);
            expect(out.size(), 0, label + " emitted partial at " + cut);
            expect(st.left, -1, label + " partial battery");
            expect(st.version, null, label + " partial version");
            byte[] full = join(Arrays.copyOfRange(prefix, used, cut), Arrays.copyOfRange(frame, cut, frame.length));
            expect(receiver.read(full, st, out), frame.length, label + " complete");
            expect(out.size(), 1, label + " once");
        }
    }

    private static void auditFrames() {
        splits(LegacyReceiver::f8, F8_BATTERY, "audit F8");
        splits(LegacyReceiver::zt, ZT_BATTERY, "audit ZT");
        splits(LegacyReceiver::zt, ZT_SINGLE, "audit ZT single");
        ProtocolParser.State st = new ProtocolParser.State();
        List<String> out = new ArrayList<>();
        expect(LegacyReceiver.f8(F8_BATTERY, st, out), 10, "F8 battery size");
        expect(st.left, 69, "F8 left");
        expect(st.right, 61, "F8 right");
        expect(st.caseBattery, 25, "F8 case");
        expect(st.leftCharging && !st.rightCharging, true, "F8 charging");
        st.reset();
        out.clear();
        byte[] chunk = join(ZT_BATTERY, hex("00 09"));
        int used = LegacyReceiver.zt(chunk, st, out);
        expect(used, chunk.length - 1, "ZT tail 09 retained");
        expect(st.leftCharging && !st.rightCharging, true, "ZT charging");
        expect(st.caseBattery, 25, "ZT case");
        byte[] next = join(Arrays.copyOfRange(chunk, used, chunk.length), Arrays.copyOfRange(ZT_SINGLE, 1, ZT_SINGLE.length));
        expect(LegacyReceiver.zt(next, st, out), next.length, "ZT single size");
        expect(st.left, -1, "ZT single clears left");
        expect(st.right, -1, "ZT single clears right");
        expect(st.caseBattery, 40, "ZT single");
        expect(st.leftCharging || st.rightCharging, false, "ZT reset charging");
        expect(out.size(), 2, "ZT audit messages");
        byte[] app = join(ztApp(0x0101, "00 00 41 3D 01 00 19"), hex("00 08"));
        out.clear();
        expect(LegacyReceiver.zt(app, st, out), app.length - 1, "ZT app header and tail 08 retained");
        expect(st.left, 65, "ZT app left");
        expect(st.right, 61, "ZT app right");
        expect(st.caseBattery, 25, "ZT app case");
        expect(st.leftCharging && !st.rightCharging, true, "ZT app charging");
        byte[] bad = ZT_BATTERY.clone();
        bad[bad.length - 1] ^= 1;
        out.clear();
        expect(LegacyReceiver.zt(bad, st, out), bad.length, "ZT discard bad checksum");
        expect(out.size(), 0, "no bad checksum message");
        expect(st.caseBattery, 25, "bad checksum keeps previous state");
    }

    private static void f8Reports() {
        ProtocolParser.State st = new ProtocolParser.State();
        List<String> out = new ArrayList<>();
        byte[] version = hex("00 28 01 00 06 02 04 00 00 01 2C");
        byte[] eq = hex("02 27 01 00 04 04 02 00 A1");
        splits(LegacyReceiver::f8, version, "F8 firmware");
        splits(LegacyReceiver::f8, eq, "F8 0404");
        byte[] stream = join(hex("57 F0"), version, eq, hex("00 27 01 00 03 08 01 01"),
                hex("00 28 01 00 03 09 01 F1"), hex("00 27 01 00 03 16 01 00"),
                hex("00 27 01 00 03 0B 01 01"), hex("00 28 01 00 03 0C 01 02"),
                hex("00 27 01 00 03 11 01 00"), hex("00 27 01 00 03 12 01 02"),
                hex("00 27 01 00 03 13 01 04"), hex("00 28 01 00 05 01 03 27 A8 FF"),
                Arrays.copyOf(version, 9));
        expect(LegacyReceiver.f8(stream, st, out), stream.length - 9, "F8 retains split version");
        expect(out.size(), 11, "F8 one message per complete frame");
        expect(st.version, "300", "F8 unsigned version");
        expect(st.eq, "pop", "0404 EQ low nibble");
        expect(st.game, true, "F8 game");
        expect(st.touch, false, "F8 touch");
        expect(st.detection, true, "F8 detection");
        expect(st.mode, "trans", "F8 transparency");
        expect(st.codec, "ldac", "F8 LDAC");
        expect(st.ancLevel, 5, "F8 ANC");
        expect(st.transLevel, 1, "F8 transparency strength");
        expect(st.dingLevel, 4, "F8 tone");
        expect(st.left, 39, "F8 marker inside data");
        expect(st.right, 40, "F8 second marker inside data");
        expect(st.caseBattery, 255, "F8 raw case");
        expect(st.rightCharging, true, "F8 right charging");

        LegacyReceiver.f8(hex("00 27 01 00 05 04 03 00 02 00 00 27 01 00 03 0C 01 00"), st, out);
        expect(st.eq, "rock", "F8 ordinary EQ byte");
        expect(st.mode, "normal", "Explorer normal");
        LegacyReceiver.f8(hex("00 27 01 00 03 0B 01 02"), st, out);
        expect(st.codec, "aac", "F8 AAC/SBC");
        expect(st.dual, false, "F8 single device");
        LegacyReceiver.f8(hex("00 27 01 00 03 0B 01 00"), st, out);
        expect(st.dual, true, "F8 multi-device");
        expect(st.codec, null, "multi-device does not report a codec");
        LegacyReceiver.f8(hex("00 27 01 00 03 11 01 FF 00 27 01 00 03 16 01 02 00 27 01 00 03 02 01 00"), st, out);
        expect(st.ancLevel, 5, "F8 unknown level");
        expect(st.touch, false, "F8 unknown switch");
        expect(st.version, "300", "F8 short firmware cannot read next frame");
        byte[] unknown = hex("02 28 01 00 05 7F 00 27 01 00");
        byte[] afterUnknown = join(unknown, hex("00 27 01 00 03 0C 01 01 02"));
        out.clear();
        expect(LegacyReceiver.f8(afterUnknown, st, out), afterUnknown.length - 1, "F8 split first byte");
        expect(out.size(), 2, "F8 skips embedded marker in unknown frame");
        expect(st.mode, "anc", "F8 recovery after unknown frame");
        expect(out.get(1), "噪声模式：主动降噪", "F8 localized report");
    }

    private static void ztReports() {
        ProtocolParser.State st = new ProtocolParser.State();
        List<String> out = new ArrayList<>();
        byte[] version = zt(0x0d01, "31 32 33 00");
        splits(LegacyReceiver::zt, version, "ZT firmware");
        byte[] stream = join(version, zt(0x0201, "A0"), zt(0x0603, "10"), zt(0x0a01, "01"),
                zt(0x0c01, "00"), zt(0x0801, "02"), zt(0x0802, "01"), zt(0x0607, "00"),
                zt(0x0604, "02"), zt(0x0e03, "13"), zt(0x0602, "01 00 00 00"));
        expect(LegacyReceiver.zt(stream, st, out), stream.length, "ZT concatenation");
        expect(out.size(), 11, "ZT one message per report");
        expect(st.version, "123", "ZT version low nibbles");
        expect(st.eq, "hifi", "Ring Ultra EQ");
        expect(st.game, true, "ZT game");
        expect(st.touch, false, "ZT touch");
        expect(st.detection, true, "ZT detection");
        expect(st.codec, "lhdc", "ZT codec");
        expect(st.dual, true, "ZT multi-device");
        expect(st.ancLevel, 1, "ZT ANC");
        expect(st.transLevel, 5, "ZT transparency strength");
        expect(st.dingLevel, 4, "ZT 0E03 low + 1");
        expect(st.mode, "anc", "ZT ANC mode");
        // Valid checksum and the exact suffix mapped by ZTReceiver._handleANCData.
        LegacyReceiver.zt(hex("08 EE 13 00 00 06 02 0E 00 00 00 01 00 20"), st, out);
        expect(st.mode, "wind", "ZT original mode suffix");
        LegacyReceiver.zt(zt(0x0801, "03"), st, out);
        expect(st.codec, "LDAC+LHDC", "ZT combined audio mode");
        LegacyReceiver.zt(zt(0x0801, "12"), st, out);
        expect(st.codec, "LDAC+LHDC", "ZT 0801 uses full byte");
        LegacyReceiver.zt(zt(0x0801, "00"), st, out);
        expect(st.codec, "aac", "ZT AAC/SBC");
        LegacyReceiver.zt(zt(0x0801, "01"), st, out);
        expect(st.codec, "ldac", "ZT LDAC");
        LegacyReceiver.zt(zt(0x0e06, "12"), st, out);
        expect(st.dingLevel, 2, "ZT 0E06 0B00 low");
        LegacyReceiver.zt(zt(0x0e06, "12 00"), st, out);
        expect(st.dingLevel, 18, "ZT 0E06 long full byte");
        LegacyReceiver.zt(join(zt(0x0d01, "01 01 09"), zt(0x0d01, "01 02 08")), st, out);
        expect(st.version, "119", "lower version from paired reports");
        LegacyReceiver.zt(zt(0x0101, "00 00 00 65 01 00 FF"), st, out);
        expect(st.left, -1, "ZT 0101 rejects zero battery");
        expect(st.right, -1, "ZT 0101 rejects out-of-range battery");
        expect(st.caseBattery, -1, "ZT 0101 maps 0xFF case battery to -1");
        expect(st.leftCharging && !st.rightCharging, true, "ZT 0101 keeps charging flags");
        LegacyReceiver.zt(zt(0x0101, "00 00 64 01 00 01 64"), st, out);
        expect(st.left, 100, "ZT 0101 left boundary");
        expect(st.right, 1, "ZT 0101 right boundary");
        expect(st.caseBattery, 100, "ZT 0101 case boundary");
        LegacyReceiver.zt(zt(0x0101, "00 00 50 32 00 00 32"), st, out);
        expect(st.caseBattery, 100, "ZT 0101 keeps case when not charging");
        LegacyReceiver.zt(zt(0x0101, "00 00 50 32 01 00 00"), st, out);
        expect(st.caseBattery, -1, "ZT 0101 invalid case while charging");
        LegacyReceiver.zt(zt(0x0101, "00 00 50 32 01 00 FF"), st, out);
        expect(st.caseBattery, -1, "ZT 0101 0xFF case keeps previous");
        String[] flags = {"00 01 00 00", "00 00 00 01", "00 00 01 00", "02 00 00 00", "01 01 00 00"};
        String[] modes = {"normal", "trans", "wind", "auto", "auto"};
        for (int i = 0; i < flags.length; i++) {
            LegacyReceiver.zt(zt(0x0602, flags[i]), st, out);
            expect(st.mode, modes[i], "ZT flags " + flags[i]);
        }
    }

    private static void ztBoundaries() {
        ProtocolParser.State st = new ProtocolParser.State();
        List<String> out = new ArrayList<>();
        byte[] shortReports = join(zt(0x0101, "00 00 41 3D 01 00"), zt(0x0103, ""),
                zt(0x0d01, "01 02"), zt(0x0603, ""), zt(0x0602, "01 00 00"), zt(0x0604, "03"));
        expect(LegacyReceiver.zt(shortReports, st, out), shortReports.length, "ZT short frames");
        expect(st.left, -1, "short ZT TWS");
        expect(st.caseBattery, -1, "checksum is not battery data");
        expect(st.version, null, "short ZT version");
        expect(st.game, null, "empty ZT switch");
        expect(st.mode, null, "short ZT ANC");
        expect(st.transLevel, -1, "unknown ZT level");
        byte[] large = zt(0x7777, "08 EE " + "00 ".repeat(250));
        byte[] bad = zt(0x0603, "00");
        bad[9] ^= 1;
        byte[] stream = join(hex("AA 08 08 EE 00 00 00 01 03 09 00 08 EE 00 00 00 01 03 01 10"),
                bad, large, ZT_SINGLE, hex("08 EE 00"));
        out.clear();
        expect(LegacyReceiver.zt(stream, st, out), stream.length - 3, "ZT resync and retain header");
        expect(st.game, null, "bad checksum cannot change game");
        expect(st.caseBattery, 40, "ZT recovered after malformed frames");
        expect(out.size(), 2, "ZT little-endian length and unknown type");
    }

    private static void settingsReports(){
        ProtocolParser.State st=new ProtocolParser.State();
        byte[] keys=hex("02 27 01 00 1A 05 00 01 01 07 02 01 04 03 01 02 04 01 03 05 01 08 06 01 06 07 01 09 08 01 00");
        splits(LegacyReceiver::f8,keys,"F8 gestures");
        ProtocolParser parser=new ProtocolParser(ProtocolCodec.Profile.F8);
        parser.feed(join(keys,hex("00 27 01 00 03 0A 01 01")),st);
        expect(Arrays.toString(st.gestures),"[7, 2, 8, 9, 4, 3, 6, 0]","F8 gesture order");
        expect(st.voice,1,"F8 English");
        st.reset();
        expect(st.gestures,null,"reset keys");
        expect(st.voice,-1,"reset voice");
        parser=new ProtocolParser(ProtocolCodec.Profile.ZT);
        parser.feed(join(zt(0x0401,"05 01 02 07 05 00 03 07"),zt(0x0605,"01 00 01 01")),st);
        expect(Arrays.toString(st.gestures),"[5, 1, 2, 7, 5, 0, 3, 7]","ZT gesture order");
        expect(st.rotationMask,13,"ZT cycle");
        parser.feed(zt(0x0605,"11 20 01 00"),st);
        expect(st.rotationMask,5,"ZT cycle ignores high nibble");
        parser.feed(zt(0x0605,"11 20 01 00 FF"),st);
        expect(st.rotationMask,5,"ZT cycle accepts n>4 and ignores extra byte");
        parser.feed(join(zt(0x0401,"00"),zt(0x0605,"00 00 00 02")),st);
        expect(st.rotationMask,5,"invalid rotation ignored");
        expect(st.gestures[0],5,"truncated keys ignored");
    }

    public static void main(String[] args) {
        settingsReports();
        auditFrames();
        f8Reports();
        ztReports();
        ztBoundaries();
        System.out.println("LegacyTest passed: " + checks + " checks");
    }
}
