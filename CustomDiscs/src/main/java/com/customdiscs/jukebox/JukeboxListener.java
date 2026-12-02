package com.customdiscs.jukebox;

import com.customdiscs.config.Settings;
import com.customdiscs.discs.DiscItems;
import com.customdiscs.discs.DiscRecord;
import com.customdiscs.discs.DiscRegistry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Jukebox;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Custom discs are not vanilla "playable" items, so vanilla jukeboxes ignore them. This listener performs the
 * insertion itself (only for CustomDiscs items), stores the disc in the real jukebox, and starts the custom sound.
 * Removal is vanilla behaviour (right-click ejects); it is detected by {@link JukeboxManager#tick()}.
 */
public final class JukeboxListener implements Listener {
    private final JavaPlugin plugin;
    private final Settings settings;
    private final DiscItems items;
    private final DiscRegistry registry;
    private final JukeboxManager manager;

    public JukeboxListener(JavaPlugin plugin, Settings settings, DiscItems items, DiscRegistry registry, JukeboxManager manager) {
        this.plugin = plugin;
        this.settings = settings;
        this.items = items;
        this.registry = registry;
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (!settings.jukeboxEnabled()) return;
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (e.useInteractedBlock() == Event.Result.DENY) return;
        Block block = e.getClickedBlock();
        if (block == null || block.getType() != Material.JUKEBOX) return;
        if (!(block.getState() instanceof Jukebox jukebox)) return;

        BlockKey key = BlockKey.of(block);
        if (jukebox.hasRecord()) {
            // Vanilla ejects the disc on this click. Re-check shortly after so the music stops immediately.
            if (manager.hasSession(key)) Bukkit.getScheduler().runTask(plugin, manager::tick);
            return;
        }

        ItemStack held = e.getItem();
        String discId = items.getDiscId(held);
        if (discId == null) return; // vanilla disc, empty hand, anything else: vanilla behaviour
        Player player = e.getPlayer();
        if (player.isSneaking()) return; // same rule as vanilla: sneaking with an item skips block interaction
        EquipmentSlot hand = e.getHand();
        if (hand == null) return;

        e.setCancelled(true);
        DiscRecord disc = registry.get(discId);
        if (disc == null || !disc.available()) {
            player.sendMessage(Component.text("This disc's music is no longer available on this server.", NamedTextColor.RED));
            return;
        }

        jukebox.setRecord(held.asOne());
        if (!jukebox.update(true, true)) {
            player.sendMessage(Component.text("Could not insert the disc into this jukebox.", NamedTextColor.RED));
            return;
        }
        manager.suppressVanillaSound(block);

        if (player.getGameMode() != GameMode.CREATIVE) {
            ItemStack cur = player.getInventory().getItem(hand);
            if (cur != null) {
                if (cur.getAmount() <= 1) {
                    player.getInventory().setItem(hand, null);
                } else {
                    ItemStack rest = cur.clone();
                    rest.setAmount(cur.getAmount() - 1);
                    player.getInventory().setItem(hand, rest);
                }
            }
        }
        player.swingHand(hand);

        PlaybackSession session = manager.start(block, disc, player);
        if (session != null) {
            player.sendActionBar(Component.text("Now playing: ", NamedTextColor.GRAY)
                    .append(Component.text(disc.displayName(), settings.nameColor())));
        } else {
            player.sendMessage(Component.text("The disc was inserted but playback could not start (see console).", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (e.getBlock().getType() == Material.JUKEBOX) manager.stop(BlockKey.of(e.getBlock()), true, "broken");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        for (Block b : e.blockList()) if (b.getType() == Material.JUKEBOX) manager.stop(BlockKey.of(b), true, "exploded");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        for (Block b : e.blockList()) if (b.getType() == Material.JUKEBOX) manager.stop(BlockKey.of(b), true, "exploded");
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent e) {
        if (settings.stopOnChunkUnload()) {
            manager.stopInChunk(e.getWorld().getUID(), e.getChunk().getX(), e.getChunk().getZ());
        }
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent e) {
        manager.stopInWorld(e.getWorld().getUID());
    }
}
