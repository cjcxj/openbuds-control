package io.github.cjcxj.openbudscontrol;

import io.github.cjcxj.openbudscontrol.HistoryPage.Product;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class HistoryTest {
    private static final String A = "AA:BB:CC:DD:EE:01";
    private static final String B = "AA:BB:CC:DD:EE:02";
    private static int checks;

    private static void check(boolean ok, String description) {
        checks++;
        if (!ok) throw new AssertionError(description);
    }

    private static void connections() {
        List<String> writes = new ArrayList<>();
        HistoryStore store = new HistoryStore(null, writes::add);
        check(!store.update("Star Ring", A, false), "selection alone cannot create history");
        for (String invalid : new String[]{null, "", " ", "AA:00", "ZZ:00:11:22:33:44", A + "0"}) {
            check(!store.update("Star Ring", invalid, true), "invalid address " + invalid);
        }
        check(store.devices().isEmpty() && writes.isEmpty(), "no placeholder rows or writes");
        check(store.update("LIGHTYEAR StarRing 2", " aa:bb:cc:dd:ee:01 ", true), "first connection");
        HistoryStore.Device first = store.devices().get(0);
        check(store.connected(first) && A.equals(first.address), "canonical address and active state");
        check("StarRing2".equals(first.title(" ")) && "通勤".equals(first.title(" 通勤 ")), "nickname display");
        check("LIGHTYEAR StarRing 2".equals(first.name), "connect receives original name");
        for (int i = 0; i < 1000; i++) {
            if (store.update(first.name, A, true)) throw new AssertionError("repaint on duplicate " + i);
        }
        check(!store.update(null, A, true) && !store.update("未命名设备", A, true), "retain known name");
        check(store.update(null, null, false) && !store.connected(first), "disconnect refreshes status");
        check(!store.update("Star Joy", B, false) && writes.size() == 1, "no write on selection or disconnect");
        check(store.update(first.name, A, true) && writes.size() == 1, "reconnect refreshes status only");
        check(store.update(first.name, B, true) && !store.connected(first), "same model, different addresses");
        check(store.devices().size() == 2 && B.equals(store.devices().get(0).address), "recent first");
        check(store.update(first.name, A, true) && A.equals(store.devices().get(0).address), "reorder on success");
        check(store.update("Star Amber", A, true) && store.devices().size() == 2, "rename without duplication");
        check(!store.remove(null) && !store.remove("00:11:22:33:44:55"), "ignore missing record");
        check(store.remove("aa:bb:cc:dd:ee:01") && !store.remove(A), "delete exactly once");
        check(!store.update("Star Amber", A, true) && store.devices().size() == 1, "late event after deletion");
        check(store.update(null, null, false) && store.update("Star Amber", A, true), "new session after deletion");
        check(store.remove(B) && store.connected(store.devices().get(0)), "deleting another device keeps live row");
        check(store.remove(A) && writes.get(writes.size() - 1).isEmpty(), "persist empty history");
    }

    private static void persistence() {
        List<String> writes = new ArrayList<>();
        HistoryStore store = new HistoryStore("", writes::add);
        String name = "耳机 / 工作\n" + B + " dGVzdA==\t|";
        store.update(name, A, true);
        store.update(null, B, true);
        String valid = writes.get(1);
        String damaged = "truncated\n" + A + " !!!\nXX:11:22:33:44:55 dGVzdA==\n" + valid + writes.get(0);
        HistoryStore restored = new HistoryStore(damaged, writes::add);
        check(restored.devices().size() == 2 && writes.size() == 2, "skip corrupted or duplicate rows without writes");
        HistoryStore.Device newest = restored.devices().get(0);
        check(B.equals(newest.address) && !restored.connected(newest), "order survives restart, live state does not");
        check("未命名设备".equals(newest.title(null)), "fallback for unknown name");
        check(name.equals(restored.devices().get(1).name), "UTF-8, line breaks and delimiters round trip");
        check(restored.remove(B) && writes.get(2).equals(writes.get(0)), "deletion survives reload");
    }

    private static void gallery() {
        Set<String> titles = new HashSet<>();
        Set<String> variants = new HashSet<>();
        for (Product product : Product.ALL) {
            check(product.model != null, "gallery entry maps to catalog " + product.prefixes);
            check(titles.add(product.model.displayName), "unique gallery entry " + product.model.displayName);
            for (String prefix : product.prefixes.split(" / ")) {
                DeviceCatalog.Entry entry = DeviceCatalog.find(prefix);
                check(entry != null && entry.displayName.equals(product.model.displayName)
                        && entry.profile == product.model.profile && entry.sppSupport == product.model.sppSupport,
                        "model description for " + prefix);
                check(variants.add(entry.model), "duplicate variant " + prefix);
            }
        }
        check(titles.size() == 9 && variants.size() == 11,
                "all gallery products covered " + titles.size() + " / " + variants.size());
    }

    public static void main(String[] args) {
        connections();
        persistence();
        gallery();
        System.out.println("HistoryTest passed: " + checks + " checks, 1000 repeated updates, 9 products / 11 variants");
    }
}
