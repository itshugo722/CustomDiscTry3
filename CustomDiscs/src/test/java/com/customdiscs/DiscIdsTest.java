package com.customdiscs;

import com.customdiscs.discs.DiscIds;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DiscIdsTest {
    @Test void idFromFileName() {
        assertEquals("ocean_drive", DiscIds.toId("ocean drive"));
        assertEquals("ocean_drive", DiscIds.toId("Ocean_Drive"));
        assertEquals("ocean_drive", DiscIds.toId("  Ocean -- Drive!! "));
        assertEquals("cafe_del_mar", DiscIds.toId("Café del Mar"));
    }

    @Test void idIsNeverEmptyAndStable() {
        String a = DiscIds.toId("日本語");
        assertTrue(a.matches("[a-z0-9_]+"));
        assertEquals(a, DiscIds.toId("日本語"));
        assertNotEquals(a, DiscIds.toId("中文"));
    }

    @Test void idLengthIsCapped() {
        assertTrue(DiscIds.toId("a".repeat(200)).length() <= 64);
    }

    @Test void displayName() {
        assertEquals("Ocean Drive", DiscIds.toDisplayName("ocean drive"));
        assertEquals("Ocean Drive", DiscIds.toDisplayName("ocean_drive"));
        assertEquals("Lo-Fi Beats (Live)", DiscIds.toDisplayName("lo-fi beats (live)"));
        assertEquals("DJ Snake - Lean On", DiscIds.toDisplayName("DJ Snake - Lean On"));
    }

    @Test void matchKey() {
        assertEquals("oceandrive", DiscIds.matchKey("Ocean-Drive"));
        assertEquals(DiscIds.matchKey("ocean_drive"), DiscIds.matchKey("OCEAN DRIVE"));
    }
}
