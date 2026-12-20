package io.github.cjcxj.openbudscontrol;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static io.github.cjcxj.openbudscontrol.Studio.*;

final class RecordPage {
    private static final int MIC = 8501, IMPORT = 8502, EXPORT = 8503, WAV = 8504;
    private static final int INK_COLOR = 0xff142338, MUTED = 0xff586980, ACCENT = 0xff215ae4;
    private final Activity activity;
    private final Context app;
    private final File cache;
    private final OpusFiles files;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService capture = Executors.newSingleThreadExecutor();
    private final ExecutorService receive = Executors.newSingleThreadExecutor();
    private volatile boolean closed;

    private TextView timer, micStatus, device, storage, transferStatus, notice, position;
    private Button record, toggleReceive, playButton;
    private LinearLayout remoteList, localList, transport;
    private SeekBar seek;
    private AlertDialog confirmation;
    private OpusFiles.Item exportItem;
    private View waveform;
    private final float[] levels = new float[39];
    private int shown = 10;

    RecordPage(Activity a) {
        activity = a;
        app = a.getApplicationContext();
        cache = app.getCacheDir();
        files = new OpusFiles(new File(app.getFilesDir(), "recordings"));
    }

    private void post(Runnable action) {
        if (!closed) ui.post(() -> { if (!closed) action.run(); });
    }

