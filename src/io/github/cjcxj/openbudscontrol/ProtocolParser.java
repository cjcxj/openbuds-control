package io.github.cjcxj.openbudscontrol;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Response parser for the four RoseLink protocol families.
 *
 * RS Common and V2 share message types. F8 and ZT use separate stream decoders.
 */
public final class ProtocolParser {

    public static class State {
        public volatile int left = -1;
        public volatile int right = -1;
        public volatile int caseBattery = -1;
        public volatile boolean leftCharging;
        public volatile boolean rightCharging;
        public volatile boolean caseCharging;
        public volatile String mode;
        public volatile String codec;
        public volatile String eq;
        public volatile String version;
        public volatile Boolean game;
        public volatile Boolean detection;
        public volatile Boolean touch;
        public volatile Boolean spatial;
        public volatile Boolean dual;
        public volatile int ancLevel = -1;
        public volatile int transLevel = -1;
        public volatile int dingLevel = -1;
        int[] gestures;
        int rotationMask=-1;
        int voice=-1;

        public void reset() {
            left = -1;
            right = -1;
            caseBattery = -1;
            leftCharging = false;
            rightCharging = false;
            caseCharging = false;
            mode = null;
            codec = null;
            eq = null;
            version = null;
            game = null;
            detection = null;
            touch = null;
            spatial = null;
            dual = null;
            ancLevel = -1;
            transLevel = -1;
            dingLevel = -1;
            gestures=null;
            rotationMask=voice=-1;
        }
    }

    private static final int V2_MAX_FRAME = 4096;
    interface Listener { void message(int seq, int type, byte[] value); }
    private Listener listener;
    void listen(Listener listener) { this.listener=listener; }

    private final ProtocolCodec.Profile profile;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

    public ProtocolParser(ProtocolCodec.Profile profile) {
        this.profile = profile;
    }

    public ProtocolCodec.Profile profile() {
        return profile;
    }

    public synchronized void reset() {
        buffer.reset();
    }

    public synchronized List<String> feed(byte[] data, State st) {
        List<String> out = new ArrayList<String>();
        if (data != null && data.length > 0) {
            buffer.write(data, 0, data.length);
        }
        if (buffer.size() == 0) return out;
        byte[] b = buffer.toByteArray();
        int consumed;
        switch (profile) {
            case F8:
                consumed = LegacyReceiver.f8(b, st, out);
                break;
            case RS:
                consumed = parseRS(b, st, out);
                break;
            case RSV2:
                consumed = parseV2(b, st, out);
                break;
            case ZT:
                consumed = LegacyReceiver.zt(b, st, out);
                break;
            default:
                consumed = b.length;
                break;
        }
        if (consumed < 0) consumed = 0;
        if (consumed > b.length) consumed = b.length;
        byte[] rest = Arrays.copyOfRange(b, consumed, b.length);
        buffer.reset();
        if (rest.length > 8192) {
            rest = Arrays.copyOfRange(rest, rest.length - 8192, rest.length);
        }
        if (rest.length > 0) buffer.write(rest, 0, rest.length);
        return out;
    }

    // ------------------------------------------------------------ RS Common

    private int parseRS(byte[] b, State st, List<String> out) {
        int i = 0;
        while (i + 4 <= b.length) {
            int h = b[i] & 0xFF;
            if (h != 0xDD && h != 0xFF) {
                i++;
                continue;
            }
            int len = b[i + 2] & 0xFF;
            if (len < 1) {
                i++;
                continue;
            }
            int total = len + 4;
            if (i + total > b.length) break;
            if ((b[i + total - 1] & 0xFF) != 0xAA) {
                i++;
                continue;
            }
            int type = b[i + 3] & 0xFF;
            byte[] value = Arrays.copyOfRange(b, i + 4, i + total - 1);
            handleMessage(type, value, st, out);
            if (listener != null) listener.message(-1,type,value);
            i += total;
        }
        return i;
    }

    // ------------------------------------------------------- RS Common V2

    private static final class Ltv {
        final int type;
        final byte[] value;

        Ltv(int type, byte[] value) {
            this.type = type;
            this.value = value;
        }
    }

    private static final class V2Frame {
        final int end;
        final List<Ltv> items;

        V2Frame(int end, List<Ltv> items) {
            this.end = end;
            this.items = items;
        }
    }

