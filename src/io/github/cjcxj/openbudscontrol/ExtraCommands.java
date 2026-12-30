package io.github.cjcxj.openbudscontrol;

import java.util.Arrays;
import java.util.EnumMap;

import static io.github.cjcxj.openbudscontrol.ProtocolCodec.Profile;

/** One connection's device capabilities and reported values. Building a write never changes them. */
final class ExtraCommands {
    // 3.2.1 TouchInfo.touchInfo, pp+1f5d8..1f610, IntValueModel@876231..8764f1.
    // Index is the action byte. F8 skips 1, and Ultra uses 6 for no action.
    private static final String[] STANDARD = {"无作用", "播放 / 暂停", "上一曲", "下一曲", "增大音量",
            "降低音量", "游戏模式", "语音助手", "降噪控制"};
    private static final String[] RING = {"无作用", null, "语音助手", "上一曲", "下一曲", "增大音量",
            "降低音量", "播放 / 暂停", "游戏模式", "降噪控制"};
    private static final String[] AMBER = {"无作用", "播放 / 暂停", "上一曲", "下一曲", "语音助手", "增大音量", "降低音量"};
    private static final String[] ULTRA = {"增大音量", "降低音量", "上一曲", "下一曲", "语音助手",
            "播放 / 暂停", "无作用", "降噪控制"};

    enum Option {
        DING(0x2e, "提示音等级", "0 级", "1 级", "2 级", "3 级", "4 级", "5 级"),
        LANGUAGE(0x31, "耳机语音语言", "中文", "英语"),
        MULTI_AUDIO(0x2b, "多设备连接", "关闭并使用 AAC / SBC", "开启"),
        SPATIAL_MODE(0x38, "空间音频模式", "关闭", "头部跟踪", "固定"),
        CONTENT(0x3d, "空间音效", "电视", "音乐", "电影", "游戏"),
        HEAD(0x39, "头部动作控制", "关闭", "开启"),
        ADAPTIVE(0x3a, "自适应佩戴", "关闭", "开启"),
        TAP(0x3b, "轻拍控制", "关闭", "开启");

        final int type;
        final String title;
        final String[] labels;

        Option(int type, String title, String... labels) {
            this.type = type;
            this.title = title;
            this.labels = labels;
        }
    }

    final ProtocolCodec codec;
    final DeviceCatalog.Entry device;
    private final Profile profile;
    private final String[] actions;
    final int gestures;
    final boolean hasCycle;
    private final boolean language;
    private final EnumMap<Option, Integer> values = new EnumMap<>(Option.class);
    private final int[] touch = new int[8];
    private final int[] tap = new int[8];
    private boolean tapReported;
    private int cycle = -1;

    ExtraCommands(ProtocolCodec codec, String name) {
        this.codec = codec;
        profile = codec == null ? null : codec.profile();
        DeviceCatalog.Entry entry = DeviceCatalog.find(name);
        device = entry != null && entry.profile == profile ? entry : null;
        String model = device == null ? "" : device.model;
        hasCycle = "ring_2".equals(model) || "joy_ultra".equals(model) || (device != null && profile == Profile.ZT);
        language = hasCycle || "ring".equals(model);
        switch (model) {
            case "ring": actions = RING; break;
            case "amber": actions = AMBER; break;
            case "joy": actions = Arrays.copyOf(STANDARD, 6); break;
            case "era": case "stars": case "stars_costdown": actions = Arrays.copyOf(STANDARD, 8); break;
            case "ringUltra": case "ringUltra_2": case "ring_ultra_2026": actions = ULTRA; break;
            case "ring_2": case "joy_ultra": actions = STANDARD; break;
            default: actions = new String[0];
        }
        gestures = actions.length == 0 ? 0 : (actions == AMBER || "joy".equals(model) ? 3 : 4);
        Arrays.fill(touch, -1);
        Arrays.fill(tap, -1);
        // ZT does not report the voice language reliably; default to Chinese.
        if (profile == Profile.ZT && supports(Option.LANGUAGE)) values.put(Option.LANGUAGE, 0);
    }

    int[] actionCodes() {
        int[] result = new int[actions.length];
        int count = 0;
        for (int i = 0; i < actions.length; i++) if (actions[i] != null) result[count++] = i;
        return Arrays.copyOf(result, count);
    }

    String action(int code) {
        return code < 0 || code >= actions.length ? null : actions[code];
    }

    boolean hasTapKeys() { return tapReported; }
    int cycle() { return cycle; }

