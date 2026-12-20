package io.github.cjcxj.openbudscontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static io.github.cjcxj.openbudscontrol.Studio.*;
import static io.github.cjcxj.openbudscontrol.SoundLibrary.Track;
import static io.github.cjcxj.openbudscontrol.SoundLibrary.clock;

final class SoundPage implements SoundEngine.Listener {
    private static final int PICK = 8401;
    private static final int TITLE = 0xff142338, MUTED = 0xff586980, ACCENT = 0xff215ae4;
    private static final String[] TABS = {"白噪声", "收藏", "队列", "本地"};
    private static final String[] GROUPS = {"全部", "水声", "林野", "静室"};
    private final Activity a;
    private final Context app;
    private final SharedPreferences prefs;
    private final SoundLibrary library = new SoundLibrary();
    private final SoundEngine engine;
    private final Set<String> backgrounds = new LinkedHashSet<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout tabs, list, selectedRow;
    private TextView label, title, status, elapsed, total, notice;
    private Button play, previous, next, mode, timer, mix, open;
    private SeekBar seek;
    private int tab, group;
    private boolean closed, dragging, busy, mixChanged;
    private long deadline;
    private final Runnable ticker = this::tick;

    SoundPage(Activity a) {
        this.a = a;
        app = a.getApplicationContext();
        prefs = app.getSharedPreferences("sound", Context.MODE_PRIVATE);
        engine = new SoundEngine(app, this);
    }

