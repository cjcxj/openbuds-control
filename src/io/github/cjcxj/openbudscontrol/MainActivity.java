package io.github.cjcxj.openbudscontrol;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Native LEITEYRE controller and lifecycle owner for the four tabs.
 *
 * Deliberately contains no "both earbuds connected" check: every mode,
 * codec, EQ, toggle and slider command is sent as long as the control link
 * is up (one earbud is enough).
 */
public class MainActivity extends Activity {

    private static final String TAG = "LeiteyreNative";
    private static final int REQ_PERMISSIONS = 7101;
    private static final int REQ_ENABLE_BT = 7102;
    private static final long DEFAULT_READBACK_MS = 650L;
    private static final long MODE_READBACK_MS = 2200L;

    private int COLOR_TEXT, COLOR_MUTED, COLOR_ACCENT, COLOR_DEVICE;
    private Dashboard dashboard;
    private SoundPage sounds;
    private AboutPage about;
    private RecordPage recordings;
    private DeviceOptions options;
    private HistoryPage history;
    private final Map<String,View> choices=new LinkedHashMap<>();
    private LinearLayout ancControl, transControl;
    private LinearLayout noisePanel, eqPanel;
    private TextView audioSummary;
    private LinearLayout findRow;
    private boolean locating;

    private SharedPreferences prefs;
    private BluetoothManager btManager;
    private BluetoothAdapter btAdapter;
    private BluetoothLeScanner leScanner;
    private boolean scanning;
    private boolean pendingScanAfterEnable;
    private boolean pendingConnectAfterEnable;
    private boolean receiverRegistered;
    private boolean foreground;
    private long profileDeadline;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, ScanEntry> found = new LinkedHashMap<String, ScanEntry>();
    private final ProtocolParser.State state = new ProtocolParser.State();
    private final LinkedList<String> logLines = new LinkedList<String>();
    private final ArrayDeque<PendingSend> sendQueue = new ArrayDeque<PendingSend>();

    private BleLink bleLink;
    private SppLink sppLink;
    private ProtocolCodec codec;
    private ProtocolParser parser;
    private boolean connected;
    private final Runnable stopLocating=()->{if(locating && connected) sendFind(0);};
    private boolean connecting;
    private boolean usingBle = true;
    private boolean autoTransportMode;
    private boolean fallbackUsed;
    private boolean manualDisconnect;
    private boolean reconnectAfterCodec;
    private CommandLedger ledger = new CommandLedger();
    private String requestedCodec;
    private boolean waitedForReboot;
    private int switchAttempt;
    private final Runnable readback=()->{if(connected) scheduleInitQueries();};
    private final Runnable switchTimeout=()->finishSwitch("未能确认切换，请刷新设备状态");
    private final Runnable scanTimeout=()->{
        if(!scanning) return;
        stopScanInternal();
        setStatus(found.isEmpty()?"未发现设备，请确认耳机在附近并重新扫描":"扫描结束，选择设备后连接");
        logLine("BLE 扫描结束");
    };
    private final Runnable reconnectTask=new Runnable(){
        @Override public void run(){
            if(!reconnectAfterCodec || manualDisconnect || connected) return;
            if(!connecting) connectTargetInternal(true,"协议切换");
            main.postDelayed(this,4000);
        }
    };
    private int connectGen;
    private boolean sendPumpActive;
    private boolean updatingUi;

    private String targetAddress;
    private String targetName;
    private Runnable pendingPermissionAction;

    private TextView statusText;
    private TextView targetText;
    private TextView batteryText;
    private TextView stateText;
    private TextView versionText;
    private TextView protocolInfoText;
    private TextView ancLevelText;
    private TextView transLevelText;
    private TextView logText;
    private LinearLayout deviceList;
    private ScrollView logScroll;
    private Spinner protocolSpinner;
    private Spinner transportSpinner;
    private Switch autoConnectSwitch;
    private Switch gameSwitch;
    private Switch detectionSwitch;
    private Switch touchSwitch;
    private Switch spatialSwitch;
    private Switch dualSwitch;
    private SeekBar ancBar;
    private SeekBar transBar;
    private Button connectButton;

    private static final class ScanEntry {
        String name;
        String hardwareId;
        boolean conflicting;
        final String address;
        int rssi;
        boolean bonded;

        ScanEntry(String name, String address, boolean bonded) {
            this.name = name;
            this.address = address;
            this.bonded = bonded;
            this.rssi = -999;
        }
    }

    private static final class PendingSend {
        final byte[] frame;
        final String label;

        PendingSend(byte[] frame, String label) {
            this.frame = frame;
            this.label = label;
        }
    }

    private final Runnable pumpTask = new Runnable() {
        @Override
        public void run() {
            if (!connected) {
                sendPumpActive = false;
                sendQueue.clear();
                return;
            }
            PendingSend p = sendQueue.pollFirst();
            if (p == null) {
                sendPumpActive = false;
                return;
            }
            logLine("TX " + p.label + " · " + ProtocolCodec.toHex(p.frame));
            if(codec.profile()==ProtocolCodec.Profile.RSV2)
                ledger.sent(p.frame,p.label,android.os.SystemClock.elapsedRealtime());
            if (usingBle) {
                if (bleLink == null) {
                    sendPumpActive = false;
                    return;
                }
                bleLink.send(p.frame);
            } else {
                if (sppLink == null) {
                    sendPumpActive = false;
                    return;
                }
                sppLink.send(p.frame);
            }
            main.postDelayed(pumpTask, 120);
        }
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            addScanResult(result);
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            if (results != null) {
                for (ScanResult r : results) addScanResult(r);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            logLine("BLE 扫描失败 code=" + errorCode);
            setStatus("扫描失败（" + errorCode + "）");
        }
    };

