package com.customdiscs.resourcepack;

import com.customdiscs.util.Json;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Builds the resource pack ZIP. Everything lives in the "customdiscs" namespace, so vanilla assets are never
 * touched. The ZIP is reproducible (sorted entries, fixed timestamps) so its SHA-1 only changes when content does.
 */
public final class PackBuilder {
    public static final String NAMESPACE = "customdiscs";
    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");
    private static final LocalDateTime FIXED_TIME = LocalDateTime.of(2020, 1, 1, 0, 0, 0);

    private final String description;
    private final int formatMajor;
    private final int formatMinor;
    private final String defaultModel;

    /**
     * @param formatMajor/formatMinor resource pack format (Minecraft 26.2 = 88.0)
     * @param defaultModel model used when a disc has no texture, e.g. "minecraft:item/music_disc_13"
     */
    public PackBuilder(String description, int formatMajor, int formatMinor, String defaultModel) {
        this.description = description;
        this.formatMajor = formatMajor;
        this.formatMinor = formatMinor;
        this.defaultModel = defaultModel;
    }

    public PackResult build(List<PackDisc> discs, Path zipOut) {
        Path tmp = zipOut.resolveSibling(zipOut.getFileName() + ".tmp");
        try {
            Files.createDirectories(zipOut.toAbsolutePath().getParent());
            TreeMap<String, Object> entries = new TreeMap<>(); // name -> byte[] | Path
            entries.put("pack.mcmeta", mcmeta().getBytes(StandardCharsets.UTF_8));

            StringBuilder sounds = new StringBuilder("{\n");
            boolean first = true;
            for (PackDisc d : discs) {
                if (!ID.matcher(d.id()).matches()) throw new IOException("invalid disc id: " + d.id());
                if (d.ogg() == null || !Files.isRegularFile(d.ogg())) {
                    throw new IOException("missing audio for disc " + d.id());
                }
                String base = "assets/" + NAMESPACE + "/";
                entries.put(base + "sounds/" + d.id() + ".ogg", d.ogg());
                if (!first) sounds.append(",\n");
                first = false;
                sounds.append("  ").append(Json.quote(d.id())).append(": {\n")
                        .append("    \"sounds\": [\n")
                        .append("      { \"name\": ").append(Json.quote(NAMESPACE + ":" + d.id()))
                        .append(", \"stream\": true }\n")
                        .append("    ]\n  }");

                String model;
                if (d.texture() != null && Files.isRegularFile(d.texture())) {
                    entries.put(base + "textures/item/" + d.id() + ".png", d.texture());
                    entries.put(base + "models/item/" + d.id() + ".json", (
                            "{\n  \"parent\": \"minecraft:item/generated\",\n  \"textures\": {\n    \"layer0\": "
                                    + Json.quote(NAMESPACE + ":item/" + d.id()) + "\n  }\n}\n")
                            .getBytes(StandardCharsets.UTF_8));
                    model = NAMESPACE + ":item/" + d.id();
                } else {
                    model = defaultModel;
                }
                entries.put(base + "items/" + d.id() + ".json", (
                        "{\n  \"model\": {\n    \"type\": \"minecraft:model\",\n    \"model\": "
                                + Json.quote(model) + "\n  }\n}\n").getBytes(StandardCharsets.UTF_8));
            }
            sounds.append("\n}\n");
            entries.put("assets/" + NAMESPACE + "/sounds.json", sounds.toString().getBytes(StandardCharsets.UTF_8));

            try (OutputStream os = Files.newOutputStream(tmp);
                 ZipOutputStream zos = new ZipOutputStream(os)) {
                zos.setLevel(9);
                for (var e : entries.entrySet()) {
                    ZipEntry ze = new ZipEntry(e.getKey());
                    ze.setTimeLocal(FIXED_TIME);
                    zos.putNextEntry(ze);
                    if (e.getValue() instanceof byte[] b) {
                        zos.write(b);
                    } else {
                        Files.copy((Path) e.getValue(), zos);
                    }
                    zos.closeEntry();
                }
            }
            verify(tmp, entries.size());
            try {
                Files.move(tmp, zipOut, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, zipOut, StandardCopyOption.REPLACE_EXISTING);
            }
            String sha1 = sha1(zipOut);
            Files.writeString(zipOut.resolveSibling(zipOut.getFileName() + ".sha1"), sha1 + "\n");
            return new PackResult(true, zipOut, sha1, Files.size(zipOut), discs.size(), "", System.currentTimeMillis());
        } catch (IOException | RuntimeException e) {
            return PackResult.failure(zipOut, e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
        }
    }

    String mcmeta() {
        return "{\n  \"pack\": {\n    \"description\": " + Json.quote(description)
                + ",\n    \"min_format\": [" + formatMajor + ", " + formatMinor + "]"
                + ",\n    \"max_format\": [" + formatMajor + ", " + formatMinor + "]\n  }\n}\n";
    }

    private static void verify(Path zip, int expectedEntries) throws IOException {
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            if (zf.size() != expectedEntries) throw new IOException("ZIP verification failed: entry count mismatch");
            if (zf.getEntry("pack.mcmeta") == null) throw new IOException("ZIP verification failed: no pack.mcmeta");
            var en = zf.entries();
            while (en.hasMoreElements()) {
                try (InputStream in = zf.getInputStream(en.nextElement())) { in.transferTo(OutputStream.nullOutputStream()); }
            }
        }
    }

    public static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
