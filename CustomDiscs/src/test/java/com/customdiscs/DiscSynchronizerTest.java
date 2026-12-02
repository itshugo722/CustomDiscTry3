package com.customdiscs;

import com.customdiscs.audio.AudioSettings;
import com.customdiscs.discs.DiscRecord;
import com.customdiscs.discs.DiscSynchronizer;
import com.customdiscs.discs.DiscSynchronizer.SyncResult;
import com.customdiscs.discs.DiscSynchronizer.SyncSettings;
import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/** End-to-end test of scanning + FFmpeg conversion + pack generation. Skipped when ffmpeg is not installed. */
class DiscSynchronizerTest {
    static boolean gen(Path out, int seconds, int freq) throws Exception {
        Process p = new ProcessBuilder("ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i",
                "sine=frequency=" + freq + ":duration=" + seconds, "-ac", "2", out.toString())
                .redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        return p.waitFor() == 0;
    }

    SyncSettings settings(Path root) {
        return new SyncSettings(root.resolve("music"), root.resolve("textures/specific"), root.resolve("textures/random"),
                root.resolve("cache/ogg"), root.resolve("resourcepack/pack.zip"), Set.of("mp3", "ogg"),
                new AudioSettings("ffmpeg", true, 44100, 4, 120), true, true, true, 88, 0, "CustomDiscs", "minecraft:item/music_disc_13");
    }

    @Test void fullLifecycle() throws Exception {
        Path root = Files.createTempDirectory("cd-sync");
        Files.createDirectories(root.resolve("music"));
        try {
            if (!gen(root.resolve("music/ocean drive.mp3"), 3, 440)) { System.out.println("  (skipped: ffmpeg cannot make mp3)"); return; }
        } catch (java.io.IOException e) { System.out.println("  (skipped: no ffmpeg)"); return; }
        gen(root.resolve("music/Ocean_Drive.mp3"), 2, 300);       // duplicate id -> ignored
        gen(root.resolve("music/Midnight.ogg"), 2, 550);
        Files.writeString(root.resolve("music/broken.mp3"), "this is not audio");
        Files.writeString(root.resolve("music/notes.txt"), "ignored");
        TextureSelectorTest.png(root.resolve("textures/specific/midnight.png"));
        TextureSelectorTest.png(root.resolve("textures/random/r1.png"));

        Logger log = Logger.getLogger("test");
        DiscSynchronizer sync = new DiscSynchronizer(settings(root), log, new Random(7));
        SyncResult r1 = sync.sync(Map.of());
        assertEquals(2, r1.added());
        assertEquals(1, r1.failed(), r1.warnings().toString());
        assertEquals(Set.of("ocean_drive", "midnight"), r1.discs().keySet());
        DiscRecord ocean = r1.discs().get("ocean_drive");
        assertEquals("Ocean Drive", ocean.displayName());
        assertEquals(3.0, ocean.durationSeconds(), 0.2);
        assertTrue(ocean.available());
        assertEquals("random:r1.png", ocean.texture());
        assertEquals("specific:midnight.png", r1.discs().get("midnight").texture());
        assertTrue(r1.pack().success(), r1.pack().error());
        try (ZipFile z = new ZipFile(r1.pack().zip().toFile())) {
            assertNotNull(z.getEntry("assets/customdiscs/sounds/ocean_drive.ogg"));
            assertNotNull(z.getEntry("assets/customdiscs/textures/item/midnight.png"));
        }

        // Second pass: nothing changed -> everything reused, same pack hash.
        SyncResult r2 = sync.sync(r1.discs());
        assertEquals(0, r2.added() + r2.updated());
        assertEquals(2, r2.unchanged());
        assertEquals(r1.pack().sha1(), r2.pack().sha1());
        assertEquals(ocean.texture(), r2.discs().get("ocean_drive").texture());

        // Remove a file: disc stays registered but unavailable, and leaves the pack.
        Files.delete(root.resolve("music/Midnight.ogg"));
        SyncResult r3 = sync.sync(r2.discs());
        assertEquals(1, r3.removed());
        assertFalse(r3.discs().get("midnight").available());
        assertEquals(1, r3.pack().discCount());

        // Replace a file: updated, duration changes.
        Thread.sleep(1100);
        gen(root.resolve("music/ocean drive.mp3"), 5, 440);
        SyncResult r4 = sync.sync(r3.discs());
        assertEquals(1, r4.updated());
        assertEquals(5.0, r4.discs().get("ocean_drive").durationSeconds(), 0.2);

        // Bring the removed file back: available again with the same id.
        gen(root.resolve("music/Midnight.ogg"), 2, 550);
        SyncResult r5 = sync.sync(r4.discs());
        assertTrue(r5.discs().get("midnight").available());
        assertTrue(DiscSynchronizer.fingerprint(settings(root)).contains("Midnight.ogg"));
    }

    @Test void missingFfmpegGivesHelpfulErrorNotCrash() throws Exception {
        Path root = Files.createTempDirectory("cd-sync2");
        Files.createDirectories(root.resolve("music"));
        Files.writeString(root.resolve("music/song.mp3"), "x");
        SyncSettings s = new SyncSettings(root.resolve("music"), root.resolve("s"), root.resolve("r"), root.resolve("c"),
                root.resolve("p.zip"), Set.of("mp3"), new AudioSettings("definitely-not-ffmpeg", true, 44100, 4, 10),
                true, true, true, 88, 0, "x", "minecraft:item/music_disc_13");
        SyncResult r = new DiscSynchronizer(s, Logger.getLogger("t")).sync(Map.of());
        assertEquals(1, r.failed());
        assertFalse(r.ffmpegAvailable());
        assertTrue(r.warnings().get(0).contains("FFmpeg"));
        assertTrue(r.pack().success()); // empty pack still generated
        assertTrue(r.discs().isEmpty());
    }
}
