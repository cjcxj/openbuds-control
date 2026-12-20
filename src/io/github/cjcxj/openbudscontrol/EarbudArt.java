package io.github.cjcxj.openbudscontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/**
 * Self-drawn, fully offline generic earbud / headphone illustrations and local color palettes.
 *
 * <p>Replaces the removed vendor artwork: nothing here loads bitmaps, drawable resources or
 * contacts the network. Each catalog model is mapped to one of five generic silhouettes (in-ear,
 * semi-in-ear, clip-on, ear-hook, over-ear) and painted with plain {@link Canvas} primitives so
 * the glyph stays crisp at thumbnail and hero sizes and works on indigo gradients as well as on
 * light or dark cards.
 */
final class EarbudArt {
    private EarbudArt() {}

    /** Generic physical form used for a model. */
    enum Form { IN_EAR, SEMI_IN_EAR, CLIP, EAR_HOOK, OVER_EAR }

    // Local palette dot colors, tuned to stay readable on both white and dark cards.
    private static final int MIDNIGHT = 0xff1c2740;     // 午夜色
    private static final int SILVER = 0xffa8b8cc;       // 冰川银
    private static final int TEAL = 0xff1f9d8f;         // 青绿色
    private static final int DUSK_GRAY = 0xff6c7585;    // 秋暮灰
    private static final int NIGHT_BLACK = 0xff22262f;  // 夏夜黑
    private static final int SPRING_PINK = 0xffde829c;  // 春岚粉
    private static final int SPACE_GRAY = 0xff5b6472;   // 太空灰
    private static final int LAKE_GREEN = 0xff3b9a72;   // 湖溪绿
    private static final int DUSK_PINK = 0xffc97392;    // 暮月粉
    private static final int LIGHT_BLUE = 0xff5f9fd8;   // 浅蓝色
    private static final int CARBON_BLACK = 0xff2a2d33; // 炭黑
    private static final int BUD_GRAY = 0xff8e9a84;     // 芽灰
    private static final int SOFT_BLUE = 0xff6a8fd0;    // 柔蓝
    private static final int MOON_BLACK = 0xff1b2233;   // 皓月黑
    private static final int GLACIER_BLUE = 0xff4a8bd4; // 冰川蓝

    private static final int[] DEFAULT_COLORS = {MIDNIGHT, SILVER, TEAL};
    private static final String[] DEFAULT_NAMES = {"午夜色", "冰川银", "青绿色"};

    /**
     * Returns a monochrome / primary-tinted generic illustration for the entry's silhouette.
     * The returned view is self-drawn, has a 64dp minimum size and scales uniformly inside any
     * assigned bounds. Unknown or null entries fall back to the in-ear silhouette.
     */
    static View icon(Context c, DeviceCatalog.Entry model, int tintColor) {
        ArtView view = new ArtView(c, model, tintColor);
        if (model != null && model.displayName != null) view.setContentDescription(model.displayName);
        return view;
    }

    /** Local palette dot colors for the model; a fresh array callers may keep or modify. */
    static int[] paletteColors(DeviceCatalog.Entry model) {
        String key = model == null || model.model == null ? "" : model.model;
        switch (key) {
            case "ring":
                return new int[]{MIDNIGHT, SILVER, TEAL};
            case "ring_2":
                return new int[]{MIDNIGHT, TEAL, SILVER};
            case "ringUltra":
            case "ringUltra_2":
                return new int[]{MIDNIGHT, DUSK_GRAY, TEAL};
            case "ring_ultra_2026":
                return new int[]{SPACE_GRAY, MOON_BLACK, GLACIER_BLUE};
            case "joy":
                return new int[]{NIGHT_BLACK, SILVER, SPRING_PINK};
            case "joy_ultra":
                return new int[]{NIGHT_BLACK, BUD_GRAY, SOFT_BLUE};
            case "stars":
                return new int[]{CARBON_BLACK, DUSK_PINK, BUD_GRAY};
            case "stars_costdown":
                return new int[]{CARBON_BLACK, LIGHT_BLUE, BUD_GRAY};
            case "amber":
                return new int[]{CARBON_BLACK, LAKE_GREEN, DUSK_GRAY};
            case "era":
                return new int[]{MIDNIGHT, SILVER, DUSK_PINK};
            default:
                return DEFAULT_COLORS.clone();
        }
    }

