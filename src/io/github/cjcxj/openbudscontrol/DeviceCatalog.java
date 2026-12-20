package io.github.cjcxj.openbudscontrol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Maps LEITEYRE / RoseLink advertised device names to per-model link information.
 *
 * <p>The model table mirrors the 3.2.1 app recovered from
 * {@code lightyear/rose_bluetooth/device_type_config/object_info.dart} (display names and
 * link configuration) and {@code device_info.dart} ({@code DeviceInfo.deviceIdentifiers()}):
 * <ul>
 *   <li>"Star Ring" - F8, BLE only, service fdb3 / write ff16 / notify ff17</li>
 *   <li>"Star Amber", "Star Joy", "Star Era" - RS Common, BLE only, 00fe / 00f1 / 00f2</li>
 *   <li>"StarRing Ultra" and "StarRing Ultra 2026" - ZT, SPP + BLE, SPP 0cf12d31..., BLE 011bf5da / 7777 / 8888</li>
 *   <li>"StarRing2", "StarJoy Ultra", "LEITEYRE Stars" - RS Common V2, SPP + BLE,
 *       SPP 0cf12d31..., BLE 00fe / 00f1 / 00f2</li>
 * </ul>
 * Pure Java (no Android imports, no network); Java 11 compatible.
 */
public final class DeviceCatalog {

    private static final String SPP_UUID = "0cf12d31-fac3-4553-bd80-d6832e7b3931";
    private static final String BASE_UUID_SUFFIX = "-0000-1000-8000-00805f9b34fb";

    /** Link, protocol and identity data for one device model. */
    public static final class Entry {
        public final String model;
        public final String displayName;
        public final ProtocolCodec.Profile profile;
        public final boolean sppSupport;
        /** Full UUID string, or null when the model has no SPP channel. */
        public final String sppUuid;
        /** Full 128-bit UUID string; 16-bit values are expanded with the Bluetooth Base UUID. */
        public final String bleServiceUuid;
        public final String bleWriteUuid;
        public final String bleNotifyUuid;

        // DeviceInfo.viewConfig (3.2.1), branches 10 and 11 share the LC3 list.
        boolean isStars() { return model.equals("stars") || model.equals("stars_costdown"); }
        boolean hasNoisePanel() { return !isStars() && !model.equals("amber") && !model.equals("joy"); }
        boolean hasEqPanel() { return !model.equals("amber") && !model.equals("joy"); }

        private Entry(String model, String displayName, ProtocolCodec.Profile profile,
                      boolean sppSupport, String sppUuid, String bleServiceUuid,
                      String bleWriteUuid, String bleNotifyUuid) {
            this.model = model;
            this.displayName = displayName;
            this.profile = profile;
            this.sppSupport = sppSupport;
            this.sppUuid = sppUuid;
            this.bleServiceUuid = bleServiceUuid;
            this.bleWriteUuid = bleWriteUuid;
            this.bleNotifyUuid = bleNotifyUuid;
        }

        @Override
        public String toString() {
            return displayName + " · " + profile.label + " · " + (sppSupport ? "SPP 支持" : "仅 BLE");
        }
    }

    private static final class Alias {
        final String key;
        final String model;

        Alias(String key, String model) {
            this.key = key;
            this.model = model;
        }
    }

    private static final Map<String, Entry> BY_MODEL = new HashMap<String, Entry>();
    private static final Map<String, Entry> BY_HEX = new HashMap<String, Entry>();
    private static final List<Alias> ALIASES = new ArrayList<Alias>();

    /**
     * Expands a 16-bit (or 32-bit) Bluetooth UUID value to its full 128-bit form,
     * e.g. "fdb3" -> "0000fdb3-0000-1000-8000-00805f9b34fb".
     */
    private static String expandUuid(String shortHex) {
        String h = shortHex.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(36);
        for (int i = h.length(); i < 8; i++) sb.append('0');
        sb.append(h).append(BASE_UUID_SUFFIX);
        return sb.toString();
    }

    private static Entry add(String model, String displayName, ProtocolCodec.Profile profile,
                             boolean sppSupport, String bleService, String bleWrite, String bleNotify,
                             String... hexIds) {
        Entry e = new Entry(model, displayName, profile, sppSupport,
                sppSupport ? SPP_UUID : null,
                expandUuid(bleService), expandUuid(bleWrite), expandUuid(bleNotify));
        BY_MODEL.put(model, e);
        for (String id : hexIds) BY_HEX.put(id, e);
        return e;
    }

    private static void alias(String normalizedAlias, String model) {
        ALIASES.add(new Alias(normalizedAlias, model));
    }