    // Slots 0..3 are left single/double/triple/long, 4..7 the same on the right.
    private boolean validSlot(boolean lightTap, int slot) {
        if (slot < 0 || slot >= 8 || slot % 4 >= gestures) return false;
        return !lightTap || profile == Profile.RSV2 && (slot % 4 == 1 || slot % 4 == 2);
    }

    int mapping(boolean lightTap, int slot) {
        return validSlot(lightTap, slot) ? (lightTap ? tap : touch)[slot] : -1;
    }

    byte[] map(boolean lightTap, int slot, int code) {
        if (!validSlot(lightTap, slot) || action(code) == null || (lightTap && !tapReported)) return null;
        int side = slot / 4, gesture = slot % 4;
        byte key = (byte) (side * 16 + gesture + 1);
        switch (profile) {
            case RSV2:
                return codec.v2Command(new byte[]{(byte) (lightTap ? 0x3c : 1), key, (byte) code});
            case RS:
                return new byte[]{(byte) 0xff, 0, 3, 1, key, (byte) code, (byte) 0xaa};
            case F8:
                return new byte[]{0, 0x22, 1, 0, 3, (byte) (gesture * 2 + side + 1), 1, (byte) code};
            case ZT:
                // device_info.dart: all three Ultra models use ZtRingUltraSender, which
                // delegates long presses to Zt232Sender (05), level to Zt229Sender (83).
                return zt(4, 0x81, side, gesture == 3 ? 5 : gesture, code);
            default: return null;
        }
    }

    static byte[] zt(int group, int op, int... payload) {
        byte[] frame = new byte[10 + payload.length];
        frame[0] = 8;
        frame[1] = (byte) 0xee;
        frame[5] = (byte) group;
        frame[6] = (byte) op;
        frame[7] = (byte) frame.length;
        for (int i = 0; i < payload.length; i++) frame[9 + i] = (byte) payload[i];
        int sum = 0;
        for (byte b : frame) sum += b & 255;
        frame[frame.length - 1] = (byte) sum;
        return frame;
    }

    // 3.2.1 ZtRingUltraSender (cid 430), zt_sender.dart 0x63d19c / 0x63d308
    // fall through to Zt229Sender.setFindDevice. Both aliases left in this build.
    static byte[] ultraFind(int target) {
        if(target==0) return zt(14,0x82,3,0);
        if(target==1 || target==2) return zt(14,0x82,target-1,1);
        return null;
    }

    static byte[] ultraAudio(String key) {
        // setAudioAacSbc calls ZtSender.setConnectMulOn directly (0x6658f4).
        if("aac".equals(key)) return zt(8,0x81,0);
        if("LDAC+LHDC".equals(key)) return zt(8,0x81,3);
        return null;
    }

    // Original DeviceAncLineModel indices: normal, transparent, wind, ANC.
    // setAncLine on V2 sends ANC, wind, normal, transparent. ZT uses index order.
    private static final int[] V2_ORDER = {3, 2, 0, 1};

    byte[] setCycle(int mask) {
        if (!hasCycle || (mask & ~15) != 0 || Integer.bitCount(mask) < 2) return null;
        if (profile == Profile.ZT) return zt(6, 0x85, mask & 1, (mask >> 1) & 1, (mask >> 2) & 1, mask >> 3);
        byte[] body = new byte[5];
        body[0] = 0x36;
        for (int i = 0; i < 4; i++) body[1 + i] = (byte) ((mask >> V2_ORDER[i]) & 1);
        return codec.v2Command(body);
    }

    boolean supports(Option option) {
        if (device == null) return false;
        // DeviceInfo.viewConfig fields 33 and 43. Optional V2 features are shown
        // only after a valid report from this connection, never from a generic getInfo list.
        switch (option) {
            case DING: return profile == Profile.RSV2 || profile == Profile.ZT || values.containsKey(option);
            case LANGUAGE: return language;
            case MULTI_AUDIO: return "era".equals(device.model) || "ring".equals(device.model);
            default: return profile == Profile.RSV2 && values.containsKey(option);
        }
    }

    int first(Option option) { return option == Option.DING && profile != Profile.RSV2 ? 1 : 0; }
    int value(Option option) { return values.getOrDefault(option, -1); }

    void remember(Option option, int choice) {
        if (!supports(option) || choice < first(option) || choice >= option.labels.length) return;
        values.put(option, choice);
    }