    View view() {
        restore();
        LinearLayout root = column(a);
        LinearLayout player = card(a, "");
        GradientDrawable sky = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff152758, 0xff304fab, 0xff587ef0});
        sky.setCornerRadius(dp(a, 22));
        player.setBackground(sky);
        LinearLayout header = row(a), details = column(a);
        add(details, label = text(a, "", 12, 0xffd9e5ff, false), 0);
        add(details, title = text(a, "", 23, 0xffffffff, true), 4);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(new Landscape(a), dp(a, 90), dp(a, 65));
        add(player, header, 0);
        add(player, status = text(a, "", 13, 0xffe6edff, false), 5);
        seek = new SeekBar(a);
        seek.setContentDescription("播放进度");
        seek.setProgressTintList(ColorStateList.valueOf(0xffffffff));
        seek.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x55ffffff));
        seek.setMinimumHeight(dp(a, 36));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) {
                    elapsed.setText(clock(value));
                    if (!dragging) engine.seek(value);
                }
            }
            public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                engine.seek(bar.getProgress());
            }
        });
        add(player, seek, 6);
        LinearLayout time = row(a);
        cell(time, elapsed = text(a, "00:00", 12, 0xffffffff, false));
        cell(time, total = text(a, "", 12, 0xffffffff, false));
        total.setGravity(Gravity.END);
        add(player, time, 0);
        LinearLayout transport = row(a);
        cell(transport, previous = button(a, "上一首", v -> select(library.next(-1, false))));
        cell(transport, play = primary(a, "播放", v -> toggle()));
        cell(transport, next = button(a, "下一首", v -> select(library.next(1, false))));
        add(player, transport, 13);
        LinearLayout settings = row(a);
        cell(settings, mode = button(a, "", v -> {
            library.mode = (library.mode + 1) % SoundLibrary.MODES.length;
            engine.repeat(library.mode == 0);
            mode.setText(SoundLibrary.MODES[library.mode]);
            save();
        }));
        cell(settings, mix = button(a, "混音", v -> chooseMix()));
        cell(settings, timer = button(a, "睡眠定时", v -> chooseTimer()));
        for (Button setting : new Button[]{mode, mix, timer}) {
            setting.setTextSize(13);
            setting.setBackgroundTintList(ColorStateList.valueOf(0x20ffffff));
            setting.setTextColor(0xffffffff);
        }
        add(player, settings, 8);
        root.addView(player);

        LinearLayout collection = card(a, "声音库");
        add(collection, tabs = row(a), 12);
        add(collection, list = column(a), 4);
        root.addView(collection);
        LinearLayout sources = card(a, "添加声音");
        add(sources, open = primary(a, "导入本地音频", v -> pick()), 12);
        add(sources, notice = text(a, "导入后可离线播放，单个文件不超过 128 MB。", 13, MUTED, false), 10);
        root.addView(sources);
        refresh();
        return root;
    }

    private void restore() {
        for (String id : prefs.getStringSet("files", Collections.emptySet())) {
            if (!id.matches("file-[a-f0-9-]{36}")) continue;
            int ms = prefs.getInt(id + ".ms", 0);
            if (ms > 0) library.tracks.put(id, new Track(id, prefs.getString(id, "本地音频"), "本地", ms));
        }
        if (prefs.contains("queue")) {
            library.queue.clear();
            library.current = null;
            for (String id : prefs.getString("queue", "").split(",")) library.enqueue(id);
        }
        String current = prefs.getString("current", "");
        if (library.queue.contains(current)) library.current = current;
        library.favorites.addAll(prefs.getStringSet("favorites", Collections.emptySet()));
        library.favorites.retainAll(library.tracks.keySet());
        library.mode = Math.floorMod(prefs.getInt("mode", 0), SoundLibrary.MODES.length);
        engine.repeat(library.mode == 0);
    }

    private void save() {
        prefs.edit().putString("queue", String.join(",", library.queue)).putString("current", library.current)
                .putStringSet("favorites", new LinkedHashSet<>(library.favorites)).putInt("mode", library.mode).apply();
    }

    private void refresh() {
        Track track = library.tracks.get(library.current);
        title.setText(track == null ? "队列为空" : track.title);
        label.setText(track == null ? "声景" : track.group + "   /   " + (library.queue.indexOf(track.id) + 1) + " · " + library.queue.size());
        total.setText(clock(track == null ? 0 : track.duration));
        seek.setMax(track == null ? 0 : track.duration);
        for (Button b : new Button[]{play, previous, next, mix}) b.setEnabled(track != null);
        mix.setText(backgrounds.isEmpty() ? "混音" : "混音 +" + backgrounds.size());
        mode.setText(SoundLibrary.MODES[library.mode]);
        if (!engine.active() && !engine.ready()) state(track == null ? "从声音库选一首开始播放" : "就绪 · 点播放开始聆听");
        renderLibrary();
    }

    @Override public void state(String message) {
        if (closed) return;
        status.setText(message);
        play.setText(engine.active() ? "暂停" : "播放");
        if (selectedRow != null && library.current != null) {
            selectedRow.setContentDescription((engine.active() ? "暂停 " : "播放 ") + library.tracks.get(library.current).title);
        }
        seek.setEnabled(engine.ready());
        tick();
    }

    private void tick() {
        main.removeCallbacks(ticker);
        if (closed) return;
        long remaining = deadline - SystemClock.elapsedRealtime();
        if (deadline != 0 && remaining <= 0) {
            deadline = 0;
            engine.pause("睡眠定时已结束");
            return;
        }
        timer.setText(deadline == 0 ? "睡眠定时" : clock(remaining + 999));
        if (!dragging) {
            int position = engine.position();
            seek.setProgress(position);
            elapsed.setText(clock(position));
        }
        if (engine.active() || deadline != 0) main.postDelayed(ticker, 500);
    }

    @Override public void completed() {
        String id = library.next(1, true);
        if (id == null) state("队列播放完毕");
        else select(id);
    }

    private void toggle() {
        if (engine.active()) engine.pause("已暂停");
        else start(0);
    }

    private void start(int position) {
        if (library.current == null) return;
        if (mixChanged && engine.ready()) {
            position = engine.position();
            engine.stop();
        }
        mixChanged = false;
        List<Track> tracks = new ArrayList<>();
        tracks.add(library.tracks.get(library.current));
        for (String id : backgrounds) tracks.add(library.tracks.get(id));
        engine.play(tracks, position);
    }

    private void select(String id) {
        if (id == null || closed) return;
        engine.stop();
        library.enqueue(id);
        library.current = id;
        backgrounds.remove(id);
        save();
        refresh();
        start(0);
    }

    private void chooseTimer() {
        int[] minutes = {0, 5, 10, 15, 30, 45, 60, 90, 120};
        String[] labels = new String[minutes.length];
        for (int i = 0; i < labels.length; i++) labels[i] = i == 0 ? "关闭定时" : minutes[i] + " 分钟";
        new Studio.Dialog(a).setTitle("睡眠定时").setItems(labels, (dialog, i) -> {
            deadline = i == 0 ? 0 : SystemClock.elapsedRealtime() + minutes[i] * 60000L;
            tick();
        }).show();
    }

    private void chooseMix() {
        List<String> ids = new ArrayList<>();
        for (Track track : library.tracks.values()) if (track.builtin() && !track.id.equals(library.current)) ids.add(track.id);
        String[] names = new String[ids.size()];
        boolean[] checked = new boolean[ids.size()];
        Set<String> chosen = new LinkedHashSet<>(backgrounds);
        for (int i = 0; i < ids.size(); i++) {
            names[i] = library.tracks.get(ids.get(i)).title;
            checked[i] = chosen.contains(ids.get(i));
        }
        new Studio.Dialog(a).setTitle("叠加背景声 · 最多两种")
                .setMultiChoiceItems(names, checked, (dialog, index, enabled) -> {
                    if (!enabled) chosen.remove(ids.get(index));
                    else if (chosen.size() < 2) chosen.add(ids.get(index));
                    else {
                        ((AlertDialog) dialog).getListView().setItemChecked(index, false);
                        Toast.makeText(app, Languages.translate("请先取消一种背景声"), Toast.LENGTH_SHORT).show();
                    }
                }).setNegativeButton("取消", null).setPositiveButton("应用", (dialog, which) -> {
                    chosen.remove(library.current);
                    if (chosen.equals(backgrounds)) return;
                    backgrounds.clear();
                    backgrounds.addAll(chosen);
                    if (engine.active()) {
                        int position = engine.position();
                        engine.stop();
                        start(position);
                    } else {
                        // Keep a paused player seekable until the new mix is actually requested.
                        mixChanged = engine.ready();
                    }
                    mix.setText(backgrounds.isEmpty() ? "混音" : "混音 +" + backgrounds.size());
                }).show();
    }

    private void renderLibrary() {
        tabs.removeAllViews();
        list.removeAllViews();
        selectedRow = null;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            View.OnClickListener select = v -> { tab = index; renderLibrary(); };
            cell(tabs, i == tab ? primary(a, TABS[i], select) : button(a, TABS[i], select));
        }
        if (tab == 0) {
            LinearLayout filters = row(a);
            for (int i = 0; i < GROUPS.length; i++) {
                int index = i;
                Button filter = button(a, GROUPS[i], v -> { group = index; renderLibrary(); });
                if (i != group) {
                    filter.setBackgroundTintList(ColorStateList.valueOf(Studio.CARD));
                    filter.setTextColor(Studio.SUB);
                }
                cell(filters, filter);
            }
            add(list, filters, 4);
        }
        Iterable<String> ids = tab == 2 ? library.queue : library.tracks.keySet();
        int count = 0;
        for (String id : ids) {
            Track track = library.tracks.get(id);
            if (tab == 0 && (!track.builtin() || (group != 0 && !GROUPS[group].equals(track.group)))) continue;
            if (tab == 1 && !library.favorites.contains(id)) continue;
            if (tab == 3 && track.builtin()) continue;
            count++;
            boolean selected = id.equals(library.current);
            LinearLayout line = row(a), info = column(a);
            if (selected) selectedRow = info;
            TextView name = text(a, track.title, 15, selected ? ACCENT : TITLE, true);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            add(info, name, 0);
            add(info, text(a, (selected ? "当前 · " : "") + track.group + "  " + clock(track.duration), 12, MUTED, false), 2);
            info.setGravity(Gravity.CENTER_VERTICAL);
            info.setMinimumHeight(dp(a, 54));
            info.setOnClickListener(v -> { if (selected) toggle(); else select(id); });
            info.setContentDescription((selected && engine.active() ? "暂停 " : "播放 ") + track.title);
            line.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            Button star = button(a, library.favorites.contains(id) ? "已收藏" : "收藏", v -> {
                if (!library.favorites.remove(id)) library.favorites.add(id);
                save();
                renderLibrary();
            });
            star.setTextSize(12);
            line.addView(star, dp(a, 56), -2);
            Button more = button(a, tab == 2 ? "编辑" : "更多", v -> options(track));
            more.setContentDescription(track.title + " · " + more.getText());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, 50), -2);
            lp.leftMargin = dp(a, 6);
            line.addView(more, lp);
            add(list, line, 6);
        }
        if (count == 0) add(list, text(a, tab == 1 ? "点声音旁的「收藏」即可在这里找到它。"
                : tab == 2 ? "队列为空，可在「更多」中添加声音。" : "还没有本地音频，可在下方导入。", 14, MUTED, false), 14);
    }

    private void options(Track track) {
        String id = track.id;
        List<String> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        int at = library.queue.indexOf(id);
        if (at < 0) {
            items.add("加入播放队列");
            actions.add(() -> library.enqueue(id));
        } else {
            if (at > 0) {
                items.add("在队列中上移");
                actions.add(() -> library.move(id, -1));
            }
            if (at < library.queue.size() - 1) {
                items.add("在队列中下移");
                actions.add(() -> library.move(id, 1));
            }
            items.add("移出播放队列");
            actions.add(() -> remove(id));
        }
        if (!track.builtin()) {
            items.add("删除本地副本");
            actions.add(() -> confirmDelete(track));
        }
        new Studio.Dialog(a).setTitle(track.title).setItems(items.toArray(new String[0]), (d, index) -> {
            actions.get(index).run();
            save();
            refresh();
        }).show();
    }

    private void remove(String id) {
        if (id.equals(library.current)) engine.stop();
        library.remove(id);
        backgrounds.remove(library.current);
    }

    private void confirmDelete(Track track) {
        new Studio.Dialog(a).setTitle("删除「" + track.title + "」？")
                .setMessage("将删除应用中的音频副本，并移出队列与收藏。源文件会保留。")
                .setNegativeButton("取消", null).setPositiveButton("删除", (d, which) -> {
                    String id = track.id;
                    io.execute(() -> {
                        File file = new File(app.getFilesDir(), id);
                        boolean deleted = !file.exists() || file.delete();
                        main.post(() -> {
                            if (closed) return;
                            if (!deleted) {
                                Toast.makeText(app, Languages.translate("删除失败，请在更多菜单中重试"), Toast.LENGTH_LONG).show();
                                return;
                            }
                            remove(id);
                            library.favorites.remove(id);
                            library.tracks.remove(id);
                            Set<String> files = new LinkedHashSet<>(prefs.getStringSet("files", Collections.emptySet()));
                            files.remove(id);
                            prefs.edit().putStringSet("files", files).remove(id).remove(id + ".ms").apply();
                            save();
                            refresh();
                        });
                    });
                }).show();
    }

    private void pick() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivityForResult(intent, PICK);
        } catch (RuntimeException e) { message(false, "无法打开文件选择器，请稍后重新导入。"); }
    }

    void result(int request, int result, Intent data) {
        if (closed || request != PICK || result != Activity.RESULT_OK || busy) return;
        Uri uri = data == null ? null : data.getData();
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            message(false, "无法读取所选文件，请重新导入。");
            return;
        }
        importAudio(uri);
    }

    private void message(boolean working, String message) {
        busy = working;
        open.setEnabled(!working);
        notice.setText(message);
    }

    private void importAudio(Uri uri) {
        message(true, "正在导入音频…");
        io.execute(() -> {
            String id = "file-" + UUID.randomUUID();
            File file = new File(app.getFilesDir(), id);
            try {
                String name = localTitle(uri);
                try (OutputStream out = new FileOutputStream(file);
                     InputStream in = app.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IOException();
                    SoundLibrary.copy(in, out, SoundLibrary.LOCAL_LIMIT);
                }
                int ms = duration(file);
                Track track = new Track(id, name.substring(0, Math.min(100, name.length())), "本地", ms);
                main.post(() -> {
                    if (closed) { file.delete(); return; }
                    Set<String> files = new LinkedHashSet<>(prefs.getStringSet("files", Collections.emptySet()));
                    files.add(id);
                    prefs.edit().putStringSet("files", files).putString(id, track.title).putInt(id + ".ms", ms).apply();
                    library.tracks.put(id, track);
                    library.enqueue(id);
                    save();
                    tab = 3;
                    refresh();
                    message(false, "已加入本地声音库和播放队列，点名称播放。");
                });
            } catch (Exception e) {
                file.delete();
                main.post(() -> {
                    if (!closed) message(false, "导入失败，请选择不超过 128 MB 的可播放音频重试。");
                });
            }
        });
    }

    private String localTitle(Uri uri) {
        try (Cursor c = app.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !TextUtils.isEmpty(c.getString(0))) return c.getString(0);
        } catch (RuntimeException ignored) { /* A document provider may omit the display name. */ }
        return "本地音频";
    }

    private static int duration(File file) throws IOException {
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            metadata.setDataSource(file.getAbsolutePath());
            if (!"yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))) throw new IOException();
            int ms = Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (ms <= 0) throw new IOException();
            return ms;
        } finally { metadata.release(); }
    }

    void close() {
        closed = true;
        main.removeCallbacks(ticker);
        engine.close();
        io.shutdownNow();
    }

    private static final class Landscape extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Landscape(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            canvas.scale(getWidth() / 90f, getHeight() / 65f);
            paint.setColor(0x20ffffff);
            canvas.drawCircle(56, 24, 23, paint);
            paint.setColor(0xfff4f6ff);
            canvas.drawCircle(56, 24, 14, paint);
            paint.setColor(0xffacc9ff);
            canvas.drawCircle(17, 15, 1.6f, paint);
            canvas.drawCircle(29, 6, 1, paint);
            canvas.drawCircle(80, 18, 1, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(2);
            for (int i = 0; i < 4; i++) {
                int y = 39 + 7 * i;
                path.reset();
                path.moveTo(3 + i * 4, y);
                path.cubicTo(32, y - 15 + i, 43, y + 14, 87 - 4 * i, y - 3);
                paint.setColor(0xccffffff - i * 0x23000000);
                canvas.drawPath(path, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
    }
}
