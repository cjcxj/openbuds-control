package io.github.cjcxj.openbudscontrol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * RoseLink control protocol encoder for the four families used by the
 * original LEITEYRE / roselink_bluetooth app: F8, RS Common, RS Common V2, ZT.
 *
 * The command constants below mirror the constants recovered from the 3.2.1
 * libapp.so senders (F8Sender / RsCommonSender / RsCommonV2Sender / ZtSender).
 */
public final class ProtocolCodec {
    public enum Profile {
        F8("F8"),
        RS("RS Common"),
        RSV2("RS Common V2"),
        ZT("ZT");

        public final String label;

        Profile(String label) {
            this.label = label;
        }
    }

    private static final Map<String, Profile> ID_PROFILE = new HashMap<String, Profile>();
    private static final Map<String, String> ID_MODEL = new HashMap<String, String>();

    private static void id(String hex, Profile p, String model) {
        ID_PROFILE.put(hex, p);
        ID_MODEL.put(hex, model);
    }

    static {
        // Device-name prefixes from DeviceInfo.deviceIdentifiers() in the 3.2.1 app.
        id("42060201", Profile.F8, "ring");
        id("13cc3e4c", Profile.RS, "amber");
        id("cacbcacb", Profile.RS, "joy");
        id("0a0b0a0b", Profile.RS, "era");
        id("525400020001", Profile.ZT, "ringUltra");
        id("525400030001", Profile.ZT, "ringUltra_2");
        id("525400040001", Profile.ZT, "ring_ultra_2026");
        id("0d0b0a0b", Profile.RSV2, "ring_2");
        id("8d0f71ea", Profile.RSV2, "joy_ultra");
        id("0b0e6331", Profile.RSV2, "stars");
        id("0b0efa5f", Profile.RSV2, "stars_costdown");
    }

    /** Protocol family from the first 12/8/6 characters of the advertised name. */
    public static Profile detect(String deviceName) {
        String model = detectModel(deviceName);
        return model == null ? null : ID_PROFILE.get(model);
    }

    /** Returns the identifier key, or null. */
    public static String detectModel(String deviceName) {
        if (deviceName == null) return null;
        String n = deviceName.trim().toLowerCase(Locale.ROOT);
        for (int len : new int[]{12, 8, 6}) {
            if (n.length() >= len) {
                String sub = n.substring(0, len);
                if (ID_PROFILE.containsKey(sub)) return sub;
            }
        }
        return null;
    }

    public static String describeModel(String deviceName) {
        String model = detectModel(deviceName);
        if (model == null) return "未识别";
        return ID_MODEL.get(model) + " · " + ID_PROFILE.get(model).label;
    }

