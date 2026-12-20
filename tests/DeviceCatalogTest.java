import io.github.cjcxj.openbudscontrol.DeviceCatalog;
import io.github.cjcxj.openbudscontrol.ProtocolCodec;

import java.util.Locale;
import java.util.UUID;

/**
 * Standalone checks for DeviceCatalog (no Android, no test framework).
 *
 * Compile and run from the project root (OpenBuds Control):
 *   javac --release 11 -d tests/out-devicecatalog \
 *       src/io/github/cjcxj/openbudscontrol/ProtocolCodec.java \
 *       src/io/github/cjcxj/openbudscontrol/DeviceCatalog.java \
 *       tests/DeviceCatalogTest.java
 *   java -cp tests/out-devicecatalog DeviceCatalogTest
 */
public final class DeviceCatalogTest {

    private static final String SPP_UUID = "0cf12d31-fac3-4553-bd80-d6832e7b3931";

    private static final String RS_SERVICE = "000000fe-0000-1000-8000-00805f9b34fb";
    private static final String RS_WRITE = "000000f1-0000-1000-8000-00805f9b34fb";
    private static final String RS_NOTIFY = "000000f2-0000-1000-8000-00805f9b34fb";

    private static final String F8_SERVICE = "0000fdb3-0000-1000-8000-00805f9b34fb";
    private static final String F8_WRITE = "0000ff16-0000-1000-8000-00805f9b34fb";
    private static final String F8_NOTIFY = "0000ff17-0000-1000-8000-00805f9b34fb";

    private static final String ZT_SERVICE = "011bf5da-0000-1000-8000-00805f9b34fb";
    private static final String ZT_WRITE = "00007777-0000-1000-8000-00805f9b34fb";
    private static final String ZT_NOTIFY = "00008888-0000-1000-8000-00805f9b34fb";

    private static int checks;

    private DeviceCatalogTest() {
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError("FAIL: " + message);
    }

    private static void checkEquals(Object expected, Object actual, String message) {
        checks++;
        boolean ok = (expected == null) ? (actual == null) : expected.equals(actual);
        if (!ok) {
            throw new AssertionError("FAIL: " + message + " expected=[" + expected + "] actual=[" + actual + "]");
        }
    }

    private static void checkUuid(String value, String label) {
        check(value != null, label + " must not be null");
        if (value == null) return;
        UUID parsed = UUID.fromString(value);
        checkEquals(value.toLowerCase(Locale.ROOT), parsed.toString(),
                label + " round-trips through UUID.fromString");
    }

    private static DeviceCatalog.Entry checkEntry(String name, String model, String displayName,
                                                  ProtocolCodec.Profile profile, boolean sppSupport,
                                                  String service, String write, String notify) {
        DeviceCatalog.Entry e = DeviceCatalog.find(name);
        check(e != null, "find(\"" + name + "\") must return an entry");
        if (e == null) return null;

        checkEquals(model, e.model, name + " model");
        checkEquals(displayName, e.displayName, name + " displayName");
        checkEquals(profile, e.profile, name + " profile");
        checkEquals(sppSupport, e.sppSupport, name + " sppSupport");
        checkEquals(service, e.bleServiceUuid, name + " bleServiceUuid");
        checkEquals(write, e.bleWriteUuid, name + " bleWriteUuid");
        checkEquals(notify, e.bleNotifyUuid, name + " bleNotifyUuid");
        if (sppSupport) {
            checkEquals(SPP_UUID, e.sppUuid, name + " sppUuid");
        } else {
            check(e.sppUuid == null, name + " sppUuid must be null when SPP is unsupported");
        }
        checkEquals(profile, DeviceCatalog.detectProfile(name), name + " detectProfile");
        checkUuid(e.bleServiceUuid, name + " bleServiceUuid");
        checkUuid(e.bleWriteUuid, name + " bleWriteUuid");
        checkUuid(e.bleNotifyUuid, name + " bleNotifyUuid");
        if (e.sppUuid != null) checkUuid(e.sppUuid, name + " sppUuid");
        return e;
    }

