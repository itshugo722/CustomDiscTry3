package com.customdiscs.discs;

import com.customdiscs.config.Settings;
import com.customdiscs.resourcepack.PackBuilder;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/**
 * Creates and recognises custom disc items.
 *
 * A disc is a vanilla disc item whose JUKEBOX_PLAYABLE component is removed (so vanilla jukeboxes and
 * hoppers never treat it as a vanilla record), tagged with the persistent data key "customdiscs:disc_id",
 * and pointed at its own item model "customdiscs:&lt;id&gt;" from the generated resource pack.
 */
public final class DiscItems {
    private final Settings settings;
    private final NamespacedKey idKey;

    public DiscItems(JavaPlugin plugin, Settings settings) {
        this.settings = settings;
        this.idKey = new NamespacedKey(plugin, "disc_id");
    }

    public ItemStack create(DiscRecord disc) {
        ItemStack item = new ItemStack(settings.baseMaterial());
        item.editMeta(meta -> {
            meta.displayName(Component.text(disc.displayName(), settings.nameColor())
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Custom Music Disc", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, disc.id());
        });
        item.unsetData(DataComponentTypes.JUKEBOX_PLAYABLE);
        if (settings.useItemModel()) {
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key(PackBuilder.NAMESPACE, disc.id()));
        }
        return item;
    }

    /** @return the disc id stored on the item, or null if it is not a CustomDiscs item */
    public String getDiscId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    public boolean isCustomDisc(ItemStack item) { return getDiscId(item) != null; }
}
