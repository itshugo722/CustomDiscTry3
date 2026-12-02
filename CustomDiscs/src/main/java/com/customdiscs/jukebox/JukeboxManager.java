package com.customdiscs.jukebox;

import com.customdiscs.config.Settings;
import com.customdiscs.discs.DiscItems;
import com.customdiscs.discs.DiscRecord;
import com.customdiscs.statistics.StatisticsManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Jukebox;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.logging.Level;

/**
 * Tracks playback per jukebox. Main-thread only.
 *
 * Sound is played at the jukebox position (spatial) in the RECORDS category. Minecraft has no per-location
 * "stop sound" call, so stopping sends a stop for that sound id to the players of that world; a second jukebox
 * in the same world playing the very same song would be cut for those players too (documented limitation).
 */
public final class JukeboxManager {
    private final JavaPlugin plugin;
    private final Settings settings;
    private final DiscItems items;
    private final StatisticsManager stats;
    private final Map<BlockKey, PlaybackSession> sessions = new HashMap<>();

    public JukeboxManager(JavaPlugin plugin, Settings settings, DiscItems items, StatisticsManager stats) {
        this.plugin = plugin;
        this.settings = settings;
        this.items = items;
        this.stats = stats;
    }

    public boolean hasSession(BlockKey key) { return sessions.containsKey(key); }
    public PlaybackSession get(BlockKey key) { return sessions.get(key); }
    public int activeCount() { return sessions.size(); }

    public List<PlaybackSession> sessionsOf(UUID player) {
        List<PlaybackSession> out = new ArrayList<>();
        for (PlaybackSession s : sessions.values()) if (player.equals(s.starter())) out.add(s);
        return out;
    }

    /**
     * Starts playing {@code disc} at {@code block}. Statistics are recorded only if this succeeds.
     * @return the new session or null if playback could not start
     */
    public PlaybackSession start(Block block, DiscRecord disc, Player starter) {
        BlockKey key = BlockKey.of(block);
        PlaybackSession old = sessions.get(key);
        if (old != null) stop(key, true, "replaced");
        if (!disc.available()) return null;

        float volume = settings.volume();
        float pitch = settings.pitch();
        Location loc = block.getLocation().add(0.5, 0.5, 0.5);
        try {
            block.getWorld().playSound(loc, disc.soundKey(), SoundCategory.RECORDS, volume, pitch);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "Could not play " + disc.soundKey(), t);
            return null;
        }
        long now = System.currentTimeMillis();
        long lengthMs = (long) (disc.durationSeconds() / pitch * 1000.0) + 500L;
        PlaybackSession s = new PlaybackSession(key, disc.id(), disc.displayName(), disc.soundKey(),
                starter == null ? null : starter.getUniqueId(), now, now + lengthMs);
        sessions.put(key, s);
        stats.recordPlay(disc);
        if (settings.debug()) plugin.getLogger().info("Started " + disc.id() + " at " + key);
        return s;
    }

    /** Stops one jukebox's session. @param stopSound false when the song ended naturally. */
    public void stop(BlockKey key, boolean stopSound, String reason) {
        PlaybackSession s = sessions.remove(key);
        if (s == null) return;
        if (stopSound) stopSoundFor(s);
        if (settings.debug()) plugin.getLogger().info("Stopped " + s.discId() + " at " + key + " (" + reason + ")");
    }

    public void stopAll() {
        for (PlaybackSession s : new ArrayList<>(sessions.values())) stop(s.key(), true, "shutdown");
    }

    public void stopInChunk(UUID world, int cx, int cz) {
        for (PlaybackSession s : new ArrayList<>(sessions.values())) {
            if (s.key().world().equals(world) && s.key().chunkX() == cx && s.key().chunkZ() == cz) {
                stop(s.key(), true, "chunk unload");
            }
        }
    }

    public void stopInWorld(UUID world) {
        for (PlaybackSession s : new ArrayList<>(sessions.values())) {
            if (s.key().world().equals(world)) stop(s.key(), true, "world unload");
        }
    }

    /** Stops the vanilla sound of the configured base disc around a jukebox (see jukebox.suppress-vanilla-sound). */
    public void suppressVanillaSound(Block block) {
        if (!settings.suppressVanillaSound()) return;
        String name = settings.baseMaterial().name().toLowerCase(Locale.ROOT);
        if (!name.startsWith("music_disc_")) return;
        String sound = "minecraft:music_disc." + name.substring("music_disc_".length());
        Location loc = block.getLocation();
        for (Player p : block.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(loc) < 160.0 * 160.0) p.stopSound(sound, SoundCategory.RECORDS);
        }
    }

    /** Periodic validation: ends sessions whose disc was removed (hopper, break, ...) or whose song finished. */
    public void tick() {
        if (sessions.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (PlaybackSession s : new ArrayList<>(sessions.values())) {
            try {
                World w = Bukkit.getWorld(s.key().world());
                if (w == null) { sessions.remove(s.key()); continue; }
                if (!w.isChunkLoaded(s.key().chunkX(), s.key().chunkZ())) { stop(s.key(), true, "chunk not loaded"); continue; }
                Block b = w.getBlockAt(s.key().x(), s.key().y(), s.key().z());
                if (b.getType() != Material.JUKEBOX) { stop(s.key(), true, "jukebox gone"); continue; }
                if (!(b.getState(false) instanceof Jukebox jb)) { stop(s.key(), true, "not a jukebox"); continue; }
                String id = items.getDiscId(jb.getRecord());
                if (!s.discId().equals(id)) { stop(s.key(), true, "disc removed"); continue; }
                if (now >= s.endMillis()) stop(s.key(), false, "finished");
            } catch (Throwable t) {
                plugin.getLogger().log(Level.WARNING, "Error validating jukebox " + s.key(), t);
                sessions.remove(s.key());
            }
        }
    }

    private void stopSoundFor(PlaybackSession s) {
        World w = Bukkit.getWorld(s.key().world());
        if (w == null) return;
        for (Player p : w.getPlayers()) p.stopSound(s.soundKey(), SoundCategory.RECORDS);
    }
}
