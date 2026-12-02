package com.customdiscs.jukebox;

import org.bukkit.block.Block;

import java.util.UUID;

/** Identity of one jukebox block. */
public record BlockKey(UUID world, int x, int y, int z) {
    public static BlockKey of(Block b) {
        return new BlockKey(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
    }

    public int chunkX() { return x >> 4; }
    public int chunkZ() { return z >> 4; }

    @Override public String toString() { return x + ", " + y + ", " + z; }
}