    private V2Frame tryParseV2(byte[] b, int h) {
        // Only the boundary after a complete LTV can contain CS + AA. Binary
        // audio may contain many AA bytes, so never rescan its body for each AA.
        int maxEnd = Math.min(b.length, h + V2_MAX_FRAME);
        int pos=h+2, sum=0;
        while(pos+3<maxEnd){
            int length=b[pos]&255;
            int next=pos+length+1;
            if(length==0 || next+1>=maxEnd) break;
            while(pos<next) sum+=b[pos++]&255;
            if(b[pos+1]!=(byte)0xaa) continue;
            if(b[pos]!=(byte)sum && b[pos]!=(byte)(sum+b[h]+b[h+1])) continue;
            List<Ltv> items=new ArrayList<>();
            for(int k=h+2;k<pos;){
                int end=k+1+(b[k]&255);
                items.add(new Ltv(b[k+1]&255,Arrays.copyOfRange(b,k+2,end)));
                k=end;
            }
            return new V2Frame(pos+1,items);
        }
        return null;
    }

    private int parseV2(byte[] b, State st, List<String> out) {
        int i = 0;
        while (true) {
            int h = i;
            while (h < b.length && (b[h] & 0xFF) != 0xDD && (b[h] & 0xFF) != 0xFF) h++;
            if (h >= b.length) {
                i = b.length;
                break;
            }
            V2Frame f = tryParseV2(b, h);
            if (f != null) {
                for (Ltv ltv : f.items) {
                    handleMessage(ltv.type, ltv.value, st, out);
                    if(listener!=null) listener.message(b[h+1]&255,ltv.type,ltv.value);
                }
                i = f.end + 1;
                continue;
            }
            // A failed checksum must not block the next ACK behind a bad frame.
            if(h+3<b.length && b[h+3]==(byte)0xe3 && b[h+2]!=0 && h+5+(b[h+2]&255)>b.length){
                // An incomplete recording packet may itself contain a valid-looking ACK.
                return h;
            }
            int next=h+1;
            while(next+5<b.length) {
                if ((b[next]==(byte)0xdd || b[next]==(byte)0xff) && tryParseV2(b,next)!=null) break;
                next++;
            }
            if(next+5<b.length){i=next;continue;}
            if (b.length - h < V2_MAX_FRAME) {
                i = h;
                break;
            }
            i = h + 1;
        }
        return i;
    }

    // ------------------------------------------------------------ shared LTV

    private void handleMessage(int type, byte[] v, State st, List<String> out) {
        switch (type) {
            case 0x0C: {
                if (v.length >= 3) {
                    int lb = v[0] & 0xFF;
                    int rb = v[1] & 0xFF;
                    int cb = v[2] & 0xFF;
                    st.left = lb & 0x7F;
                    st.right = rb & 0x7F;
                    // RS Common keeps the case byte verbatim; V2 uses bit7 as
                    // the case charging flag, so only the low 7 bits are level.
                    st.caseBattery = (profile == ProtocolCodec.Profile.RSV2) ? (cb & 0x7F) : cb;
                    st.caseCharging = profile == ProtocolCodec.Profile.RSV2 && (cb & 0x80) != 0;
                    st.leftCharging = (lb & 0x80) != 0;
                    st.rightCharging = (rb & 0x80) != 0;
                    out.add("电量：左 " + st.left + "%" + (st.leftCharging ? "(充电)" : "")
                            + "  右 " + st.right + "%" + (st.rightCharging ? "(充电)" : "")
                            + "  仓 " + st.caseBattery + "%");
                }
                break;
            }
            case 0x09: {
                if (v.length >= 1) {
                    String m = modeFromValue(v[0] & 0xFF);
                    st.mode = m;
                    out.add("噪声模式：" + modeLabel(m));
                }
                break;
            }
            case 0x2B: {
                if (v.length >= 1) {
                    String c = codecFromValue(v[0] & 0xFF, profile == ProtocolCodec.Profile.RSV2);
                    st.codec = c;
                    out.add("音频协议：" + codecLabel(c));
                }
                break;
            }
            case 0x2A: {
                if (v.length >= 1) {
                    String e = eqFromValue(v[0] & 0xFF);
                    st.eq = e;
                    out.add("音效预设：" + eqLabel(e));
                }
                break;
            }
            case 0x0E: {
                if (v.length >= 1) {
                    st.game = (v[0] & 0xFF) != 0;
                    out.add("游戏模式：" + (st.game ? "开" : "关"));
                }
                break;
            }
            case 0x08: {
                if (v.length >= 1) {
                    st.detection = (v[0] & 0xFF) == 0;
                    out.add("入耳检测：" + (st.detection ? "开" : "关"));
                }
                break;
            }
            case 0x07: {
                if (v.length >= 1) {
                    st.touch = (v[0] & 0xFF) == 0;
                    out.add("触控：" + (st.touch ? "开" : "关"));
                }
                break;
            }
            case 0x33: {
                if (v.length >= 1) {
                    st.spatial = (v[0] & 0xFF) != 0;
                    out.add("空间音频：" + (st.spatial ? "开" : "关"));
                }
                break;
            }
            case 0x32: {
                if (v.length >= 1) {
                    st.dual = (v[0] & 0xFF) != 0;
                    out.add("双设备连接：" + (st.dual ? "开" : "关"));
                }
                break;
            }
            case 0x2C: {
                if (v.length >= 1) {
                    st.ancLevel = v[0] & 0xFF;
                    out.add("降噪强度：" + st.ancLevel);
                }
                break;
            }
            case 0x2D: {
                if (v.length >= 1) {
                    st.transLevel = v[0] & 0xFF;
                    out.add("通透强度：" + st.transLevel);
                }
                break;
            }
            case 0x2E: {
                if (v.length >= 1) {
                    st.dingLevel = v[0] & 0xFF;
                    out.add("提示音等级：" + st.dingLevel);
                }
                break;
            }
            case 0x0D: {
                st.version = printableOrHex(v);
                out.add("固件版本：" + st.version);
                break;
            }
            case 0xFE: {
                out.add("ACK  " + ProtocolCodec.toHex(v));
                break;
            }
            case 0x01: {
                out.add("按键映射：" + ProtocolCodec.toHex(v));
                break;
            }
            case 0xE0: case 0xE1: case 0xE2: case 0xE3: case 0xE4: case 0x40: {
                out.add("录音数据 · " + v.length + " B");
                break;
            }
            default: {
                out.add("消息 0x" + String.format(Locale.US, "%02X", type) + "：" + ProtocolCodec.toHex(v));
                break;
            }
        }
    }

