package com.customdiscs;

import com.customdiscs.audio.AudioConverter;
import com.customdiscs.commands.DiscCommand;
import com.customdiscs.config.Settings;
import com.customdiscs.discs.DiscItems;
import com.customdiscs.discs.DiscRecord;
import com.customdiscs.discs.DiscRegistry;
import com.customdiscs.discs.SyncService;
import com.customdiscs.jukebox.JukeboxListener;
import com.customdiscs.jukebox.JukeboxManager;
import com.customdiscs.resourcepack.ResourcePackDelivery;
import com.customdiscs.statistics.StatisticsManager;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CustomDiscsPlugin extends JavaPlugin {
    private Settings settings;
    private DiscRegistry registry;
    private StatisticsManager stats;
    private JukeboxManager jukebox;
    private SyncService sync;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings(this);

        try {
            Path data = getDataFolder().toPath();
            Files.createDirectories(data.resolve("music"));
            Files.createDirectories(data.resolve("textures").resolve("random"));
            Files.createDirectories(data.resolve("textures").resolve("specific"));
            Files.createDirectories(data.resolve("resourcepack"));
            Files.createDirectories(data.resolve("cache").resolve("ogg"));
        } catch (IOException e) {
            getLogger().severe("Cannot create plugin folders: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        registry = new DiscRegistry(this);
        registry.load();
        stats = new StatisticsManager(this, settings);
        stats.load();
        DiscItems items = new DiscItems(this, settings);
        jukebox = new JukeboxManager(this, settings, items, stats);

        ResourcePackDelivery delivery = new ResourcePackDelivery(this, settings, () -> sync.pack());
        sync = new SyncService(this, settings, registry, delivery::onPackChanged);

        DiscCommand command = new DiscCommand(this, settings, registry, items, stats, jukebox, sync, delivery);
        PluginCommand pc = getCommand("disc");
        if (pc == null) {
            getLogger().severe("Command 'disc' missing from plugin.yml");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        pc.setExecutor(command);
        pc.setTabCompleter(command);

        getServer().getPluginManager().registerEvents(new JukeboxListener(this, settings, items, registry, jukebox), this);
        getServer().getPluginManager().registerEvents(delivery, this);

        long tick = settings.validationTicks();
        getServer().getScheduler().runTaskTimer(this, jukebox::tick, tick, tick);
        long saveTicks = settings.statsSaveSeconds() * 20L;
        getServer().getScheduler().runTaskTimerAsynchronously(this, stats::saveIfDirty, saveTicks, saveTicks);
        if (settings.autoScanIntervalSeconds() > 0) sync.startAutoScan(settings.autoScanIntervalSeconds());

        if (settings.scanOnStartup()) {
            sync.requestSync(null);
        }
        long known = registry.snapshot().values().stream().filter(DiscRecord::available).count();
        getLogger().info("CustomDiscs enabled. " + known + " disc(s) known from last run; scanning music folder in the background. "
                + "Music folder: " + settings.musicDir().toAbsolutePath());
        getLogger().info("FFmpeg is required for MP3 support. " + AudioConverter.installHelp());
    }

    @Override
    public void onDisable() {
        getServer().getScheduler().cancelTasks(this);
        if (jukebox != null) jukebox.stopAll();
        if (sync != null) sync.shutdown();
        if (stats != null) stats.saveNow();
    }
}
