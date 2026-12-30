package io.github.cjcxj.openbudscontrol;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Stream decoders for the Star Ring and StarRing Ultra receivers in LEITEYRE 3.2.1. */
final class LegacyReceiver {
    private static final int ZT_MAX_FRAME = 4096;

    private LegacyReceiver() {}

    static int f8(byte[] b, ProtocolParser.State st, List<String> out) {
        int h = 0;
        // F8Receiver.process checks byte 1 only. Any last byte can start the next frame.
        while (b.length - h >= 2) {
            if (b[h + 1] != 0x27 && b[h + 1] != 0x28) {
                h++;
                continue;
            }
            if (b.length - h < 6) break;
            int type = b[h + 5] & 0xff;
            // Use the F8 DATA length (also used by the 04 04 EQ variant). The
            // legacy battery sample in audit_check.py carries 01 despite its 5 data bytes.
            int size = 5 + (b[h + 4] & 0xff);
            if (type == 0x01 && size == 6) size = 10;
            if (size < 8) {
                h++;
                continue;
            }
            if (size > b.length - h) break;
            String message = f8Message(b, h, size, type, st);
            out.add(message != null ? message : raw("F8", type, b, h, size));
            h += size;
        }
        return h;
    }

    private static String f8Message(byte[] b, int h, int size, int type, ProtocolParser.State st) {
        int v = b[h + 7] & 0xff;
        switch (type) {
            case 0x01:
                if (size < 10) return null;
                st.left = v & 0x7f;
                st.right = b[h + 8] & 0x7f;
                st.leftCharging = (v & 0x80) != 0;
                st.rightCharging = (b[h + 8] & 0x80) != 0;
                st.caseBattery = b[h + 9] & 0xff;
                return battery(st);
            case 0x02:
                // F8Receiver parses hex characters [18,22) as one unsigned integer.
                if (size < 11) return null;
                st.version = Integer.toString((b[h + 9] & 0xff) << 8 | (b[h + 10] & 0xff));
                return "固件版本：" + st.version;
            case 0x04:
                if (size < 9) return null;
                int eq = b[h + 8] & 0xff;
                return preset(st, size == 9 ? eq & 0xf : eq);
            case 0x05:
                // CeramicsXReceiveHandler indexes 19,31,43,55,25,37,49,61 in the hex string.
                if(size<31) return null;
                int[] keys=new int[8];
                for(int i=0;i<8;i++) keys[i]=b[h+9+6*(i%4)+3*(i/4)]&15;
                st.gestures=keys;
                return "触控映射："+Arrays.toString(keys);
            case 0x08:
                if (v > 1) return null;
                st.game = v == 1;
                return toggle("游戏模式", st.game);
            case 0x09:
                if (size != 8 || (v & 0xf) > 1) return null;
                st.detection = (v & 0xf) == 1;
                return toggle("入耳检测", st.detection);
            case 0x0a:
                if (v > 1) return null;
                st.voice=v;
                return "提示语言：" + (v == 0 ? "中文" : "英文");
            case 0x0b:
                // CeramicsXReceiveHandler.audioModeReceived maps 0 to multi-device,
                // 1 to LDAC and 2 to AAC/SBC. Do not infer a codec from multi-device.
                if (size != 8 || v > 2) return null;
                st.dual = v == 0;
                if (v == 0) {
                    st.codec = null;
                    return toggle("双设备连接", true);
                }
                return audio(st, v == 1 ? "ldac" : "aac");
            case 0x0c:
                // DeviceInfo binds Star Ring to ExplorerReceiveHandler (0 is normal).
                if (v == 0) return mode(st, "normal", "关闭");
                if (v == 1) return mode(st, "anc", "主动降噪");
                if (v == 2) return mode(st, "trans", "通透");
                return null;
            case 0x11:
            case 0x12:
                if (v > 2) return null;
                return level(st, type == 0x11, 5 - 2 * v);
            case 0x13:
                // int.parse on the two hex characters uses decimal here.
                if ((v >> 4) > 9 || (v & 0xf) > 9) return null;
                st.dingLevel = (v >> 4) * 10 + (v & 0xf);
                return "提示音等级：" + st.dingLevel;
            case 0x16:
                if (v > 1) return null;
                st.touch = v == 1;
                return toggle("触控", st.touch);
            default:
                return null;
        }
    }

