package com.customdiscs.discs;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * In-memory registry of all known discs (available or not), persisted in discs.yml.
 * The map is an immutable snapshot swapped atomically, so reads from the main thread never see partial updates.
 */
public final class DiscRegistry {
    private final JavaPlugin plugin;
    private final Path file;
    private volatile Map<String, DiscRecord> discs = Map.of();

    public DiscRegistry(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("discs.yml");
    }

    public Map<String, DiscRecord> snapshot() { return discs; }

    public DiscRecord get(String id) { return id == null ? null : discs.get(id); }

    public List<DiscRecord> available() {
        return discs.values().stream().filter(DiscRecord::available)
                .sorted(Comparator.comparing(d -> d.displayName().toLowerCase(Locale.ROOT))).toList();
    }

    public int unavailableCount() {
        return (int) discs.values().stream().filter(d -> !d.available()).count();
    }

    /**
     * Finds discs for user input: exact id/name first, then names starting with the input, then containing it.
     * Matching ignores case, accents, spaces and punctuation.
     */
    public List<DiscRecord> findMatches(String query, boolean availableOnly) {
        String key = DiscIds.matchKey(query);
        if (key.isEmpty()) return List.of();
        List<DiscRecord> pool = discs.values().stream().filter(d -> !availableOnly || d.available())
                .sorted(Comparator.comparing(d -> d.displayName().toLowerCase(Locale.ROOT))).toList();
        List<DiscRecord> exact = new ArrayList<>(), prefix = new ArrayList<>(), contains = new ArrayList<>();
        for (DiscRecord d : pool) {
            String nameKey = DiscIds.matchKey(d.displayName());
            String idKey = DiscIds.matchKey(d.id());
            if (nameKey.equals(key) || idKey.equals(key)) exact.add(d);
            else if (nameKey.startsWith(key) || idKey.startsWith(key)) prefix.add(d);
            else if (nameKey.contains(key) || idKey.contains(key)) contains.add(d);
        }
        if (!exact.isEmpty()) return exact;
        if (!prefix.isEmpty()) return prefix;
        return contains;
    }

    public void load() {
        if (!Files.isRegularFile(file)) return;
        YamlConfiguration yml = new YamlConfiguration();
        try {
            yml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("discs.yml is unreadable (" + e.getMessage()
                    + "). Moving it aside; discs will be rebuilt from the music folder.");
            try {
                Files.move(file, file.resolveSibling("discs.yml.corrupt-" + System.currentTimeMillis()));
            } catch (IOException ignored) { }
            return;
        }
        Map<String, DiscRecord> out = new TreeMap<>();
        ConfigurationSection sec = yml.getConfigurationSection("discs");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(id);
                if (s == null) continue;
                out.put(id, new DiscRecord(id, s.getString("name", id), s.getString("file", ""),
                        s.getString("format", ""), s.getDouble("duration", 0), s.getString("texture", "default"),
                        s.getBoolean("available", false), s.getString("signature", ""), s.getLong("first-seen", 0)));
            }
        }
        discs = Collections.unmodifiableMap(out);
    }

    /** Replaces the registry and writes discs.yml atomically. Safe to call from a worker thread. */
    public synchronized void replaceAndSave(Map<String, DiscRecord> next) {
        discs = Collections.unmodifiableMap(new TreeMap<>(next));
        YamlConfiguration yml = new YamlConfiguration();
        for (DiscRecord d : discs.values()) {
            String p = "discs." + d.id() + ".";
            yml.set(p + "name", d.displayName());
            yml.set(p + "file", d.sourceFile());
            yml.set(p + "format", d.sourceFormat());
            yml.set(p + "duration", Math.round(d.durationSeconds() * 1000.0) / 1000.0);
            yml.set(p + "texture", d.texture());
            yml.set(p + "available", d.available());
            yml.set(p + "signature", d.signature());
            yml.set(p + "first-seen", d.firstSeen());
        }
        String header = "# CustomDiscs disc registry - MANAGED BY THE PLUGIN, do not edit.\n"
                + "# Rebuilt automatically from the music/ folder. Random texture choices are remembered here.\n";
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("discs.yml.tmp");
            Files.writeString(tmp, header + yml.saveToString(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save discs.yml: " + e.getMessage());
        }
    }
}
