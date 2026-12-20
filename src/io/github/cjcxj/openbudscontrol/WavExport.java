package io.github.cjcxj.openbudscontrol;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Decodes into a private seekable file before opening the destination document. */
final class WavExport {
    private WavExport() { }

    static void decode(File input, File destination) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try (FileInputStream in = new FileInputStream(input);
             RandomAccessFile wav = new RandomAccessFile(destination, "rw")) {
            extractor.setDataSource(in.getFD(), 0, input.length());
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                extractor.selectTrack(i);
                MediaCodec codec = MediaCodec.createDecoderByType(mime);
                try {
                    format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
                    codec.configure(format, null, null, 0);
                    codec.start();
                    write(extractor, codec, wav, MediaFormat.MIMETYPE_AUDIO_OPUS.equals(mime));
                    return;
                } finally { codec.release(); }
            }
            throw new IOException("No audio track");
        } finally { extractor.release(); }
    }

    private static void write(MediaExtractor extractor, MediaCodec codec, RandomAccessFile wav,
                              boolean opus) throws IOException {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean eof = false;
        int rate = 0, channels = 0;
        Decimator filter = null;
        byte[] buffer = new byte[32768];
        wav.setLength(0);
        wav.seek(44);
        long lastProgress = SystemClock.elapsedRealtime();
        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (SystemClock.elapsedRealtime() - lastProgress > 15000) throw new IOException("Decoder stalled");
            int slot = eof ? -1 : codec.dequeueInputBuffer(5000);
            if (slot >= 0) {
                int size = extractor.readSampleData(codec.getInputBuffer(slot), 0);
                eof = size < 0;
                codec.queueInputBuffer(slot, 0, Math.max(0, size), eof ? 0 : extractor.getSampleTime(),
                        eof ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                if (!eof) extractor.advance();
            }
            int index = codec.dequeueOutputBuffer(info, 5000);
            if (index < 0) continue;
            try {
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    MediaFormat output = codec.getOutputFormat(index);
                    int hz = output.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    int count = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (count < 1 || count > 2 || hz <= 0 || hz > 384000 || info.size % (count * 2) != 0
                            || (output.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && output.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT))
                        throw new IOException("Unsupported PCM format");
                    if (rate == 0) {
                        rate = hz;
                        channels = count;
                        // Android decodes the original mono 16 kHz earbud packets at 48 kHz.
                        if (opus && channels == 1 && rate == 48000) filter = new Decimator();
                    } else if (rate != hz || channels != count) throw new IOException("PCM format changed");
                    ByteBuffer pcm = codec.getOutputBuffer(index).order(ByteOrder.LITTLE_ENDIAN);
                    pcm.limit(info.offset + info.size).position(info.offset);
                    while (pcm.hasRemaining()) {
                        int bytes = Math.min(buffer.length, pcm.remaining());
                        if (filter == null) pcm.get(buffer, 0, bytes);
                        else bytes = filter.convert(pcm, bytes, buffer);
                        if (wav.getFilePointer() + bytes > 0xffffffffL) throw new IOException("WAV too large");
                        wav.write(buffer, 0, bytes);
                    }
                    lastProgress = SystemClock.elapsedRealtime();
                }
            } finally { codec.releaseOutputBuffer(index, false); }
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
        }
        if (wav.length() <= 44) throw new IOException("Empty audio");
        if (filter != null) rate /= 3;
        int size = (int) (wav.length() - 44);
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x46464952).putInt(size + 36).putInt(0x45564157).putInt(0x20746d66).putInt(16)
                .putShort((short) 1).putShort((short) channels).putInt(rate).putInt(rate * channels * 2)
                .putShort((short) (2 * channels)).putShort((short) 16).putInt(0x61746164).putInt(size);
        wav.seek(0);
        wav.write(header.array());
    }

    // Low-pass before 3:1 downsampling. Keep history and phase across codec buffers.
    private static final class Decimator {
        private final float[] taps = new float[63];
        private final short[] history = new short[64];
        private int cursor, phase;

        Decimator() {
            double sum = 0;
            for (int i = 0; i < taps.length; i++) {
                double x = Math.PI * (i - 31);
                double sinc = x == 0 ? .30 : Math.sin(.30 * x) / x;
                taps[i] = (float) (sinc * (.54 + .46 * Math.cos(x / 31)));
                sum += taps[i];
            }
            for (int i = 0; i < taps.length; i++) taps[i] /= sum;
        }

        int convert(ByteBuffer pcm, int bytes, byte[] output) {
            int written = 0;
            for (int n = 0; n < bytes; n += 2) {
                history[cursor++ & 63] = pcm.getShort();
                if (++phase != 3) continue;
                phase = 0;
                float sample = 0;
                for (int i = 0; i < taps.length; i++) sample += history[(cursor - 1 - i) & 63] * taps[i];
                int value = Math.max(-32768, Math.min(32767, Math.round(sample)));
                output[written++] = (byte) value;
                output[written++] = (byte) (value >> 8);
            }
            return written;
        }
    }
}