    static {
        // Protocol / transport order follows DeviceInfo.deviceIdentifiers() identifiers.
        add("ring", "Star Ring", ProtocolCodec.Profile.F8, false,
                "fdb3", "ff16", "ff17", "42060201");
        add("amber", "Star Amber", ProtocolCodec.Profile.RS, false,
                "00fe", "00f1", "00f2", "13cc3e4c");
        add("joy", "Star Joy", ProtocolCodec.Profile.RS, false,
                "00fe", "00f1", "00f2", "cacbcacb");
        add("era", "Star Era", ProtocolCodec.Profile.RS, false,
                "00fe", "00f1", "00f2", "0a0b0a0b");
        // The three ringUltra enum variants all display as "StarRing Ultra" except the 2026 one.
        add("ringUltra", "StarRing Ultra", ProtocolCodec.Profile.ZT, true,
                "011bf5da", "7777", "8888", "525400020001");
        add("ringUltra_2", "StarRing Ultra", ProtocolCodec.Profile.ZT, true,
                "011bf5da", "7777", "8888", "525400030001");
        add("ring_ultra_2026", "StarRing Ultra 2026", ProtocolCodec.Profile.ZT, true,
                "011bf5da", "7777", "8888", "525400040001");
        add("ring_2", "StarRing2", ProtocolCodec.Profile.RSV2, true,
                "00fe", "00f1", "00f2", "0d0b0a0b");
        add("joy_ultra", "StarJoy Ultra", ProtocolCodec.Profile.RSV2, true,
                "00fe", "00f1", "00f2", "8d0f71ea");
        add("stars", "LEITEYRE Stars", ProtocolCodec.Profile.RSV2, true,
                "00fe", "00f1", "00f2", "0b0e6331");
        add("stars_costdown", "LEITEYRE Stars", ProtocolCodec.Profile.RSV2, true,
                "00fe", "00f1", "00f2", "0b0efa5f");

        // Normalized advertised-name aliases, most specific first. The normalized name only
        // keeps [a-z0-9], so "LIGHTYEAR StarRing 2" -> "lightyearstarring2".
        alias("starringultra2026", "ring_ultra_2026");
        alias("ultra2026", "ring_ultra_2026");
        alias("starringultra2", "ringUltra_2");
        alias("starringultra", "ringUltra");
        alias("starjoyultra", "joy_ultra");
        alias("starring2", "ring_2");
        alias("starscostdown", "stars_costdown");
        alias("leiteyrestars", "stars");
        alias("staramber", "amber");
        alias("starjoy", "joy");
        alias("starera", "era");
        // "Star Ring" normalizes to "starring"; must come after all starring* aliases.
        alias("starring", "ring");
        // Tolerates brand prefixes such as "LIGHTYEAR Stars" / "LEITEYRE Stars".
        alias("stars", "stars");
    }

    /** Lowercase and strip every character except [a-z0-9]; never returns null. */
    private static String normalize(String deviceName) {
        if (deviceName == null) return "";
        String lower = deviceName.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Returns the matching model entry, or null when the name is unknown.
     * Display-name aliases are tried first (most specific first), then the original
     * first-12/8/6-character hex identifier lookup. Never throws.
     */
    public static Entry find(String deviceName) {
        try {
            if (deviceName == null) return null;
            String normalized = normalize(deviceName);
            if (!normalized.isEmpty()) {
                for (int i = 0; i < ALIASES.size(); i++) {
                    Alias a = ALIASES.get(i);
                    if (normalized.contains(a.key)) {
                        Entry e = BY_MODEL.get(a.model);
                        if (e != null) return e;
                    }
                }
            }
            String hexId = ProtocolCodec.detectModel(deviceName);
            if (hexId != null) {
                Entry e = BY_HEX.get(hexId);
                if (e != null) return e;
            }
        } catch (Throwable ignored) {
            // Contract: never throw for any input.
        }
        return null;
    }

    /** Protocol family for the device name, or null when nothing matches. */
    public static ProtocolCodec.Profile detectProfile(String deviceName) {
        Entry e = find(deviceName);
        return e == null ? null : e.profile;
    }

    // RBleScanner._advertisementDataToHexString (0x5c8f9c..0x5c9174).
    // Android strips the first two little-endian company bytes from each value.
    static String manufacturerId(int company, byte[] value) {
        if (company < 0 || company > 65535 || value == null || value.length < 2) return null;
        byte[] prefix = new byte[2 + Math.min(4, value.length)];
        prefix[0] = (byte)company;
        prefix[1] = (byte)(company >>> 8);
        System.arraycopy(value, 0, prefix, 2, prefix.length - 2);
        return ProtocolCodec.detectModel(ProtocolCodec.toHex(prefix).replace(" ", ""));
    }

    /** Human-readable summary, e.g. "StarRing2 · RS Common V2 · SPP 支持" or "未识别". */
    public static String describe(String deviceName) {
        Entry e = find(deviceName);
        if (e == null) return "未识别";
        return e.displayName + " · " + e.profile.label + " · " + (e.sppSupport ? "SPP 支持" : "仅 BLE");
    }
}
