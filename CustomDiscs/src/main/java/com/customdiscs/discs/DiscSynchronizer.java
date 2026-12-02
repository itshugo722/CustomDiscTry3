package com.customdiscs.discs;

import com.customdiscs.audio.*;
import com.customdiscs.resourcepack.PackBuilder;
import com.customdiscs.resourcepack.PackDisc;
import com.customdiscs.resourcepack.PackResult;
import com.customdiscs.textures.TextureSelector;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Scans the music/texture folders, converts audio, assigns textures and builds the resource pack.
 * Contains no Bukkit calls and is blocking: always run it on a worker thread.
 */
public final class DiscSynchronizer {

    public record SyncSettings(Path musicDir, Path specificDir, Path randomDir, Path cacheDir, Path packZip,
                               Set<String> extensions, AudioSettings audio, boolean useSpecific, boolean useRandom,
                               boolean generatePack, int packMajor, int packMinor, String packDescription,
                               String defaultModel) {}

    public record SyncResult(Map<String, DiscRecord> discs, PackResult pack, List<String> warnings,
                             int added, int updated, int removed, int failed, int unchanged,
                             boolean ffmpegAvailable, String ffmpegProblem) {}

    private final SyncSettings s;
    private final Logger log;
    private final Random random;

    public DiscSynchronizer(SyncSettings settings, Logger log) { this(settings, log, new Random()); }

    public DiscSynchronizer(SyncSettings settings, Logger log, Random random) {
        this.s = settings;
        this.log = log;
        this.random = random;
    }

    public SyncResult sync(Map<String, DiscRecord> previous) {
        List<String> warnings = new ArrayList<>();
        int added = 0, updated = 0, removed = 0, failed = 0, unchanged = 0;

        try {
            Files.createDirectories(s.musicDir());
            Files.createDirectories(s.specificDir());
            Files.createDirectories(s.randomDir());
            Files.createDirectories(s.cacheDir());
        } catch (IOException e) {
            String msg = "Cannot create plugin folders: " + e.getMessage();
            log.severe(msg);
            return new SyncResult(new TreeMap<>(previous), PackResult.failure(s.packZip(), msg),
                    List.of(msg), 0, 0, 0, 0, 0, false, msg);
        }

        AudioConverter converter = new AudioConverter(s.audio(), log);
        TextureSelector textures = new TextureSelector(s.specificDir(), s.randomDir(), s.useSpecific(),
                s.useRandom(), random, log);
        textures.scan();

        // 1. Find music files and derive stable IDs (first file wins on duplicate IDs).
        Map<String, Path> byId = new LinkedHashMap<>();
        for (Path file : listMusic()) {
            String base = baseName(file.getFileName().toString());
            String id = DiscIds.toId(base);
            Path existing = byId.putIfAbsent(id, file);
            if (existing != null) {
                String w = "Duplicate disc ID '" + id + "': '" + file.getFileName() + "' ignored because '"
                        + existing.getFileName() + "' already uses it. Rename one of the files.";
                log.warning(w);
                warnings.add(w);
            }
        }

        // 2. Convert / reuse audio and build records.
        Map<String, DiscRecord> out = new TreeMap<>();
        boolean needsFfmpeg = false;
        for (Map.Entry<String, Path> e : byId.entrySet()) {
            String id = e.getKey();
            Path file = e.getValue();
            String fileName = file.getFileName().toString();
            String ext = extension(fileName);
            DiscRecord prev = previous.get(id);
            Path ogg = s.cacheDir().resolve(id + ".ogg");
            try {
                String sig = Files.size(file) + ":" + Files.getLastModifiedTime(file).toMillis() + ":"
                        + s.audio().signature() + ":" + ext;
                double duration;
                boolean reused = prev != null && sig.equals(prev.signature()) && prev.durationSeconds() > 0
                        && Files.isRegularFile(ogg);
                if (reused) {
                    duration = prev.durationSeconds();
                } else {
                    duration = prepareAudio(converter, file, ext, ogg, warnings);
                    log.info("Prepared audio for disc '" + id + "' (" + fileName + ", "
                            + String.format(Locale.ROOT, "%.1f", duration) + "s)");
                }
                String tex = textures.assign(id, prev == null ? null : prev.texture());
                String display = DiscIds.toDisplayName(baseName(fileName));
                long first = prev == null ? System.currentTimeMillis() : prev.firstSeen();
                DiscRecord rec = new DiscRecord(id, display, fileName, ext, duration, tex, true, sig, first);
                out.put(id, rec);
                if (prev == null || !prev.available()) added++;
                else if (!reused) updated++;
                else unchanged++;
            } catch (AudioException ex) {
                failed++;
                if (ex.isFfmpegMissing()) needsFfmpeg = true;
                String w = "Cannot register '" + fileName + "': " + ex.getMessage();
                log.severe(w);
                warnings.add(w);
                if (prev != null) out.put(id, prev.withAvailable(false));
            } catch (IOException ex) {
                failed++;
                String w = "Cannot register '" + fileName + "': " + ex.getMessage();
                log.severe(w);
                warnings.add(w);
                if (prev != null) out.put(id, prev.withAvailable(false));
            }
        }

        // 3. Discs whose file disappeared stay in the registry (for stats) but become unavailable.
        for (DiscRecord prev : previous.values()) {
            if (!out.containsKey(prev.id())) {
                if (prev.available()) {
                    removed++;
                    log.info("Music file for disc '" + prev.id() + "' (" + prev.sourceFile()
                            + ") is gone; the disc is now unavailable. Statistics are kept.");
                }
                out.put(prev.id(), prev.withAvailable(false));
            }
        }

        // 4. Resource pack.
        PackResult pack;
        if (!s.generatePack()) {
            pack = PackResult.failure(s.packZip(), "Resource pack generation is disabled in config.yml");
        } else {
            List<PackDisc> pd = new ArrayList<>();
            for (DiscRecord r : out.values()) {
                if (!r.available()) continue;
                Path ogg = s.cacheDir().resolve(r.id() + ".ogg");
                if (!Files.isRegularFile(ogg)) {
                    String w = "Audio cache missing for '" + r.id() + "'; it was left out of the pack.";
                    log.warning(w);
                    warnings.add(w);
                    continue;
                }
                pd.add(new PackDisc(r.id(), r.displayName(), ogg, textures.resolve(r.texture())));
            }
            pack = new PackBuilder(s.packDescription(), s.packMajor(), s.packMinor(), s.defaultModel())
                    .build(pd, s.packZip());
            if (!pack.success()) {
                log.severe("Resource pack generation failed: " + pack.error());
                warnings.add("Resource pack generation failed: " + pack.error());
            }
        }

        boolean ffBroken = converter.isKnownUnavailable();
        if (needsFfmpeg || ffBroken) log.severe(AudioConverter.installHelp());
        return new SyncResult(out, pack, warnings, added, updated, removed, failed, unchanged,
                !ffBroken, converter.problem());
    }

