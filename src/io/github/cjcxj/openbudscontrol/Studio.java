package io.github.cjcxj.openbudscontrol;

import android.content.Context;
import android.content.DialogInterface;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Studio {
    static int INK, SUB, BLUE, PALE, BG, CARD;
    static final int PRIMARY=0xff215ae4;
    static void theme(boolean dark){
        INK=dark?0xffedf3ff:0xff142338;
        SUB=dark?0xffb5c4dd:0xff586980;
        BLUE=dark?0xff98b9ff:PRIMARY;
        PALE=dark?0xff233b61:0xffeaf0ff;
        BG=dark?0xff0e1625:0xfff3f6fb;
        CARD=dark?0xff192438:0xffffffff;
    }
    static {theme(false);}
    private static int ink(int color){
        return color==0xff142338?INK:color==0xff586980?SUB:color==PRIMARY?BLUE:color;
    }
    static class Dialog extends AlertDialog.Builder {
        Dialog(Context context){super(context);}
        private CharSequence[] labels(CharSequence[] values){
            CharSequence[] result=new CharSequence[values.length];
            for(int i=0;i<values.length;i++) result[i]=Languages.translate(values[i]);
            return result;
        }
        @Override public Dialog setTitle(CharSequence value){super.setTitle(Languages.translate(value));return this;}
        @Override public Dialog setMessage(CharSequence value){super.setMessage(Languages.translate(value));return this;}
        @Override public Dialog setNegativeButton(CharSequence label, DialogInterface.OnClickListener click){super.setNegativeButton(Languages.translate(label),click);return this;}
        @Override public Dialog setPositiveButton(CharSequence label, DialogInterface.OnClickListener click){super.setPositiveButton(Languages.translate(label),click);return this;}
        @Override public Dialog setNeutralButton(CharSequence label, DialogInterface.OnClickListener click){super.setNeutralButton(Languages.translate(label),click);return this;}
        @Override public Dialog setItems(CharSequence[] items, DialogInterface.OnClickListener click){super.setItems(labels(items),click);return this;}
        @Override public Dialog setSingleChoiceItems(CharSequence[] items,int selected, DialogInterface.OnClickListener click){super.setSingleChoiceItems(labels(items),selected,click);return this;}
        @Override public Dialog setMultiChoiceItems(CharSequence[] items,boolean[] selected, DialogInterface.OnMultiChoiceClickListener click){super.setMultiChoiceItems(labels(items),selected,click);return this;}
    }
    static int dp(Context c,float n) { return Math.round(c.getResources().getDisplayMetrics().density*n); }
    static GradientDrawable box(Context c,int color,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c,radius));
        return d;
    }
    static void surface(View v,int color,int radius) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x25215ae4),box(v.getContext(),color,radius),null));
    }
    static LinearLayout column(Context c) {
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    static LinearLayout row(Context c) {
        LinearLayout l=new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    static LinearLayout card(Context c,String title) {
        LinearLayout l=column(c);
        l.setBackground(box(c,CARD,22));
        int p=dp(c,18);
        l.setPadding(p,p,p,p);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(c,14);
        l.setLayoutParams(lp);
        if (title!=null && !title.isEmpty()) l.addView(text(c,title,17,INK,true));
        return l;
    }
    static TextView text(Context c,String label,int sp,int color,boolean bold) {
        TextView t=new TextView(c){
            @Override public void setText(CharSequence value, BufferType type){
                super.setText(Languages.translate(value),type);
            }
        };
        t.setText(label);
        t.setTextSize(sp);
        t.setTextColor(ink(color));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    static Button button(Context c,String label,View.OnClickListener click) {
        Button b=new Button(c){
            @Override public void setText(CharSequence value, BufferType type){
                super.setText(Languages.translate(value),type);
            }
        };
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(c,46));
        b.setMinimumHeight(dp(c,46));
        b.setStateListAnimator(null);
        b.setPadding(dp(c,4),dp(c,6),dp(c,4),dp(c,6));
        b.setTextColor(BLUE);
        surface(b,PALE,14);
        b.setOnClickListener(click);
        return b;
    }
    static Button primary(Context c,String label,View.OnClickListener click) {
        Button b=button(c,label,click);
        surface(b,PRIMARY,14);
        b.setTextColor(0xffffffff);
        return b;
    }
    static void add(LinearLayout parent,View child,int topDp) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(parent.getContext(),topDp);
        if (child.getLayoutParams() instanceof LinearLayout.LayoutParams)
            lp.bottomMargin=((LinearLayout.LayoutParams)child.getLayoutParams()).bottomMargin;
        parent.addView(child,lp);
    }
    static void cell(LinearLayout row,View child) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1f);
        lp.leftMargin=lp.rightMargin=dp(row.getContext(),3);
        row.addView(child,lp);
    }
}