    byte[] set(Option option, int choice) {
        if (!supports(option) || choice < first(option) || choice >= option.labels.length) return null;
        // Zt229Sender.setDingLevel subtracts 1 at 0x708d68 before serializing.
        if (option == Option.DING) return profile == Profile.ZT ? zt(0x0e, 0x83, choice-1) : codec.setDingLevel(choice);
        if (option==Option.LANGUAGE && profile==Profile.ZT) return zt(0x0d,0x81,choice);
        if (option==Option.LANGUAGE && profile==Profile.F8) return new byte[]{0,0x29,1,0,1,(byte)choice};
        // EraSendAfter and EraReceiveHandler: RS 2B 04 is multi-device, 2B 00 is AAC/SBC.
        if (option == Option.MULTI_AUDIO) {
            if (choice == 0) return codec.setCodec("aac");
            // F8Sender.setConnectMulOn 0x7b2524, setConnectMulOff delegates to AAC/SBC.
            return ProtocolCodec.hex(profile == Profile.F8 ? "002B01000100" : "FF00022B04AA");
        }
        return codec.v2Command(new byte[]{(byte) option.type, (byte) choice});
    }

    boolean update(ProtocolParser.State state) {
        if (state == null || device == null) return false;
        int previousLevel = value(Option.DING), previousMulti = value(Option.MULTI_AUDIO);
        boolean changed=false;
        if(state.gestures!=null && !Arrays.equals(touch,state.gestures)) {
            System.arraycopy(state.gestures,0,touch,0,8);
            changed=true;
        }
        if(state.rotationMask>=0 && cycle!=state.rotationMask){cycle=state.rotationMask;changed=true;}
        if(state.voice>=0 && state.voice!=value(Option.LANGUAGE)){values.put(Option.LANGUAGE,state.voice);changed=true;}
        int level = state.dingLevel;
        if (level >= first(Option.DING) && level <= 5) values.put(Option.DING, level);
        if (supports(Option.MULTI_AUDIO)) {
            if (profile == Profile.F8) {
                if (state.dual != null) values.put(Option.MULTI_AUDIO, state.dual ? 1 : 0);
            } else if ("codec_4".equals(state.codec)) values.put(Option.MULTI_AUDIO, 1);
            else if ("aac".equals(state.codec) || "ldac".equals(state.codec)) values.put(Option.MULTI_AUDIO, 0);
        }
        return changed || previousLevel != value(Option.DING) || previousMulti != value(Option.MULTI_AUDIO);
    }

    boolean message(int type, byte[] data) {
        if (device == null || data == null || (profile != Profile.RSV2 && profile != Profile.RS)) return false;
        if (type == 1) return readKeys(false, data);
        if (profile == Profile.RS) {
            if (type == 0x2e && data.length == 1 && data[0] >= 1 && data[0] <= 5) {
                values.put(Option.DING, (int) data[0]);
                return true;
            }
            if (type != 0x2b || !supports(Option.MULTI_AUDIO) || data.length != 1) return false;
            if (data[0] != 0 && data[0] != 1 && data[0] != 4) return false;
            values.put(Option.MULTI_AUDIO, data[0] == 4 ? 1 : 0);
            return true;
        }
        if (type == 0x3c) return readKeys(true, data);
        if (type == 0x36 && hasCycle && data.length == 4) {
            int mask = 0;
            for (int i = 0; i < 4; i++) {
                if (data[i] != 0 && data[i] != 1) return false;
                mask |= data[i] << V2_ORDER[i];
            }
            cycle = mask;
            return true;
        }
        if (data.length != 1) return false;
        for (Option option : Option.values()) {
            if (type != option.type || option == Option.MULTI_AUDIO || (option == Option.LANGUAGE && !language)) continue;
            int n = data[0] & 255;
            if (n >= option.labels.length) return false;
            values.put(option, n);
            return true;
        }
        return false;
    }

    // RsCommonV2Receiver._keyValuesFromPairs uses the key IDs, not the pair order.
    // Validate the complete snapshot before replacing even one displayed gesture.
    private boolean readKeys(boolean lightTap, byte[] data) {
        if (data.length == 0 || (data.length & 1) != 0 || data.length > 254) return false;
        int[] next = new int[8];
        Arrays.fill(next, -1);
        for (int i = 0; i < data.length; i += 2) {
            int key = data[i] & 255;
            if ((key & 15) < 1 || (key & 15) > 4 || key > 0x14) continue;
            int slot = (key >> 4) * 4 + (key & 15) - 1;
            if (!validSlot(lightTap, slot)) continue;
            if (next[slot] >= 0) return false;
            next[slot] = data[i + 1] & 255;
        }
        for (int slot = 0; slot < 8; slot++) if (validSlot(lightTap, slot) && next[slot] < 0) return false;
        System.arraycopy(next, 0, lightTap ? tap : touch, 0, 8);
        if (lightTap) tapReported = true;
        return true;
    }
}
