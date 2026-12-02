package com.customdiscs.resourcepack;

import com.customdiscs.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * OPTIONAL delivery of an already-hosted pack to players. This does not host the ZIP: the owner must upload it
 * and put the direct URL into config.yml (resource-pack.delivery.url).
 */
public final class ResourcePackDelivery implements Listener {
    /** Fixed id so a re-sent (updated) pack replaces the previous version on the client. */
    public static final UUID PACK_ID = UUID.nameUUIDFromBytes("customdiscs-resourcepack".getBytes(StandardCharsets.UTF_8));

    private final JavaPlugin plugin;
    private final Settings settings;
    private final Supplier<PackResult> pack;

    public ResourcePackDelivery(JavaPlugin plugin, Settings settings, Supplier<PackResult> pack) {
        this.plugin = plugin;
        this.settings = settings;
        this.pack = pack;
    }

    /** @return null if the pack can be sent, otherwise a human-readable reason it can not. */
    public String problem() {
        if (!settings.deliveryEnabled()) return "resource-pack.delivery.enabled is false in config.yml";
        String url = settings.deliveryUrl();
        if (url.isEmpty()) return "resource-pack.delivery.url is empty in config.yml (upload the ZIP and put its direct URL there)";
        if (!url.startsWith("http://") && !url.startsWith("https://")) return "resource-pack.delivery.url must start with https://";
        PackResult p = pack.get();
        if (!p.success()) return "no valid pack has been generated: " + p.error();
        return null;
    }

    /** @return null on success or the reason it was not sent */
    public String send(Player player) {
        String problem = problem();
        if (problem != null) return problem;
        PackResult p = pack.get();
        String prompt = settings.deliveryPrompt();
        player.addResourcePack(PACK_ID, settings.deliveryUrl(), HexFormat.of().parseHex(p.sha1()),
                prompt == null || prompt.isBlank() ? null : prompt, settings.deliveryForce());
        return null;
    }

    public int sendToAll() {
        if (problem() != null) return 0;
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (send(p) == null) n++;
        }
        return n;
    }

    /** Called when the generated pack changed (main thread). */
    public void onPackChanged(PackResult result) {
        if (settings.resendOnChange() && problem() == null) {
            int n = sendToAll();
            if (n > 0) plugin.getLogger().info("Resource pack changed; re-sent to " + n + " player(s).");
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!settings.deliveryEnabled() || !settings.deliverOnJoin()) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            String problem = send(p);
            if (problem != null && settings.debug()) plugin.getLogger().info("Pack not sent to " + p.getName() + ": " + problem);
        }, 20L);
    }
}