    /** Produces the cached OGG for a source file and returns its duration in seconds. */
    private double prepareAudio(AudioConverter converter, Path src, String ext, Path ogg, List<String> warnings)
            throws AudioException, IOException {
        if (ext.equals("ogg") && !converter.checkAvailability()) {
            // Fallback: no FFmpeg, but an .ogg may already be valid Vorbis. Use it as-is.
            Files.copy(src, ogg, StandardCopyOption.REPLACE_EXISTING);
            try {
                OggInfo info = OggInfo.read(ogg);
                if (info.channels() > 1) {
                    String w = src.getFileName() + " is stereo; Minecraft will not play it positionally. "
                            + "Install FFmpeg to auto-convert to mono.";
                    log.warning(w);
                    warnings.add(w);
                }
                return info.durationSeconds();
            } catch (IOException e) {
                Files.deleteIfExists(ogg);
                throw new AudioException("OGG file unusable without FFmpeg: " + e.getMessage(), true);
            }
        }
        converter.convert(src, ogg);
        try {
            OggInfo info = OggInfo.read(ogg);
            if (info.durationSeconds() <= 0) throw new AudioException("converted audio has zero length");
            return info.durationSeconds();
        } catch (IOException e) {
            Files.deleteIfExists(ogg);
            throw new AudioException("converted file is not valid Ogg Vorbis: " + e.getMessage());
        }
    }

    private List<Path> listMusic() {
        try (Stream<Path> st = Files.list(s.musicDir())) {
            return st.filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return !n.startsWith(".") && !n.startsWith("~") && !n.endsWith(".tmp")
                                && s.extensions().contains(extension(n));
                    })
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString().toLowerCase(Locale.ROOT))
                            .thenComparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            log.severe("Cannot read music folder " + s.musicDir() + ": " + e.getMessage());
            return List.of();
        }
    }

    /** Cheap fingerprint of all watched folders, used to detect changes between scans. */
    public static String fingerprint(SyncSettings s) {
        StringBuilder sb = new StringBuilder();
        for (Path dir : List.of(s.musicDir(), s.specificDir(), s.randomDir())) {
            sb.append('[').append(dir.getFileName()).append(']');
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> st = Files.list(dir)) {
                st.filter(Files::isRegularFile).sorted().forEach(p -> {
                    try {
                        sb.append(p.getFileName()).append(':').append(Files.size(p)).append(':')
                                .append(Files.getLastModifiedTime(p).toMillis()).append(';');
                    } catch (IOException ignored) { }
                });
            } catch (IOException ignored) { }
        }
        return sb.toString();
    }

    static String baseName(String fileName) {
        int i = fileName.lastIndexOf('.');
        return i <= 0 ? fileName : fileName.substring(0, i);
    }

    static String extension(String fileName) {
        int i = fileName.lastIndexOf('.');
        return i < 0 ? "" : fileName.substring(i + 1).toLowerCase(Locale.ROOT);
    }
}