    View view() {
        LinearLayout root = column(activity);
        LinearLayout hero = card(activity, "");
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff182959, 0xff476ee2});
        bg.setCornerRadius(dp(activity, 22));
        hero.setBackground(bg);
        add(hero, text(activity, "手机麦克风", 17, 0xffffffff, true), 0);
        timer = text(activity, "00:00", 38, 0xffffffff, true);
        timer.setGravity(Gravity.CENTER);
        timer.setFontFeatureSettings("tnum");
        add(hero, timer, 6);
        waveform = new View(activity) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(dp(activity, 3));
                float y = getHeight() / 2f;
                for (int i = 0; i < 39; i++) {
                    float x = (i + 1) * getWidth() / 40f;
                    float value = recording ? levels[i] : (float) Math.abs(Math.sin(i * 1.2) * Math.sin(i * Math.PI / 38));
                    float h = y * (0.12f + value * .72f);
                    paint.setColor(i == 19 ? 0xffffffff : 0x99cfdeff);
                    canvas.drawLine(x, y - h, x, y + h, paint);
                }
            }
        };
        hero.addView(waveform, new LinearLayout.LayoutParams(-1, dp(activity, 36)));
        micStatus = text(activity, "离开页面时自动停止并保存", 13, 0xffeaf0ff, false);
        micStatus.setGravity(Gravity.CENTER);
        add(hero, micStatus, 6);
        record = button(activity, "开始录音", v -> {
            if (recording) stopRecording(); else requestMic();
        });
        add(hero, record, 12);
        root.addView(hero);

        LinearLayout middle = card(activity, "设备录音");
        device = text(activity, "连接支持录音的耳机后，可接收设备推送。", 14, MUTED, false);
        storage = text(activity, "", 14, INK_COLOR, true);
        transferStatus = text(activity, "", 13, MUTED, false);
        toggleReceive = button(activity, "开启接收", v -> {
            if (receiving) {
                cancelTransfer();
                receiving = false;
                transferStatus.setText("已暂停接收，未完成的分片已取消。");
            } else {
                receiving = true;
                transferStatus.setText("等待设备推送录音，收到后自动保存到本地。");
            }
            updateToggle();
        });
        add(middle, device, 9);
        add(middle, storage, 8);
        add(middle, transferStatus, 8);
        add(middle, toggleReceive, 10);
        remoteList = column(activity);
        add(middle, remoteList, 0);
        root.addView(middle);
        showConnection();

        LinearLayout bottom = card(activity, "本地录音");
        add(bottom, button(activity, "导入音频", v -> choose(null, IMPORT)), 12);
        notice = text(activity, "", 13, ACCENT, false);
        add(bottom, notice, 8);
        transport = column(activity);
        position = text(activity, "", 13, MUTED, false);
        seek = new SeekBar(activity);
        seek.setContentDescription("播放进度");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                if (user && player != null && prepared) player.seekTo(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        add(transport, position, 0);
        add(transport, seek, 6);
        transport.setVisibility(View.GONE);
        add(bottom, transport, 8);
        localList = column(activity);
        add(bottom, localList, 0);
        root.addView(bottom);
        refresh();
        return root;
    }

    private static String clock(long seconds) {
        return seconds < 3600 ? String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    private static String date(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(millis));
    }

    private static String size(long bytes) {
        return bytes < 1024 ? bytes + " B" : bytes < 1048576 ? (bytes / 1024) + " KB"
                : String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
    }

    private volatile boolean recording;
    private boolean saving, waitingPermission;
    private long started;
    // Only the capture executor prepares, stops and releases the recorder.
    private volatile MediaRecorder recorder;
    private File recordingFile;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!closed && recording) {
                timer.setText(clock((SystemClock.elapsedRealtime() - started) / 1000));
                capture.execute(() -> {
                    MediaRecorder current = recorder;
                    if (!recording || current == null) return;
                    try {
                        float peak = (float) Math.sqrt(Math.min(1, current.getMaxAmplitude() / 32767f));
                        post(() -> {
                            if (!recording || recorder != current) return;
                            System.arraycopy(levels, 1, levels, 0, levels.length - 1);
                            levels[levels.length - 1] = peak;
                            waveform.invalidate();
                        });
                    } catch (IllegalStateException ignored) { }
                });
                ui.postDelayed(this, 100);
            }
        }
    };

    private void requestMic() {
        if (closed || saving || waitingPermission) return;
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            waitingPermission = true;
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
        } else startRecording();
    }

    void permission(int request) {
        if (closed || request != MIC || !waitingPermission) return;
        waitingPermission = false;
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            startRecording();
        else micStatus.setText("请允许麦克风权限，再点开始录音。可在系统设置中授权。");
    }

    @SuppressWarnings("deprecation")
    private MediaRecorder newRecorder() {
        return Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(app) : new MediaRecorder();
    }

    private void startRecording() {
        releasePlayer();
        recording = true;
        java.util.Arrays.fill(levels, 0);
        waveform.invalidate();
        record.setText("停止并保存");
        micStatus.setText("正在准备麦克风…");
        timer.setText("00:00");
        capture.execute(() -> {
            try {
                recordingFile = files.temporary();
                MediaRecorder r = recorder = newRecorder();
                r.setAudioSource(MediaRecorder.AudioSource.MIC);
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                r.setAudioChannels(1);
                r.setAudioSamplingRate(44100);
                r.setAudioEncodingBitRate(96000);
                r.setOutputFile(recordingFile.getPath());
                r.setOnErrorListener((ignored, what, extra) -> post(() -> {
                    if (recording && r == recorder) stopRecording();
                }));
                r.prepare();
                if (!recording || closed) {
                    releaseRecorder();
                    post(() -> recordingDone("麦克风尚未就绪，已取消录音。"));
                    return;
                }
                r.start();
                long start = SystemClock.elapsedRealtime();
                post(() -> {
                    if (!recording) return;
                    started = start;
                    micStatus.setText("录音中 · 离开页面时自动保存");
                    tick.run();
                });
            } catch (Exception error) {
                releaseRecorder();
                post(() -> recordingDone("麦克风不可用，请检查权限或关闭占用麦克风的应用后重试。"));
            }
        });
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try { recorder.release(); } catch (RuntimeException ignored) { }
            recorder = null;
        }
        if (recordingFile != null) recordingFile.delete();
        recordingFile = null;
    }

    private void stopRecording() {
        if (!recording) return;
        recording = false;
        saving = true;
        ui.removeCallbacks(tick);
        record.setEnabled(false);
        micStatus.setText("正在保存…");
        capture.execute(() -> {
            if (recorder == null) return;
            boolean ok = false;
            try {
                recorder.stop();
                files.publish(recordingFile, "手机", "麦克风录音.m4a");
                ok = true;
            } catch (Exception ignored) {
                // Android can reject stop() before the encoder has emitted a sample.
            } finally {
                releaseRecorder();
            }
            String status = ok ? "已保存到本地录音" : "未能保存，请检查剩余空间或延长录音后重试。";
            post(() -> recordingDone(status));
        });
    }

    private void recordingDone(String status) {
        recording = saving = false;
        waveform.invalidate();
        micStatus.setText(status);
        record.setEnabled(true);
        record.setText("开始录音");
        refresh();
    }

    private ProtocolCodec codec;
    private String deviceName;
    private boolean receiving;
    private OpusTransfer transfer;
    private volatile int connection;
    private final AtomicInteger pending = new AtomicInteger();
    private long lastProgress;
    private final Runnable timeout = () -> failTransfer("接收超时，请重新推送录音。");

    private boolean v2() {
        return codec != null && codec.profile() == ProtocolCodec.Profile.RSV2;
    }

    // 3.2.1 exposes E0/E1/E3/E4 in the receiver only. No verified request or
    // delete body exists in RsCommonV2Sender. The switch gates local reception.
    void link(ProtocolCodec codec, BiConsumer<byte[], String> send, String deviceName) {
        if (closed || (this.codec == codec && Objects.equals(this.deviceName, deviceName))) return;
        cancelTransfer();
        this.codec = codec;
        this.deviceName = deviceName;
        receiving = v2();
        if (device != null) showConnection();
    }

    private void showConnection() {
        device.setText(codec == null ? "未连接设备 · 手机录音和本地文件可用"
                : !v2() ? "当前连接协议不支持设备录音传输"
                : (deviceName == null ? "已连接" : deviceName) + "\n仅接收设备推送的录音，暂不支持主动拉取。");
        storage.setVisibility(v2() ? View.VISIBLE : View.GONE);
        storage.setText("等待设备上报存储信息和录音列表");
        transferStatus.setVisibility(v2() ? View.VISIBLE : View.GONE);
        transferStatus.setText("收到完整录音后自动保存到本地。");
        toggleReceive.setVisibility(v2() ? View.VISIBLE : View.GONE);
        updateToggle();
        remoteList.removeAllViews();
    }

    private void updateToggle() {
        toggleReceive.setText(receiving ? "暂停接收" : "开启接收");
    }

    void message(int type, byte[] value) {
        if (closed || !v2() || value == null || device == null) return;
        try {
            switch (type) {
                case OpusTransfer.STORAGE:
                    storage.setText(OpusTransfer.storage(value));
                    break;
                case OpusTransfer.LIST:
                    List<OpusTransfer.Entry> entries = OpusTransfer.entries(value);
                    remoteList.removeAllViews();
                    add(remoteList, text(activity, "设备文件 · " + entries.size() + " 条", 15, INK_COLOR, true), 14);
                    for (OpusTransfer.Entry entry : entries) {
                        String info = entry.name + " · " + clock(entry.seconds) + "\n" + OpusTransfer.side(entry.side)
                                + " · 类型 " + entry.type + (entry.timestamp == 0 ? "" : " · " + date(entry.timestamp));
                        add(remoteList, text(activity, info, 13, MUTED, false), 10);
                    }
                    break;
                case OpusTransfer.DATA:
                    if (receiving) enqueue(value);
                    break;
                case OpusTransfer.OPERATION:
                    if (value.length != 0) transferStatus.setText("设备文件操作响应码 " + (value[0] & 255));
                    break;
            }
        } catch (IllegalArgumentException invalid) {
            transferStatus.setText(invalid.getMessage() + "，请重新连接设备后重试。");
        }
    }

    private void enqueue(byte[] value) {
        if (pending.get() >= 2048 || value.length > 254) {
            failTransfer("接收数据过多，请稍后重新推送。");
            return;
        }
        if (transfer == null) {
            transfer = new OpusTransfer(cache);
            transferStatus.setText("正在接收设备录音…");
        }
        OpusTransfer current = transfer;
        byte[] packet = value.clone();
        ui.removeCallbacks(timeout);
        // An end and the next start may arrive in a single notification. Split
        // them here, before any of the queued disk writes run.
        if (packet.length > 0 && packet[0] == 2) {
            transfer = null;
            transferStatus.setText("正在校验并保存设备录音…");
        } else ui.postDelayed(timeout, 30000);
        int session = connection;
        pending.incrementAndGet();
        receive.execute(() -> {
            try {
                if (closed || session != connection) {
                    current.close();
                    return;
                }
                if (current.ended()) return;
                File raw = current.accept(packet);
                int bytes = current.received();
                if (raw != null) {
                    File opus;
                    try (current) {
                        if (closed) return;
                        opus = files.savePackets(raw, "设备", "耳机录音.opus");
                    }
                    // Keep the receive queue available for the next recording during decoding.
                    if (!closed) io.execute(() -> prepareWav(opus));
                    post(() -> {
                        notice.setText("设备录音已保存");
                        if (session == connection && transfer == null && receiving)
                            transferStatus.setText("录音已保存 · 等待下一次推送");
                        refresh();
                    });
                } else if (SystemClock.elapsedRealtime() - lastProgress >= 200) {
                    lastProgress = SystemClock.elapsedRealtime();
                    post(() -> {
                        if (current == transfer) transferStatus.setText("已接收 " + size(bytes));
                    });
                }
            } catch (Exception failure) {
                current.close();
                post(() -> {
                    if (session != connection) return;
                    String reason = "设备录音无法保存，请检查格式和存储空间后重新推送。";
                    if (current == transfer) failTransfer("录音分片缺失或无效，请开启接收后重新推送。");
                    else if (transfer == null) transferStatus.setText(reason);
                    else notice.setText(reason);
                });
            } finally {
                pending.decrementAndGet();
            }
        });
    }

    private void prepareWav(File opus) {
        File temp = null;
        try {
            if (closed || !opus.exists()) return;
            temp = files.temporary();
            WavExport.decode(opus, temp);
            if (!closed && opus.exists()) java.nio.file.Files.move(temp.toPath(), OpusFiles.wavFor(opus).toPath());
        } catch (Exception failure) {
            post(() -> notice.setText("已保留 Opus 原件，可在导出时重试 WAV 转换。"));
        } finally {
            if (temp != null) temp.delete();
        }
    }

    private void failTransfer(String reason) {
        cancelTransfer();
        receiving = false;
        transferStatus.setText(reason);
        updateToggle();
    }

    private void cancelTransfer() {
        connection++;
        ui.removeCallbacks(timeout);
        OpusTransfer current = transfer;
        transfer = null;
        if (current != null) receive.execute(current::close);
    }

    private void refresh() {
        if (closed) return;
        io.execute(() -> {
            try {
                List<OpusFiles.Item> items = files.list();
                post(() -> render(items));
            } catch (Exception failure) {
                post(() -> {
                    localList.removeAllViews();
                    add(localList, button(activity, "读取失败，点击重试", v -> refresh()), 10);
                });
            }
        });
    }

    private void render(List<OpusFiles.Item> items) {
        localList.removeAllViews();
        if (items.isEmpty()) {
            add(localList, text(activity, "暂无录音。录制或导入音频后，可在这里播放和导出。", 14, MUTED, false), 8);
        }
        for (OpusFiles.Item item : items.subList(0, Math.min(items.size(), shown))) {
            add(localList, text(activity, item.source + " · " + item.title, 15, INK_COLOR, true), 16);
            File wav = OpusFiles.wavFor(item.file);
            add(localList, text(activity, date(item.modified) + " · " + size(item.size)
                    + (wav.isFile() ? "  +  WAV · " + size(wav.length()) : ""), 13, MUTED, false), 4);
            LinearLayout row = row(activity);
            Button play = primary(activity, "播放", v -> play(item, (Button) v));
            if (item.file.equals(playing)) {
                playButton = play;
                play.setText(prepared ? (player.isPlaying() ? "暂停" : "继续") : "加载中");
            }
            cell(row, play);
            cell(row, button(activity, "导出", v -> {
                confirmation = new Studio.Dialog(activity).setTitle("导出录音")
                        .setItems(new String[]{"保留原格式", "WAV · 16-bit PCM"},
                                (d, which) -> choose(item, which == 0 ? EXPORT : WAV))
                        .setNegativeButton("取消", null).show();
            }));
            cell(row, button(activity, "删除", v -> confirmDelete(item)));
            add(localList, row, 9);
        }
        if (items.size() > shown) add(localList, button(activity, "显示更多", v -> {
            shown += 10;
            render(items);
        }), 12);
    }

    private void confirmDelete(OpusFiles.Item item) {
        confirmation = new Studio.Dialog(activity).setTitle("删除本地录音？")
                .setMessage(item.title + "\n" + date(item.modified) + "\n仅删除本应用内的副本，删除后无法恢复。")
                .setNegativeButton("取消", null).setPositiveButton("删除", (d, which) -> {
                    if (closed) return;
                    if (item.file.equals(playing)) releasePlayer();
                    io.execute(() -> {
                        boolean removed = OpusFiles.remove(item);
                        post(() -> {
                            notice.setText(removed ? "已删除本地副本" : "删除失败，请重试。");
                            refresh();
                        });
                    });
                }).show();
    }

    private void choose(OpusFiles.Item item, int request) {
        if (recording || saving) {
            notice.setText("请先停止录音并等待保存完成。");
            return;
        }
        exportItem = item;
        Intent intent;
        if (item == null) {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "application/ogg", "application/octet-stream"});
        } else {
            String ext = item.title.substring(item.title.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            String mime = "opus".equals(ext) ? "audio/ogg" : MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            String name = item.file.getName();
            if (request == WAV) {
                mime = "audio/wav";
                name = name.replaceFirst("\\.[^.]+$", "") + ".wav";
            }
            intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime != null ? mime : "application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE, name);
        }
        try {
            activity.startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), request);
        } catch (RuntimeException error) {
            exportItem = null;
            notice.setText("无法打开系统文件选择器，请检查后重试。");
        }
    }

    void result(int request, int result, Intent data) {
        if (closed || (request != IMPORT && request != EXPORT && request != WAV)) return;
        OpusFiles.Item item = exportItem;
        exportItem = null;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) || (request != IMPORT && item == null)) {
            notice.setText("文件选择已失效，请重新选择。");
            return;
        }
        boolean importing = request == IMPORT;
        notice.setText(importing ? "正在导入…" : "正在导出…");
        io.execute(() -> {
            ContentResolver resolver = app.getContentResolver();
            try {
                if (importing) importAudio(resolver, uri);
                else {
                    File companion = OpusFiles.wavFor(item.file);
                    boolean convert = request == WAV && !companion.isFile();
                    File source = convert ? File.createTempFile("audio-", ".wav", cache)
                            : request == WAV ? companion : item.file;
                    try {
                        if (convert) WavExport.decode(item.file, source);
                        try (InputStream in = new FileInputStream(source);
                             OutputStream out = resolver.openOutputStream(uri, "wt")) {
                            OpusFiles.copy(in, out, source.length());
                        }
                    } finally {
                        if (convert) source.delete();
                    }
                }
                post(() -> {
                    notice.setText(importing ? "已导入本地录音" : "导出完成");
                    if (importing) refresh();
                });
            } catch (Exception failure) {
                post(() -> notice.setText(importing ? "导入失败，请选择 256 MB 以内的有效音频后重试。"
                        : request == WAV ? "WAV 转换失败，请检查空间或选择原格式。"
                        : "导出失败，请检查存储空间或更换目录重试。"));
            }
        });
    }

    private void importAudio(ContentResolver resolver, Uri uri) throws Exception {
        String name = "音频";
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = OpusFiles.clean(c.getString(0));
        }
        File temp = files.temporary();
        try {
            try (InputStream in = resolver.openInputStream(uri); OutputStream out = new FileOutputStream(temp)) {
                OpusFiles.copy(in, out, OpusFiles.IMPORT_LIMIT);
            }
            try (FileInputStream in = new FileInputStream(temp)) {
                byte[] magic = new byte[4];
                if (in.read(magic) != 4) throw new IllegalArgumentException();
                if (name.toLowerCase(Locale.ROOT).endsWith(".opus")
                        && !(magic[0] == 'O' && magic[1] == 'g' && magic[2] == 'g' && magic[3] == 'S')) {
                    files.savePackets(temp, "导入", name);
                    return;
                }
                MediaMetadataRetriever metadata = new MediaMetadataRetriever();
                try {
                    metadata.setDataSource(in.getFD(), 0, temp.length());
                    if (!"yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)))
                        throw new IllegalArgumentException();
                } finally {
                    metadata.release();
                }
            }
            files.publish(temp, "导入", name);
        } finally {
            temp.delete();
        }
    }

    private MediaPlayer player;
    private File playing;
    private boolean prepared;
    private AudioFocusRequest focus;
    private boolean monitoringOutput;
    private final BroadcastReceiver outputChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!closed && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) releasePlayer();
        }
    };
    private final Runnable progress = new Runnable() {
        @Override public void run() {
            if (closed || player == null || !prepared) return;
            int now = player.getCurrentPosition();
            seek.setProgress(now);
            position.setText(clock(now / 1000) + " / " + clock(seek.getMax() / 1000));
            if (player.isPlaying()) ui.postDelayed(this, 300);
        }
    };

    private void play(OpusFiles.Item item, Button button) {
        if (recording || saving) {
            notice.setText("请先停止录音并等待保存完成。");
            return;
        }
        if (item.file.equals(playing)) {
            if (prepared) {
                if (player.isPlaying()) {
                    player.pause();
                    abandonFocus();
                    playButton.setText("继续");
                } else resumePlayer();
            }
            return;
        }
        releasePlayer();
        playButton = button;
        playing = item.file;
        button.setText("加载中");
        notice.setText(item.title);
        try (FileInputStream in = new FileInputStream(playing)) {
            MediaPlayer p = player = new MediaPlayer();
            p.setAudioAttributes(attributes());
            p.setDataSource(in.getFD());
            p.setOnPreparedListener(mp -> {
                if (mp != player || closed) return;
                prepared = true;
                seek.setMax(Math.max(1, mp.getDuration()));
                transport.setVisibility(View.VISIBLE);
                resumePlayer();
            });
            p.setOnCompletionListener(mp -> { if (mp == player) releasePlayer(); });
            p.setOnErrorListener((mp, what, extra) -> {
                if (mp == player) playbackError();
                return true;
            });
            p.prepareAsync();
        } catch (Exception failure) {
            playbackError();
        }
    }

    private AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    private void resumePlayer() {
        try {
            MediaPlayer current = player;
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes()).setOnAudioFocusChangeListener(change -> {
                        if (current == player && change < 0) releasePlayer();
                    }, ui).build();
            if (app.getSystemService(AudioManager.class).requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                releasePlayer();
                notice.setText("当前无法播放，请稍后重试。");
                return;
            }
            IntentFilter noisy = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(outputChanged, noisy, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(outputChanged, noisy);
            monitoringOutput = true;
            player.start();
            playButton.setText("暂停");
            ui.removeCallbacks(progress);
            progress.run();
        } catch (RuntimeException failure) {
            playbackError();
        }
    }

    private void playbackError() {
        releasePlayer();
        notice.setText("播放失败，请检查文件格式后重试，或导出到其他播放器。");
    }

    private void abandonFocus() {
        if (monitoringOutput) app.unregisterReceiver(outputChanged);
        monitoringOutput = false;
        if (focus != null) app.getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        focus = null;
    }

    private void releasePlayer() {
        ui.removeCallbacks(progress);
        if (player != null) player.release();
        player = null;
        playing = null;
        prepared = false;
        if (playButton != null) playButton.setText("播放");
        playButton = null;
        if (transport != null) transport.setVisibility(View.GONE);
        abandonFocus();
    }

    void pause() {
        if (closed) return;
        stopRecording();
        releasePlayer();
    }

    void close() {
        if (closed) return;
        pause();
        closed = true;
        if (confirmation != null) confirmation.dismiss();
        cancelTransfer();
        ui.removeCallbacksAndMessages(null);
        capture.shutdown();
        receive.shutdown();
        io.shutdownNow();
    }
}
