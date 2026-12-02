package com.customdiscs;

import com.customdiscs.resourcepack.PackBuilder;
import com.customdiscs.resourcepack.PackDisc;
import com.customdiscs.resourcepack.PackResult;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class PackBuilderTest {
    @Test void buildsExpectedEntriesAndIsReproducible() throws Exception {
        Path dir = Files.createTempDirectory("cd-pack");
        Path ogg = dir.resolve("a.ogg");
        Files.write(ogg, "fake-ogg-data".getBytes(StandardCharsets.UTF_8));
        Path png = dir.resolve("t.png");
        Files.write(png, new byte[]{1, 2, 3});
        PackBuilder b = new PackBuilder("Test \"pack\"", 88, 0, "minecraft:item/music_disc_13");
        Path zip = dir.resolve("out/pack.zip");
        List<PackDisc> discs = List.of(
                new PackDisc("with_tex", "With Tex", ogg, png),
                new PackDisc("no_tex", "No Tex", ogg, null));
        PackResult r1 = b.build(discs, zip);
        assertTrue(r1.success(), r1.error());
        assertEquals(2, r1.discCount());
        Thread.sleep(1100);
        PackResult r2 = b.build(discs, zip);
        assertEquals(r1.sha1(), r2.sha1(), "ZIP must be reproducible");

        try (ZipFile zf = new ZipFile(zip.toFile())) {
            for (String n : List.of("pack.mcmeta", "assets/customdiscs/sounds.json",
                    "assets/customdiscs/sounds/with_tex.ogg", "assets/customdiscs/sounds/no_tex.ogg",
                    "assets/customdiscs/items/with_tex.json", "assets/customdiscs/items/no_tex.json",
                    "assets/customdiscs/models/item/with_tex.json", "assets/customdiscs/textures/item/with_tex.png")) {
                assertNotNull(zf.getEntry(n), "missing " + n);
            }
            assertNull(zf.getEntry("assets/customdiscs/models/item/no_tex.json"));
            String meta = new String(zf.getInputStream(zf.getEntry("pack.mcmeta")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(meta.contains("\"min_format\": [88, 0]"));
            assertTrue(meta.contains("Test \\\"pack\\\""));
            String item = new String(zf.getInputStream(zf.getEntry("assets/customdiscs/items/no_tex.json")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(item.contains("minecraft:item/music_disc_13"));
        }
        assertTrue(Files.exists(dir.resolve("out/pack.zip.sha1")));
    }

    @Test void rejectsBadIdsAndMissingAudio() throws Exception {
        Path dir = Files.createTempDirectory("cd-pack2");
        PackBuilder b = new PackBuilder("x", 88, 0, "minecraft:item/music_disc_13");
        Path ogg = dir.resolve("a.ogg");
        Files.write(ogg, new byte[]{1});
        assertFalse(b.build(List.of(new PackDisc("Bad Id", "x", ogg, null)), dir.resolve("p.zip")).success());
        assertFalse(b.build(List.of(new PackDisc("ok", "x", dir.resolve("missing.ogg"), null)), dir.resolve("p.zip")).success());
    }

    @Test void emptyPackIsValid() throws Exception {
        Path dir = Files.createTempDirectory("cd-pack3");
        PackResult r = new PackBuilder("x", 88, 0, "minecraft:item/music_disc_13").build(List.of(), dir.resolve("p.zip"));
        assertTrue(r.success(), r.error());
    }
}
