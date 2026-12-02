package com.customdiscs.audio;

public class AudioException extends Exception {
    private static final long serialVersionUID = 1L;

    private final boolean ffmpegMissing;

    public AudioException(String message) { this(message, false); }

    public AudioException(String message, boolean ffmpegMissing) {
        super(message);
        this.ffmpegMissing = ffmpegMissing;
    }

    /** True when the problem is that FFmpeg is not installed / not runnable. */
    public boolean isFfmpegMissing() { return ffmpegMissing; }
}
