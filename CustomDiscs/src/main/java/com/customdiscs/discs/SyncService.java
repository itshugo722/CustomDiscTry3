package com.customdiscs.discs;

import com.customdiscs.config.Settings;
import com.customdiscs.discs.DiscSynchronizer.SyncResult;
import com.customdiscs.discs.DiscSynchronizer.SyncSettings;
import com.customdiscs.resourcepack.PackResult;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Runs {@link DiscSynchronizer} on a single background thread (never the main thread), publishes the result to
 * the {@link DiscRegistry} and notifies listeners back on the main thread.
 */
public final class SyncService {
    private final JavaPlugin plugin;
    private final Settings settings;
    private final DiscRegistry registry;
    private final Consumer<PackResult> packChangedListener;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CustomDiscs-Worker");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean queued = new AtomicBoolean(false);
    private final ConcurrentLinkedQueue<Consumer<SyncResult>> callbacks = new ConcurrentLinkedQueue<>();
    private volatile boolean running;
    private volatile SyncResult last;
    private volatile PackResult pack = PackResult.none();
    private volatile String lastFingerprint = "";

    public SyncService(JavaPlugin plugin, Settings settings, DiscRegistry registry, Consumer<PackResult> packChangedListener) {
        this.plugin = plugin;
        this.settings = settings;
        this.registry = registry;
        this.packChangedListener = packChangedListener;
    }

    public PackResult pack() { return pack; }
    public SyncResult lastResult() { return last; }
    public boolean isBusy() { return running || queued.get(); }

    /** Requests a rescan. The callback runs on the main thread with the result (null if the scan crashed). */
    public void requestSync(Consumer<SyncResult> callback) {
        if (callback != null) callbacks.add(callback);
        if (queued.compareAndSet(false, true)) {
            try {
                executor.execute(this::runOnce);
            } catch (RejectedExecutionException e) {
                queued.set(false); // shutting down
            }
        }
    }

    /** Periodically checks the folders and rescans if anything changed. */
    public void startAutoScan(int seconds) {
        long ticks = seconds * 20L;
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (isBusy()) return;
            SyncSettings ss = settings.toSyncSettings();
            if (!DiscSynchronizer.fingerprint(ss).equals(lastFingerprint)) {
                plugin.getLogger().info("Change detected in music/texture folders; rescanning...");
                requestSync(null);
            }
        }, ticks, ticks);
    }

    private void runOnce() {
        queued.set(false);
        List<Consumer<SyncResult>> cbs = new ArrayList<>();
        Consumer<SyncResult> c;
        while ((c = callbacks.poll()) != null) cbs.add(c);
        running = true;
        SyncResult result = null;
        PackResult oldPack = pack;
        try {
            SyncSettings ss = settings.toSyncSettings();
            result = new DiscSynchronizer(ss, plugin.getLogger()).sync(registry.snapshot());
            registry.replaceAndSave(result.discs());
            lastFingerprint = DiscSynchronizer.fingerprint(ss);
            last = result;
            pack = result.pack();
            long avail = result.discs().values().stream().filter(DiscRecord::available).count();
            plugin.getLogger().info("Scan finished: " + avail + " disc(s) available (+" + result.added() + " new, ~"
                    + result.updated() + " updated, -" + result.removed() + " removed, " + result.failed() + " failed)."
                    + (result.pack().success() ? " Pack: " + result.pack().zip().getFileName() + " sha1=" + result.pack().sha1() : ""));
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Disc scan crashed", t);
        } finally {
            running = false;
        }
        final SyncResult res = result;
        final boolean packChanged = res != null && res.pack().success() && !res.pack().sha1().equals(oldPack.sha1());
        if (!plugin.isEnabled()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Consumer<SyncResult> cb : cbs) {
                try { cb.accept(res); } catch (Throwable t) { plugin.getLogger().log(java.util.logging.Level.WARNING, "Sync callback failed", t); }
            }
            if (packChanged) packChangedListener.accept(res.pack());
        });
    }

    public void shutdown() {
        executor.shutdownNow(); // interrupts a running conversion (FFmpeg is killed)
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