    public static void main(String[] args) {
        ProtocolCodec.Profile F8 = ProtocolCodec.Profile.F8;
        ProtocolCodec.Profile RS = ProtocolCodec.Profile.RS;
        ProtocolCodec.Profile RSV2 = ProtocolCodec.Profile.RSV2;
        ProtocolCodec.Profile ZT = ProtocolCodec.Profile.ZT;

        // ---- Real phone name: "LIGHTYEAR StarRing 2" must hit StarRing2 (RSV2), not Star Ring (F8).
        DeviceCatalog.Entry real = checkEntry("LIGHTYEAR StarRing 2", "ring_2", "StarRing2",
                RSV2, true, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        check(real != null && real.profile != F8, "StarRing 2 must not be classified as F8");
        checkEntry("StarRing2", "ring_2", "StarRing2", RSV2, true, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("StarRing 2", "ring_2", "StarRing2", RSV2, true, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("LEITEYRE StarRing 2", "ring_2", "StarRing2", RSV2, true, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("LIGHTYEAR StarRing2", "ring_2", "StarRing2", RSV2, true, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEquals("StarRing2 · RS Common V2 · SPP 支持",
                DeviceCatalog.describe("LIGHTYEAR StarRing 2"), "describe(LIGHTYEAR StarRing 2)");
        check(DeviceCatalog.find("LIGHTYEAR StarRing 2") == DeviceCatalog.find("StarRing2"),
                "brand prefix and spacing must not change the matched entry");

        // ---- Star Ring (F8, BLE only).
        checkEntry("Star Ring", "ring", "Star Ring", F8, false, F8_SERVICE, F8_WRITE, F8_NOTIFY);
        checkEntry("LIGHTYEAR Star Ring", "ring", "Star Ring", F8, false, F8_SERVICE, F8_WRITE, F8_NOTIFY);
        checkEquals("Star Ring · F8 · 仅 BLE", DeviceCatalog.describe("Star Ring"), "describe(Star Ring)");

        // ---- ZT family.
        checkEntry("StarRing Ultra", "ringUltra", "StarRing Ultra", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);
        checkEntry("StarRing Ultra 2026", "ring_ultra_2026", "StarRing Ultra 2026", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);
        checkEntry("LIGHTYEAR StarRing Ultra 2026", "ring_ultra_2026", "StarRing Ultra 2026", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);
        checkEntry("LEITEYRE StarRing Ultra", "ringUltra", "StarRing Ultra", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);

        // ---- RS Common family (BLE only, 00fe/00f1/00f2).
        checkEntry("Star Amber", "amber", "Star Amber", RS, false, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("Star Joy", "joy", "Star Joy", RS, false, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("Star Era", "era", "Star Era", RS, false, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("LIGHTYEAR Star Amber", "amber", "Star Amber", RS, false, RS_SERVICE, RS_WRITE, RS_NOTIFY);

        // ---- RS Common V2 family (SPP + BLE, 00fe/00f1/00f2).
        checkEntry("StarJoy Ultra", "joy_ultra", "StarJoy Ultra", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("LIGHTYEAR StarJoy Ultra", "joy_ultra", "StarJoy Ultra", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("LEITEYRE Stars", "stars", "LEITEYRE Stars", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEquals("StarJoy Ultra · RS Common V2 · SPP 支持",
                DeviceCatalog.describe("StarJoy Ultra"), "describe(StarJoy Ultra)");

        // ---- Hex identifier fallbacks (first 12/8/6 chars, as in the original app).
        checkEntry("42060201", "ring", "Star Ring", F8, false, F8_SERVICE, F8_WRITE, F8_NOTIFY);
        checkEntry("13cc3e4c", "amber", "Star Amber", RS, false, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("cacbcacb", "joy", "Star Joy", RS, false, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("0a0b0a0b", "era", "Star Era", RS, false, RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("525400020001", "ringUltra", "StarRing Ultra", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);
        checkEntry("525400030001", "ringUltra_2", "StarRing Ultra", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);
        checkEntry("525400040001", "ring_ultra_2026", "StarRing Ultra 2026", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);
        checkEntry("0d0b0a0b", "ring_2", "StarRing2", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("0D0B0A0B", "ring_2", "StarRing2", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("8d0f71ea", "joy_ultra", "StarJoy Ultra", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("0b0e6331", "stars", "LEITEYRE Stars", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("0b0efa5f", "stars_costdown", "LEITEYRE Stars", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        // Advertised names that carry the identifier as a prefix.
        checkEntry("0d0b0a0b LIGHTYEAR", "ring_2", "StarRing2", RSV2, true,
                RS_SERVICE, RS_WRITE, RS_NOTIFY);
        checkEntry("525400030001-ring", "ringUltra_2", "StarRing Ultra", ZT, true,
                ZT_SERVICE, ZT_WRITE, ZT_NOTIFY);

        // ---- Unknown / null inputs.
        check(DeviceCatalog.find("unknown-device-xyz") == null, "unknown name -> null");
        check(DeviceCatalog.find("") == null, "empty name -> null");
        check(DeviceCatalog.find(null) == null, "null name -> null");
        check(DeviceCatalog.detectProfile("unknown-device-xyz") == null, "unknown profile -> null");
        check(DeviceCatalog.detectProfile(null) == null, "null profile -> null");
        checkEquals("未识别", DeviceCatalog.describe("unknown-device-xyz"), "describe(unknown)");
        checkEquals("未识别", DeviceCatalog.describe(null), "describe(null)");
        check(DeviceCatalog.find("   ---   ") == null, "punctuation-only name -> null");

        // ---- Every entry's UUID fields parse and agree with ProtocolCodec's model table.
        String[] hexIds = {
                "42060201", "13cc3e4c", "cacbcacb", "0a0b0a0b",
                "525400020001", "525400030001", "525400040001",
                "0d0b0a0b", "8d0f71ea", "0b0e6331", "0b0efa5f"
        };
        for (String id : hexIds) {
            DeviceCatalog.Entry e = DeviceCatalog.find(id);
            check(e != null, "entry for hex id " + id);
            if (e == null) continue;
            checkUuid(e.bleServiceUuid, id + ".bleServiceUuid");
            checkUuid(e.bleWriteUuid, id + ".bleWriteUuid");
            checkUuid(e.bleNotifyUuid, id + ".bleNotifyUuid");
            if (e.sppSupport) {
                checkUuid(e.sppUuid, id + ".sppUuid");
            } else {
                check(e.sppUuid == null, id + ".sppUuid null");
            }
            checkEquals(e.profile, ProtocolCodec.detect(id), id + " profile matches ProtocolCodec.detect");
            checkEquals(ProtocolCodec.describeModel(id),
                    e.model + " · " + e.profile.label,
                    id + " model/profile matches ProtocolCodec.describeModel");
        }

        // ---- All human-readable display names resolve to a known model too.
        String[] displayNames = {
                "Star Ring", "Star Amber", "Star Joy", "Star Era",
                "StarRing Ultra", "StarRing Ultra 2026", "StarRing2",
                "StarJoy Ultra", "LEITEYRE Stars"
        };
        for (String name : displayNames) {
            check(DeviceCatalog.find(name) != null, "display name resolves: " + name);
            check(DeviceCatalog.detectProfile(name) != null, "display name profile: " + name);
        }

        System.out.println("DeviceCatalogTest: " + checks + " checks, ALL PASSED");
    }
}
