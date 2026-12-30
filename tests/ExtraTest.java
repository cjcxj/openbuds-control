package io.github.cjcxj.openbudscontrol;

import java.util.Arrays;
import static io.github.cjcxj.openbudscontrol.ExtraCommands.Option;
import static io.github.cjcxj.openbudscontrol.ProtocolCodec.Profile;
import static io.github.cjcxj.openbudscontrol.ProtocolCodec.hex;

final class ExtraTest {
    private static int checks;

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }

    private static void frame(String expected, byte[] actual) {
        check(Arrays.equals(hex(expected), actual), "expected " + expected + ", got " + ProtocolCodec.toHex(actual));
    }

    private static ExtraCommands device(Profile profile, String name) {
        return new ExtraCommands(new ProtocolCodec(profile), name);
    }

    private static void starRing2() {
        ExtraCommands c = device(Profile.RSV2, "0D0B0A0B-01");
        check(c.gestures == 4 && c.actionCodes().length == 9, "StarRing2 gestures and action count");
        check("播放 / 暂停".equals(c.action(1)) && "降噪控制".equals(c.action(8)), "StarRing2 action codes");
        check(c.value(Option.LANGUAGE) == -1 && c.cycle() == -1 && c.mapping(false, 0) == -1, "unknown until reported");
        check(c.map(false, -1, 1) == null && c.map(false, 8, 1) == null, "invalid slot");
        check(c.map(false, 1, -1) == null && c.map(false, 1, 9) == null, "invalid action");
        check(c.set(Option.DING, 6) == null && c.set(Option.DING, -1) == null, "no silent level clamping");
        check(c.set(Option.LANGUAGE, 2) == null && c.set(Option.MULTI_AUDIO, 1) == null, "reject incompatible choices");
        check(c.setCycle(-1) == null && c.setCycle(1) == null && c.setCycle(19) == null, "cycle bounds");
        check(!c.hasTapKeys() && c.map(true, 1, 1) == null, "tap requires an actual report");
        // All rejected calls above must leave the shared sequence at zero.
        frame("FF 00 03 01 01 08 0C AA", c.map(false, 0, 8));
        frame("FF 01 03 01 14 07 1F AA", c.map(false, 7, 7));
        frame("FF 02 02 31 01 35 AA", c.set(Option.LANGUAGE, 1));
        frame("FF 03 02 2E 00 32 AA", c.set(Option.DING, 0));
        frame("FF 04 05 36 01 00 01 01 41 AA", c.setCycle(11));
        check(c.cycle() == -1 && c.mapping(false, 7) == -1 && c.value(Option.LANGUAGE) == -1, "writes are not reports");
        check(c.message(0x3c, hex("12 03 03 08 02 02 13 04")), "tap pairs");
        frame("FF 05 03 3C 12 01 56 AA", c.map(true, 5, 1));
        check(c.map(true, 0, 1) == null && c.map(true, 7, 1) == null, "only double/triple tap");
        check(c.mapping(true, 5) == 3 && c.mapping(false, 5) == -1, "tap and touch state separated");
        check(c.message(1, hex("14 08 03 02 02 04 11 05 01 00 12 03 04 06 13 01")), "unordered key pairs");
        int[] expected = {0, 4, 2, 6, 5, 3, 1, 8};
        for (int i = 0; i < 8; i++) check(c.mapping(false, i) == expected[i], "slot " + i);
        check(!c.message(1, null) && !c.message(1, new byte[0]) && !c.message(1, hex("01 02 03")), "bad lengths");
        check(!c.message(1, hex("01 04 01 02 03 03 04 04 11 01 12 02 13 03 14 04")), "duplicate key");
        check(!c.message(1, hex("01 08 02 01 03 04 04 06 11 02 12 03 13 01")), "missing key");
        check(c.mapping(false, 0) == 0 && c.mapping(false, 7) == 8, "bad snapshots are atomic");
        check(c.message(0x36, hex("01 00 01 01")) && c.cycle() == 11, "V2 ANC, wind, normal, transparency");
        check(!c.message(0x36, hex("01 02 00 00")) && c.cycle() == 11, "non-binary mask");
        check(c.message(0x31, hex("01")) && !c.message(0x31, hex("00 01")) && !c.message(0x31, hex("FF"))
                && c.value(Option.LANGUAGE) == 1, "invalid language cannot replace English");
        check(!c.message(0xfe, hex("01 00")) && !c.message(0x2b, hex("04")), "ACK and V2 codec ignored");
        check(!c.supports(Option.CONTENT) && !c.message(0x3d, hex("04")), "unsupported mode hidden");
        check(c.message(0x3d, hex("02")) && c.supports(Option.CONTENT) && c.value(Option.CONTENT) == 2, "reported movie mode");
        frame("FF 06 02 3D 03 47 AA", c.set(Option.CONTENT, 3));
        check(c.message(0x2e, hex("05")) && !c.message(0x2e, hex("06")) && c.value(Option.DING) == 5, "volume bound");
        ExtraCommands reconnected = device(Profile.RSV2, "LIGHTYEAR Star Ring 2");
        check(reconnected.supports(Option.LANGUAGE) && reconnected.mapping(false, 0) == -1 && !reconnected.hasTapKeys()
                && !reconnected.supports(Option.CONTENT), "no previous session data");
    }

    private static void otherModels() {
        ExtraCommands joyUltra = device(Profile.RSV2, "8d0f71ea");
        check(joyUltra.hasCycle && joyUltra.supports(Option.LANGUAGE), "Joy Ultra capabilities");
        for (String id : new String[]{"0b0e6331", "0b0efa5f"}) {
            ExtraCommands stars = device(Profile.RSV2, id);
            check(stars.device.isStars() && !stars.device.hasNoisePanel() && stars.device.hasEqPanel(), "Stars capabilities");
            frame("FF 00 02 2B 03 2F AA", stars.codec.setCodec("lc3"));
            check(stars.action(8) == null && stars.map(false, 7, 8) == null && !stars.hasCycle, "Stars ANC excluded");
            check(!stars.message(0x31, hex("01")) && stars.set(Option.LANGUAGE, 0) == null, "Stars language excluded");
        }
        ExtraCommands ring = device(Profile.F8, "Star Ring");
        frame("00 2B 01 00 01 00",ring.set(Option.MULTI_AUDIO,1));
        frame("00 2B 01 00 01 02",ring.set(Option.MULTI_AUDIO,0));
        ProtocolParser.State report = new ProtocolParser.State();
        report.dual = true;
        check(ring.update(report) && ring.value(Option.MULTI_AUDIO)==1,"multipoint via F8 audio report");
        check(ring.map(false, 0, 1) == null && "播放 / 暂停".equals(ring.action(7)), "F8 non-contiguous actions");
        frame("00 22 01 00 03 03 01 07", ring.map(false, 1, 7));
        frame("00 22 01 00 03 08 01 09", ring.map(false, 7, 9));
        for (String id : new String[]{"525400020001", "525400030001", "525400040001"}) {
            ExtraCommands ultra = device(Profile.ZT, id);
            check("增大音量".equals(ultra.action(0)) && "无作用".equals(ultra.action(6)), "Ultra action codes");
            check(ultra.supports(Option.LANGUAGE) && ultra.value(Option.LANGUAGE) == 0, "Ultra language defaults to Chinese");
            frame("08 EE 00 00 00 04 81 0D 00 00 00 00 88", ultra.map(false, 0, 0));
            frame("08 EE 00 00 00 04 81 0D 00 01 05 07 95", ultra.map(false, 7, 7));
            frame("08 EE 00 00 00 0E 83 0B 00 04 96", ultra.set(Option.DING, 5));
            frame("08 EE 00 00 00 0E 83 0B 00 00 92", ultra.set(Option.DING, 1));
            frame("08 EE 00 00 00 0D 81 0B 00 01 90",ultra.set(Option.LANGUAGE,1));
            frame("08 EE 00 00 00 06 85 0E 00 01 01 00 01 92", ultra.setCycle(11));
            check(ultra.set(Option.DING, 0) == null && !ultra.message(0x31, hex("00")), "Ultra value bounds and LTV isolation");
            check(ultra.value(Option.LANGUAGE) == 0, "Ultra write is not a report");
            ultra.remember(Option.LANGUAGE, 1);
            check(ultra.value(Option.LANGUAGE) == 1, "Ultra language remembered");
            ultra.remember(Option.LANGUAGE, -1);
            ultra.remember(Option.LANGUAGE, 2);
            check(ultra.value(Option.LANGUAGE) == 1, "Ultra invalid language ignored");
            ultra.remember(Option.DING, 0);
            check(ultra.value(Option.DING) == -1, "Ultra ding below range ignored");
            ultra.remember(Option.DING, 5);
            check(ultra.value(Option.DING) == 5, "Ultra ding remembered");
            ultra.remember(Option.CONTENT, 1);
            check(ultra.value(Option.CONTENT) == -1, "Ultra unsupported option ignored");
        }
        ExtraCommands unknownUltra = device(Profile.ZT, "unknown");
        check(unknownUltra.value(Option.LANGUAGE) == -1 && !unknownUltra.supports(Option.LANGUAGE), "Unknown ZT has no default");
        ExtraCommands amber = device(Profile.RS, "Star Amber");
        check(amber.gestures == 3 && amber.map(false, 7, 1) == null && "语音助手".equals(amber.action(4)), "Amber controls");
        frame("FF 00 03 01 13 06 AA", amber.map(false, 6, 6));
        check(amber.set(Option.LANGUAGE, 1) == null, "RS 2F collision avoided");
        ExtraCommands joy = device(Profile.RS, "Star Joy");
        check(joy.action(6) == null && joy.map(false, 3, 0) == null, "Joy restrictions");
        check(joy.message(1, hex("01 01 02 02 03 03 11 04 12 05 13 00")) && joy.mapping(false, 4) == 4, "six RS keys");
        check(!joy.supports(Option.DING) && !joy.message(0x2e, hex("00")) && joy.message(0x2e, hex("02")), "RS volume report gating");
        frame("FF 00 02 2E 05 AA", joy.set(Option.DING, 5));
        ExtraCommands era = device(Profile.RS, "Star Era");
        frame("FF 00 03 01 04 07 AA", era.map(false, 3, 7));
        frame("FF 00 02 2B 04 AA", era.set(Option.MULTI_AUDIO, 1));
        frame("FF 00 02 2B 00 AA", era.set(Option.MULTI_AUDIO, 0));
        check(era.message(0x2b, hex("04")) && era.value(Option.MULTI_AUDIO) == 1, "Era multi-device report");
        check(!joy.message(0x2b, hex("04")) && joy.set(Option.MULTI_AUDIO, 1) == null, "Era mode isolated");
        ProtocolParser.State state = new ProtocolParser.State();
        state.dingLevel = 3;
        check(ring.update(state) && !ring.update(state) && ring.value(Option.DING) == 3, "only changed state redraws");
        frame("00 32 01 00 01 04", ring.set(Option.DING, 4));
        for (ExtraCommands unknown : new ExtraCommands[]{new ExtraCommands(null, "StarRing2"),
                device(Profile.RS, "StarRing2"), device(Profile.RSV2, "unknown"), device(Profile.RSV2, null)}) {
            check(unknown.gestures == 0 && unknown.map(false, 0, 1) == null && unknown.setCycle(3) == null
                    && unknown.set(Option.DING, 1) == null && !unknown.message(0x31, hex("00")), "unknown or mismatched device");
        }
    }

    public static void main(String[] args) {
        frame("08 EE 00 00 00 0E 82 0C 00 00 01 93",ExtraCommands.ultraFind(1));
        frame("08 EE 00 00 00 0E 82 0C 00 01 01 94",ExtraCommands.ultraFind(2));
        frame("08 EE 00 00 00 0E 82 0C 00 03 00 95",ExtraCommands.ultraFind(0));
        check(ExtraCommands.ultraFind(3)==null,"no distinct both command on Ultra");
        frame("08 EE 00 00 00 08 81 0B 00 00 8A",ExtraCommands.ultraAudio("aac"));
        frame("08 EE 00 00 00 08 81 0B 00 03 8D",ExtraCommands.ultraAudio("LDAC+LHDC"));
        starRing2();
        otherModels();
        System.out.println("ExtraTest: " + checks + " checks passed (StarRing2, RSV2, RS, F8, ZT)");
    }
}
