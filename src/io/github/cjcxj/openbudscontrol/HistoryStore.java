package io.github.cjcxj.openbudscontrol;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Most recent successful connections first. The live connection is never persisted. */
final class HistoryStore {
    private static final Pattern MAC = Pattern.compile("[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}");
    private static final String UNNAMED = "未命名设备";

    static final class Device {
        final String name, address;
        final DeviceCatalog.Entry model;

        Device(String name, String address) {
            this.name = name;
            this.address = address;
            model = DeviceCatalog.find(name);
        }

        String title(String nickname) {
            if (nickname != null && !nickname.trim().isEmpty()) return nickname.trim();
            return model == null ? name : model.displayName;
        }
    }

    private final List<Device> recent = new ArrayList<>();
    private final Consumer<String> save;
    private String live;

    HistoryStore(String snapshot, Consumer<String> save) {
        this.save = save;
        if (snapshot == null || snapshot.isEmpty()) return;
        Set<String> seen = new HashSet<>();
        for (String line : snapshot.split("\n")) {
            if (line.length() <= 18 || line.charAt(17) != ' ') continue;
            String address = normalize(line.substring(0, 17));
            if (address == null || seen.contains(address)) continue;
            try {
                byte[] bytes = Base64.getDecoder().decode(line.substring(18));
                String name = new String(bytes, StandardCharsets.UTF_8).trim();
                if (name.isEmpty()) continue;
                recent.add(new Device(name, address));
                seen.add(address);
            } catch (IllegalArgumentException ignored) {
                // A damaged name must not hide the other devices.
            }
        }
    }

    List<Device> devices() { return Collections.unmodifiableList(recent); }

    boolean connected(Device device) { return device.address.equals(live); }

    /** True only when a row or its connection indicator needs refreshing. */
    boolean update(String name, String address, boolean connected) {
        if (connected && live != null && live.equals(address) && !recent.isEmpty()
                && recent.get(0).name.equals(name)) return false;
        String next = connected ? normalize(address) : null;
        boolean changed = !Objects.equals(live, next);
        live = next;
        if (next == null) return changed;

        int index = indexOf(next);
        // After confirmed deletion, ignore late reports until the link has changed.
        if (!changed && index < 0) return false;
        String value = name == null ? "" : name.trim();
        if (value.isEmpty() || UNNAMED.equals(value)) {
            value = index < 0 ? UNNAMED : recent.get(index).name;
        }
        if (index == 0 && value.equals(recent.get(0).name)) return changed;
        if (index >= 0) recent.remove(index);
        recent.add(0, new Device(value, next));
        persist();
        return true;
    }

    boolean remove(String address) {
        int index = indexOf(normalize(address));
        if (index < 0) return false;
        recent.remove(index);
        persist();
        return true;
    }

    private int indexOf(String address) {
        for (int i = 0; i < recent.size(); i++) {
            if (recent.get(i).address.equals(address)) return i;
        }
        return -1;
    }

    private static String normalize(String address) {
        if (address == null) return null;
        String value = address.trim();
        return MAC.matcher(value).matches() ? value.toUpperCase(Locale.ROOT) : null;
    }

    private void persist() {
        // One atomic preference value. Names can contain delimiters and newlines.
        StringBuilder snapshot = new StringBuilder();
        for (Device device : recent) {
            snapshot.append(device.address).append(' ')
                    .append(Base64.getEncoder().encodeToString(device.name.getBytes(StandardCharsets.UTF_8)))
                    .append('\n');
        }
        save.accept(snapshot.toString());
    }
}
