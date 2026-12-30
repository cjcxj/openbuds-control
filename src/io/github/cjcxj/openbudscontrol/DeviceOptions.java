package io.github.cjcxj.openbudscontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.EnumMap;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

import static io.github.cjcxj.openbudscontrol.ExtraCommands.Option;
import static io.github.cjcxj.openbudscontrol.Studio.*;

/** Device settings hosted in the device tab's own scroll container. */
final class DeviceOptions {
    private static final int TITLE = 0xff142338, DETAIL = 0xff586980, ACCENT = 0xff215ae4;
    private static final String[] GESTURES = {"单击", "双击", "三击", "长按"};
    private static final String[] MODES = {"正常", "通透", "抗风噪", "主动降噪"};
    private final Activity a;
    private final BiConsumer<byte[], String> send;
    private final SharedPreferences prefs;
    private final LinearLayout root;
    private final EnumMap<Option, TextView> options = new EnumMap<>(Option.class);
    private final Button[] touchButtons = new Button[8], tapButtons = new Button[8];
    private ExtraCommands commands;
    private String name;
    private AlertDialog dialog;
    private LinearLayout tapCard, settings;
    private TextView touchHint, cycle, dual, nickname, palette, previewName;
    private View preview;
    private EarbudArt.ArtView previewIcon;
    private String storageKey;
    Runnable onAppearanceChanged;

    DeviceOptions(Activity a, BiConsumer<byte[], String> send) {
        this.a = a;
        this.send = send;
        prefs = a.getSharedPreferences("device_options", Context.MODE_PRIVATE);
        root = column(a);
        update(null, null, null, null);
    }

    View view() { return root; }

    void update(ProtocolCodec codec, ProtocolParser.State state, String name, String address) {
        if (commands == null || commands.codec != codec || !Objects.equals(this.name, name) || !Objects.equals(storageKey,address+"/")) {
            if (dialog != null) dialog.dismiss();
            this.name = name;
            storageKey=address+"/";
            commands = new ExtraCommands(codec, name);
            build();
        }
        if (commands.device == null || state == null) return;
        if (commands.update(state)) showValues();
        display(touchHint, Boolean.FALSE.equals(state.touch)
                ? "触控已关闭，可在设备页开启。" : "点选左耳或右耳的手势来更改功能。");
        if (dual != null) display(dual, state.dual == null ? "未回报" : state.dual ? "已开启" : "已关闭");
    }

    void message(int type, byte[] value) {
        if (commands.message(type, value)) showValues();
    }

    private void build() {
        root.removeAllViews();
        options.clear();
        cycle = dual = palette = null;
        if (commands.device == null) {
            LinearLayout info = group("触控与个性化");
            add(info, text(a, commands.codec == null ? "连接耳机后，可在这里设置左右耳手势、提示音和显示偏好。"
                    : "当前设备名称与协议无法匹配，请在设备页核对型号和协议后重新连接。", 14, DETAIL, false), 10);
            return;
        }

        LinearLayout gestures = group("触控映射");
        touchHint = text(a, "点选左耳或右耳的手势来更改功能。", 13, DETAIL, false);
        add(gestures, touchHint, 6);
        gestureRows(gestures, false);
        if (commands.hasCycle) cycle = rowValue(gestures, "降噪触控轮换", this::chooseCycle);
        if (commands.codec.profile() == ProtocolCodec.Profile.RSV2 || commands.codec.profile() == ProtocolCodec.Profile.RS) {
            add(gestures, button(a, "重新读取耳机设置", v -> transmit(commands.codec.getInfo(), "读取耳机设置")), 12);
        } else if (commands.codec.profile() == ProtocolCodec.Profile.ZT) {
            add(gestures, button(a, "重新读取耳机设置", v -> transmitAll(commands.codec.initQueries(), "读取耳机设置")), 12);
        } else {
            add(gestures, button(a,"重新读取耳机设置",v->transmit(ProtocolCodec.hex("02 27 01 00 01 05"),"读取按键映射")),12);
        }
        tapCard = group("轻拍映射");
        gestureRows(tapCard, true);
        settings = group("耳机偏好");
        for (Option option : Option.values()) {
            TextView value = rowValue(settings, option.title, () -> chooseSetting(option));
            options.put(option, value);
        }
        // Era and Star Ring multiplex the audio mode and multipoint connection.
        if (commands.codec.supportsDual()) dual = rowValue(settings, "双设备连接状态", null);
        buildAppearance();
        showValues();
    }