    /** Local Chinese color names matching {@link #paletteColors(DeviceCatalog.Entry)}. */
    static String[] paletteNames(DeviceCatalog.Entry model) {
        String key = model == null || model.model == null ? "" : model.model;
        switch (key) {
            case "ring":
                return new String[]{"午夜色", "冰川银", "青绿色"};
            case "ring_2":
                return new String[]{"午夜色", "青绿色", "冰川银"};
            case "ringUltra":
            case "ringUltra_2":
                return new String[]{"午夜色", "秋暮灰", "青绿色"};
            case "ring_ultra_2026":
                return new String[]{"太空灰", "皓月黑", "冰川蓝"};
            case "joy":
                return new String[]{"夏夜黑", "冰川银", "春岚粉"};
            case "joy_ultra":
                return new String[]{"夏夜黑", "芽灰", "柔蓝"};
            case "stars":
                return new String[]{"炭黑", "暮月粉", "芽灰"};
            case "stars_costdown":
                return new String[]{"炭黑", "浅蓝色", "芽灰"};
            case "amber":
                return new String[]{"炭黑", "湖溪绿", "秋暮灰"};
            case "era":
                return new String[]{"午夜色", "冰川银", "暮月粉"};
            default:
                return DEFAULT_NAMES.clone();
        }
    }

    /** Number of local palette entries for the model (always matches paletteColors length). */
    static int colorCount(DeviceCatalog.Entry model) {
        return paletteColors(model).length;
    }

    /** Returns the generic silhouette family for a catalog entry. Never null. */
    static Form form(DeviceCatalog.Entry model) {
        String key = model == null || model.model == null ? "" : model.model;
        switch (key) {
            case "joy":
            case "joy_ultra":
                return Form.SEMI_IN_EAR;
            case "stars":
            case "stars_costdown":
                return Form.CLIP;
            case "amber":
                return Form.EAR_HOOK;
            case "era":
                return Form.OVER_EAR;
            case "ring":
            case "ring_2":
            case "ringUltra":
            case "ringUltra_2":
            case "ring_ultra_2026":
            default:
                return Form.IN_EAR;
        }
    }