    // --------------------------------------------------------------- helpers

    public static String modeFromValue(int v) {
        switch (v) {
            case 1:
                return "anc";
            case 2:
                return "normal";
            case 3:
                return "trans";
            case 4:
                return "wind";
            case 5:
                return "auto";
            case 6:
                return "deep";
            case 7:
                return "auto_dynamic";
            default:
                return "mode_" + v;
        }
    }

    public static String modeLabel(String key) {
        if ("anc".equals(key)) return "主动降噪";
        if ("normal".equals(key)) return "关闭";
        if ("trans".equals(key)) return "通透";
        if ("wind".equals(key)) return "抗风噪";
        if ("auto".equals(key)) return "自适应降噪";
        if ("deep".equals(key)) return "深度降噪";
        if ("auto_dynamic".equals(key)) return "动态降噪";
        return key == null ? "—" : key;
    }

    public static String codecFromValue(int v, boolean v2) {
        if (v2) {
            switch (v) {
                case 0:
                    return "aac";
                case 1:
                    return "ldac";
                case 2:
                    return "lhdc";
                case 3:
                    return "lc3";
                case 4:
                    return "aptx";
                case 5:
                    return "aptx_hd";
                case 6:
                    return "aptx_adaptive";
                default:
                    return "codec_" + v;
            }
        }
        switch (v) {
            case 0:
                return "aac";
            case 1:
                return "ldac";
            case 2:
                return "lhdc";
            case 3:
                return "lc3";
            default:
                return "codec_" + v;
        }
    }

    public static String codecLabel(String key) {
        if ("aac".equals(key)) return "AAC/SBC";
        if ("ldac".equals(key)) return "LDAC";
        if ("lhdc".equals(key)) return "LHDC";
        if ("lc3".equals(key)) return "LC3";
        if ("aptx".equals(key)) return "aptX";
        if ("aptx_hd".equals(key)) return "aptX HD";
        if ("aptx_adaptive".equals(key)) return "aptX Adaptive";
        return key == null ? "—" : key;
    }

    public static String eqFromValue(int v) {
        switch (v) {
            case 0:
                return "hifi";
            case 1:
                return "pop";
            case 2:
                return "rock";
            case 3:
                return "light";
            case 4:
                return "custom";
            case 5:
                return "bassplus";
            case 6:
                return "eap";
            default:
                return "eq_" + v;
        }
    }

    public static String eqLabel(String key) {
        if ("hifi".equals(key)) return "原声";
        if ("pop".equals(key)) return "流行";
        if ("rock".equals(key)) return "摇滚";
        if ("light".equals(key)) return "明亮";
        if ("custom".equals(key)) return "自定义";
        if ("bassplus".equals(key)) return "低音增强";
        if ("eap".equals(key)) return "EAP";
        return key == null ? "—" : key;
    }

    private static String printableOrHex(byte[] v) {
        StringBuilder sb = new StringBuilder();
        for (byte x : v) {
            int c = x & 0xFF;
            if (c >= 32 && c < 127) {
                sb.append((char) c);
            } else {
                return ProtocolCodec.toHex(v);
            }
        }
        return sb.toString();
    }
}
