package io.github.cjcxj.openbudscontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import static io.github.cjcxj.openbudscontrol.Studio.*;

final class Languages {
    private static final String KEY = "app_language";
    private static Translations current = Translations.zhCN;

    private Languages() {}

    private static SharedPreferences preferences(Activity a) {
        return a.getSharedPreferences("leiteyre_native", Activity.MODE_PRIVATE);
    }

    static void init(Activity a) {
        current = Translations.resolve(preferences(a).getString(KEY, null),
                a.getResources().getConfiguration().getLocales().get(0));
    }

    static boolean english() { return current == Translations.enUS; }

    static CharSequence translate(CharSequence source) { return current.translate(source); }

    static View setting(Activity a) {
        LinearLayout item = row(a);
        surface(item, CARD, 16);
        item.setMinimumHeight(dp(a, 52));
        cell(item, text(a, translate("应用语言").toString(), 15, INK, false));
        item.addView(text(a, current.title, 14, BLUE, false));
        TextView arrow = text(a, "›", 22, SUB, false);
        arrow.setGravity(Gravity.CENTER);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(arrow, dp(a, 24), -2);
        item.setFocusable(true);
        item.setOnClickListener(v -> {
            Translations[] choices = Translations.values();
            String[] names = new String[choices.length];
            for (int i = 0; i < names.length; i++) names[i] = choices[i].title;
            new AlertDialog.Builder(a).setTitle(translate("应用语言"))
                    .setSingleChoiceItems(names, current.ordinal(), (dialog, index) -> {
                        dialog.dismiss();
                        Translations next = choices[index];
                        preferences(a).edit().putString(KEY, next.name()).apply();
                        if (next != current) a.recreate();
                    })
                    .setNegativeButton(translate("取消"), null).show();
        });
        return item;
    }
}
