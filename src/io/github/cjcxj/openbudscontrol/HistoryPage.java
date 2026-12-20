package io.github.cjcxj.openbudscontrol;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static io.github.cjcxj.openbudscontrol.Studio.*;

final class HistoryPage {
    private final Activity a;
    private final BiConsumer<String, String> connect;
    private final Consumer<String> forget;
    private final Runnable scan;
    private final HistoryStore store;
    private final SharedPreferences options;
    private final SharedPreferences.OnSharedPreferenceChangeListener appearance = this::appearanceChanged;
    private LinearLayout rows;
    private boolean expanded;

    HistoryPage(Activity a, BiConsumer<String, String> connect, Consumer<String> forget, Runnable scan) {
        this.a = a;
        this.connect = connect;
        this.forget = forget;
        this.scan = scan;
        options = a.getSharedPreferences("device_options", 0);
        SharedPreferences history = a.getSharedPreferences("device_history", 0);
        store = new HistoryStore(history.getString("recent_v1", ""),
                value -> history.edit().putString("recent_v1", value).apply());
    }

    View view() {
        LinearLayout root = column(a);
        LinearLayout recent = card(a, "最近连接");
        rows = column(a);
        add(recent, rows, 0);
        add(root, recent, 0);
        renderHistory();
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                options.registerOnSharedPreferenceChangeListener(appearance);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                options.unregisterOnSharedPreferenceChangeListener(appearance);
            }
        });
        add(root, gallery(), 0);
        return root;
    }

    void update(String name, String address, boolean connected) {
        if (store.update(name, address, connected) && rows != null) renderHistory();
    }

    private void appearanceChanged(SharedPreferences prefs, String key) {
        for (HistoryStore.Device device : store.devices()) {
            if (key == null || key.equals(device.address + "/nickname")
                    || key.equals(device.address + "/color") || key.equals(device.address + "/colorId")) {
                renderHistory();
                break;
            }
        }
    }

    private int colorIndex(DeviceCatalog.Entry model, String prefix) {
        int count = EarbudArt.colorCount(model);
        return Math.max(0, Math.min(options.getInt(prefix + "color", 0), count - 1));
    }

    private void renderHistory() {
        rows.removeAllViews();
        List<HistoryStore.Device> devices = store.devices();
        int count = devices.size();
        if (count <= 3) expanded = false;
        if (count == 0) {
            add(rows, text(a, "暂无连接记录。成功连接耳机后，可在这里快速重连。", 14, SUB, false), 10);
            return;
        }
        for (int i = 0; i < (expanded ? count : Math.min(3, count)); i++) {
            HistoryStore.Device device = devices.get(i);
            boolean live = store.connected(device);
            String title = device.title(options.getString(device.address + "/nickname", null));
            LinearLayout entry = row(a);
            if (device.model != null) {
                int[] colors = EarbudArt.paletteColors(device.model);
                int index = colorIndex(device.model, device.address + "/");
                View picture = EarbudArt.icon(a, device.model, colors[index]);
                picture.setBackground(box(a, live ? PALE : BG, 16));
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(a, 68), dp(a, 68));
                size.setMarginEnd(dp(a, 12));
                entry.addView(picture, size);
            }
            LinearLayout info = column(a);
            TextView label = text(a, "", 16, INK, true);
            // Preserve a user nickname even if it happens to match a translated UI label.
            label.setText(new SpannableString(title));
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            add(info, label, 0);
            String model = device.model == null ? device.name : device.model.displayName;
            if (!model.equals(title)) add(info, text(a, model, 13, SUB, false), 2);
            add(info, text(a, device.address, 12, SUB, false), 3);
            entry.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            add(rows, entry, 16);

            LinearLayout actions = row(a);
            Button link = button(a, live ? "已连接" : "重新连接", v -> connect.accept(device.name, device.address));
            link.setEnabled(!live);
            cell(actions, link);
            cell(actions, button(a, "删除", v -> confirmDelete(device, title)));
            add(rows, actions, 8);
        }
        if (count > 3) {
            add(rows, button(a, expanded ? "收起" : "查看全部 " + count + " 台设备", v -> {
                expanded = !expanded;
                renderHistory();
            }), 12);
        }
    }

    private void confirmDelete(HistoryStore.Device device, String title) {
        new Studio.Dialog(a).setTitle("删除连接记录？")
                .setMessage(title + "\n" + device.address + "\n\n将清除这台设备的本地昵称和配色。若已连接，还会断开连接。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    if (store.remove(device.address)) {
                        renderHistory();
                        forget.accept(device.address);
                    }
                }).show();
    }

    // Group identical retail names and artwork, retaining both advertised prefixes in the detail view.
    static final class Product {
        static final Product[] ALL = {
                new Product("0D0B0A0B", "入耳式，圆角耳柄上印有手写体 STAR RING。"),
                new Product("8D0F71EA", "半入耳式，带有 STAR JOY 字样和方形充电盒。"),
                new Product("0B0E6331 / 0B0EFA5F", "耳夹式，两端圆润，中间由弧形桥连接。"),
                new Product("525400040001", "入耳式，可通过下方蓝牙名称识别码辨认 2026 款。"),
                new Product("525400020001 / 525400030001", "入耳式，耳柄顶端有同心圆装饰。"),
                new Product("42060201", "入耳式，充电盒正面印有 STAR RING。"),
                new Product("13CC3E4C", "耳挂式，弯曲的耳挂环绕耳廓。"),
                new Product("CACBCACB", "半入耳式，左右耳柄分别标有 L 和 R。"),
                new Product("0A0B0A0B", "头戴式，耳罩外侧印有 LIGHTYEAR。")
        };
        final String prefixes, description;
        final DeviceCatalog.Entry model;

        private Product(String prefixes, String description) {
            this.prefixes = prefixes;
            this.description = description;
            model = DeviceCatalog.find(prefixes.split(" ")[0]);
        }
    }

    private LinearLayout gallery() {
        LinearLayout gallery = card(a, "型号图鉴");
        add(gallery, text(a, "点选型号，离线查看配色和连接方式。", 14, SUB, false), 6);
        LinearLayout line = null;
        for (int i = 0; i < Product.ALL.length; i++) {
            Product product = Product.ALL[i];
            if (i % 3 == 0) {
                line = row(a);
                line.setGravity(Gravity.TOP);
                add(gallery, line, 10);
            }
            LinearLayout tile = column(a);
            surface(tile, BG, 14);
            tile.setPadding(dp(a, 3), dp(a, 4), dp(a, 3), dp(a, 8));
            int[] colors = EarbudArt.paletteColors(product.model);
            View cover = EarbudArt.icon(a, product.model, colors[0]);
            tile.addView(cover, -1, dp(a, 76));
            TextView label = text(a, product.model.displayName, 12, INK, true);
            label.setGravity(Gravity.CENTER);
            label.setMinLines(3);
            add(tile, label, 0);
            tile.setOnClickListener(v -> details(product));
            cell(line, tile);
        }
        add(gallery, primary(a, "搜索设备", v -> scan.run()), 16);
        return gallery;
    }

    private void details(Product product) {
        ScrollView scroll = new ScrollView(a);
        LinearLayout content = column(a);
        scroll.addView(content);
        int p = dp(a, 18);
        content.setPadding(p, p, p, p);
        LinearLayout preview = column(a);
        GradientDrawable backdrop = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff192959, 0xff6389f4});
        backdrop.setCornerRadius(dp(a, 18));
        preview.setBackground(backdrop);
        add(content, preview, 0);
        LinearLayout colors = column(a);
        add(content, colors, 4);
        showPalette(preview, colors, product.model);
        add(content, text(a, product.description, 15, INK, false), 14);
        String transport = product.model.sppSupport ? "低功耗蓝牙（BLE）或经典蓝牙串口（SPP）" : "低功耗蓝牙（BLE）";
        add(content, text(a, "应用通过" + transport + "控制耳机，使用 " + product.model.profile.label + " 协议。", 14, SUB, false), 8);
        add(content, text(a, "蓝牙名称识别码  " + product.prefixes, 13, SUB, false), 8);
        new Studio.Dialog(a).setTitle(product.model.displayName).setView(scroll)
                .setNegativeButton("关闭", null).setPositiveButton("搜索设备", (d, which) -> scan.run()).show();
    }

    private void showPalette(LinearLayout preview, LinearLayout rows, DeviceCatalog.Entry model) {
        int[] palette = EarbudArt.paletteColors(model);
        String[] names = EarbudArt.paletteNames(model);
        int count = Math.min(palette.length, names.length);
        rows.removeAllViews();
        Button[] choices = new Button[count];
        LinearLayout line = null;
        for (int i = 0; i < count; i++) {
            if (i % 3 == 0) {
                line = row(a);
                add(rows, line, 6);
            }
            int index = i;
            choices[i] = button(a, names[i], v -> {
                if (v.isSelected()) return;
                for (Button choice : choices) {
                    choice.setSelected(choice == v);
                    surface(choice, choice == v ? PRIMARY : PALE, 14);
                    choice.setTextColor(choice == v ? 0xffffffff : BLUE);
                }
                showArt(preview, model, index);
            });
            cell(line, choices[i]);
        }
        if (count > 0) choices[0].callOnClick();
        rows.setVisibility(count > 1 ? View.VISIBLE : View.GONE);
    }

    private void showArt(LinearLayout preview, DeviceCatalog.Entry model, int index) {
        preview.removeAllViews();
        int[] palette = EarbudArt.paletteColors(model);
        int safe = Math.max(0, Math.min(index, palette.length - 1));
        preview.addView(EarbudArt.icon(a, model, palette[safe]),
                new LinearLayout.LayoutParams(-1, dp(a, 174)));
    }
}
