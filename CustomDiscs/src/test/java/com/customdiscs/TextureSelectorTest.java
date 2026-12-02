package com.customdiscs;

import com.customdiscs.textures.TextureSelector;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class TextureSelectorTest {
    static void png(Path p) throws Exception {
        Files.createDirectories(p.getParent());
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", p.toFile());
    }

    @Test void specificBeatsRandomAndRandomIsPersisted() throws Exception {
        Path root = Files.createTempDirectory("cd-tex");
        Path spec = root.resolve("specific"), rnd = root.resolve("random");
        png(spec.resolve("midnight.png"));
        png(rnd.resolve("a.png")); png(rnd.resolve("b.png")); png(rnd.resolve("c.png"));
        Files.writeString(rnd.resolve("broken.png"), "not a png");
        TextureSelector ts = new TextureSelector(spec, rnd, true, true, new Random(1), Logger.getLogger("t"));
        ts.scan();
        assertEquals("specific:midnight.png", ts.assign("midnight", "random:a.png"));
        String first = ts.assign("other", null);
        assertTrue(first.startsWith("random:"));
        assertNotEquals("random:broken.png", first);
        for (int i = 0; i < 20; i++) assertEquals(first, ts.assign("other", first)); // stable once stored
        assertNotNull(ts.resolve(first));
        assertNotNull(ts.resolve("specific:midnight.png"));
        assertNull(ts.resolve("default"));
    }

    @Test void storedRandomFileDeletedGetsRepicked() throws Exception {
        Path root = Files.createTempDirectory("cd-tex2");
        png(root.resolve("random/only.png"));
        TextureSelector ts = new TextureSelector(root.resolve("specific"), root.resolve("random"), true, true, new Random(), Logger.getLogger("t"));
        ts.scan();
        assertEquals("random:only.png", ts.assign("x", "random:gone.png"));
    }

    @Test void defaultWhenNothingAvailable() throws Exception {
        Path root = Files.createTempDirectory("cd-tex3");
        TextureSelector ts = new TextureSelector(root.resolve("s"), root.resolve("r"), true, true, new Random(), Logger.getLogger("t"));
        ts.scan();
        assertEquals("default", ts.assign("x", null));
    }

    @Test void randomIsRoughlyUniformWithRepeatsAllowed() throws Exception {
        Path root = Files.createTempDirectory("cd-tex4");
        for (String n : List.of("a", "b", "c", "d")) png(root.resolve("random/" + n + ".png"));
        TextureSelector ts = new TextureSelector(root.resolve("s"), root.resolve("random"), true, true, new Random(42), Logger.getLogger("t"));
        ts.scan();
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < 4000; i++) counts.merge(ts.assign("d" + i, null), 1, Integer::sum);
        assertEquals(4, counts.size());
        for (int c : counts.values()) assertTrue(c > 800 && c < 1200, "counts " + counts);
    }
}
