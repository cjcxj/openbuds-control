package io.github.cjcxj.openbudscontrol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

final class SoundTest {
    private static int checks;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private static void queue() {
        SoundLibrary lib = new SoundLibrary();
        String first = lib.current, last = lib.queue.get(lib.queue.size() - 1);
        check(lib.queue.size() == lib.tracks.size() && first != null, "playable on first launch");
        check(!lib.enqueue(first) && !lib.enqueue("missing"), "deduplicate and reject unknown IDs");
        check(lib.next(-1, false).equals(last), "previous wraps");
        check(lib.next(1, true).equals(first), "single repeat");
        lib.current = last;
        lib.mode = 1;
        check(lib.next(1, true).equals(first), "queue repeat");
        lib.mode = 2;
        check(lib.next(1, true) == null && lib.next(1, false).equals(first), "natural and manual end");
        lib.move(last, 1);
        lib.move("missing", 1);
        check(lib.next(1, true) == null, "invalid moves ignored");
        lib.move(last, -1);
        check(lib.current.equals(last) && lib.next(1, true) != null, "reorder preserves selection");
        String successor = lib.next(1, false);
        lib.remove(last);
        check(lib.current.equals(successor), "successor selected after removal");
        lib.remove(successor);
        check(lib.current.equals(first), "removing tail wraps to first");
        while (!lib.queue.isEmpty()) lib.remove(lib.current);
        check(lib.current == null && lib.next(-1, false) == null && lib.next(1, true) == null, "empty queue");
        check(lib.enqueue(first) && lib.current.equals(first), "repopulate empty queue");
        check(lib.next(1, true) == null && lib.next(1, false).equals(first), "single sequential track");
        check(SoundLibrary.clock(-1).equals("00:00") && SoundLibrary.clock(59999).equals("00:59"), "clock bounds");
        check(SoundLibrary.clock(3661000).equals("1:01:01"), "hour display");
        check(SoundLibrary.seekPosition(30000, 30000, true) == 29999, "primary seek does not wrap at end");
        check(SoundLibrary.seekPosition(91000, 30000, false) == 1000, "background seek wraps");
        check(SoundLibrary.seekPosition(-1, 30000, true) == 0 && SoundLibrary.seekPosition(100, 0, false) == 0,
                "invalid seek bounds");
    }

    private static void signals() throws Exception {
        Set<Integer> hashes = new HashSet<>();
        for (SoundLibrary.Track track : new SoundLibrary().tracks.values()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            SoundLibrary.synthesize(track.id, out);
            byte[] wav = out.toByteArray();
            try (AudioInputStream stream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
                check(stream.getFormat().getSampleSizeInBits() == 16 && stream.getFormat().getChannels() == 1
                        && !stream.getFormat().isBigEndian(), "PCM format " + track.id);
                check(stream.getFrameLength() * 1000 == track.duration * stream.getFormat().getSampleRate()
                        && stream.getFrameLength() * 2 + 44 == wav.length, "duration " + track.id);
            }
            ByteBuffer pcm = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
            check(pcm.getShort(44) == 0 && pcm.getShort(wav.length - 2) == 0, "loop boundaries " + track.id);
            pcm.position(44);
            double sum = 0, power = 0;
            int peak = 0, frames = pcm.remaining() / 2;
            while (pcm.hasRemaining()) {
                int sample = pcm.getShort();
                sum += sample;
                power += sample * sample;
                peak = Math.max(peak, Math.abs(sample));
            }
            double rms = Math.sqrt(power / frames);
            check(peak < 32767 && rms > 500 && rms < 6000, "audible and unclipped " + track.id);
            check(Math.abs(sum / frames) < 150, "DC offset " + track.id);
            check(hashes.add(Arrays.hashCode(wav)), "distinct signal " + track.id);
        }
        check(hashes.size() >= 6, "scene variety");
        try {
            Thread.currentThread().interrupt();
            SoundLibrary.synthesize("rain", new ByteArrayOutputStream());
            throw new AssertionError("generation did not cancel");
        } catch (InterruptedIOException expected) { checks++; }
        finally { Thread.interrupted(); }
    }

    private static void sources() throws IOException {
        byte[] bytes = new byte[32769];
        bytes[32768] = 73;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SoundLibrary.copy(new ByteArrayInputStream(bytes), out, bytes.length);
        check(Arrays.equals(bytes, out.toByteArray()), "exact size allowed");
        for (byte[] data : new byte[][]{new byte[0], bytes}) {
            out.reset();
            try {
                SoundLibrary.copy(new ByteArrayInputStream(data), out, bytes.length - 1);
                throw new AssertionError("empty or oversized input accepted");
            } catch (IOException expected) { check(out.size() < bytes.length, "limit checked before write"); }
        }
    }

    public static void main(String[] args) throws Exception {
        queue();
        signals();
        sources();
        System.out.println("SoundTest PASS: " + checks + " checks, 7 WAV scenes, queue, timing and source limits");
    }
}
