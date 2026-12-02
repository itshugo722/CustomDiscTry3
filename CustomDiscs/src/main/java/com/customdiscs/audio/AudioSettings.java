package com.customdiscs.audio;

/** @param quality libvorbis VBR quality 0-10 (4 is roughly 128 kbps) */
public record AudioSettings(String ffmpegPath, boolean mono, int sampleRate, int quality, int timeoutSeconds) {
    /** Changes whenever a setting affecting the converted output changes, forcing re-conversion. */
    public String signature() {
        return (mono ? "m" : "s") + sampleRate + "q" + quality;
    }
}