    private LinearLayout group(String title) {
        LinearLayout group = card(a, title);
        add(root, group, 0);
        return group;
    }

    private void gestureRows(LinearLayout group, boolean tap) {
        LinearLayout header = row(a);
        header.addView(new View(a), dp(a, 46), 1);
        for (String side : new String[]{"左耳", "右耳"}) {
            TextView title = text(a, side, 14, DETAIL, true);
            title.setGravity(Gravity.CENTER);
            cell(header, title);
        }
        add(group, header, 14);
        for (int i = tap ? 1 : 0; i < (tap ? 3 : commands.gestures); i++) {
            LinearLayout line = row(a);
            line.addView(text(a, GESTURES[i], 14, TITLE, false), dp(a, 46), -2);
            for (int side = 0; side < 2; side++) {
                int slot = side * 4 + i;
                Button control = button(a, "未回报", v -> chooseAction(tap, slot));
                control.setMinimumHeight(dp(a, 48));
                (tap ? tapButtons : touchButtons)[slot] = control;
                cell(line, control);
            }
            add(group, line, 8);
        }
    }

    private TextView rowValue(LinearLayout parent, String label, Runnable click) {
        LinearLayout line = row(a);
        line.setMinimumHeight(dp(a, 50));
        TextView title = text(a, label, 15, TITLE, false);
        line.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView value = text(a, "未回报", 14, click == null ? DETAIL : ACCENT, false);
        value.setGravity(Gravity.END);
        value.setMaxLines(2);
        value.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(value, new LinearLayout.LayoutParams(0, -2, 1.2f));
        if (click != null) {
            TextView arrow = text(a, "›", 22, DETAIL, false);
            arrow.setPadding(dp(a, 8), 0, 0, 0);
            line.addView(arrow);
            line.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20215ae4), null,
                    new android.graphics.drawable.ColorDrawable(0xffffffff)));
            line.setFocusable(true);
            line.setOnClickListener(v -> click.run());
        }
        add(parent, line, 5);
        return value;
    }

    private static void display(TextView view, String value) {
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    private static String gesture(boolean tap, int slot) {
        return (slot < 4 ? "左耳" : "右耳") + (tap ? "轻拍 · " : "") + GESTURES[slot % 4];
    }

    private void showValues() {
        for (int i = 0; i < 8; i++) {
            if (i % 4 < commands.gestures) showMapping(false, i);
            if (commands.hasTapKeys() && tapButtons[i] != null) showMapping(true, i);
        }
        tapCard.setVisibility(commands.hasTapKeys() ? View.VISIBLE : View.GONE);
        boolean visible = dual != null;
        for (Option option : Option.values()) {
            TextView field = options.get(option);
            boolean supported = commands.supports(option);
            ((View) field.getParent()).setVisibility(supported ? View.VISIBLE : View.GONE);
            if (!supported) continue;
            visible = true;
            int current = commands.value(option);
            display(field, current < 0 ? "未回报" : option == Option.MULTI_AUDIO && current == 0 ? "关闭" : option.labels[current]);
        }
        settings.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (cycle != null) {
            int mask = commands.cycle();
            StringBuilder label = new StringBuilder();
            if (mask < 0) label.append("未回报");
            else if (mask == 0) label.append("未选择");
            else for (int i = 0; i < 4; i++) if ((mask & (1 << i)) != 0) {
                if (label.length() > 0) label.append("、");
                label.append(MODES[i]);
            }
            display(cycle, label.toString());
        }
    }

    private void showMapping(boolean tap, int slot) {
        int code = commands.mapping(tap, slot);
        String value = commands.action(code);
        if (value == null) value = code < 0 ? "未回报" : "未知动作 " + code;
        Button control = (tap ? tapButtons : touchButtons)[slot];
        if (!TextUtils.equals(control.getText(), value) || control.getContentDescription() == null) {
            control.setText(value);
            control.setContentDescription(gesture(tap, slot) + "，" + value);
        }
    }

    private void chooseAction(boolean tap, int slot) {
        int[] codes = commands.actionCodes();
        String[] labels = new String[codes.length];
        int selected = -1;
        for (int i = 0; i < codes.length; i++) {
            labels[i] = commands.action(codes[i]);
            if (codes[i] == commands.mapping(tap, slot)) selected = i;
        }
        String title = gesture(tap, slot);
        choose(title, labels, selected, i -> transmit(commands.map(tap, slot, codes[i]), title + " · " + labels[i]));
    }

    private void chooseSetting(Option option) {
        if (option == Option.MULTI_AUDIO) {
            show(new Studio.Dialog(a).setTitle(option.title)
                    .setMessage("开启会切换耳机的音频连接模式，关闭会切回 AAC / SBC。")
                    .setPositiveButton("开启", (d, i) -> transmit(commands.set(option, 1), "开启多设备连接"))
                    .setNeutralButton("关闭", (d, i) -> transmit(commands.set(option, 0), "关闭多设备连接")));
            return;
        }
        int first = commands.first(option);
        String[] labels = java.util.Arrays.copyOfRange(option.labels, first, option.labels.length);
        choose(option.title, labels, Math.max(-1, commands.value(option) - first),
                i -> {
                    int choice = i + first;
                    transmit(commands.set(option, choice), option.title + " · " + labels[i]);
                    if (option == Option.LANGUAGE && commands.codec.profile() == ProtocolCodec.Profile.ZT) {
                        commands.remember(option, choice);
                        showValues();
                    }
                });
    }

    private void chooseCycle() {
        boolean[] selected = new boolean[4];
        int mask = commands.cycle();
        for (int i = 0; i < 4; i++) selected[i] = mask >= 0 && (mask & (1 << i)) != 0;
        AlertDialog box = show(new Studio.Dialog(a).setTitle("降噪触控轮换 · 至少选两项")
                .setMultiChoiceItems(MODES, selected, (d, which, checked) -> selected[which] = checked)
                .setPositiveButton("应用", null));
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int result = 0;
            for (int i = 0; i < 4; i++) if (selected[i]) result |= 1 << i;
            if (Integer.bitCount(result) < 2) {
                toast("请至少选择两种轮换模式");
                return;
            }
            transmit(commands.setCycle(result), "设置降噪触控轮换");
            box.dismiss();
        });
    }

    private AlertDialog show(AlertDialog.Builder builder) {
        AlertDialog box = builder.setNegativeButton("取消", null).create();
        dialog = box;
        box.setOnDismissListener(d -> { if (dialog == box) dialog = null; });
        box.show();
        return box;
    }

    private void choose(String title, String[] choices, int selected, IntConsumer onChoice) {
        ExtraCommands session = commands;
        show(new Studio.Dialog(a).setTitle(title).setSingleChoiceItems(choices, selected, (d, i) -> {
            d.dismiss();
            if (commands == session) onChoice.accept(i);
        }));
    }

    private void transmit(byte[] frame, String description) {
        if (frame == null) {
            toast("当前耳机不支持此设置，请检查连接后重试");
            return;
        }
        try {
            send.accept(frame, description);
            toast(description + "，请以耳机反馈为准");
        } catch (RuntimeException e) {
            toast("发送失败，请检查连接后重试");
        }
    }

    private void transmitAll(java.util.List<byte[]> frames, String description) {
        int sent = 0;
        try {
            for (byte[] frame : frames) {
                if (frame == null) continue;
                send.accept(frame, description);
                sent++;
            }
        } catch (RuntimeException e) {
            toast("发送失败，请检查连接后重试");
            return;
        }
        if (sent == 0) {
            toast("当前耳机不支持此设置，请检查连接后重试");
        } else {
            toast(description + "，请以耳机反馈为准");
        }
    }

    private void toast(String message) { Toast.makeText(a, Languages.translate(message), Toast.LENGTH_SHORT).show(); }

    private int appearanceColor(DeviceCatalog.Entry device) {
        int count = EarbudArt.colorCount(device);
        return Math.max(0, Math.min(prefs.getInt(storageKey + "color", 0), count - 1));
    }

    private void buildAppearance() {
        LinearLayout card = group("个性化显示");
        LinearLayout banner = row(a);
        preview = banner;
        int p = dp(a, 15);
        banner.setPadding(p, p, p, p);
        previewName = text(a, "", 18, 0xffffffff, true);
        previewName.setMaxLines(2);
        previewName.setEllipsize(TextUtils.TruncateAt.END);
        banner.addView(previewName, new LinearLayout.LayoutParams(0, -2, 1));
        int[] colors = EarbudArt.paletteColors(commands.device);
        previewIcon = (EarbudArt.ArtView) EarbudArt.icon(a, commands.device, colors[0]);
        banner.addView(previewIcon, dp(a, 88), dp(a, 68));
        add(card, banner, 12);
        nickname = rowValue(card, "耳机昵称", this::editName);
        palette = rowValue(card, "配色方案", () -> {
            DeviceCatalog.Entry device = commands.device;
            if (device == null) return;
            String[] names = EarbudArt.paletteNames(device);
            choose("配色方案", names, appearanceColor(device), i -> {
                prefs.edit().putInt(storageKey + "color", i).apply();
                showAppearance();
            });
        });
        add(card, text(a, "昵称和配色会同步显示在设备首页，仅保存在本机。", 13, DETAIL, false), 6);
        showAppearance();
    }

    void showAppearance() {
        if (commands.device == null) return;
        String title = prefs.getString(storageKey + "nickname", commands.device.displayName);
        nickname.setText(new android.text.SpannableString(title));
        previewName.setText(new android.text.SpannableString(title));
        DeviceCatalog.Entry device = commands.device;
        int[] colors = EarbudArt.paletteColors(device);
        String[] names = EarbudArt.paletteNames(device);
        int index = appearanceColor(device);
        if (previewIcon != null) previewIcon.setTint(colors[index]);
        if (palette != null) {
            ((View) palette.getParent()).setVisibility(colors.length > 1 ? View.VISIBLE : View.GONE);
            display(palette, names[index]);
        }
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff192959, colors[index]});
        background.setCornerRadius(dp(a, 16));
        preview.setBackground(background);
        if (onAppearanceChanged != null) onAppearanceChanged.run();
    }

    private void editName() {
        EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        input.setHint(commands.device.displayName);
        input.setText(prefs.getString(storageKey + "nickname", ""));
        input.setSelection(input.length());
        LinearLayout inset = column(a);
        int p = dp(a, 20);
        inset.setPadding(p, p, p, 0);
        add(inset, input, 0);
        show(new Studio.Dialog(a).setTitle("耳机昵称").setView(inset)
                .setPositiveButton("保存", (d, i) -> {
                    String value = input.getText().toString().trim();
                    prefs.edit().putString(storageKey + "nickname", value.isEmpty() ? null : value).apply();
                    showAppearance();
                })
                .setNeutralButton("恢复默认", (d, i) -> {
                    prefs.edit().remove(storageKey + "nickname").apply();
                    showAppearance();
                }));
    }

}