    static int zt(byte[] b, ProtocolParser.State st, List<String> out) {
        int h = 0;
        while (h < b.length) {
            int first = b[h] & 0xff;
            if (first != 0x08 && first != 0x09) {
                h++;
                continue;
            }
            if (b.length - h < 2) break;
            int second = b[h + 1] & 0xff;
            boolean app = first == 0x08 && second == 0xee;
            boolean report = first == 0x09 && second == 0xff;
            if (!app && !report) {
                h++;
                continue;
            }
            if (b.length - h < 9) break;
            int size = (b[h + 7] & 0xff) | ((b[h + 8] & 0xff) << 8);
            if (size < 10 || size > ZT_MAX_FRAME) {
                h += 2;
                continue;
            }
            if (size > b.length - h) break;
            int sum = 0;
            for (int i = h; i < h + size - 1; i++) sum += b[i] & 0xff;
            if ((sum & 0xff) != (b[h + size - 1] & 0xff)) {
                h += 2;
                continue;
            }
            int type = ((b[h + 5] & 0xff) << 8) | (b[h + 6] & 0xff);
            // Exclude the checksum even if the message is shorter than expected.
            String message = ztMessage(b, h + 9, size - 10, type, st);
            out.add(message != null ? message : raw("ZT", type, b, h, size));
            h += size;
        }
        return h;
    }

    private static int batteryLevel(int value) {
        return value >= 1 && value <= 100 ? value : -1;
    }

