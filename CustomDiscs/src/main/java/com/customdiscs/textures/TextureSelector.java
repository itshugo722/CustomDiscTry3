package com.customdiscs.textures;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Assigns textures to discs.
 * <ol>
 *   <li>textures/specific/&lt;id&gt;.png always wins.</li>
 *   <li>Otherwise a PNG from textures/random/ is chosen uniformly at random (repeats allowed, no anti-repeat)
 *       and the choice is persisted by the caller so it survives restarts.</li>
 *   <li>Otherwise "default" (vanilla disc model).</li>
 * </ol>
 */
public final class TextureSelector {
    public static final String DEFAULT = "default";

    private final Path specificDir;
    private final Path randomDir;
    private final boolean useSpecific;
    private final boolean useRandom;
    private final Random random;
    private final Logger log;

    private final Map<String, Path> specific = new HashMap<>();   // lower-case id -> file
    private final Map<String, Path> randomFiles = new LinkedHashMap<>(); // file name -> file
    private final List<String> randomNames = new ArrayList<>();

    public TextureSelector(Path specificDir, Path randomDir, boolean useSpecific, boolean useRandom,
                           Random random, Logger log) {
        this.specificDir = specificDir;
        this.randomDir = randomDir;
        this.useSpecific = useSpecific;
        this.useRandom = useRandom;
        this.random = random;
        this.log = log;
    }

    /** Scans both folders, validating every PNG. Warns about unusable files. */
    public void scan() {
        specific.clear();
        randomFiles.clear();
        randomNames.clear();
        if (useSpecific) {
            for (Path p : listPngs(specificDir)) {
                String name = p.getFileName().toString();
                String key = name.substring(0, name.length() - 4).toLowerCase(Locale.ROOT);
                if (validate(p)) specific.put(key, p);
            }
        }
        if (useRandom) {
            for (Path p : listPngs(randomDir)) {
                if (validate(p)) {
                    randomFiles.put(p.getFileName().toString(), p);
                    randomNames.add(p.getFileName().toString());
                }
            }
        }
    }

    /** @param previousRef the reference stored for this disc last time (may be null) */
    public String assign(String discId, String previousRef) {
        Path spec = specific.get(discId.toLowerCase(Locale.ROOT));
        if (spec != null) return "specific:" + spec.getFileName();
        if (previousRef != null && previousRef.startsWith("random:")
                && randomFiles.containsKey(previousRef.substring("random:".length()))) {
            return previousRef; // keep the stored random choice
        }
        if (!randomNames.isEmpty()) {
            return "random:" + randomNames.get(random.nextInt(randomNames.size()));
        }
        return DEFAULT;
    }

    /** Resolves a stored reference to a file, or null if it is "default" / no longer exists. */
    public Path resolve(String ref) {
        if (ref == null) return null;
        if (ref.startsWith("specific:")) {
            String name = ref.substring("specific:".length());
            String key = name.substring(0, Math.max(0, name.length() - 4)).toLowerCase(Locale.ROOT);
            return specific.get(key);
        }
        if (ref.startsWith("random:")) return randomFiles.get(ref.substring("random:".length()));
        return null;
    }

    private List<Path> listPngs(Path dir) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            log.warning("Cannot list texture folder " + dir + ": " + e.getMessage());
            return List.of();
        }
    }

    private boolean validate(Path png) {
        try {
            BufferedImage img = ImageIO.read(png.toFile());
            if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) {
                log.warning("Texture ignored (not a valid PNG): " + png.getFileName());
                return false;
            }
            if (img.getWidth() != img.getHeight()) {
                log.warning("Texture " + png.getFileName() + " is " + img.getWidth() + "x" + img.getHeight()
                        + " (not square); it will look stretched. Use square PNGs such as 16x16 or 32x32.");
            }
            return true;
        } catch (IOException | RuntimeException e) {
            log.warning("Texture ignored (" + png.getFileName() + "): " + e.getMessage());
            return false;
        }
    }
}
