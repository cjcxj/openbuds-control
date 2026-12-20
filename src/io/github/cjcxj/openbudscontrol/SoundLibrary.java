package io.github.cjcxj.openbudscontrol;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class SoundLibrary {
    static final int SECONDS = 30, RATE = 22050;
    static final int LOCAL_LIMIT = 128 * 1024 * 1024;
    static final String[] MODES = {"单曲循环", "列表循环", "顺序播放"};
    final Map<String, Track> tracks = new LinkedHashMap<>();
    final List<String> queue = new ArrayList<>();
    final Set<String> favorites = new LinkedHashSet<>();
    String current;
    int mode;

    static final class Track {
        final String id, title, group;
        final int duration;

        Track(String id, String title, String group, int duration) {
            this.id = id;
            this.title = title;
            this.group = group;
            this.duration = duration;
        }

        boolean builtin() { return !id.startsWith("file-"); }
    }

    SoundLibrary() {
        scene("rain", "窗边细雨", "水声");
        scene("surf", "远岸潮汐", "水声");
        scene("stream", "石间溪流", "水声");
        scene("wind", "松林晚风", "林野");
        scene("birds", "晨间鸟语", "林野");
        scene("fire", "壁炉微火", "静室");
        scene("white", "纯白噪声", "静室");
        queue.addAll(tracks.keySet());
        current = queue.get(0);
    }

    private void scene(String id, String title, String group) {
        tracks.put(id, new Track(id, title, group, SECONDS * 1000));
    }

    boolean enqueue(String id) {
        if (!tracks.containsKey(id) || queue.contains(id)) return false;
        queue.add(id);
        if (current == null) current = id;
        return true;
    }

    void move(String id, int step) {
        int at = queue.indexOf(id), to = at + step;
        if (at >= 0 && to >= 0 && to < queue.size()) Collections.swap(queue, at, to);
    }

    void remove(String id) {
        int at = queue.indexOf(id);
        if (at < 0) return;
        queue.remove(at);
        if (id.equals(current)) current = queue.isEmpty() ? null : queue.get(at % queue.size());
    }

    // Manual navigation always wraps. Only a natural completion honours repeat/stop.
    String next(int direction, boolean completed) {
        int at = queue.indexOf(current);
        if (at < 0) return null;
        if (completed && mode == 0) return current;
        if (completed && mode == 2 && at == queue.size() - 1) return null;
        return queue.get(Math.floorMod(at + direction, queue.size()));
    }

    static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    static int seekPosition(int ms, int duration, boolean primary) {
        if (duration <= 0 || ms <= 0) return 0;
        return primary ? Math.min(ms, duration - 1) : ms % duration;
    }

    static void copy(InputStream in, OutputStream out, int max) throws IOException {
        byte[] buf = new byte[32768];
        int total = 0, n;
        while ((n = in.read(buf)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (n > max - total) throw new IOException("文件过大");
            out.write(buf, 0, n);
            total += n;
        }
        if (total == 0) throw new IOException("文件为空");
    }

    // Mono PCM with a short fade at both ends for clean loop boundaries.
    static void synthesize(String id, OutputStream out) throws IOException {
        int frames = RATE * SECONDS, bytes = frames * 2;
        ByteBuffer block = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN);
        block.putInt(0x46464952).putInt(36 + bytes).putInt(0x45564157).putInt(0x20746d66);
        block.putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2);
        block.putShort((short) 2).putShort((short) 16).putInt(0x61746164).putInt(bytes);
        Noise noise = new Noise(id);
        for (int i = 0; i < frames; i++) {
            double fade = Math.min(1, Math.min(i, frames - i - 1) / (RATE * .04));
            double sample = noise.sample(i) * fade;
            block.putShort((short) (Math.max(-.94, Math.min(.94, sample)) * 32767));
            if (!block.hasRemaining() || i == frames - 1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                out.write(block.array(), 0, block.position());
                block.clear();
            }
        }
    }

    private static final class Noise {
        final String scene;
        int seed, next, age;
        double bass, soft, gust, level, pitch, phase, impulse, burst;

        Noise(String scene) {
            this.scene = scene;
            seed = scene.hashCode();
        }

        double random() {
            seed ^= seed << 13;
            seed ^= seed >>> 17;
            seed ^= seed << 5;
            return seed / 2147483648.0;
        }

        double sample(int i) {
            double n = random();
            bass += .029 * (n - bass);
            soft += .23 * (n - soft);
            if ((i & 255) == 0) {
                double t = i / (double) RATE;
                gust += .04 * (random() - gust);
                level = .65 + .22 * Math.sin(t * .84) + .12 * Math.sin(t * 1.67) + .38 * gust;
            }
            switch (scene) {
                case "white": return n * .11;
                case "surf": return level * (bass * 1.45 + soft * .21 + n * level * .085);
                case "wind": return (bass * 1.58 + soft * .061) * level;
                case "fire":
                    if (random() > .9991) burst = .09 + .075 * random();
                    burst *= .989;
                    return .69 * bass + n * (.023 + burst) + soft * .064;
                case "birds":
                    if (i >= next) {
                        next = i + (int) (RATE * (.35 + .16 * random() + (random() > .5 ? 1.3 : 0)));
                        age = 0;
                        pitch = 2600 + random() * 950;
                    }
                    double t = age++ / (double) RATE;
                    double bird = 0;
                    if (t < .18) {
                        phase += (pitch + 480 * Math.sin(38 * t) + 140 * Math.sin(103 * t)) * (2 * Math.PI / RATE);
                        bird = .068 * Math.sin(phase) * Math.sin(t * Math.PI / .18);
                    }
                    return bird + level * (.72 * bass + .105 * soft);
                case "rain":
                case "stream":
                    boolean rain = scene.equals("rain");
                    if (i >= next) {
                        next = i + (int) ((rain ? 820 : 510) * (1 + .93 * random()));
                        pitch = (rain ? 3100 : 850) * (1 + .55 * random());
                        impulse = .08 + .055 * random();
                        phase = 0;
                    }
                    pitch *= rain ? .9997 : 1.0007;
                    phase += pitch * (2 * Math.PI / RATE);
                    impulse *= rain ? .981 : .992;
                    double drop = impulse * Math.sin(phase);
                    return drop + (rain ? .105 * n + .14 * soft + level * .41 * bass
                            : .26 * soft + .54 * bass + .039 * n);
                default: throw new IllegalArgumentException("未知声景");
            }
        }
    }
}
