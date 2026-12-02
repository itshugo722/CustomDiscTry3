package com.customdiscs.statistics;

import com.customdiscs.config.Settings;
import com.customdiscs.discs.DiscRecord;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Persistent play counts. Entries are never deleted, so statistics survive removal of a music file.
 * Writes are atomic and keep a .bak of the previous file.
 */
public final class StatisticsManager {
    public record Entry(String id, String name, long plays, long lastPlayed) {}

    private static final class Mutable {
        String name;
        long plays;
        long lastPlayed;
    }

    private final JavaPlugin plugin;
    private final Settings settings;
    private final Path file;
    private final Map<String, Mutable> entries = new HashMap<>();
    private long total;
    private boolean dirty;

    public StatisticsManager(JavaPlugin plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.file = plugin.getDataFolder().toPath().resolve("statistics.yml");
    }

    public synchronized void load() {
        if (!Files.isRegularFile(file)) return;
        YamlConfiguration yml = new YamlConfiguration();
        try {
            yml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("statistics.yml is unreadable (" + e.getMessage()
                    + "). It was moved to statistics.yml.corrupt-*; a .bak copy may hold older data.");
            try {
                Files.move(file, file.resolveSibling("statistics.yml.corrupt-" + System.currentTimeMillis()));
            } catch (IOException ignored) { }
            return;
        }
        total = yml.getLong("total-plays", 0);
        ConfigurationSection sec = yml.getConfigurationSection("discs");
        long sum = 0;
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(id);
                if (s == null) continue;
                Mutable m = new Mutable();
                m.name = s.getString("name", id);
                m.plays = s.getLong("plays", 0);
                m.lastPlayed = s.getLong("last-played", 0);
                entries.put(id, m);
                sum += m.plays;
            }
        }
        if (sum > total) total = sum;
    }

    /** Call only when a custom song actually started playing. */
    public synchronized void recordPlay(DiscRecord disc) {
        if (!settings.statsEnabled()) return;
        Mutable m = entries.computeIfAbsent(disc.id(), k -> new Mutable());
        m.name = disc.displayName();
        m.plays++;
        m.lastPlayed = System.currentTimeMillis();
        total++;
        dirty = true;
    }

    public synchronized long totalPlays() { return total; }

    public synchronized long plays(String id) {
        Mutable m = entries.get(id);
        return m == null ? 0 : m.plays;
    }

    public synchronized long lastPlayed(String id) {
        Mutable m = entries.get(id);
        return m == null ? 0 : m.lastPlayed;
    }

    /** All entries, most played first (ties: name). */
    public synchronized List<Entry> ranking() {
        List<Entry> out = new ArrayList<>();
        for (var e : entries.entrySet()) {
            out.add(new Entry(e.getKey(), e.getValue().name, e.getValue().plays, e.getValue().lastPlayed));
        }
        out.sort(Comparator.comparingLong(Entry::plays).reversed()
                .thenComparing(en -> en.name().toLowerCase(Locale.ROOT)));
        return out;
    }

    public void saveIfDirty() {
        synchronized (this) {
            if (!dirty) return;
        }
        saveNow();
    }

    public synchronized void saveNow() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("total-plays", total);
        for (var e : entries.entrySet()) {
            String p = "discs." + e.getKey() + ".";
            yml.set(p + "name", e.getValue().name);
            yml.set(p + "plays", e.getValue().plays);
            yml.set(p + "last-played", e.getValue().lastPlayed);
        }
        String header = "# CustomDiscs statistics - MANAGED BY THE PLUGIN, do not edit while the server runs.\n"
                + "# Entries are kept forever, even if the music file was removed.\n";
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("statistics.yml.tmp");
            Files.writeString(tmp, header + yml.saveToString(), StandardCharsets.UTF_8);
            if (Files.isRegularFile(file)) {
                Files.copy(file, file.resolveSibling("statistics.yml.bak"), StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save statistics.yml (will retry): " + e.getMessage());
        }
    }
}
