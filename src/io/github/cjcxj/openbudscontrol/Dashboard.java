package io.github.cjcxj.openbudscontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import static io.github.cjcxj.openbudscontrol.Studio.*;

/** Owns the tab back stack. Each tab keeps its views and scroll position. */
final class Dashboard {
    static final int HOME=0, SOUND=1, RECORD=2, ME=3, CONNECT=4, OPTIONS=5, FIRMWARE=6, LOG=7, SETTINGS=8;
    private static final String[] TITLES={"我的设备","声景","录音","我的","设备连接","个性化设置","固件升级","通信日志","耳机设置"};
    private static final String[] TABS={"设备","声景","录音","我的"};
    final Activity a;
    final LinearLayout root,home,me;
    private final TextView title, name, status, codec, feedback;
    private final TextView[] levels=new TextView[3], tabs=new TextView[4];
    private final Glyph[] icons=new Glyph[4];
    private final View back, plus;
    private final ScrollView[] pages=new ScrollView[TITLES.length];
    private final LinearLayout[] content=new LinearLayout[TITLES.length];
    private final FrameLayout hero;
    private View productIcon;
    private DeviceCatalog.Entry entry;
    private final java.util.ArrayDeque<Integer> history=new java.util.ArrayDeque<>();
    private int page=-1, tab;
    private String storageKey;
    Runnable onLeaveRecording, onAppearanceChanged, onLeaveSettings;
    private boolean ready;
    private final Runnable connect;

