package com.customdiscs.audio;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;

/** Reads duration / format of an Ogg Vorbis file in pure Java (no ffprobe needed). */
public record OggInfo(double durationSeconds, int sampleRate, int channels) {

    public static OggInfo read(Path file) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            long len = f.length();
            if (len < 64) throw new IOException("file is too small to be an Ogg file");
            byte[] head = new byte[(int) Math.min(len, 512)];
            f.readFully(head);
            if (!isCapture(head, 0)) throw new IOException("not an Ogg file");
            int nseg = head[26] & 0xFF;
            int off = 27 + nseg;
            if (off + 16 > head.length) throw new IOException("truncated Ogg header");
            boolean vorbis = head[off] == 0x01 && head[off + 1] == 'v' && head[off + 2] == 'o'
                    && head[off + 3] == 'r' && head[off + 4] == 'b' && head[off + 5] == 'i' && head[off + 6] == 's';
            if (!vorbis) throw new IOException("not Ogg Vorbis (Minecraft only supports Vorbis inside .ogg, not Opus/FLAC)");
            int channels = head[off + 11] & 0xFF;
            int rate = (int) le(head, off + 12, 4);
            if (rate <= 0) throw new IOException("invalid sample rate in Ogg header");

            int tailLen = (int) Math.min(len, 131072);
            byte[] tail = new byte[tailLen];
            f.seek(len - tailLen);
            f.readFully(tail);
            long granule = -1;
            for (int i = tailLen - 27; i >= 0; i--) {
                if (isCapture(tail, i) && tail[i + 4] == 0) {
                    long g = le(tail, i + 6, 8);
                    if (g > 0) { granule = g; break; }
                }
            }
            if (granule <= 0) throw new IOException("could not determine Ogg duration");
            return new OggInfo(granule / (double) rate, rate, channels);
        }
    }

    private static boolean isCapture(byte[] b, int i) {
        return i + 4 <= b.length && b[i] == 'O' && b[i + 1] == 'g' && b[i + 2] == 'g' && b[i + 3] == 'S';
    }

    private static long le(byte[] b, int off, int n) {
        long v = 0;
        for (int i = n - 1; i >= 0; i--) v = (v << 8) | (b[off + i] & 0xFFL);
        return v;
    }
}
