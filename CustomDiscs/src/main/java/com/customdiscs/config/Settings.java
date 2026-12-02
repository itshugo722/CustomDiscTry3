package com.customdiscs.config;

import com.customdiscs.audio.AudioSettings;
import com.customdiscs.discs.DiscSynchronizer.SyncSettings;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Typed, validated view of config.yml. Call {@link #reload()} after /disc reload. */
public final class Settings {
    private final JavaPlugin plugin;
    private volatile FileConfiguration cfg;

    public Settings(JavaPlugin plugin) {
        this.plugin = plugin;
        this.cfg = plugin.getConfig();
    }

    public void reload() {
        plugin.reloadConfig();
        this.cfg = plugin.getConfig();
    }

    public Path dataDir() { return plugin.getDataFolder().toPath(); }
    public Path musicDir() { return dataDir().resolve("music"); }
    public Path packDir() { return dataDir().resolve("resourcepack"); }
    public Path packZip() { return packDir().resolve(safeFileName(cfg.getString("resource-pack.file-name", "CustomDiscs-ResourcePack.zip"))); }

    // music
    public boolean scanOnStartup() { return cfg.getBoolean("music.scan-on-startup", true); }
    public int autoScanIntervalSeconds() { return Math.max(0, cfg.getInt("music.auto-scan-interval-seconds", 0)); }
    public Set<String> extensions() {
        Set<String> out = new HashSet<>();
        for (String s : cfg.getStringList("music.extensions")) {
            String e = s.trim().toLowerCase(Locale.ROOT);
            if (e.startsWith(".")) e = e.substring(1);
            if (!e.isEmpty()) out.add(e);
        }
        if (out.isEmpty()) out.addAll(List.of("mp3", "ogg"));
        return out;
    }

    // audio
    public AudioSettings audio() {
        return new AudioSettings(
                cfg.getString("audio.ffmpeg-path", "ffmpeg"),
                cfg.getBoolean("audio.mono", true),
                Math.max(0, cfg.getInt("audio.sample-rate", 44100)),
                Math.min(10, Math.max(0, cfg.getInt("audio.quality", 4))),
                Math.max(10, cfg.getInt("audio.conversion-timeout-seconds", 300)));
    }

    // textures
    public boolean useSpecificTextures() { return cfg.getBoolean("textures.use-specific", true); }
    public boolean useRandomTextures() { return cfg.getBoolean("textures.use-random", true); }

    // items
    public Material baseMaterial() {
        String name = cfg.getString("items.base-material", "MUSIC_DISC_13");
        Material m = Material.matchMaterial(name == null ? "" : name);
        if (m == null || !m.isItem()) {
            plugin.getLogger().warning("items.base-material '" + name + "' is not a valid item; using MUSIC_DISC_13.");
            return Material.MUSIC_DISC_13;
        }
        return m;
    }
    public boolean useItemModel() { return cfg.getBoolean("items.use-item-model", true); }
    public String defaultModel() { return cfg.getString("items.default-model", "minecraft:item/music_disc_13"); }
    public TextColor nameColor() {
        String s = cfg.getString("items.name-color", "aqua");
        if (s == null) return NamedTextColor.AQUA;
        TextColor c = s.startsWith("#") ? TextColor.fromHexString(s) : NamedTextColor.NAMES.value(s.toLowerCase(Locale.ROOT));
        return c == null ? NamedTextColor.AQUA : c;
    }

    // commands
    public boolean publicGet() { return cfg.getBoolean("commands.public-get", true); }

    // resource pack
    public boolean generatePack() { return cfg.getBoolean("resource-pack.generate", true); }
    public boolean deliveryEnabled() { return cfg.getBoolean("resource-pack.delivery.enabled", false); }
    public String deliveryUrl() { return cfg.getString("resource-pack.delivery.url", "").trim(); }
    public boolean deliverOnJoin() { return cfg.getBoolean("resource-pack.delivery.send-on-join", true); }
    public boolean resendOnChange() { return cfg.getBoolean("resource-pack.delivery.resend-on-change", true); }
    public boolean deliveryForce() { return cfg.getBoolean("resource-pack.delivery.force", false); }
    public String deliveryPrompt() { return cfg.getString("resource-pack.delivery.prompt", ""); }

    // jukebox
    public boolean jukeboxEnabled() { return cfg.getBoolean("jukebox.enabled", true); }
    public float volume() { return (float) Math.max(0.0, Math.min(100.0, cfg.getDouble("jukebox.volume", 4.0))); }
    public float pitch() { return (float) Math.max(0.5, Math.min(2.0, cfg.getDouble("jukebox.pitch", 1.0))); }
    public int validationTicks() { return Math.max(1, cfg.getInt("jukebox.validation-interval-ticks", 10)); }
    public boolean stopOnChunkUnload() { return cfg.getBoolean("jukebox.stop-on-chunk-unload", true); }
    public boolean suppressVanillaSound() { return cfg.getBoolean("jukebox.suppress-vanilla-sound", true); }

    // statistics
    public boolean statsEnabled() { return cfg.getBoolean("statistics.enabled", true); }
    public int statsSaveSeconds() { return Math.max(10, cfg.getInt("statistics.save-interval-seconds", 300)); }
    public int topSize() { return Math.max(1, cfg.getInt("statistics.top-size", 10)); }
    public int statsRows() { return Math.max(1, cfg.getInt("statistics.stats-rows", 15)); }

    public boolean debug() { return cfg.getBoolean("logging.debug", false); }

    /** Snapshot for the (Bukkit-free) background synchronizer. */
    public SyncSettings toSyncSettings() {
        Path data = dataDir();
        return new SyncSettings(musicDir(), data.resolve("textures").resolve("specific"),
                data.resolve("textures").resolve("random"), data.resolve("cache").resolve("ogg"), packZip(),
                extensions(), audio(), useSpecificTextures(), useRandomTextures(), generatePack(),
                cfg.getInt("resource-pack.format-major", 88), cfg.getInt("resource-pack.format-minor", 0),
                cfg.getString("resource-pack.description", "CustomDiscs music discs"), defaultModel());
    }

    private static String safeFileName(String n) {
        String s = n == null ? "" : n.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (s.isEmpty()) s = "CustomDiscs-ResourcePack.zip";
        if (!s.toLowerCase(Locale.ROOT).endsWith(".zip")) s += ".zip";
        return s;
    }
}