    private static String ztMessage(byte[] b, int p, int n, int type, ProtocolParser.State st) {
        if (n == 0) return null;
        int v = b[p] & 0xff;
        // ZTReceiver.substring(19,20) takes only the low nibble of the first DATA byte.
        int low = v & 0xf;
        switch (type) {
            case 0x0101:
                if (n < 7) return null;
                st.left = batteryLevel(b[p + 2] & 0xff);
                st.right = batteryLevel(b[p + 3] & 0xff);
                st.leftCharging = b[p + 4] != 0;
                st.rightCharging = b[p + 5] != 0;
                int caseValue = b[p + 6] & 0xff;
                if (caseValue != 0xFF && (st.leftCharging || st.rightCharging)) {
                    st.caseBattery = batteryLevel(caseValue);
                }
                return battery(st);
            case 0x0103:
                st.left = -1;
                st.right = -1;
                st.leftCharging = false;
                st.rightCharging = false;
                st.caseBattery = batteryLevel(v);
                return "单耳/头戴电量：" + (st.caseBattery < 0 ? "未回报" : st.caseBattery + "%");
            case 0x0d01:
                if (n < 3) return null;
                // ZTReceiver concatenates the decimal values of hex digits 19, 21, 23.
                // RingUltraReceiveHandler retains the lower of repeated version reports.
                String version = Integer.toString(low) + (b[p + 1] & 0xf) + (b[p + 2] & 0xf);
                String previous = st.version;
                if (previous != null && previous.matches("[0-9]{1,6}")) {
                    version = Integer.toString(Math.min(Integer.parseInt(previous), Integer.parseInt(version)));
                }
                st.version = version;
                return "固件版本：" + version;
            case 0x0201:
                return preset(st, low);
            case 0x0401:
                // ZTReceiver._handleKeyData takes hex nibbles 19,21,...,33.
                if(n<8) return null;
                int[] keys=new int[8];
                for(int i=0;i<8;i++) keys[i]=b[p+i]&15;
                st.gestures=keys;
                return "触控映射："+Arrays.toString(keys);
            case 0x0605:
                if(n<4) return null;
                int mask=0;
                for(int i=0;i<4;i++) {
                    int nibble=b[p+i]&0x0f;
                    if(nibble>1) return null;
                    mask|=nibble<<i;
                }
                st.rotationMask=mask;
                return "降噪触控轮换："+mask;
            case 0x0602:
                // The original five patterns include CS (20/21). Match the four
                // DATA bytes here since CS was already checked against the full header.
                if (n != 4) return null;
                int flags = v << 24 | (b[p + 1] & 0xff) << 16
                        | (b[p + 2] & 0xff) << 8 | (b[p + 3] & 0xff);
                switch (flags) {
                    case 0x00010000: return mode(st, "normal", "关闭");
                    case 0x01000000: return mode(st, "anc", "主动降噪");
                    case 0x00000001: return mode(st, "trans", "通透");
                    case 0x00000100: return mode(st, "wind", "抗风噪");
                    case 0x02000000: return mode(st, "auto", "自适应降噪");
                    default: return null;
                }
            case 0x0603:
                if (low > 1) return null;
                st.game = low == 0;
                return toggle("游戏模式", st.game);
            case 0x0604:
            case 0x0607:
                if (v > 2) return null;
                return level(st, type == 0x0607, 1 + 2 * v);
            case 0x0801:
                switch (v) {
                    case 0: return audio(st, "aac");
                    case 1: return audio(st, "ldac");
                    case 2: return audio(st, "lhdc");
                    case 3: return audio(st, "LDAC+LHDC");
                    default: return null;
                }
            case 0x0802:
                if (low > 1) return null;
                st.dual = low == 1;
                return toggle("双设备连接", st.dual);
            case 0x0a01:
                if (low > 1) return null;
                st.touch = low == 0;
                return toggle("触控", st.touch);
            case 0x0c01:
                if (low > 1) return null;
                st.detection = low == 0;
                return toggle("入耳检测", st.detection);
            case 0x0e03:
                st.dingLevel = low + 1;
                return "提示音等级：" + st.dingLevel;
            case 0x0e06:
                st.dingLevel = n == 1 ? low : v;
                return "提示音等级：" + st.dingLevel;
            default:
                return null;
        }
    }

    private static String battery(ProtocolParser.State st) {
        return "电量：左 " + st.left + "%" + (st.leftCharging ? "(充电)" : "")
                + "  右 " + st.right + "%" + (st.rightCharging ? "(充电)" : "") + "  仓 " + st.caseBattery + "%";
    }

    private static String toggle(String name, boolean on) {
        return name + (on ? "：开" : "：关");
    }

    private static String level(ProtocolParser.State st, boolean anc, int value) {
        if (anc) st.ancLevel = value;
        else st.transLevel = value;
        return (anc ? "降噪强度：" : "通透强度：") + value;
    }

    private static String mode(ProtocolParser.State st, String mode, String label) {
        st.mode = mode;
        return "噪声模式：" + label;
    }

    private static String audio(ProtocolParser.State st, String codec) {
        st.codec = codec;
        return "音频协议：" + ("aac".equals(codec) ? "AAC/SBC" : codec.toUpperCase(Locale.ROOT));
    }

    private static String preset(ProtocolParser.State st, int v) {
        // Both model handlers map 0/1/2 to EQ bar indexes 1/0/2 respectively.
        // ZtRingUltraSender swaps the base ZtSender's Pop and HiFi commands.
        switch (v) {
            case 0: st.eq = "hifi"; return "音效预设：原声";
            case 1: st.eq = "pop"; return "音效预设：流行";
            case 2: st.eq = "rock"; return "音效预设：摇滚";
            default: return null;
        }
    }

    private static String raw(String family, int type, byte[] b, int h, int size) {
        return family + " 消息 0x" + String.format(Locale.ROOT, "F8".equals(family) ? "%02X" : "%04X", type)
                + "：" + ProtocolCodec.toHex(Arrays.copyOfRange(b, h, h + size));
    }
}