    private final Runnable autoConnectTask = new Runnable() {
        @Override
        public void run() {
            maybeAutoConnect("系统蓝牙/前台");
        }
    };

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (action == null) return;
            boolean connectedEvent;
            if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                connectedEvent = true;
            } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                    || BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                connectedEvent = state == BluetoothProfile.STATE_CONNECTED;
            } else {
                return;
            }
            if (!connectedEvent) return;
            BluetoothDevice dev = getDeviceExtra(intent);
            if (dev == null) return;
            String addr = null;
            String name = null;
            try {
                addr = dev.getAddress();
                name = safeDeviceName(dev);
            } catch (Exception ignored) {
            }
            boolean relevant = addr != null
                    && ((targetAddress != null && targetAddress.equalsIgnoreCase(addr))
                    || DeviceCatalog.find(name) != null);
            if (!relevant) return;
            if (manualDisconnect) return;
            main.removeCallbacks(autoConnectTask);
            main.postDelayed(autoConnectTask, 900);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("leiteyre_native", MODE_PRIVATE);
        boolean dark=prefs.getBoolean("dark",false);
        if(dark) setTheme(R.style.NightTheme);
        Studio.theme(dark);
        COLOR_TEXT=Studio.INK;
        COLOR_MUTED=Studio.SUB;
        COLOR_ACCENT=Studio.BLUE;
        COLOR_DEVICE=Studio.BG;
        super.onCreate(savedInstanceState);
        Languages.init(this);
        btManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        btAdapter = btManager == null ? null : btManager.getAdapter();
        setContentView(buildUi());
        restorePrefs();
        if(savedInstanceState!=null){
            manualDisconnect=savedInstanceState.getBoolean("manualDisconnect");
            dashboard.restore(savedInstanceState);
        }
        refreshUi();
        if (!hasBtPermissions()) {
            setStatus("需要蓝牙权限才能扫描和连接");
        }
    }

    @Override protected void onSaveInstanceState(Bundle out){
        dashboard.save(out);
        out.putBoolean("manualDisconnect",manualDisconnect);
        super.onSaveInstanceState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground=true;
        registerBtReceiver();
        bindAudioProfiles();
        main.removeCallbacks(autoConnectTask);
        main.postDelayed(autoConnectTask, 250);
    }

    @Override
    protected void onPause() {
        foreground=false;
        stopLocating.run();
        main.removeCallbacks(autoConnectTask);
        if (recordings != null) recordings.pause();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (!dashboard.goBack()) super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        unregisterBtReceiver();
        stopScanInternal();
        for (Map.Entry<Integer,BluetoothProfile> p: new LinkedHashMap<>(audioProfiles).entrySet())
            btAdapter.closeProfileProxy(p.getKey(),p.getValue());
        audioProfiles.clear();
        sounds.close();
        recordings.close();
        about.close();
        main.removeCallbacksAndMessages(null);
        connectGen++;
        connected = false;
        connecting = false;
        sendQueue.clear();
        if (bleLink != null) {
            try {
                bleLink.disconnect();
            } catch (Exception ignored) {
            }
            bleLink = null;
        }
        if (sppLink != null) {
            try {
                sppLink.disconnect();
            } catch (Exception ignored) {
            }
            sppLink = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = Studio.text(this,text,(int)sp,color,bold);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0f, 1.12f);
        return t;
    }

    private TextView sectionTitle(String text) {
        return tv(text, 16, COLOR_TEXT, true);
    }

    private TextView hint(String text) {
        return tv(text, 12, COLOR_MUTED, false);
    }

    private LinearLayout card() {
        return Studio.card(this, "");
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private void addBlock(LinearLayout parent, View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(topDp), 0, 0);
        parent.addView(v, lp);
    }

    private Button button(String text) {
        return Studio.button(this,text,null);
    }

    private Button rowButton(String text, View.OnClickListener click) {
        Button b = button(text);
        b.setMaxLines(2);
        b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private Button deviceButton(String text, View.OnClickListener click) {
        Button b = button(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTextColor(COLOR_TEXT);
        b.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setSingleLine(false);
        b.setEllipsize(null);
        b.setMinHeight(dp(58));
        b.setMinimumHeight(dp(58));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_DEVICE);
        bg.setCornerRadius(dp(12));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(2), dp(4), dp(2), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private Spinner spinner(String[] items) {
        Spinner sp = new Spinner(this, Spinner.MODE_DROPDOWN);
        for(int i=0;i<items.length;i++) items[i]=Languages.translate(items[i]).toString();
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(adapter);
        sp.setPadding(dp(4), 0, dp(4), 0);
        return sp;
    }

    private TextView spinLabel(String text) {
        TextView t = tv(text, 13, COLOR_MUTED, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private Switch toggle(String text) {
        Switch s = new Switch(this);
        s.setText(Languages.translate(text));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        s.setTextColor(COLOR_TEXT);
        s.setMinimumHeight(dp(46));
        return s;
    }

    private SeekBar seekBar() {
        SeekBar bar = new SeekBar(this);
        bar.setMax(4);
        bar.setProgress(2);
        bar.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(COLOR_ACCENT));
        return bar;
    }

    private View buildUi() {
        dashboard=new Dashboard(this,()->{
            if (connecting) return;
            if (targetAddress==null) {
                dashboard.open(Dashboard.CONNECT);
                listBonded();
            } else connectTarget();
        });
        sounds=new SoundPage(this);
        recordings=new RecordPage(this);
        about=new AboutPage(this);
        history=new HistoryPage(this,(name,address)->selectTarget(new ScanEntry(name,address,isBonded(address))),
                this::forgetDevice,()->{dashboard.open(Dashboard.CONNECT);startScan();});
        options=new DeviceOptions(this,this::sendExtra);
        dashboard.onLeaveRecording=recordings::pause;
        dashboard.onLeaveSettings=stopLocating;
        dashboard.onAppearanceChanged=options::showAppearance;
        options.onAppearanceChanged=()->dashboard.update(targetName,targetAddress,connected,connecting,state);
        dashboard.mount(Dashboard.SOUND,sounds.view());
        dashboard.mount(Dashboard.RECORD,recordings.view());
        dashboard.mount(Dashboard.OPTIONS,options.view());
        LinearLayout root=dashboard.home;

        // ---- Connection card -------------------------------------------------
        LinearLayout c1 = card();
        c1.addView(sectionTitle("连接设备"));

        statusText = tv("未连接", 14, COLOR_ACCENT, true);
        addBlock(c1, statusText, 8);

        LinearLayout spinRow = Studio.column(this);
        spinRow.addView(spinLabel("协议"));
        protocolSpinner = spinner(new String[]{"自动识别", "F8", "RS Common", "RS Common V2", "ZT"});
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(-1, dp(46));
        spLp.setMargins(0, dp(2), dp(8), 0);
        spinRow.addView(protocolSpinner, spLp);
        spinRow.addView(spinLabel("传输"));
        transportSpinner = spinner(new String[]{"自动", "BLE", "SPP"});
        LinearLayout.LayoutParams spLp2 = new LinearLayout.LayoutParams(-1, dp(46));
        spLp2.setMargins(0, dp(2), 0, 0);
        spinRow.addView(transportSpinner, spLp2);

        LinearLayout row1 = row();
        row1.addView(rowButton("权限", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ensurePermissions(new Runnable() {
                    @Override
                    public void run() {
                        logLine("蓝牙权限已就绪");
                        setStatus("蓝牙权限已就绪");
                    }
                });
            }
        }));
        row1.addView(rowButton("扫描 BLE", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startScan();
            }
        }));
        row1.addView(rowButton("已配对", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listBonded();
            }
        }));
        addBlock(c1, row1, 4);

        deviceList = new LinearLayout(this);
        deviceList.setOrientation(LinearLayout.VERTICAL);
        addBlock(c1, deviceList, 4);
        renderDeviceList();

        targetText = tv("还没有选择设备", 12, COLOR_MUTED, false);
        addBlock(c1, targetText, 6);

        autoConnectSwitch = toggle("自动连接");
        addBlock(c1, autoConnectSwitch, 4);
        autoConnectSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (prefs != null) prefs.edit().putBoolean("auto_connect", isChecked).apply();
                if (isChecked) {
                    manualDisconnect = false;
                    if(foreground) {
                        main.removeCallbacks(autoConnectTask);
                        main.post(autoConnectTask);
                    }
                }
            }
        });

        LinearLayout row2 = row();
        connectButton = rowButton("连接", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connectTarget();
            }
        });
        row2.addView(connectButton);
        row2.addView(rowButton("断开", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                manualDisconnect = true;
                disconnectInternal(true);
            }
        }));
        row2.addView(rowButton("刷新状态", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshState();
            }
        }));
        addBlock(c1, row2, 2);

        addBlock(c1,Studio.button(this,"系统蓝牙设置",v->startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))),8);
        dashboard.mount(Dashboard.CONNECT,c1);
        dashboard.mount(Dashboard.CONNECT,history.view());
        LinearLayout transport=Studio.card(this,"连接偏好");
        addBlock(transport,spinRow,10);
        addBlock(transport,hint("更改后重新连接生效。自动模式优先使用耳机支持的链路，失败时尝试另一种。"),6);
        dashboard.mount(Dashboard.CONNECT,transport);

        // ---- State card ------------------------------------------------------
        LinearLayout c2 = card();
        c2.addView(sectionTitle("设备状态"));
        batteryText = tv("左耳 —   右耳 —   充电仓 —", 17, COLOR_TEXT, true);
        addBlock(c2, batteryText, 8);
        stateText = tv("模式：—    高品质音频：—    音效：—", 13, COLOR_MUTED, false);
        addBlock(c2, stateText, 4);
        versionText = tv("固件版本：—", 12, COLOR_MUTED, false);
        addBlock(c2, versionText, 2);
        protocolInfoText = tv("当前协议：未连接 · 单耳可直接操作", 12, COLOR_MUTED, false);
        addBlock(c2, protocolInfoText, 2);
        dashboard.mount(Dashboard.CONNECT,c2);

        // ---- Noise mode card -------------------------------------------------
        LinearLayout c3 = card();
        noisePanel = c3;
        c3.addView(sectionTitle("噪声控制"));

        LinearLayout modeRow = row();
        int index=4;
        for(String key:new String[]{"anc","trans","normal","wind"}) {
            LinearLayout item=Studio.column(this);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(dp(72));
            item.addView(new Dashboard.Glyph(this,index++,COLOR_MUTED),dp(30),dp(32));
            TextView label=tv(ProtocolParser.modeLabel(key),13,COLOR_TEXT,false);
            label.setGravity(Gravity.CENTER);
            item.addView(label);
            item.setOnClickListener(v->doMode(key));
            Studio.cell(modeRow,item);
            choices.put(key,item);
        }
        addBlock(c3,modeRow,14);
        Button adaptive=button("自适应降噪");
        adaptive.setOnClickListener(v->doMode("auto"));
        choices.put("auto",adaptive);
        addBlock(c3,adaptive,8);
        ancControl=Studio.column(this);
        transControl=Studio.column(this);
        c3.addView(ancControl);
        c3.addView(transControl);

        ancLevelText = tv("降噪强度：—", 13, COLOR_TEXT, false);
        addBlock(ancControl, ancLevelText, 12);
        ancBar = seekBar();
        addBlock(ancControl, ancBar, 0);
        ancBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                ancLevelText.setText("降噪强度：" + (progress * (seekBar.getMax()==2?2:1) + 1));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int level = seekBar.getProgress() * (seekBar.getMax()==2?2:1) + 1;
                if (!requireConnected()) {
                    refreshUi();
                    return;
                }
                byte[] f = isUltra()?ExtraCommands.zt(6,0x87,(level-1)/2):codec.setAncLevel(level);
                if (f == null) {
                    logLine("当前协议不支持降噪强度调节");
                    refreshUi();
                    return;
                }
                if(codec.profile()!=ProtocolCodec.Profile.RSV2) state.ancLevel = level;
                refreshUi();
                logLine("降噪强度 → " + level);
                enqueue(f, "降噪强度 " + level);
            }
        });

        transLevelText = tv("通透强度：—", 13, COLOR_TEXT, false);
        addBlock(transControl, transLevelText, 12);
        transBar = seekBar();
        addBlock(transControl, transBar, 0);
        transBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                transLevelText.setText("通透强度：" + (progress * (seekBar.getMax()==2?2:1) + 1));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int level = seekBar.getProgress() * (seekBar.getMax()==2?2:1) + 1;
                if (!requireConnected()) {
                    refreshUi();
                    return;
                }
                byte[] f = isUltra()?ExtraCommands.zt(6,0x84,(level-1)/2):codec.setTransLevel(level);
                if (f == null) {
                    logLine("当前协议不支持通透强度调节");
                    refreshUi();
                    return;
                }
                if(codec.profile()!=ProtocolCodec.Profile.RSV2) state.transLevel = level;
                refreshUi();
                logLine("通透强度 → " + level);
                enqueue(f, "通透强度 " + level);
            }
        });
        addBlock(root,c3,14);

        // ---- Quality card ----------------------------------------------------
        LinearLayout c4 = card();
        c4.addView(sectionTitle("高品质音频"));
        audioSummary=hint("");
        addBlock(c4,audioSummary,4);
        LinearLayout codecRow = row();
        for(String key:new String[]{"aac","ldac","lhdc","lc3"}) {
            Button item=rowButton(ProtocolParser.codecLabel(key),v->doCodec(key));
            codecRow.addView(item);
            choices.put(key,item);
        }
        addBlock(c4,codecRow,8);
        Button combined=button("LDAC+LHDC");
        combined.setOnClickListener(v->doCodec("LDAC+LHDC"));
        choices.put("LDAC+LHDC",combined);
        addBlock(c4,combined,4);
        eqPanel=Studio.column(this);
        addBlock(c4,eqPanel,14);
        eqPanel.addView(sectionTitle("音效预设"));
        LinearLayout eqRow = row();
        for(String key:new String[]{"hifi","pop","rock","light"}) {
            Button item=rowButton(ProtocolParser.eqLabel(key),v->doEq(key));
            eqRow.addView(item);
            choices.put(key,item);
        }
        addBlock(eqPanel,eqRow,8);
        Studio.add(root,c4,14);
        LinearLayout shortcuts=card();
        shortcuts.addView(dashboard.entry("耳机设置与查找",Dashboard.SETTINGS));
        shortcuts.addView(dashboard.entry("触控与个性化",Dashboard.OPTIONS));
        root.addView(shortcuts);

        // ---- Other controls --------------------------------------------------
        LinearLayout c5 = card();
        c5.addView(sectionTitle("使用偏好"));
        gameSwitch = toggle("游戏模式");
        detectionSwitch = toggle("入耳检测");
        touchSwitch = toggle("触控");
        spatialSwitch = toggle("空间音频");
        dualSwitch = toggle("双设备连接");
        addBlock(c5, gameSwitch, 6);
        addBlock(c5, detectionSwitch, 2);
        addBlock(c5, touchSwitch, 2);
        addBlock(c5, spatialSwitch, 2);
        addBlock(c5, dualSwitch, 2);

        gameSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                onToggle(gameSwitch, isChecked, 0);
            }
        });
        detectionSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                onToggle(detectionSwitch, isChecked, 1);
            }
        });
        touchSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                onToggle(touchSwitch, isChecked, 2);
            }
        });
        spatialSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                onToggle(spatialSwitch, isChecked, 3);
            }
        });
        dualSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                onToggle(dualSwitch, isChecked, 4);
            }
        });

        addBlock(c5, tv("查找耳机", 13, COLOR_TEXT, true), 10);
        findRow = row();
        findRow.addView(rowButton("左耳", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doFind(1);
            }
        }));
        findRow.addView(rowButton("右耳", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doFind(2);
            }
        }));
        findRow.addView(rowButton("双耳", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doFind(3);
            }
        }));
        findRow.addView(rowButton("停止", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doFind(0);
            }
        }));
        addBlock(c5, findRow, 2);
        dashboard.mount(Dashboard.SETTINGS,c5);

        // ---- Log card --------------------------------------------------------
        LinearLayout c6 = card();
        LinearLayout logHeader = row();
        TextView logTitle = sectionTitle("通信日志");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        logHeader.addView(logTitle, titleLp);
        Button clear = button("清空");
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(dp(72), dp(36));
        clear.setLayoutParams(clearLp);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                logLines.clear();
                if (logText != null) logText.setText("");
            }
        });
        logHeader.addView(clear);
        c6.addView(logHeader);

        logScroll = new ScrollView(this);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(400));
        logLp.setMargins(0, dp(8), 0, 0);
        logScroll.setLayoutParams(logLp);
        logText = tv("等待连接…", 11, COLOR_MUTED, false);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setTextIsSelectable(true);
        logScroll.addView(logText);
        c6.addView(logScroll);
        dashboard.mount(Dashboard.LOG,c6);
        LinearLayout management=card();
        management.addView(dashboard.entry("设备连接",Dashboard.CONNECT));
        management.addView(dashboard.entry("通信日志",Dashboard.LOG));
        management.addView(Languages.setting(this));
        Switch dark=toggle("深色模式");
        dark.setChecked(prefs.getBoolean("dark",false));
        dark.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean("dark",on).apply();
            recreate();
        });
        management.addView(dark);
        dashboard.me.addView(management);
        dashboard.me.addView(about.view());

        protocolSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (prefs != null) prefs.edit().putInt("proto", position).apply();
                refreshUi();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        transportSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (prefs != null) prefs.edit().putInt("transport2", position).apply();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        return dashboard.root;
    }

    // ------------------------------------------------------------- prefs/state

    private void restorePrefs() {
        protocolSpinner.setSelection(prefs.getInt("proto", 0));
        transportSpinner.setSelection(prefs.getInt("transport2", 0));
        String addr = prefs.getString("addr", null);
        String name = prefs.getString("name", "");
        if (addr != null && !addr.isEmpty()) {
            targetAddress = addr;
            targetName = name;
            targetText.setText("上次选择的设备：" + (name == null || name.isEmpty() ? addr : name)
                    + "\n" + addr + " · " + DeviceCatalog.describe(name));
        }
        autoConnectSwitch.setChecked(prefs.getBoolean("auto_connect", true));
    }

    private boolean isUltra(){
        return codec!=null && codec.profile()==ProtocolCodec.Profile.ZT && DeviceCatalog.detectProfile(targetName)==codec.profile();
    }

    private void refreshUi() {
        if (batteryText == null) return;
        updatingUi = true;
        batteryText.setText("左耳 " + fmtBattery(state.left, state.leftCharging)
                + "   右耳 " + fmtBattery(state.right, state.rightCharging)
                + "   充电仓 " + fmtBattery(state.caseBattery, state.caseCharging));
        stateText.setText("模式：" + ProtocolParser.modeLabel(state.mode)
                + "    高品质音频：" + ProtocolParser.codecLabel(state.codec)
                + "    音效：" + ProtocolParser.eqLabel(state.eq));
        versionText.setText("固件版本：" + (state.version == null ? "—" : state.version));

        int step=isUltra() || codec!=null&&codec.profile()==ProtocolCodec.Profile.F8?2:1;
        ancBar.setMax(4/step);
        transBar.setMax(4/step);
        if (state.ancLevel >= 1 && state.ancLevel <= 5) {
            if(!ancBar.isPressed()) ancBar.setProgress((state.ancLevel - 1)/step);
            ancLevelText.setText("降噪强度：" + state.ancLevel);
        } else {
            ancLevelText.setText("降噪强度：—");
        }
        if (state.transLevel >= 1 && state.transLevel <= 5) {
            if(!transBar.isPressed()) transBar.setProgress((state.transLevel - 1)/step);
            transLevelText.setText("通透强度：" + state.transLevel);
        } else {
            transLevelText.setText("通透强度：—");
        }

        gameSwitch.setChecked(Boolean.TRUE.equals(state.game));
        detectionSwitch.setChecked(Boolean.TRUE.equals(state.detection));
        touchSwitch.setChecked(Boolean.TRUE.equals(state.touch));
        spatialSwitch.setChecked(Boolean.TRUE.equals(state.spatial));
        dualSwitch.setChecked(Boolean.TRUE.equals(state.dual));

        boolean ready = connected && codec != null;
        boolean ultra=ready&&isUltra();
        DeviceCatalog.Entry model=ready?DeviceCatalog.find(targetName):null;
        if(model!=null && model.profile!=codec.profile()) model=null;
        boolean stars=model!=null && model.isStars();
        noisePanel.setVisibility(model==null||model.hasNoisePanel()?View.VISIBLE:View.GONE);
        eqPanel.setVisibility(model==null||model.hasEqPanel()?View.VISIBLE:View.GONE);
        boolean explorer=ready&&codec.profile()==ProtocolCodec.Profile.F8&&DeviceCatalog.detectProfile(targetName)==ProtocolCodec.Profile.F8;
        dashboard.update(targetName,targetAddress,ready,connecting,state);
        history.update(targetName,targetAddress,ready);
        options.update(ready?codec:null,state,targetName,targetAddress);
        audioSummary.setText(!ready?"连接设备后可切换音频协议":requestedCodec!=null?
                "正在确认切换至 "+ProtocolParser.codecLabel(requestedCodec):"耳机当前设置  ·  "+ProtocolParser.codecLabel(state.codec));
        for(Map.Entry<String,View> option:choices.entrySet()) {
            String key=option.getKey();
            View view=option.getValue();
            boolean selected=ready&&(key.equals(state.mode)||key.equals(state.codec)||key.equals(state.eq));
            boolean available=ready&&(!key.equals("light")||codec.supportsLightEq())&&(!key.equals("aac")||codec.supportsAac()||ultra);
            boolean visible=true;
            if(key.equals("LDAC+LHDC")) visible=ultra;
            if(key.equals("lc3")) visible=stars;
            if(key.equals("lhdc") && model!=null && model.profile!=ProtocolCodec.Profile.RSV2 && !ultra) visible=false;
            if(stars && (key.equals("rock") || key.equals("light"))) visible=false;
            if(key.equals("auto")) visible=ultra || ready&&codec.profile()==ProtocolCodec.Profile.RSV2;
            if(key.equals("wind")&&explorer) visible=false;
            view.setVisibility(visible?View.VISIBLE:View.GONE);
            view.setSelected(selected);
            view.setEnabled(available);
            view.setAlpha(available?1f:.62f);
            Studio.surface(view,selected?Studio.PRIMARY:Studio.BG,14);
            int color=selected?Color.WHITE:Studio.SUB;
            if(view instanceof Button) ((Button)view).setTextColor(color);
            else {
                LinearLayout tile=(LinearLayout)view;
                Dashboard.Glyph icon=(Dashboard.Glyph)tile.getChildAt(0);
                icon.color=color;
                icon.invalidate();
                ((TextView)tile.getChildAt(1)).setTextColor(color);
            }
        }
        protocolInfoText.setText(ready
                ? "当前协议：" + codec.profile().label + " · 单耳可直接操作"
                : "当前协议：未连接 · 单耳可直接操作");
        gameSwitch.setEnabled(ready);
        detectionSwitch.setEnabled(ready);
        touchSwitch.setEnabled(ready);
        spatialSwitch.setEnabled(ready && codec != null && codec.supportsSpatial());
        dualSwitch.setEnabled(ready && codec != null && codec.supportsDual());
        dualSwitch.setVisibility(!ready || codec.supportsDual()?View.VISIBLE:View.GONE);
        for(int i=0;i<findRow.getChildCount();i++){
            boolean canFind=ready && (codec.supportsFind()||ultra);
            findRow.getChildAt(i).setVisibility(ultra&&i==2?View.GONE:View.VISIBLE);
            findRow.getChildAt(i).setEnabled(canFind);
            findRow.getChildAt(i).setAlpha(canFind?1f:.55f);
        }
        boolean levels = ready && (codec.supportsLevels()||isUltra());
        ancControl.setVisibility(levels && (state.mode==null||"anc".equals(state.mode))?View.VISIBLE:View.GONE);
        transControl.setVisibility(levels && (state.mode==null||"trans".equals(state.mode))?View.VISIBLE:View.GONE);
        ancBar.setEnabled(levels);
        transBar.setEnabled(levels);
        updatingUi = false;
    }

    private String fmtBattery(int v, boolean charging) {
        if (v < 0 || v > 100) return "—";
        return v + "%" + (charging ? "(充)" : "");
    }

    private void setStatus(String s) {
        if (statusText != null) statusText.setText(s);
    }

    private void logLine(String msg) {
        if (msg != null) Log.i(TAG, msg);
        if (logText == null) return;
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        logLines.addLast(ts + "  " + msg);
        while (logLines.size() > 160) logLines.removeFirst();
        if(!logPending){logPending=true;main.postDelayed(this::renderLog,100);}
    }

    private boolean logPending;
    private void renderLog(){
        logPending=false;
        logText.setText(TextUtils.join("\n", logLines));
        if (logScroll != null) {
            logScroll.post(new Runnable() {
                @Override
                public void run() {
                    logScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    // --------------------------------------------------------------- permissions

    private boolean hasBtPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                    == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void ensurePermissions(final Runnable action) {
        if (hasBtPermissions()) {
            action.run();
            return;
        }
        pendingPermissionAction = action;
        List<String> req = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            req.add(Manifest.permission.BLUETOOTH_SCAN);
            req.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            req.add(Manifest.permission.ACCESS_FINE_LOCATION);
            req.add(Manifest.permission.BLUETOOTH);
            req.add(Manifest.permission.BLUETOOTH_ADMIN);
        }
        requestPermissions(req.toArray(new String[0]), REQ_PERMISSIONS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if(requestCode>=8501&&requestCode<=8510) recordings.permission(requestCode);
        if (requestCode == REQ_PERMISSIONS) {
            if (hasBtPermissions()) {
                bindAudioProfiles();
                logLine("蓝牙权限已授予");
                Runnable r = pendingPermissionAction;
                pendingPermissionAction = null;
                if (r != null) r.run();
                if (!connected && !connecting && autoConnectSwitch != null
                        && autoConnectSwitch.isChecked()) {
                    main.removeCallbacks(autoConnectTask);
                    main.postDelayed(autoConnectTask, 400);
                }
            } else {
                pendingPermissionAction=null;
                logLine("缺少蓝牙权限：请在系统设置中授予“附近设备/蓝牙”权限");
                setStatus("缺少蓝牙权限");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if(requestCode==8401) sounds.result(requestCode,resultCode,data);
        if(requestCode>=8501&&requestCode<=8510) recordings.result(requestCode,resultCode,data);
        if (requestCode == REQ_ENABLE_BT) {
            boolean scan=pendingScanAfterEnable,connect=pendingConnectAfterEnable;
            pendingScanAfterEnable = false;
            pendingConnectAfterEnable = false;
            if(btAdapter!=null && hasBtPermissions() && btAdapter.isEnabled()){
                if(scan) startScan();
                else if(connect) connectTarget();
            }
        }
    }

    // ------------------------------------------------------------------- scan

    private void startScan() {
        ensurePermissions(new Runnable() {
            @Override
            public void run() {
                if (btAdapter == null) {
                    logLine("本机没有蓝牙适配器");
                    setStatus("无蓝牙适配器");
                    return;
                }
                if (!btAdapter.isEnabled()) {
                    pendingScanAfterEnable = true;
                    pendingConnectAfterEnable = false;
                    try {
                        startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                                REQ_ENABLE_BT);
                    } catch (Exception e) {
                        pendingScanAfterEnable=false;
                        logLine("请在系统设置中打开蓝牙");
                    }
                    return;
                }
                stopScanInternal();
                found.clear();
                renderDeviceList();
                leScanner = btAdapter.getBluetoothLeScanner();
                if (leScanner == null) {
                    logLine("BLE 扫描器不可用");
                    return;
                }
                ScanSettings settings = new ScanSettings.Builder()
                        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
                try {
                    leScanner.startScan(null, settings, scanCallback);
                    scanning = true;
                    setStatus("正在扫描 BLE…");
                    logLine("开始 BLE 扫描");
                    main.postDelayed(scanTimeout,12000);
                } catch (SecurityException e) {
                    logLine("扫描失败：" + e.getMessage());
                }
            }
        });
    }

    @SuppressLint("MissingPermission")
    private void stopScanInternal() {
        main.removeCallbacks(scanTimeout);
        main.removeCallbacks(updateScanList);
        if (scanning && leScanner != null) {
            try {
                leScanner.stopScan(scanCallback);
            } catch (Exception ignored) {
            }
            renderDeviceList();
        }
        scanning = false;
    }

    private void listBonded() {
        ensurePermissions(new Runnable() {
            @Override
            public void run() {
                stopScanInternal();
                found.clear();
                if (btAdapter != null) {
                    try {
                        Set<BluetoothDevice> bonded = btAdapter.getBondedDevices();
                        for (BluetoothDevice d : bonded) {
                            String nm;
                            try {
                                nm = d.getName();
                            } catch (SecurityException e) {
                                nm = null;
                            }
                            if (nm == null || nm.trim().isEmpty()) nm = "未命名设备";
                            found.put(d.getAddress(), new ScanEntry(nm.trim(), d.getAddress(), true));
                        }
                    } catch (SecurityException e) {
                        logLine("读取已配对设备失败：" + e.getMessage());
                    }
                }
                renderDeviceList();
                setStatus("已列出配对设备（" + found.size() + "）");
            }
        });
    }

    private void addScanResult(ScanResult result) {
        if (!scanning || result == null || result.getDevice() == null) return;
        final BluetoothDevice d = result.getDevice();
        final String addr = d.getAddress();
        String nm = null;
        if (result.getScanRecord() != null) {
            nm = result.getScanRecord().getDeviceName();
        }
        if (nm == null) {
            try {
                nm = d.getName();
            } catch (SecurityException ignored) {
            }
        }
        final String name = (nm == null || nm.trim().isEmpty()) ? "未命名设备" : nm.trim();
        android.util.SparseArray<byte[]> data = result.getScanRecord() == null ? null
                : result.getScanRecord().getManufacturerSpecificData();
        final String id = data == null || data.size() == 0 ? null
                : DeviceCatalog.manufacturerId(data.keyAt(0), data.valueAt(0));
        final int rssi = result.getRssi();
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if(!scanning) return;
                ScanEntry e = found.get(addr);
                if (e == null) {
                    e = new ScanEntry(name, addr, false);
                    found.put(addr, e);
                } else if (e.hardwareId == null && !"未命名设备".equals(name)) {
                    e.name = name;
                }
                if (id != null && !e.conflicting) {
                    if (e.hardwareId != null && !id.equals(e.hardwareId)) {
                        e.hardwareId = null;
                        e.conflicting = true;
                        e.name = name;
                    } else {
                        e.hardwareId = id;
                        e.name = id;
                    }
                }
                e.rssi = rssi;
                if(!scanRenderPending){
                    scanRenderPending=true;
                    main.postDelayed(updateScanList,350);
                }
            }
        });
    }

    private boolean scanRenderPending;
    private final Runnable updateScanList=this::renderDeviceList;
    private void renderDeviceList() {
        scanRenderPending=false;
        if (deviceList == null) return;
        deviceList.removeAllViews();
        if (found.isEmpty()) {
            deviceList.addView(hint("还没有设备。点击“扫描 BLE”或“已配对”。"));
            return;
        }
        List<ScanEntry> list = new ArrayList<ScanEntry>(found.values());
        Collections.sort(list, new Comparator<ScanEntry>() {
            @Override
            public int compare(ScanEntry a, ScanEntry b) {
                boolean knownA=DeviceCatalog.find(a.name)!=null, knownB=DeviceCatalog.find(b.name)!=null;
                if(knownA!=knownB) return knownA?-1:1;
                if (a.bonded != b.bonded) return a.bonded ? -1 : 1;
                return Integer.compare(b.rssi, a.rssi);
            }
        });
        for (final ScanEntry e : list) {
            String title = (e.address.equals(targetAddress) ? "✓ " : "")
                    + (e.hardwareId == null ? e.name : DeviceCatalog.find(e.hardwareId).displayName + " · " + e.hardwareId)
                    + (e.bonded ? "  [已配对]" : "");
            String detail = e.address + (e.bonded ? "" : "   RSSI " + e.rssi);
            Button b = deviceButton(title + "\n" + detail + "\n" + DeviceCatalog.describe(e.name),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            selectTarget(e);
                        }
                    });
            deviceList.addView(b);
        }
    }

    private String selectedHardwareId, selectedHardwareAddress, connectedHardwareId;

    private void selectTarget(ScanEntry e) {
        if(!e.address.equals(targetAddress)) {
            manualDisconnect=true;
            disconnectInternal(false);
        }
        targetAddress = e.address;
        targetName = e.name;
        selectedHardwareId = e.hardwareId;
        selectedHardwareAddress = e.address;
        String detect = DeviceCatalog.describe(e.name);
        targetText.setText("已选择：" + e.name + "\n" + e.address + " · " + detect);
        prefs.edit().putString("addr", e.address).putString("name", e.name).apply();
        logLine("选择设备：" + e.name + " / " + e.address + " / " + detect);
        renderDeviceList();
        refreshUi();
        connectTarget();
    }

    private void forgetDevice(String address) {
        getSharedPreferences("device_options",0).edit().remove(address+"/color").remove(address+"/colorId").remove(address+"/nickname").apply();
        if(!address.equals(targetAddress)) return;
        manualDisconnect=true;
        targetAddress=null;
        targetName=null;
        prefs.edit().remove("addr").remove("name").apply();
        targetText.setText("还没有选择设备");
        disconnectInternal(true);
        renderDeviceList();
    }

    // --------------------------------------------------------------- connect

    private ProtocolCodec.Profile resolveProfile() {
        int pos = protocolSpinner.getSelectedItemPosition();
        if (pos == 1) return ProtocolCodec.Profile.F8;
        if (pos == 2) return ProtocolCodec.Profile.RS;
        if (pos == 3) return ProtocolCodec.Profile.RSV2;
        if (pos == 4) return ProtocolCodec.Profile.ZT;
        DeviceCatalog.Entry entry = DeviceCatalog.find(targetName);
        if (entry != null) {
            logLine("自动识别型号：" + DeviceCatalog.describe(targetName));
            return entry.profile;
        }
        ProtocolCodec.Profile p = ProtocolCodec.detect(targetName);
        if (p != null) {
            logLine("自动识别协议：" + p.label + "（" + ProtocolCodec.detectModel(targetName) + "）");
            return p;
        }
        logLine("型号名未命中型号表，自动回退 RS Common V2（可手动切换协议）");
        return ProtocolCodec.Profile.RSV2;
    }

    private boolean chooseAutoUseBle(DeviceCatalog.Entry entry) {
        if (entry == null) return true;
        if (!entry.sppSupport) return true;
        if (!isBonded(targetAddress)) return true;
        if (isLeAudioConnected(targetAddress)) return true;
        return false;
    }

    private String autoTransportReason(DeviceCatalog.Entry entry) {
        if (entry == null) return "型号未识别，默认 BLE";
        if (!entry.sppSupport) return entry.displayName + " 不支持 SPP，用 BLE";
        if (!isBonded(targetAddress)) return entry.displayName + " 支持 SPP 但尚未系统配对，先试 BLE";
        if (isLeAudioConnected(targetAddress)) return entry.displayName + " 当前为 LE Audio 连接，按原版优先 BLE";
        return entry.displayName + " 支持 SPP 且当前非 LE Audio，按原版走 SPP";
    }

    private void connectTarget() {
        if(connected||connecting) disconnectInternal(false);
        manualDisconnect = false;
        connectTargetInternal(false, "手动");
    }

    private void connectTargetInternal(final boolean autoTriggered, final String trigger) {
        if (targetAddress == null || targetAddress.trim().isEmpty()) {
            if (!autoTriggered) {
                setStatus("请先选择设备");
                Toast.makeText(this, Languages.translate("请先选择设备"), Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (!hasBtPermissions()) {
            if (autoTriggered) return;
            ensurePermissions(new Runnable() {
                @Override
                public void run() {
                    connectTargetInternal(false, trigger);
                }
            });
            return;
        }
        if (btAdapter == null) {
            logLine("本机没有蓝牙适配器");
            return;
        }
        if (!btAdapter.isEnabled()) {
            if (!autoTriggered) {
                setStatus("蓝牙未开启");
                logLine("请先打开系统蓝牙");
                pendingConnectAfterEnable=true;
                pendingScanAfterEnable=false;
                try {
                    startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                            REQ_ENABLE_BT);
                } catch (Exception ignored) {
                    pendingConnectAfterEnable=false;
                }
            }
            return;
        }
        stopScanInternal();

        final DeviceCatalog.Entry entry = DeviceCatalog.find(targetName);
        final ProtocolCodec.Profile p = resolveProfile();
        int tp = transportSpinner.getSelectedItemPosition();
        final boolean autoMode = tp == 0;
        boolean useBle;
        if (tp == 1) {
            useBle = true;
        } else if (tp == 2) {
            useBle = false;
        } else {
            useBle = chooseAutoUseBle(entry);
            logLine("自动传输 → " + (useBle ? "BLE" : "SPP") + "（" + autoTransportReason(entry) + "）");
        }
        logLine("连接 " + targetName + " / " + targetAddress + " · " + p.label + " · "
                + (useBle ? "BLE" : "SPP") + (autoTriggered ? "（自动:" + trigger + "）" : ""));
        startConnection(p, useBle, autoMode, false);
    }

    private void startConnection(final ProtocolCodec.Profile p, final boolean useBle,
                                 final boolean autoMode, final boolean fallbackNow) {
        stopScanInternal();
        if (!fallbackNow) {
            connectedHardwareId = targetName != null && targetName.equals(selectedHardwareId)
                    && targetAddress.equals(selectedHardwareAddress) ? selectedHardwareId : null;
            selectedHardwareId = null;
            selectedHardwareAddress = null;
        }
        connectGen++;
        final int gen = connectGen;
        main.postDelayed(()->{
            if(gen!=connectGen||!connecting) return;
            logLine("连接超时");
            boolean retry=autoMode&&!fallbackNow;
            connectGen++;
            if(bleLink!=null) bleLink.disconnect();
            if(sppLink!=null) sppLink.disconnect();
            handleDisconnected("连接超时");
            if(retry) startConnection(p,!useBle,true,true);
            else setStatus("连接超时，请检查耳机状态");
        },14000);
        connected = false;
        connecting = true;
        fallbackUsed = fallbackNow;
        autoTransportMode = autoMode;
        usingBle = useBle;
        sendQueue.clear();
        sendPumpActive = false;
        main.removeCallbacks(pumpTask);

        if (bleLink != null) {
            try {
                bleLink.disconnect();
            } catch (Exception ignored) {
            }
            bleLink = null;
        }
        if (sppLink != null) {
            try {
                sppLink.disconnect();
            } catch (Exception ignored) {
            }
            sppLink = null;
        }

        codec = new ProtocolCodec(p);
        ledger=new CommandLedger();
        parser = new ProtocolParser(p);
        parser.listen(this::message);
        parser.reset();
        state.reset();
        refreshUi();
        setStatus("正在连接 · " + p.label + " / " + (useBle ? "BLE" : "SPP"));

        LinkListener listener = makeListener(gen);
        if (useBle) {
            bleLink = new BleLink(getApplicationContext(), listener);
            DeviceCatalog.Entry entry = DeviceCatalog.find(targetName);
            if (entry != null) {
                bleLink.connectWithUuids(targetAddress, entry.bleServiceUuid,
                        entry.bleWriteUuid, entry.bleNotifyUuid);
            } else {
                bleLink.connect(targetAddress);
            }
        } else {
            sppLink = new SppLink(getApplicationContext(), listener);
            sppLink.connect(targetAddress);
        }
    }

    private void maybeAutoConnect(String reason) {
        boolean autoEnabled = prefs.getBoolean("auto_connect", true);
        boolean permissions = hasBtPermissions();
        boolean adapterOn = permissions && btAdapter != null && btAdapter.isEnabled();
        Log.i(TAG, "自动连接检查(" + reason + "): enabled=" + autoEnabled
                + " connected=" + connected + " connecting=" + connecting
                + " manual=" + manualDisconnect + " perm=" + permissions
                + " adapter=" + adapterOn);
        if (connected || connecting) return;
        if (!autoEnabled && !reconnectAfterCodec) return;
        if (manualDisconnect) return;
        if (!permissions) return;
        if (!adapterOn) return;
        if(reconnectAfterCodec){connectTargetInternal(true,"协议切换");return;}
        if(!foreground || scanning) return;
        if(!audioProfiles.keySet().containsAll(bindingProfiles) && android.os.SystemClock.elapsedRealtime()<profileDeadline){
            main.removeCallbacks(autoConnectTask);
            main.postDelayed(autoConnectTask,200);
            return;
        }
        BluetoothDevice dev = findConnectedKnownDevice();
        if (dev == null && targetAddress != null && isBonded(targetAddress)) {
            try {
                dev = btAdapter.getRemoteDevice(targetAddress);
            } catch (Exception ignored) {
            }
        }
        if (dev == null) dev = findBondedKnownDevice();
        if (dev == null) {
            Log.i(TAG, "自动连接检查: 未找到可用目标（系统已连接或已配对的籁特易耳耳机）");
            return;
        }
        String addr;
        try {
            addr = dev.getAddress();
        } catch (Exception e) {
            return;
        }
        if (addr == null || addr.isEmpty()) return;
        String name = safeDeviceName(dev);
        boolean changed = targetAddress == null || !targetAddress.equalsIgnoreCase(addr);
        boolean nameUpdate = !"未命名设备".equals(name)
                && (changed || DeviceCatalog.find(targetName) == null);
        if (changed) targetAddress = addr;
        if (nameUpdate) targetName = name;
        if (changed || nameUpdate) {
            if (targetText != null) {
                targetText.setText("自动选择：" + targetName + "\n" + targetAddress
                        + " · " + DeviceCatalog.describe(targetName));
            }
            prefs.edit().putString("addr", targetAddress).putString("name", targetName).apply();
        }
        logLine("自动连接触发（" + reason + "）：" + targetName + " / " + targetAddress);
        connectTargetInternal(true, reason);
    }

    private BluetoothDevice findConnectedKnownDevice() {
        List<BluetoothDevice> devs = connectedAudioDevices();
        if (devs.isEmpty()) return null;
        if (targetAddress != null) {
            for (BluetoothDevice d : devs) {
                try {
                    if (targetAddress.equalsIgnoreCase(d.getAddress())) return d;
                } catch (Exception ignored) {
                }
            }
        }
        for (BluetoothDevice d : devs) {
            if (DeviceCatalog.find(safeDeviceName(d)) != null) return d;
        }
        return null;
    }

    private BluetoothDevice findBondedKnownDevice() {
        if (btAdapter == null) return null;
        try {
            Set<BluetoothDevice> bonded = btAdapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    if (DeviceCatalog.find(safeDeviceName(d)) != null) return d;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private final Map<Integer,BluetoothProfile> audioProfiles=new LinkedHashMap<>();
    private final Set<Integer> bindingProfiles=new java.util.HashSet<>();
    private final BluetoothProfile.ServiceListener audioListener=new BluetoothProfile.ServiceListener(){
        @Override public void onServiceConnected(int id,BluetoothProfile proxy){
            if(isDestroyed()||isFinishing()){btAdapter.closeProfileProxy(id,proxy);return;}
            audioProfiles.put(id,proxy);
            if(foreground && !connected && !connecting){
                main.removeCallbacks(autoConnectTask);
                main.postDelayed(autoConnectTask,150);
            }
        }
        @Override public void onServiceDisconnected(int id){audioProfiles.remove(id);}
    };
    private void bindAudioProfiles(){
        if(btAdapter==null || !hasBtPermissions()) return;
        profileDeadline=android.os.SystemClock.elapsedRealtime()+1500;
        for(int id:new int[]{BluetoothProfile.A2DP,BluetoothProfile.HEADSET,BluetoothProfile.LE_AUDIO}){
            if(id==BluetoothProfile.LE_AUDIO && Build.VERSION.SDK_INT<33) continue;
            if(bindingProfiles.contains(id)) continue;
            try {if(btAdapter.getProfileProxy(this,audioListener,id)) bindingProfiles.add(id);}
            catch(RuntimeException e){logLine("音频服务不可用 · "+id);}
        }
    }
    private List<BluetoothDevice> connectedAudioDevices() {
        List<BluetoothDevice> out = new ArrayList<BluetoothDevice>();
        for (BluetoothProfile profile : audioProfiles.values()) {
            try {
                List<BluetoothDevice> list = profile.getConnectedDevices();
                if (list != null) {
                    for (BluetoothDevice d : list) addUniqueDevice(out, d);
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private void addUniqueDevice(List<BluetoothDevice> list, BluetoothDevice device) {
        if (device == null) return;
        try {
            String address = device.getAddress();
            for (BluetoothDevice existing : list) {
                try {
                    if (address.equalsIgnoreCase(existing.getAddress())) return;
                } catch (Exception ignored) {
                }
            }
            list.add(device);
        } catch (Exception ignored) {
        }
    }

    private boolean isLeAudioConnected(String address) {
        if (address == null || btManager == null || Build.VERSION.SDK_INT < 33) return false;
        try {
            BluetoothProfile proxy=audioProfiles.get(BluetoothProfile.LE_AUDIO);
            if(proxy==null) return false;
            List<BluetoothDevice> list = proxy.getConnectedDevices();
            if (list != null) {
                for (BluetoothDevice d : list) {
                    try {
                        if (address.equalsIgnoreCase(d.getAddress())) return true;
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean isBonded(String address) {
        if (address == null || btAdapter == null) return false;
        try {
            Set<BluetoothDevice> bonded = btAdapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    try {
                        if (address.equalsIgnoreCase(d.getAddress())) return true;
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private String safeDeviceName(BluetoothDevice device) {
        if (device == null) return "未命名设备";
        try {
            String name = device.getName();
            if (name != null) {
                name = name.trim();
                if (!name.isEmpty()) return name;
            }
        } catch (Exception ignored) {
        }
        return "未命名设备";
    }

    @SuppressWarnings("deprecation")
    private BluetoothDevice getDeviceExtra(Intent intent) {
        if (intent == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice.class);
            }
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        } catch (Exception e) {
            return null;
        }
    }

    private void registerBtReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(btReceiver, filter);
            }
            receiverRegistered = true;
        } catch (Exception e) {
            logLine("注册蓝牙监听失败：" + e.getMessage());
        }
    }

    private void unregisterBtReceiver() {
        if (!receiverRegistered) return;
        try {
            unregisterReceiver(btReceiver);
        } catch (Exception ignored) {
        }
        receiverRegistered = false;
    }

    private LinkListener makeListener(final int gen) {
        return new LinkListener() {
            @Override
            public void onReady(final String transport) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != connectGen) return;
                        handleReady(transport);
                    }
                });
            }

            @Override
            public void onData(final byte[] data) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != connectGen) return;
                        handleIncoming(data);
                    }
                });
            }

            @Override
            public void onDisconnected(final String reason) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != connectGen) return;
                        handleDisconnected(reason);
                    }
                });
            }

            @Override
            public void onStatus(final String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != connectGen) return;
                        logLine("[链路] " + message);
                    }
                });
            }

            @Override
            public void onError(final String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != connectGen) return;
                        logLine("[链路错误] " + message);
                        if (autoTransportMode && !connected && !fallbackUsed
                                && codec != null) {
                            fallbackUsed = true;
                            final boolean wasBle = usingBle;
                            final ProtocolCodec.Profile p = codec.profile();
                            logLine("自动回退：改试 " + (wasBle ? "SPP" : "BLE"));
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (gen != connectGen || connected) return;
                                    startConnection(p, !wasBle, true, true);
                                }
                            });
                            return;
                        }
                        setStatus("连接出错：" + message);
                    }
                });
            }
        };
    }

    private void handleReady(String transport) {
        connected = true;
        connecting = false;
        main.removeCallbacks(reconnectTask);
        recordings.link(codec,this::sendExtra,targetName);
        if (reconnectAfterCodec) {
            waitedForReboot=true;
            dashboard.feedback("已重连，正在读取音频协议…");
            logLine("重新连接成功，正在读取切换后的音频协议状态…");
        }
        if (targetAddress != null) {
            prefs.edit().putString("addr", targetAddress)
                    .putString("name", targetName == null ? "" : targetName).apply();
        }
        setStatus("已连接 · " + transport + " · "
                + (codec == null ? "" : codec.profile().label));
        logLine("链路就绪：" + transport + " · "
                + (codec == null ? "" : codec.profile().label));
        if (parser != null) parser.reset();
        sendQueue.clear();
        sendPumpActive = false;
        main.removeCallbacks(pumpTask);
        refreshUi();
        scheduleInitQueries();
        logLine("已发送初始化查询；单耳状态也可以操作。");
    }

    private void handleDisconnected(String reason) {
        locating=false;
        main.removeCallbacks(stopLocating);
        connected = false;
        connecting = false;
        sendQueue.clear();
        sendPumpActive = false;
        main.removeCallbacks(pumpTask);
        bleLink = null;
        sppLink = null;
        recordings.link(null,this::sendExtra,null);
        state.reset();
        main.removeCallbacks(readback);
        if(reconnectAfterCodec && !manualDisconnect){
            dashboard.feedback("耳机已断开，正在尝试重新连接…");
            main.removeCallbacks(reconnectTask);
            main.postDelayed(reconnectTask,2600);
        } else dashboard.feedback(null);
        setStatus("连接已断开");
        logLine("断开：" + (reason == null ? "未知原因" : reason));
        refreshUi();
    }

    private void disconnectInternal(boolean user) {
        locating=false;
        main.removeCallbacks(stopLocating);
        connectGen++;
        connected = false;
        connecting = false;
        fallbackUsed = false;
        autoTransportMode = false;
        finishSwitch(null);
        main.removeCallbacks(readback);
        recordings.link(null,this::sendExtra,null);
        state.reset();
        sendQueue.clear();
        sendPumpActive = false;
        main.removeCallbacks(pumpTask);
        if (bleLink != null) {
            try {
                bleLink.disconnect();
            } catch (Exception ignored) {
            }
            bleLink = null;
        }
        if (sppLink != null) {
            try {
                sppLink.disconnect();
            } catch (Exception ignored) {
            }
            sppLink = null;
        }
        setStatus("未连接");
        refreshUi();
        if (user) logLine("已断开连接");
    }

    private void scheduleInitQueries() {
        if (codec == null) return;
        List<byte[]> q = codec.initQueries();
        if(isUltra()) {
            q.add(ExtraCommands.zt(8,1)); // current audio codec
            q.add(ExtraCommands.zt(8,2));
            q.add(ExtraCommands.zt(4,1));
            q.add(ExtraCommands.zt(6,4));
            q.add(ExtraCommands.zt(6,5));
            q.add(ExtraCommands.zt(6,7));
            q.add(ExtraCommands.zt(14,3));
        } else if(codec.profile()==ProtocolCodec.Profile.F8){
            q.add(ProtocolCodec.hex("02 27 01 00 01 05"));
            q.add(ProtocolCodec.hex("00 27 01 00 01 0A"));
        }
        for (byte[] f : q) {
            if (f != null) enqueue(f, "查询/" + codec.profile().label);
        }
    }

    private void refreshState() {
        if (!requireConnected()) return;
        logLine("刷新状态：重新发送初始化查询");
        scheduleInitQueries();
    }

    // ---------------------------------------------------------------- sending

    private boolean requireConnected() {
        if (!connected || codec == null) {
            Toast.makeText(this, Languages.translate("请先连接设备"), Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    private void enqueue(byte[] frame, String label) {
        if (frame == null) return;
        sendQueue.addLast(new PendingSend(frame, label));
        if(codec!=null && codec.profile()==ProtocolCodec.Profile.RSV2){
            int type = frame[3]&255;
            if(type<0x40 && type!=0x2b) syncSoon(readbackDelay(type));
        }
        if (!sendPumpActive) {
            sendPumpActive = true;
            main.post(pumpTask);
        }
    }

    private void sendExtra(byte[] frame,String label){
        if(!requireConnected()||frame==null) return;
        enqueue(frame,label);
        if(codec.profile()==ProtocolCodec.Profile.F8 && frame.length>1 && frame[1]==0x2b) syncSoon();
        if(codec.profile()==ProtocolCodec.Profile.RS && frame.length>3 && frame[3]==0x2b) syncSoon();
    }

    // RSV2 噪声模式(0x09)/EQ(0x2A) 切换需等提示音与切换完成后再回读，避免旧状态覆盖即时 UI
    private static long readbackDelay(int type) {
        return type == 0x09 || type == 0x2a ? MODE_READBACK_MS : DEFAULT_READBACK_MS;
    }

    private void syncSoon(){
        syncSoon(DEFAULT_READBACK_MS);
    }

    private void syncSoon(long delayMs){
        main.removeCallbacks(readback);
        main.postDelayed(readback,delayMs);
    }

    private void message(int seq,int type,byte[] value){
        if(type==0xfe) {
            CommandLedger.Write write=ledger.take(seq,value,android.os.SystemClock.elapsedRealtime());
            if(write==null) return;
            String status=ProtocolCodec.toHex(value);
            logLine("序号 "+seq+" · "+write.label+" · ACK "+status);
            if(!CommandLedger.accepted(value)) {
                String error="耳机未接受「"+write.label+"」（ACK "+status+"）";
                if(write.type==0x2b && requestedCodec!=null) finishSwitch(error);
                else Toast.makeText(this,Languages.translate(error),Toast.LENGTH_LONG).show();
                syncSoon();
            } else if(write.type==0x2b && requestedCodec!=null) {
                dashboard.feedback("耳机已应答，等待重启或状态回报…");
            } else if(write.type<0x40) syncSoon(readbackDelay(write.type));
            return;
        }
        if(type==0x2b && requestedCodec!=null && value.length>0) {
            if(requestedCodec.equals(state.codec)) finishSwitch("耳机已回报 "+ProtocolParser.codecLabel(state.codec));
            else if(waitedForReboot) finishSwitch("重连后耳机回报 "+ProtocolParser.codecLabel(state.codec)+"，目标协议未生效");
        }
        options.message(type,value);
        if(seq>=0 && (type==0x40 || type>=0xe0 && type<=0xe4)) recordings.message(type,value);
    }

    private void finishSwitch(String result){
        requestedCodec=null;
        reconnectAfterCodec=false;
        waitedForReboot=false;
        main.removeCallbacks(switchTimeout);
        main.removeCallbacks(reconnectTask);
        dashboard.feedback(result);
        if(result!=null){
            logLine(result);
            if(!dashboard.home.isShown()) Toast.makeText(this,Languages.translate(result),Toast.LENGTH_LONG).show();
            refreshUi();
        }
    }

    private void handleIncoming(byte[] data) {
        if (!connected || data == null || data.length == 0 || parser == null) return;
        List<String> msgs = parser.feed(data, state);
        if(msgs.isEmpty() || msgs.stream().allMatch(m->m.startsWith("录音数据 · "))) return;
        logLine(data.length>100?"RX · "+data.length+" B":"RX " + shortHex(data));
        if(requestedCodec!=null && (codec.profile()==ProtocolCodec.Profile.F8 || codec.profile()==ProtocolCodec.Profile.ZT)
                && state.codec!=null && msgs.stream().anyMatch(m->m.startsWith("音频协议"))) {
            if(requestedCodec.equals(state.codec)) finishSwitch("耳机已回报 "+ProtocolParser.codecLabel(state.codec));
            else if(waitedForReboot) finishSwitch("重连后耳机回报 "+ProtocolParser.codecLabel(state.codec)+"，目标协议未生效");
        }
        for (String m : msgs) logLine("  " + m);
        refreshUi();
    }

    private String shortHex(byte[] data) {
        if (data.length <= 48) return ProtocolCodec.toHex(data);
        byte[] head = new byte[48];
        System.arraycopy(data, 0, head, 0, 48);
        return ProtocolCodec.toHex(head) + " … (" + data.length + "B)";
    }

    // --------------------------------------------------------------- actions

    private void doMode(String key) {
        if (!requireConnected()) return;
        DeviceCatalog.Entry device=DeviceCatalog.find(targetName);
        boolean explorer=device!=null && device.model.equals("ring") && codec.profile()==ProtocolCodec.Profile.F8;
        byte[] f = "auto".equals(key)?(isUltra()?ExtraCommands.zt(6,0x82,2,0,0,0):codec.v2Command(new byte[]{9,5})):
                codec.setNoiseMode(explorer && "normal".equals(key)?"wind":key);
        if (f == null) {
            logLine("当前协议没有该模式命令：" + key);
            return;
        }
        // 与官方 3.2.1 一致：点击后立即更新本地 UI 状态，后续设备回报会覆盖
        state.mode = key;
        refreshUi();
        logLine("噪声模式 → " + ProtocolParser.modeLabel(key));
        enqueue(f, "噪声模式 " + ProtocolParser.modeLabel(key));
    }

    private void doCodec(final String key) {
        if (!requireConnected()) return;
        if(requestedCodec!=null){Toast.makeText(this,Languages.translate("正在确认上一次切换"),Toast.LENGTH_SHORT).show();return;}
        if ("aac".equals(key) && !codec.supportsAac() && !isUltra()) {
            logLine("当前协议不支持 AAC/SBC 切换");
            return;
        }
        if ("lhdc".equals(key) && !codec.supportsLhdc()) {
            logLine("当前协议不支持 LHDC 切换");
            return;
        }
        final String label = ProtocolParser.codecLabel(key);
        StringBuilder message = new StringBuilder();
        message.append("切换协议至 ").append(label)
                .append("，设备将自动重启，请确认是否继续切换？");
        if ("ldac".equals(key)) {
            message.append("\n\n*LDAC 模式下可能出现严重卡顿现象");
        }
        final int generation=connectGen;
        new Studio.Dialog(this)
                .setTitle("切换高品质音频")
                .setMessage(message.toString())
                .setNegativeButton("取消", null)
                .setPositiveButton("确认", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if(generation==connectGen) sendCodecCommand(key);
                    }
                })
                .show();
    }

    private void sendCodecCommand(String key) {
        if (!requireConnected()) return;
        if ("lc3".equals(key)) {
            DeviceCatalog.Entry model=DeviceCatalog.find(targetName);
            if(model==null || !model.isStars() || codec.profile()!=model.profile) return;
        }
        byte[] f = codec.setCodec(key);
        if(f==null && isUltra()) f=ExtraCommands.ultraAudio(key);
        if (f == null) {
            logLine("当前协议没有该音频协议命令：" + key);
            return;
        }
        requestedCodec=key;
        main.removeCallbacks(readback);
        dashboard.feedback("正在等待耳机确认…");
        main.postDelayed(switchTimeout,45000);
        int generation=connectGen, attempt=++switchAttempt;
        main.postDelayed(()->{
            if(attempt==switchAttempt&&generation==connectGen&&connected&&key.equals(requestedCodec)) scheduleInitQueries();
        },4500);
        main.postDelayed(()->{
            if(attempt==switchAttempt&&generation==connectGen&&connected&&key.equals(requestedCodec)) finishSwitch("未检测到重启，切换尚未确认");
        },12000);
        refreshUi();
        String label = ProtocolParser.codecLabel(key);
        logLine("高品质音频 → " + label);
        enqueue(f, "音频协议 " + label);
        reconnectAfterCodec = true;
        manualDisconnect = false;
        logLine("等待耳机确认切换…");
    }

    private void doEq(String key) {
        if (!requireConnected()) return;
        boolean ultra=isUltra();
        byte[] f=codec.setEq(ultra&&key.equals("hifi")?"pop":ultra&&key.equals("pop")?"hifi":key);
        if (f == null) {
            logLine("当前协议没有该音效命令：" + key);
            return;
        }
        // 与官方 3.2.1 一致：点击后立即更新本地 UI 状态，后续设备回报会覆盖
        state.eq = key;
        refreshUi();
        logLine("音效 → " + ProtocolParser.eqLabel(key));
        enqueue(f, "音效 " + ProtocolParser.eqLabel(key));
    }

    private void onToggle(Switch sw, boolean on, int which) {
        if (updatingUi) return;
        if (!requireConnected()) {
            refreshUi();
            return;
        }
        byte[] f;
        String label;
        switch (which) {
            case 0:
                f = codec.setGame(on);
                label = "游戏模式";
                break;
            case 1:
                f = codec.setEarDetection(on);
                label = "入耳检测";
                break;
            case 2:
                f = codec.setTouch(on);
                label = "触控";
                break;
            case 3:
                f = codec.setSpatial(on);
                label = "空间音频";
                break;
            case 4:
                f = codec.setDual(on);
                label = "双设备连接";
                break;
            default:
                f = null;
                label = "未知";
                break;
        }
        if (f == null) {
            logLine("当前协议不支持：" + label);
            refreshUi();
            return;
        }
        if(codec.profile()!=ProtocolCodec.Profile.RSV2){
            if (which == 0) state.game = on;
            else if (which == 1) state.detection = on;
            else if (which == 2) state.touch = on;
            else if (which == 3) state.spatial = on;
            else if (which == 4) state.dual = on;
        }
        refreshUi();
        logLine(label + " → " + (on ? "开" : "关"));
        enqueue(f, label + (on ? " 开" : " 关"));
    }

    private void doFind(int target) {
        if (!requireConnected()) return;
        if(target!=0){
            int generation=connectGen;
            new Studio.Dialog(this).setTitle("播放查找提示音")
                    .setMessage("提示音音量较大，请先取下耳机。")
                    .setNegativeButton("取消",null).setPositiveButton("播放",(d,w)->{
                        if(generation==connectGen&&connected) sendFind(target);
                    }).show();
        }else sendFind(0);
    }

    private void sendFind(int target){
        byte[] f = isUltra()?ExtraCommands.ultraFind(target):codec.setFind(target);
        if (f == null) {
            logLine("当前协议没有查找耳机命令");
            return;
        }
        String label;
        if (target == 1) label = "左耳";
        else if (target == 2) label = "右耳";
        else if (target == 3) label = "双耳";
        else label = "停止";
        logLine("查找耳机 → " + label);
        locating=target!=0;
        main.removeCallbacks(stopLocating);
        if(locating) main.postDelayed(stopLocating,30000);
        enqueue(f, "查找耳机 " + label);
    }
}