    private static int blend(int from, int to, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(from) * inv + Color.red(to) * ratio);
        int g = Math.round(Color.green(from) * inv + Color.green(to) * ratio);
        int b = Math.round(Color.blue(from) * inv + Color.blue(to) * ratio);
        return Color.rgb(r, g, b);
    }

    /**
     * Vector glyph view. All drawing happens in a 100x100 logical box that is scaled uniformly
     * and centered in the available bounds, so the same silhouette serves as a 64dp icon, a
     * 68dp list thumbnail or a large gallery preview.
     */
    static final class ArtView extends View {
        private final Form form;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int tint = 0xff215ae4;
        private int sheen = 0xff7a9df1;

        ArtView(Context c, DeviceCatalog.Entry model, int tintColor) {
            super(c);
            form = EarbudArt.form(model);
            fill.setStyle(Paint.Style.FILL);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            int min = Studio.dp(c, 64);
            setMinimumWidth(min);
            setMinimumHeight(min);
            setTint(tintColor);
        }

        /** Changes the primary glyph color and redraws. Alpha in {@code color} is ignored. */
        void setTint(int color) {
            tint = color | 0xff000000;
            sheen = blend(tint, 0xffffffff, 0.36f);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h) / 100f;
            int save = canvas.save();
            canvas.translate((w - 100f * s) / 2f, (h - 100f * s) / 2f);
            canvas.scale(s, s);
            fill.setColor((tint & 0x00ffffff) | 0x1c000000);
            switch (form) {
                case SEMI_IN_EAR: drawSemiInEar(canvas); break;
                case CLIP: drawClip(canvas); break;
                case EAR_HOOK: drawEarHook(canvas); break;
                case OVER_EAR: drawOverEar(canvas); break;
                case IN_EAR:
                default: drawInEar(canvas); break;
            }
            canvas.restoreToCount(save);
        }

        private void oval(Canvas c, float l, float t, float r, float b, int color) {
            fill.setColor(color);
            c.drawOval(l, t, r, b, fill);
        }

        private void round(Canvas c, float l, float t, float r, float b, float radius, int color) {
            fill.setColor(color);
            c.drawRoundRect(l, t, r, b, radius, radius, fill);
        }

        private void dot(Canvas c, float x, float y, float radius, int color) {
            fill.setColor(color);
            c.drawCircle(x, y, radius, fill);
        }

        private void arc(Canvas c, float l, float t, float r, float b,
                         float start, float sweep, float width, int color) {
            stroke.setColor(color);
            stroke.setStrokeWidth(width);
            c.drawArc(l, t, r, b, start, sweep, false, stroke);
        }

        /** In-ear: rounded body, silicone ear tip and a downward stem. */
        private void drawInEar(Canvas c) {
            c.drawOval(28, 85, 86, 93, fill);                  // soft shadow
            oval(c, 18, 22, 46, 47, sheen);                    // silicone ear tip
            oval(c, 36, 12, 80, 54, tint);                     // body
            round(c, 57, 34, 76, 87, 9.5f, tint);              // stem
            oval(c, 44, 18, 64, 25, sheen);                    // body highlight
            round(c, 61.5f, 46, 66, 72, 2.25f, sheen);         // stem highlight
            dot(c, 66.5f, 79, 2.2f, sheen);                    // microphone
        }

        /** Semi-in-ear: round head with acoustic vent and a longer stem. */
        private void drawSemiInEar(Canvas c) {
            c.drawOval(24, 85, 82, 93, fill);                  // soft shadow
            oval(c, 30, 12, 72, 52, tint);                     // round head
            round(c, 47, 34, 66, 87, 9.5f, tint);              // stem
            oval(c, 36, 19, 52, 29, sheen);                    // speaker vent
            dot(c, 61, 24, 2.4f, sheen);                       // sensor
            round(c, 51.5f, 46, 56, 70, 2.25f, sheen);         // stem highlight
            dot(c, 56.5f, 79, 2.2f, sheen);                    // microphone
        }

        /** Clip-on: two rounded lobes joined by a C-shaped bridge. */
        private void drawClip(Canvas c) {
            c.drawOval(22, 84, 78, 91, fill);                  // soft shadow
            arc(c, 21, 18, 77, 74, 40, 280, 12, tint);         // curved bridge
            oval(c, 58, 15, 82, 41, tint);                     // upper lobe
            oval(c, 58, 51, 82, 77, tint);                     // lower lobe
            oval(c, 64, 19.5f, 73, 24.5f, sheen);              // upper highlight
            oval(c, 64, 55.5f, 73, 60.5f, sheen);              // lower highlight
        }

        /** Ear-hook: open C-shaped hook curving into an oval speaker pod. */
        private void drawEarHook(Canvas c) {
            c.drawOval(24, 84, 86, 92, fill);                  // soft shadow
            arc(c, 15, 13, 75, 73, 170, 280, 8.5f, tint);      // ear hook
            oval(c, 42, 55, 86, 85, tint);                     // speaker pod
            oval(c, 55, 60.5f, 75, 67, sheen);                 // pod sheen
        }

        /** Over-ear: headband arc with two padded ear cups. */
        private void drawOverEar(Canvas c) {
            c.drawOval(16, 84, 84, 92, fill);                  // soft shadow
            arc(c, 15, 15, 85, 85, 195, 150, 9, tint);         // headband
            arc(c, 15, 15, 85, 85, 232, 76, 2.4f, sheen);      // headband sheen
            round(c, 8, 42, 34, 82, 13, tint);                 // left cup
            round(c, 66, 42, 92, 82, 13, tint);                // right cup
            oval(c, 14, 48, 30, 77, sheen);                    // left cushion
            oval(c, 70, 48, 86, 77, sheen);                    // right cushion
        }
    }
}
