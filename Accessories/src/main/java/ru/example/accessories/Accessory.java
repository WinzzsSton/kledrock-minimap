package ru.example.accessories;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.joml.Vector3f;

public record Accessory(
        String id,
        String name,
        String slot,
        Material material,
        int customModelData,
        String itemModel,
        String permission,
        Vector3f offset,
        float scale,
        ItemDisplay.ItemDisplayTransform transform
) {

    public Component displayName() {
        return MiniMessage.miniMessage().deserialize(name)
                .decoration(TextDecoration.ITALIC, false);
    }

    /** Предмет, который показывается на модели (и в меню). */
    @SuppressWarnings("deprecation")
    public ItemStack buildItem() {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(displayName());
        if (itemModel != null && !itemModel.isBlank()) {
            NamespacedKey k = NamespacedKey.fromString(itemModel);
            if (k != null) meta.setItemModel(k);
        } else if (customModelData > 0) {
            meta.setCustomModelData(customModelData);
        }
        item.setItemMeta(meta);
        return item;
    }
}
