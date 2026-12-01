package ru.example.accessories;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class AccessoryMenu implements InventoryHolder {

    private final AccessoriesPlugin plugin;
    private final Inventory inventory;
    private final List<Accessory> slots = new ArrayList<>();

    public AccessoryMenu(AccessoriesPlugin plugin, Player player) {
        this.plugin = plugin;
        int rows = Math.min(6, Math.max(1, (plugin.accessories().size() + 8) / 9));
        this.inventory = Bukkit.createInventory(this, rows * 9, Component.text("Аксессуары"));
        render(player);
    }

    public void render(Player player) {
        inventory.clear();
        slots.clear();
        Set<String> equipped = plugin.getEquipped(player);
        int i = 0;
        for (Accessory a : plugin.accessories().values()) {
            if (i >= inventory.getSize()) break; // пагинация пока не реализована (максимум 54)
            boolean on = equipped.contains(a.id());
            boolean allowed = plugin.hasAccess(player, a);

            ItemStack item = a.buildItem();
            ItemMeta meta = item.getItemMeta();
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Слот: " + a.slot(), NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            if (!allowed) {
                lore.add(Component.text("Нет доступа", NamedTextColor.RED)
                        .decoration(TextDecoration.ITALIC, false));
            } else if (on) {
                lore.add(Component.text("Надето. Нажми, чтобы снять", NamedTextColor.GREEN)
                        .decoration(TextDecoration.ITALIC, false));
                meta.setEnchantmentGlintOverride(true);
            } else {
                lore.add(Component.text("Нажми, чтобы надеть", NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            item.setItemMeta(meta);

            inventory.setItem(i, item);
            slots.add(a);
            i++;
        }
    }

    public Accessory at(int slot) {
        return slot >= 0 && slot < slots.size() ? slots.get(slot) : null;
    }

    public void open(Player player) {
        player.openInventory(inventory);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
