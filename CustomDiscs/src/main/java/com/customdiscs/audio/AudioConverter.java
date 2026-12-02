package com.customdiscs.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** Converts any FFmpeg-readable audio file to OGG Vorbis for Minecraft. Blocking: call off the main thread. */
public final class AudioConverter {
    private final AudioSettings settings;
    private final Logger log;
    private boolean checked;
    private boolean available;
    private boolean libvorbis;
    private String problem = "";

    public AudioConverter(AudioSettings settings, Logger log) {
        this.settings = settings;
        this.log = log;
    }

    /** Checks (once per instance) that FFmpeg runs and has a Vorbis encoder. */
    public synchronized boolean checkAvailability() {
        if (checked) return available;
        checked = true;
        try {
            Result r = run(List.of(settings.ffmpegPath(), "-hide_banner", "-encoders"), 30, 200_000);
            if (r.exit != 0) {
                problem = "'" + settings.ffmpegPath() + " -encoders' exited with code " + r.exit;
            } else if (r.output.contains(" libvorbis ")) {
                libvorbis = true;
                available = true;
            } else if (r.output.contains(" vorbis ")) {
                available = true; // built-in (experimental) encoder
            } else {
                problem = "this FFmpeg build has no Vorbis encoder (needs libvorbis)";
            }
        } catch (IOException e) {
            problem = "cannot run '" + settings.ffmpegPath() + "' (" + e.getMessage() + ")";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            problem = "interrupted";
        }
        if (!available) log.severe("FFmpeg is not usable: " + problem);
        return available;
    }

    public String problem() { return problem; }

    /** True only if a check already ran and FFmpeg turned out to be unusable (does not trigger a check). */
    public synchronized boolean isKnownUnavailable() { return checked && !available; }

    public static String installHelp() {
        return "Install FFmpeg (https://ffmpeg.org/download.html; e.g. 'apt install ffmpeg', 'brew install ffmpeg', "
                + "'winget install ffmpeg') and make sure it is on the server's PATH, or set audio.ffmpeg-path in config.yml.";
    }

    /** Converts {@code src} to OGG Vorbis at {@code dst} (written atomically). */
    public void convert(Path src, Path dst) throws AudioException {
        if (!checkAvailability()) {
            throw new AudioException("FFmpeg unavailable: " + problem + ". " + installHelp(), true);
        }
        Path tmp = dst.resolveSibling(dst.getFileName() + ".tmp");
        try {
            Files.createDirectories(dst.getParent());
            List<String> cmd = new ArrayList<>(List.of(settings.ffmpegPath(), "-hide_banner", "-loglevel", "error",
                    "-nostdin", "-y", "-i", src.toAbsolutePath().toString(), "-vn", "-map_metadata", "-1"));
            if (libvorbis) {
                cmd.addAll(List.of("-c:a", "libvorbis", "-q:a", Integer.toString(settings.quality())));
            } else {
                cmd.addAll(List.of("-c:a", "vorbis", "-strict", "-2", "-b:a", "128k"));
            }
            if (settings.mono()) cmd.addAll(List.of("-ac", "1"));
            if (settings.sampleRate() > 0) cmd.addAll(List.of("-ar", Integer.toString(settings.sampleRate())));
            cmd.addAll(List.of("-f", "ogg", tmp.toAbsolutePath().toString()));

            Result r = run(cmd, settings.timeoutSeconds(), 4000);
            if (r.timedOut) throw new AudioException("FFmpeg timed out after " + settings.timeoutSeconds() + "s");
            if (r.exit != 0) {
                throw new AudioException("FFmpeg failed (exit " + r.exit + "): " + r.output.strip());
            }
            if (!Files.isRegularFile(tmp) || Files.size(tmp) == 0) {
                throw new AudioException("FFmpeg produced no output (is the file valid audio?)");
            }
            try {
                Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new AudioException("I/O error during conversion: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AudioException("conversion interrupted");
        } finally {
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
        }
    }

    private record Result(int exit, String output, boolean timedOut) {}

    private Result run(List<String> cmd, int timeoutSeconds, int tailChars) throws IOException, InterruptedException {
        Path logFile = Files.createTempFile("customdiscs-ffmpeg", ".log");
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            pb.redirectOutput(logFile.toFile());
            Process p = pb.start();
            p.getOutputStream().close();
            boolean finished;
            try {
                finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                p.destroyForcibly(); // do not leave FFmpeg running when the server shuts down
                throw ie;
            }
            if (!finished) {
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
                return new Result(-1, "", true);
            }
            String out = Files.readString(logFile, StandardCharsets.UTF_8);
            if (out.length() > tailChars) out = out.substring(out.length() - tailChars);
            return new Result(p.exitValue(), out, false);
        } finally {
            Files.deleteIfExists(logFile);
        }
    }
}