    Dashboard(Activity context,Runnable connect) {
        a=context;
        this.connect=connect;
        root=column(a);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);
        LinearLayout bar=row(a);
        bar.setPadding(d(18),d(10),d(18),d(10));
        back=new Glyph(a,9,INK);
        back.setContentDescription(Languages.translate("返回"));
        back.setOnClickListener(v->goBack());
        bar.addView(back,d(36),d(44));
        title=text(a,"",24,INK,true);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        plus=new Glyph(a,8,BLUE);
        surface(plus,CARD,20);
        plus.setContentDescription(Languages.translate("连接设备"));
        plus.setOnClickListener(v->open(CONNECT));
        bar.addView(plus,d(40),d(40));
        root.addView(bar);
        FrameLayout frame=new FrameLayout(a);
        root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        for(int i=0;i<pages.length;i++) {
            ScrollView scroll=new ScrollView(a);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setVisibility(View.GONE);
            LinearLayout l=column(a);
            l.setPadding(d(18),d(3),d(18),d(16));
            scroll.addView(l);
            frame.addView(scroll);
            pages[i]=scroll;
            content[i]=l;
        }
        home=content[HOME];
        me=content[ME];
        hero=new FrameLayout(a);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff13245d,0xff234dac,0xff5785fb});
        bg.setCornerRadius(d(26));
        hero.setBackground(bg);
        hero.setClipToOutline(true);
        renderProduct(null,0);
        LinearLayout body=column(a);
        body.setPadding(d(20),d(20),d(20),d(18));
        status=text(a,"",12,0xffd9e9ff,true);
        body.addView(status);
        name=text(a,"",23,Color.WHITE,true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams label=new LinearLayout.LayoutParams(-2,-2);
        label.topMargin=d(7);
        name.setMaxWidth(d(157));
        body.addView(name,label);
        codec=text(a,"",12,Color.WHITE,true);
        codec.setPadding(d(10),d(5),d(10),d(5));
        codec.setBackground(box(a,0x30ffffff,10));
        LinearLayout.LayoutParams badge=new LinearLayout.LayoutParams(-2,-2);
        badge.topMargin=d(9);
        body.addView(codec,badge);
        View spacer=new View(a);
        spacer.setMinimumHeight(d(20));
        body.addView(spacer,new LinearLayout.LayoutParams(-1,0,1));
        View line=new View(a);
        line.setBackgroundColor(0x44ffffff);
        body.addView(line,-1,d(1));
        LinearLayout batteries=row(a);
        for(int i=0;i<3;i++) {
            LinearLayout item=column(a);
            item.setGravity(Gravity.CENTER);
            TextView part=text(a,new String[]{"左耳","右耳","充电仓"}[i],12,0xffd7e6ff,false);
            part.setGravity(Gravity.CENTER);
            item.addView(part);
            levels[i]=text(a,"—",17,Color.WHITE,true);
            levels[i].setGravity(Gravity.CENTER);
            item.addView(levels[i]);
            cell(batteries,item);
        }
        add(body,batteries,12);
        hero.addView(body);
        hero.setOnClickListener(v->{if(ready) showColors(); else connect.run();});
        home.addView(hero,-1,d(224));
        feedback=text(a,"",13,BLUE,true);
        feedback.setVisibility(View.GONE);
        add(home,feedback,8);
        LinearLayout nav=row(a);
        nav.setBackgroundColor(CARD);
        nav.setElevation(d(6));
        nav.setPadding(d(7),d(6),d(7),d(6));
        root.addView(nav);
        for(int i=0;i<4;i++) {
            int index=i;
            LinearLayout item=column(a);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(d(54));
            icons[i]=new Glyph(a,i,SUB);
            tabs[i]=text(a,TABS[i],12,SUB,true);
            tabs[i].setGravity(Gravity.CENTER);
            item.addView(icons[i],d(48),d(30));
            item.addView(tabs[i]);
            item.setOnClickListener(v->open(index));
            cell(nav,item);
        }
        open(HOME);
    }

    private int d(int n){return dp(a,n);}
    void save(android.os.Bundle out){
        out.putInt("tab",tab);
        out.putInt("page",page);
        out.putInt("scroll",pages[page].getScrollY());
    }
    void restore(android.os.Bundle in){
        int selected=in.getInt("tab",HOME), dest=in.getInt("page",HOME);
        if(selected<0||selected>ME||dest<0||dest>=pages.length) return;
        open(selected);
        if(dest!=selected) open(dest);
        pages[dest].post(()->pages[dest].scrollTo(0,in.getInt("scroll",0)));
    }
    void mount(int dest,View view){content[dest].addView(view);}
    void open(int dest){
        if(dest==page) {pages[dest].smoothScrollTo(0,0);return;}
        if(dest<4) {history.clear(); tab=dest;}
        else history.push(page);
        show(dest);
    }
    boolean goBack(){
        if(!history.isEmpty()) show(history.pop());
        else if(page!=HOME) open(HOME);
        else return false;
        return true;
    }
    private void show(int dest) {
        if(page==RECORD && dest!=RECORD && onLeaveRecording!=null) onLeaveRecording.run();
        if(page==SETTINGS && dest!=SETTINGS && onLeaveSettings!=null) onLeaveSettings.run();
        if(page>=0) pages[page].setVisibility(View.GONE);
        page=dest;
        pages[page].setVisibility(View.VISIBLE);
        title.setText(TITLES[page]);
        title.setSingleLine(true);
        title.setAutoSizeTextTypeUniformWithConfiguration(15,24,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        plus.setVisibility(page==HOME?View.VISIBLE:View.INVISIBLE);
        back.setVisibility(page>=4?View.VISIBLE:View.GONE);
        for(int i=0;i<4;i++) {
            tabs[i].setTextColor(i==tab?BLUE:SUB);
            icons[i].color=i==tab?BLUE:SUB;
            icons[i].setBackground(i==tab?box(a,PALE,16):null);
            icons[i].invalidate();
            ((View)tabs[i].getParent()).setSelected(i==tab);
        }
    }
    View entry(String label,int dest) {
        LinearLayout l=row(a);
        surface(l,CARD,16);
        l.setMinimumHeight(d(52));
        cell(l,text(a,label,15,INK,false));
        l.addView(new Glyph(a,10,SUB),d(24),d(28));
        l.setOnClickListener(v->open(dest));
        return l;
    }
    void feedback(String value){
        feedback.setText(value);
        feedback.setVisibility(value==null?View.GONE:View.VISIBLE);
    }
    private void renderProduct(DeviceCatalog.Entry model,int color){
        if(productIcon!=null) hero.removeView(productIcon);
        productIcon=EarbudArt.icon(a,model,color);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(d(150),d(172),Gravity.END|Gravity.CENTER_VERTICAL);
        lp.rightMargin=d(4);
        hero.addView(productIcon,0,lp);
    }
    void update(String target,String address,boolean live,boolean connecting,ProtocolParser.State state){
        DeviceCatalog.Entry e=DeviceCatalog.find(target);
        entry=e;
        storageKey=address+"/";
        android.content.SharedPreferences prefs=a.getSharedPreferences("device_options",0);
        int count=EarbudArt.colorCount(e);
        int selected=Math.max(0,Math.min(prefs.getInt(storageKey+"color",0),count-1));
        renderProduct(e,EarbudArt.paletteColors(e)[selected]);
        ready=live;
        status.setText(live?"●  已连接":connecting?"●  连接中…":"○  未连接");
        status.setTextColor(live?0xff9bffda:0xffdceaff);
        String nickname=prefs.getString(storageKey+"nickname",null);
        if(nickname!=null) name.setText(new android.text.SpannableString(nickname));
        else name.setText(e!=null?e.displayName.replace("StarRing2","StarRing 2"):target==null?"添加耳机":target);
        codec.setText(live?ProtocolParser.codecLabel(state.codec)+"   ·   配色":connecting?"请稍候":target==null?"搜索设备  ›":"重新连接  ›");
        int[] values={state.left,state.right,state.caseBattery};
        for(int i=0;i<3;i++) {
            boolean charging=i==0?state.leftCharging:i==1?state.rightCharging:state.caseCharging;
            levels[i].setText(!live||values[i]<0||values[i]>100?"—":values[i]+"%"+(charging?" ↑":""));
        }
    }
    private static boolean light(int color){
        return .299*Color.red(color)+.587*Color.green(color)+.114*Color.blue(color)>178;
    }
    void showColors(){
        DeviceCatalog.Entry model=entry;
        String prefix=storageKey;
        if(prefix==null) return;
        int[] colors=EarbudArt.paletteColors(model);
        String[] names=EarbudArt.paletteNames(model);
        int count=Math.min(colors.length,names.length);
        LinearLayout list=column(a);
        ScrollView scroll=new ScrollView(a);
        scroll.addView(list);
        list.setPadding(d(12),d(16),d(12),d(16));
        AlertDialog dialog=new Studio.Dialog(a).setTitle("选择设备配色").setView(scroll).setNegativeButton("取消",null).create();
        android.content.SharedPreferences prefs=a.getSharedPreferences("device_options",0);
        int selected=Math.max(0,Math.min(prefs.getInt(prefix+"color",0),count-1));
        LinearLayout line=null;
        for(int i=0;i<count;i++) {
            if(i%3==0){line=row(a);add(list,line,6);}
            int index=i;
            LinearLayout tile=column(a);
            tile.setGravity(Gravity.CENTER);
            View sample=new View(a);
            GradientDrawable dot=new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(colors[i]);
            if(light(colors[i])) dot.setStroke(d(1),0x667c8aa3);
            sample.setBackground(dot);
            LinearLayout.LayoutParams dotLp=new LinearLayout.LayoutParams(d(42),d(42));
            dotLp.topMargin=d(14);
            tile.addView(sample,dotLp);
            TextView label=text(a,names[i],13,selected==i?BLUE:INK,true);
            label.setGravity(Gravity.CENTER);
            label.setPadding(d(2),d(8),d(2),d(12));
            add(tile,label,0);
            GradientDrawable bg=box(a,selected==i?PALE:BG,16);
            if(selected==i) bg.setStroke(d(2),BLUE);
            tile.setBackground(bg);
            tile.setSelected(selected==i);
            tile.setOnClickListener(v->{
                if(model==entry && prefix.equals(storageKey)) {
                    prefs.edit().putInt(prefix+"color",index).apply();
                    renderProduct(model,colors[index]);
                    if(onAppearanceChanged!=null) onAppearanceChanged.run();
                }
                dialog.dismiss();
            });
            cell(line,tile);
        }
        dialog.show();
    }
    static final class Glyph extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int icon;
        int color;
        Glyph(Activity a,int icon,int color){super(a);this.icon=icon;this.color=color;}
        @Override protected void onDraw(Canvas c){
            float s=Math.min(Math.min(getWidth(),getHeight()),dp(getContext(),26))/26f;
            c.translate(getWidth()/2f-12*s,getHeight()/2f-12*s);
            c.scale(s,s);
            p.setStyle(Paint.Style.STROKE);p.setColor(color);p.setStrokeWidth(1.8f);
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            switch(icon){
                case 0:
                    c.drawArc(3,3,21,21,180,180,false,p);
                    c.drawRoundRect(3,11,8,20,2,2,p);c.drawRoundRect(16,11,21,20,2,2,p);break;
                case 1:case 4:case 5:case 6:
                    int[] heights=icon==1?new int[]{3,7,4,9,4}:icon==4?new int[]{2,4,8,4,2}:new int[]{4,7,3,7,4};
                    for(int i=0;i<5;i++) c.drawLine(4+4*i,12-heights[i],4+4*i,12+heights[i],p);
                    if(icon==6) c.drawLine(3,2,21,22,p);
                    break;
                case 2:
                    c.drawRoundRect(8.5f,2,15.5f,15,4,4,p);c.drawArc(5,5,19,19,0,180,false,p);c.drawLine(12,19,12,22,p);break;
                case 3:
                    c.drawCircle(12,7,4,p);c.drawArc(4,14,20,26,180,180,false,p);break;
                case 7:
                    c.drawLine(2,8,12,8,p);c.drawArc(9,2,15,8,270,180,false,p);
                    c.drawLine(4,12,18,12,p);c.drawArc(15,6,21,12,270,180,false,p);
                    c.drawLine(2,16,13,16,p);c.drawArc(10,16,16,22,270,180,false,p);break;
                case 8:c.drawLine(5,12,19,12,p);c.drawLine(12,5,12,19,p);break;
                default:int dx=icon==9?3:-3;c.drawLine(12+dx,6,12-dx,12,p);c.drawLine(12-dx,12,12+dx,18,p);
            }
        }
    }
}
