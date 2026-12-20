package io.github.cjcxj.openbudscontrol;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Main-thread transport. The worker owns its players until the complete mix is prepared. */
final class SoundEngine {
    interface Listener {
        void state(String message);
        void completed();
    }

    private final Context app;
    private final AudioManager audio;
    private final AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<MediaPlayer> players = new ArrayList<>();
    private Listener listener;
    private AudioFocusRequest focus;
    private Future<?> pending;
    private int generation;
    private boolean registered, playing, repeat;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()) && active())
                pause("耳机已断开，播放已暂停");
        }
    };

    SoundEngine(Context context, Listener listener) {
        app = context.getApplicationContext();
        audio = app.getSystemService(AudioManager.class);
        this.listener = listener;
    }

    boolean active() { return playing || pending != null; }
    boolean ready() { return !players.isEmpty(); }

    int position() {
        try { return ready() ? Math.max(0, players.get(0).getCurrentPosition()) : 0; }
        catch (IllegalStateException e) { return 0; }
    }

    void seek(int ms) {
        if (!ready()) return;
        try {
            for (MediaPlayer p : players) {
                int position = SoundLibrary.seekPosition(ms, p.getDuration(), p == players.get(0));
                p.seekTo(position, MediaPlayer.SEEK_CLOSEST);
            }
        } catch (IllegalStateException e) { fail(); }
    }

    void repeat(boolean enabled) {
        repeat = enabled;
        if (!ready()) return;
        try { players.get(0).setLooping(enabled); }
        catch (IllegalStateException e) { fail(); }
    }

    void play(List<SoundLibrary.Track> mix, int startMs) {
        if (listener == null || active() || mix.isEmpty()) return;
        try {
            if (!registered) {
                IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(unplugged, filter, Context.RECEIVER_NOT_EXPORTED);
                else app.registerReceiver(unplugged, filter);
                registered = true;
            }
            int ticket = ++generation;
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
                    .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change -> {
                        if (ticket == generation && change < 0 && active()) pause("其他应用正在使用音频，已暂停");
                    }, main).build();
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                focus = null;
                listener.state("无法获得音频焦点，请稍后点播放重试");
                return;
            }
            if (ready()) {
                start();
                return;
            }
            pending = worker.submit(() -> prepare(ticket, mix, startMs));
            listener.state("正在准备声音…");
        } catch (RuntimeException e) { fail(); }
    }

    private File source(SoundLibrary.Track track) throws IOException {
        if (!track.builtin()) return new File(app.getFilesDir(), track.id);
        File file = new File(app.getCacheDir(), "sound-v1-" + track.id + ".wav");
        if (file.length() == 44 + SoundLibrary.SECONDS * SoundLibrary.RATE * 2) return file;
        File temp = File.createTempFile("scene-", ".part", app.getCacheDir());
        try {
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
                SoundLibrary.synthesize(track.id, out);
            }
            if (!temp.renameTo(file)) throw new IOException();
            return file;
        } finally { temp.delete(); }
    }

    private void prepare(int ticket, List<SoundLibrary.Track> mix, int startMs) {
        List<MediaPlayer> loaded = new ArrayList<>();
        try {
            for (SoundLibrary.Track track : mix) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                MediaPlayer player = new MediaPlayer();
                loaded.add(player);
                player.setAudioAttributes(attributes);
                try (FileInputStream in = new FileInputStream(source(track))) {
                    player.setDataSource(in.getFD());
                }
                player.prepare();
                if (player.getDuration() <= 0) throw new IOException();
            }
        } catch (IOException | RuntimeException e) {
            release(loaded);
            main.post(() -> { if (ticket == generation) fail(); });
            return;
        }
        main.post(() -> {
            if (ticket != generation) {
                release(loaded);
                return;
            }
            pending = null;
            players.addAll(loaded);
            try {
                for (MediaPlayer p : players) {
                    boolean primary = p == players.get(0);
                    float volume = players.size() == 1 ? 1f : primary ? .68f : .38f;
                    p.setVolume(volume, volume);
                    p.setLooping(!primary || repeat);
                    p.setOnErrorListener((failed, what, extra) -> {
                        if (players.contains(failed)) fail();
                        return true;
                    });
                    if (primary) p.setOnCompletionListener(done -> {
                        if (!playing || !players.contains(done)) return;
                        stop();
                        listener.completed();
                    });
                }
                if (startMs > 0) seek(startMs);
                if (ready()) start();
            } catch (RuntimeException e) { fail(); }
        });
    }

    private void start() {
        for (MediaPlayer p : players) p.start();
        playing = true;
        listener.state(players.size() > 1 ? "正在混音 · " + players.size() + " 路" : "正在播放");
    }

    void pause(String reason) {
        if (listener == null) return;
        try {
            if (playing) for (MediaPlayer p : players) p.pause();
            abandon();
            listener.state(reason);
        } catch (RuntimeException e) { fail(); }
    }

    private void abandon() {
        generation++;
        if (pending != null) pending.cancel(true);
        pending = null;
        playing = false;
        if (focus != null && audio != null) {
            audio.abandonAudioFocusRequest(focus);
            focus = null;
        }
    }

    private static void release(List<MediaPlayer> group) {
        for (MediaPlayer p : group) p.release();
        group.clear();
    }

    private void fail() {
        stop();
        if (listener != null) listener.state("音频无法播放，请点播放重试或换一首");
    }

    void stop() {
        abandon();
        release(players);
    }

    void close() {
        listener = null;
        stop();
        if (registered) app.unregisterReceiver(unplugged);
        registered = false;
        worker.shutdownNow();
    }
}
