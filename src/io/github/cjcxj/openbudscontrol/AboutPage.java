package io.github.cjcxj.openbudscontrol;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Fully local, unofficial "About" page (replaces the removed {@code ServicePage}).
 *
 * <p>Shows the app name from the activity title, the installed version read from
 * {@link android.content.pm.PackageManager}, a self-drawn sound-wave decoration, the
 * non-official disclaimer and local help/licence dialogs. No network access, background work or
 * vendor assets are involved; {@link #close()} therefore only stops pending click handling.
 */
final class AboutPage {
    private static final String FALLBACK_TITLE = "OpenBuds Control";

    private static final String PAIRING_HELP =
            "请按耳机说明书让耳机进入配对模式，然后在「设备」页重新搜索。\n\n" +
            "如果配对超时，请确认耳机仍处于配对模式，并检查手机的蓝牙和附近设备权限。";

    private static final String MIT_LICENSE =
            "MIT License\n\n" +
            "Copyright (c) 2026 OpenBuds Control contributors\n\n" +
            "Permission is hereby granted, free of charge, to any person obtaining a copy\n" +
            "of this software and associated documentation files (the \"Software\"), to deal\n" +
            "in the Software without restriction, including without limitation the rights\n" +
            "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell\n" +
            "copies of the Software, and to permit persons to whom the Software is\n" +
            "furnished to do so, subject to the following conditions:\n\n" +
            "The above copyright notice and this permission notice shall be included in all\n" +
            "copies or substantial portions of the Software.\n\n" +
            "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR\n" +
            "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,\n" +
            "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE\n" +
            "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER\n" +
            "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,\n" +
            "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE\n" +
            "SOFTWARE.";

    private final Activity a;
    private boolean closed;

    AboutPage(Activity a) {
        this.a = a;
    }

    View view() {
        LinearLayout root = Studio.column(a);
        LinearLayout.LayoutParams hero = new LinearLayout.LayoutParams(-1, -2);
        hero.bottomMargin = Studio.dp(a, 14);
        root.addView(hero(), hero);
        Studio.add(root, noticeCard(), 0);
        Studio.add(root, helpCard(), 0);
        return root;
    }

    void close() {
        closed = true;
    }

    // ---- Top gradient card -------------------------------------------------

    private View hero() {
        LinearLayout card = Studio.column(a);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff13245d, 0xff234dac, 0xff5785fb});
        bg.setCornerRadius(Studio.dp(a, 26));
        card.setBackground(bg);
        card.setClipToOutline(true);
        int pad = Studio.dp(a, 20);
        card.setPadding(pad, pad, pad, Studio.dp(a, 16));

        TextView name = Studio.text(a, appTitle(), 23, Color.WHITE, true);
        name.setMaxLines(2);
        card.addView(name);

        TextView tagline = Studio.text(a, "开源 · 纯本地 · 零联网", 12, 0xffd9e9ff, false);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(-2, -2);
        tagLp.topMargin = Studio.dp(a, 4);
        card.addView(tagline, tagLp);

        String version = version();
        TextView badge = Studio.text(a, version == null ? "版本信息不可用" : "当前版本  " + version,
                12, Color.WHITE, true);
        badge.setPadding(Studio.dp(a, 10), Studio.dp(a, 5), Studio.dp(a, 10), Studio.dp(a, 5));
        badge.setBackground(Studio.box(a, 0x2bffffff, 10));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
        badgeLp.topMargin = Studio.dp(a, 10);
        card.addView(badge, badgeLp);

        Wave wave = new Wave(a);
        wave.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams waveLp = new LinearLayout.LayoutParams(-1, Studio.dp(a, 34));
        waveLp.topMargin = Studio.dp(a, 12);
        card.addView(wave, waveLp);
        return card;
    }

    private String appTitle() {
        try {
            CharSequence title = a.getTitle();
            if (title != null && title.toString().trim().length() > 0) return title.toString();
        } catch (Exception ignored) {
            // Fall back to the product name below.
        }
        return FALLBACK_TITLE;
    }

    @SuppressWarnings("deprecation")
    private String version() {
        try {
            PackageInfo info = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            String name = info.versionName;
            if (name == null || name.trim().isEmpty()) return code > 0 ? String.valueOf(code) : null;
            return code > 0 ? name + " (" + code + ")" : name;
        } catch (Exception e) {
            return null;
        }
    }

    // ---- Non-official disclaimer -------------------------------------------

    private LinearLayout noticeCard() {
        LinearLayout card = Studio.card(a, "非官方声明");

        LinearLayout highlight = Studio.column(a);
        highlight.setBackground(Studio.box(a, Studio.PALE, 14));
        int pad = Studio.dp(a, 12);
        highlight.setPadding(pad, pad, pad, pad);
        TextView statement = Studio.text(a,
                "本应用是独立开发的开源第三方蓝牙耳机控制工具，与籁特易耳（Lightyear / ROSESELSA）及任何硬件厂商均无隶属、合作或授权关系，亦未获得其认可或背书。",
                14, Studio.INK, false);
        statement.setLineSpacing(0, 1.18f);
        highlight.addView(statement, new LinearLayout.LayoutParams(-1, -2));
        Studio.add(card, highlight, 10);

        TextView privacy = Studio.text(a,
                "应用完全在本地运行：零联网、不收集、不上传任何用户数据。蓝牙通信仅发生在你的手机与已配对的耳机之间，设置、连接记录与录音只保存在本机。",
                14, Studio.SUB, false);
        privacy.setLineSpacing(0, 1.1f);
        Studio.add(card, privacy, 12);

        TextView art = Studio.text(a,
                "界面中的耳机示意图均为自行绘制的通用矢量图形，仅作示意，不代表厂商产品外观；产品名称仅用于说明兼容设备。如需固件升级等官方服务，请使用厂商官方应用。",
                13, Studio.SUB, false);
        art.setLineSpacing(0, 1.1f);
        Studio.add(card, art, 8);
        return card;
    }

    // ---- Help and licence --------------------------------------------------

    private LinearLayout helpCard() {
        LinearLayout card = Studio.card(a, "帮助与许可");
        Studio.add(card, actionRow("配对帮助", "配对步骤与蓝牙权限提示", () -> show("配对帮助", PAIRING_HELP)), 10);

        View divider = new View(a);
        divider.setBackgroundColor(0x1f7c8aa3);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, Studio.dp(a, 1)));
        line.topMargin = Studio.dp(a, 8);
        line.bottomMargin = Studio.dp(a, 8);
        card.addView(divider, line);

        Studio.add(card, actionRow("开源许可（MIT）", "MIT License 核心文本", () -> show("开源许可（MIT）", MIT_LICENSE)), 0);
        return card;
    }

    private View actionRow(String label, String hint, Runnable click) {
        LinearLayout item = Studio.row(a);
        Studio.surface(item, Studio.BG, 16);
        int pad = Studio.dp(a, 12);
        item.setPadding(Studio.dp(a, 14), pad, Studio.dp(a, 10), pad);
        item.setMinimumHeight(Studio.dp(a, 56));
        item.setFocusable(true);
        item.setContentDescription(Languages.translate(label));

        LinearLayout texts = Studio.column(a);
        texts.addView(Studio.text(a, label, 15, Studio.INK, true));
        if (hint != null && !hint.isEmpty()) {
            TextView sub = Studio.text(a, hint, 12, Studio.SUB, false);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
            subLp.topMargin = Studio.dp(a, 2);
            texts.addView(sub, subLp);
        }
        item.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView arrow = Studio.text(a, "›", 22, Studio.SUB, false);
        arrow.setGravity(Gravity.CENTER);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(arrow, new LinearLayout.LayoutParams(Studio.dp(a, 24), -2));

        item.setOnClickListener(v -> {
            if (!closed) click.run();
        });
        return item;
    }

    private void show(String title, String message) {
        if (closed || a.isFinishing() || a.isDestroyed()) return;
        new Studio.Dialog(a)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---- Self-drawn sound wave ---------------------------------------------

    /** Simple equalizer-style waveform drawn with rounded bars; no bitmap or drawable resource. */
    private static final class Wave extends View {
        private static final float[] LEVELS = {
                0.22f, 0.36f, 0.56f, 0.34f, 0.72f, 0.92f, 0.62f, 0.40f,
                0.58f, 0.86f, 1.00f, 0.72f, 0.44f, 0.30f, 0.52f, 0.78f,
                0.60f, 0.36f, 0.66f, 0.90f, 0.64f, 0.42f, 0.30f, 0.24f
        };
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Wave(Activity a) {
            super(a);
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cell = w / (float) LEVELS.length;
            float bar = Math.max(cell * 0.42f, 1.5f);
            float radius = bar / 2f;
            float cy = h / 2f;
            for (int i = 0; i < LEVELS.length; i++) {
                float level = LEVELS[i];
                float half = Math.max(h * 0.5f * level, radius);
                float cx = cell * (i + 0.5f);
                int alpha = Math.round(0x58 + (0xcc - 0x58) * level);
                paint.setColor(Color.argb(alpha, 255, 255, 255));
                canvas.drawRoundRect(cx - bar / 2f, cy - half, cx + bar / 2f, cy + half,
                        radius, radius, paint);
            }
        }
    }
}