    public static byte[] hex(String s) {
        String h = s.replace(" ", "").replace("\n", "").trim();
        if ((h.length() & 1) != 0) throw new IllegalArgumentException("odd hex length");
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    public static String toHex(byte[] data) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder(data.length * 3);
        for (int i = 0; i < data.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "%02X", data[i] & 0xFF));
        }
        return sb.toString();
    }

    private final Profile profile;
    private int seq;

    public ProtocolCodec(Profile profile) {
        this.profile = profile;
    }

    public Profile profile() {
        return profile;
    }

    public boolean supportsAac() {
        return profile != Profile.ZT;
    }

    public boolean supportsLhdc() {
        return true;
    }

    public boolean supportsLightEq() {
        return profile == Profile.RSV2 || profile == Profile.ZT;
    }

    public boolean supportsLevels() {
        return profile != Profile.ZT;
    }

    public boolean supportsSpatial() {
        return profile == Profile.RS || profile == Profile.RSV2;
    }

    public boolean supportsDual() {
        return profile == Profile.RSV2 || profile == Profile.ZT;
    }

    public boolean supportsFind() {
        return profile != Profile.ZT;
    }

    public boolean supportsDing() {
        return profile != Profile.ZT;
    }

    private byte[] v2(byte[] body) {
        // The documented wrapper requires 1..255 body bytes.
        if (body.length < 1 || body.length > 255) {
            throw new IllegalArgumentException("V2 body length out of range");
        }
        byte[] out = new byte[body.length + 5];
        out[0] = (byte) 0xFF;
        out[1] = (byte) seq;
        out[2] = (byte) body.length;
        System.arraycopy(body, 0, out, 3, body.length);
        int cs = 0xFF + seq + body.length;
        for (byte b : body) cs += (b & 0xFF);
        out[3 + body.length] = (byte) (cs & 0xFF);
        out[4 + body.length] = (byte) 0xAA;
        seq = (seq + 1) & 0xFF;
        return out;
    }

    byte[] v2Command(byte[] body) {
        if (profile != Profile.RSV2 || body == null) return null;
        return v2(body);
    }

    private byte[] v2(String bodyHex) {
        return v2(hex(bodyHex));
    }

    private static byte[] withLevel(String prefixHex, int level, String suffixHex) {
        byte[] a = hex(prefixHex);
        byte[] b = hex(suffixHex);
        byte[] out = new byte[a.length + 1 + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        out[a.length] = (byte) (level & 0xFF);
        System.arraycopy(b, 0, out, a.length + 1, b.length);
        return out;
    }

    private static int f8LevelRemap(int level) {
        // F8Sender remaps input 1->2, 3->1, 5->0; other values stay as-is.
        switch (level) {
            case 1:
                return 2;
            case 3:
                return 1;
            case 5:
                return 0;
            default:
                return level;
        }
    }

    // ---------------------------------------------------------------- queries

    public byte[] getInfo() {
        switch (profile) {
            case RS:
                return hex("FF000FFA010708090C0D0E122A2B2C2D2E33AA");
            case RSV2:
                return v2("FA010708090C0D0E122A2B2C2D2E2F313233363738393A3B3C3D3F454649");
            case ZT:
                return hex("08EE00000001010A0002");
            case F8:
            default:
                return null;
        }
    }

    public byte[] getBattery() {
        switch (profile) {
            case F8:
                return hex("002701000101");
            case RS:
            case RSV2:
                return getInfo();
            case ZT:
                return hex("08EE00000001030A0004");
            default:
                return null;
        }
    }

    public byte[] getVersion() {
        switch (profile) {
            case F8:
                return hex("002701000102");
            case ZT:
                return hex("08EE0000000D010A000E");
            default:
                return null;
        }
    }

    public byte[] getAnc() {
        switch (profile) {
            case F8:
                return hex("00270100010C");
            case ZT:
                return hex("08EE00000006020A0008");
            default:
                return null;
        }
    }

    public byte[] getAudioLdac() {
        switch (profile) {
            case F8:
                return hex("00270100010B");
            case ZT:
                return hex("08EE00000008010A0009");
            default:
                return null;
        }
    }

    public byte[] getEq() {
        switch (profile) {
            case F8:
                return hex("002701000104");
            case ZT:
                return hex("08EE00000002010A0003");
            default:
                return null;
        }
    }

    public byte[] getGameMode() {
        switch (profile) {
            case F8:
                return hex("002701000108");
            case ZT:
                return hex("08EE00000006030A0009");
            default:
                return null;
        }
    }

    public byte[] getTouch() {
        switch (profile) {
            case F8:
                return hex("002701000116");
            case ZT:
                return hex("08EE0000000A010A000B");
            default:
                return null;
        }
    }

    public byte[] getEarDetection() {
        switch (profile) {
            case F8:
                return hex("002701000109");
            case ZT:
                return hex("08EE0000000C010A000D");
            default:
                return null;
        }
    }

    public byte[] getAncLevel() {
        switch (profile) {
            case F8:
                return hex("002701000111");
            case ZT:
                return hex("08EE00000006070A000D");
            default:
                return null;
        }
    }

    public byte[] getAncTransLevel() {
        switch (profile) {
            case F8:
                return hex("002701000112");
            case ZT:
                return hex("08EE00000006040A000A");
            default:
                return null;
        }
    }

    public byte[] getDingLevel() {
        switch (profile) {
            case F8:
                return hex("002701000113");
            case ZT:
                return hex("08EE0000000E030A0011");
            default:
                return null;
        }
    }

    public byte[] getConnectMul() {
        return profile == Profile.ZT ? hex("08EE00000008020A000A") : null;
    }

    public byte[] getAncList() {
        return profile == Profile.ZT ? hex("08EE00000006050A000B") : null;
    }

    public byte[] getKey() {
        return profile == Profile.ZT ? hex("08EE00000004010A0005") : null;
    }

    /** Initial state queries, in the same spirit as the original init flows. */
    public List<byte[]> initQueries() {
        List<byte[]> list = new ArrayList<byte[]>();
        switch (profile) {
            case F8:
                list.add(getBattery());
                list.add(getVersion());
                list.add(getAnc());
                list.add(getAudioLdac());
                list.add(getEq());
                list.add(getGameMode());
                list.add(getEarDetection());
                list.add(getDingLevel());
                list.add(getAncLevel());
                list.add(getAncTransLevel());
                list.add(getTouch());
                break;
            case RS:
            case RSV2:
                list.add(getInfo());
                break;
            case ZT:
                list.add(getInfo());
                list.add(getEq());
                list.add(getAnc());
                list.add(getGameMode());
                list.add(getConnectMul());
                list.add(getEarDetection());
                list.add(getAudioLdac());
                list.add(getDingLevel());
                list.add(getKey());
                list.add(getTouch());
                list.add(getAncLevel());
                list.add(getAncTransLevel());
                list.add(getAncList());
                list.add(getVersion());
                break;
            default:
                break;
        }
        return list;
    }

    // ----------------------------------------------------------------- writes

    /** key: anc, trans, normal, wind. */
    public byte[] setNoiseMode(String key) {
        if (key == null) return null;
        switch (profile) {
            case F8: {
                if ("anc".equals(key)) return hex("002C01000101");
                if ("trans".equals(key)) return hex("002C01000102");
                if ("normal".equals(key)) return hex("002C01000103");
                if ("wind".equals(key)) return hex("002C01000100");
                return null;
            }
            case RS: {
                if ("anc".equals(key)) return hex("FF00020901AA");
                if ("normal".equals(key)) return hex("FF00020902AA");
                if ("trans".equals(key)) return hex("FF00020903AA");
                if ("wind".equals(key)) return hex("FF00020904AA");
                return null;
            }
            case RSV2: {
                if ("anc".equals(key)) return v2("0901");
                if ("normal".equals(key)) return v2("0902");
                if ("trans".equals(key)) return v2("0903");
                if ("wind".equals(key)) return v2("0904");
                return null;
            }
            case ZT: {
                if ("anc".equals(key)) return hex("08EE00000006820E00010000008D");
                if ("normal".equals(key)) return hex("08EE00000006820E00000100008D");
                if ("trans".equals(key)) return hex("08EE00000006820E00000000018D");
                if ("wind".equals(key)) return hex("08EE00000006820E00000001008D");
                return null;
            }
            default:
                return null;
        }
    }

    /** key: aac, ldac, lhdc, lc3. Model-specific availability is checked by the caller. */
    public byte[] setCodec(String key) {
        if (key == null) return null;
        switch (profile) {
            case F8: {
                if ("aac".equals(key)) return hex("002B01000102");
                if ("ldac".equals(key)) return hex("002B01000101");
                if ("lhdc".equals(key)) return hex("002B01000103");
                return null;
            }
            case RS: {
                if ("aac".equals(key)) return hex("FF00022B00AA");
                if ("ldac".equals(key)) return hex("FF00022B01AA");
                if ("lhdc".equals(key)) return hex("FF00022B02AA");
                return null;
            }
            case RSV2: {
                if ("aac".equals(key)) return v2("2B00");
                if ("ldac".equals(key)) return v2("2B01");
                if ("lhdc".equals(key)) return v2("2B02");
                if ("lc3".equals(key)) return v2("2B03"); // RsCommonV2Sender.setAudioLc3, 0x4ba834
                return null;
            }
            case ZT: {
                if ("ldac".equals(key)) return hex("08EE00000008810B00018B");
                if ("lhdc".equals(key)) return hex("08EE00000008810B00028C");
                return null;
            }
            default:
                return null;
        }
    }

    /** key: hifi, pop, rock, light. */
    public byte[] setEq(String key) {
        if (key == null) return null;
        switch (profile) {
            case F8: {
                if ("hifi".equals(key)) return hex("00200100020000");
                if ("pop".equals(key)) return hex("00200100020001");
                if ("rock".equals(key)) return hex("00200100020002");
                return null;
            }
            case RS: {
                if ("hifi".equals(key)) return hex("FF00022A00AA");
                if ("pop".equals(key)) return hex("FF00022A01AA");
                if ("rock".equals(key)) return hex("FF00022A02AA");
                return null;
            }
            case RSV2: {
                if ("hifi".equals(key)) return v2("2A00");
                if ("pop".equals(key)) return v2("2A01");
                if ("rock".equals(key)) return v2("2A02");
                if ("light".equals(key)) return v2("2A03");
                return null;
            }
            case ZT: {
                if ("hifi".equals(key)) return hex("08EE00000002810B000084");
                if ("pop".equals(key)) return hex("08EE00000002810B000185");
                if ("rock".equals(key)) return hex("08EE00000002810B000286");
                if ("light".equals(key)) return hex("08EE00000002810B000387");
                return null;
            }
            default:
                return null;
        }
    }

    public byte[] setGame(boolean on) {
        switch (profile) {
            case F8:
                return hex(on ? "002501000101" : "002501000100");
            case RS:
                return hex(on ? "FF00020E01AA" : "FF00020E00AA");
            case RSV2:
                return v2(on ? "0E01" : "0E00");
            case ZT:
                return hex(on ? "08EE00000006830B00008A" : "08EE00000006830B00018B");
            default:
                return null;
        }
    }

    public byte[] setTouch(boolean on) {
        switch (profile) {
            case F8:
                return hex(on ? "003301000101" : "003301000100");
            case RS:
                return hex(on ? "FF00020700AA" : "FF00020701AA");
            case RSV2:
                return v2(on ? "0700" : "0701");
            case ZT:
                return hex(on ? "08EE0000000A810B00008C" : "08EE0000000A810B00018D");
            default:
                return null;
        }
    }

    public byte[] setEarDetection(boolean on) {
        switch (profile) {
            case F8:
                return hex(on ? "002601000101" : "002601000100");
            case RS:
                return hex(on ? "FF00020800AA" : "FF00020801AA");
            case RSV2:
                return v2(on ? "0800" : "0801");
            case ZT:
                return hex(on ? "08EE0000000C810B00008E" : "08EE0000000C810B00018F");
            default:
                return null;
        }
    }

    public byte[] setSpatial(boolean on) {
        switch (profile) {
            case RS:
                return hex(on ? "FF00023301AA" : "FF00023300AA");
            case RSV2:
                return v2(on ? "3301" : "3300");
            default:
                return null;
        }
    }

    public byte[] setDual(boolean on) {
        switch (profile) {
            case RSV2:
                return v2(on ? "3201" : "3200");
            case ZT:
                return hex(on ? "08EE00000008820B00018C" : "08EE00000008820B00008B");
            default:
                return null;
        }
    }

    public byte[] setAncLevel(int level) {
        level = Math.max(1, Math.min(5, level));
        switch (profile) {
            case F8:
                return withLevel("0030010001", f8LevelRemap(level), "");
            case RS:
                return withLevel("FF00022C", level, "AA");
            case RSV2:
                return v2(new byte[]{0x2C, (byte) level});
            default:
                return null;
        }
    }

    public byte[] setTransLevel(int level) {
        level = Math.max(1, Math.min(5, level));
        switch (profile) {
            case F8:
                return withLevel("0031010001", f8LevelRemap(level), "");
            case RS:
                return withLevel("FF00022D", level, "AA");
            case RSV2:
                return v2(new byte[]{0x2D, (byte) level});
            default:
                return null;
        }
    }

    /** target: 0 off, 1 left, 2 right, 3 both. */
    public byte[] setFind(int target) {
        int t = Math.max(0, Math.min(3, target));
        switch (profile) {
            case F8:
                return withLevel("002A010001", t, "");
            case RS:
                return withLevel("FF00022F", t == 0 ? 4 : t, "AA");
            case RSV2:
                return v2(new byte[]{0x2F, (byte) (t == 0 ? 4 : t)});
            default:
                return null;
        }
    }

    public byte[] setDingLevel(int level) {
        switch (profile) {
            case F8:
                level = Math.max(1, Math.min(5, level));
                return withLevel("0032010001", level, "");
            case RS:
                level = Math.max(1, Math.min(5, level));
                return withLevel("FF00022E", level, "AA");
            case RSV2:
                // V2 accepts 0..5, unlike RS Common (1..5).
                level = Math.max(0, Math.min(5, level));
                return v2(new byte[]{0x2E, (byte) level});
            default:
                return null;
        }
    }
}
