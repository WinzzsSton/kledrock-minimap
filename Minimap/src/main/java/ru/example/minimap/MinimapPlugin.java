package ru.example.minimap;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MinimapPlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private NamespacedKey activeKey, savedKey, mapIdKey, keyKey, zoomKey, itemMarkKey;
    private MiniMapRenderer renderer;

    // ------------------------------------------------------------------ жизненный цикл

    @Override
    public void onEnable() {
        saveDefaultConfig();
        activeKey = new NamespacedKey(this, "active");
        savedKey = new NamespacedKey(this, "saved_offhand");
        mapIdKey = new NamespacedKey(this, "map_id");
        keyKey = new NamespacedKey(this, "key");
        zoomKey = new NamespacedKey(this, "zoom");
        itemMarkKey = new NamespacedKey(this, "minimap_item");
        renderer = new MiniMapRenderer(this);

        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("minimap");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) disable(p);
    }

    // ------------------------------------------------------------------ настройки

    public int updateTicks() {
        return Math.max(1, getConfig().getInt("update-ticks", 10));
    }

    private List<Integer> allowedZooms() {
        List<Integer> z = getConfig().getIntegerList("allowed-zooms");
        return z.isEmpty() ? List.of(1, 2, 4) : z;
    }

    public int zoomOf(Player p) {
        Integer z = p.getPersistentDataContainer().get(zoomKey, PersistentDataType.INTEGER);
        if (z != null && allowedZooms().contains(z)) return z;
        return Math.max(1, getConfig().getInt("default-zoom", 1));
    }

    private String keyOf(Player p) {
        String k = p.getPersistentDataContainer().get(keyKey, PersistentDataType.STRING);
        return k != null ? k : getConfig().getString("default-key", "SWAP").toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ состояние

    public boolean isActive(Player p) {
        Byte b = p.getPersistentDataContainer().get(activeKey, PersistentDataType.BYTE);
        return b != null && b == 1;
    }

    private boolean isMinimap(ItemStack item) {
        if (item == null || item.getType() != Material.FILLED_MAP || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(itemMarkKey, PersistentDataType.BYTE);
    }

    private MapView viewFor(Player p) {
        PersistentDataContainer pdc = p.getPersistentDataContainer();
        Integer id = pdc.get(mapIdKey, PersistentDataType.INTEGER);
        MapView v = id == null ? null : Bukkit.getMap(id);
        if (v == null) {
            v = Bukkit.createMap(p.getWorld());
            pdc.set(mapIdKey, PersistentDataType.INTEGER, v.getId());
        }
        v.setWorld(p.getWorld());
        v.setScale(MapView.Scale.CLOSEST);
        v.setTrackingPosition(false);
        v.setUnlimitedTracking(false);
        boolean ours = v.getRenderers().stream().anyMatch(r -> r == renderer);
        if (!ours) {
            new ArrayList<>(v.getRenderers()).forEach(v::removeRenderer);
            v.addRenderer(renderer);
        }
        return v;
    }

    private ItemStack buildItem(Player p) {
        ItemStack item = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) item.getItemMeta();
        meta.setMapView(viewFor(p));
        meta.displayName(Component.text("Миникарта").decoration(TextDecoration.ITALIC, false));
        meta.getPersistentDataContainer().set(itemMarkKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    // ------------------------------------------------------------------ включение / выключение

    public void enable(Player p) {
        if (isActive(p)) return;
        PersistentDataContainer pdc = p.getPersistentDataContainer();
        ItemStack off = p.getInventory().getItemInOffHand();
        byte[] data = off.getType().isAir() ? new byte[0] : off.serializeAsBytes();
        pdc.set(savedKey, PersistentDataType.BYTE_ARRAY, data);
        pdc.set(activeKey, PersistentDataType.BYTE, (byte) 1);
        p.getInventory().setItemInOffHand(buildItem(p));
        p.sendActionBar(MM.deserialize("<green>Миникарта включена"));
    }

    public void disable(Player p) {
        if (!isActive(p)) return;
        PersistentDataContainer pdc = p.getPersistentDataContainer();
        PlayerInventory inv = p.getInventory();

        for (int i = 0; i < inv.getSize(); i++) {
            if (isMinimap(inv.getItem(i))) inv.setItem(i, null);
        }

        byte[] data = pdc.get(savedKey, PersistentDataType.BYTE_ARRAY);
        pdc.remove(activeKey);
        pdc.remove(savedKey);
        renderer.forget(p.getUniqueId());

        if (data != null && data.length > 0) {
            ItemStack saved = ItemStack.deserializeBytes(data);
            if (inv.getItemInOffHand().getType().isAir()) {
                inv.setItemInOffHand(saved);
            } else {
                inv.addItem(saved).values()
                        .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
            }
        }
        p.sendActionBar(MM.deserialize("<yellow>Миникарта выключена"));
    }

    // ------------------------------------------------------------------ события

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (isActive(p)) {
            e.setCancelled(true); // иначе карта уехала бы в основную руку
            if (keyOf(p).equals("SWAP")) disable(p);
        } else if (keyOf(p).equals("SWAP") && p.hasPermission("minimap.use")) {
            e.setCancelled(true);
            enable(p);
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !isActive(p)) return;
        boolean hotbarMap = e.getClick() == ClickType.NUMBER_KEY
                && e.getHotbarButton() >= 0
                && isMinimap(p.getInventory().getItem(e.getHotbarButton()));
        if (isMinimap(e.getCurrentItem()) || isMinimap(e.getCursor())
                || e.getClick() == ClickType.SWAP_OFFHAND || hotbarMap) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (isMinimap(e.getOldCursor())) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isMinimap(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        // не даём вставить миникарту в рамку
        if (e.getHand() == EquipmentSlot.OFF_HAND
                && isMinimap(e.getPlayer().getInventory().getItemInOffHand())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        if (!isActive(p)) return;
        if (e.getKeepInventory()) {
            disable(p);
            return;
        }
        PersistentDataContainer pdc = p.getPersistentDataContainer();
        e.getDrops().removeIf(this::isMinimap);
        byte[] data = pdc.get(savedKey, PersistentDataType.BYTE_ARRAY);
        if (data != null && data.length > 0) e.getDrops().add(ItemStack.deserializeBytes(data));
        pdc.remove(activeKey);
        pdc.remove(savedKey);
        renderer.forget(p.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        disable(e.getPlayer());
        renderer.forget(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        // если сервер упал при включённой карте, возвращаем предмет
        disable(e.getPlayer());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (isActive(p)) viewFor(p); // привязываем карту к новому миру
    }

    // ------------------------------------------------------------------ команды

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Только для игроков.");
            return true;
        }
        if (!p.hasPermission("minimap.use")) {
            p.sendMessage(MM.deserialize("<red>Нет прав."));
            return true;
        }

        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "toggle";
        switch (sub) {
            case "on" -> enable(p);
            case "off" -> disable(p);
            case "toggle" -> {
                if (isActive(p)) disable(p);
                else enable(p);
            }
            case "key" -> {
                String k = args.length > 1 ? args[1].toUpperCase(Locale.ROOT) : "";
                if (!k.equals("SWAP") && !k.equals("NONE")) {
                    p.sendMessage(MM.deserialize("<gray>/" + label + " key <swap|none>"));
                } else {
                    p.getPersistentDataContainer().set(keyKey, PersistentDataType.STRING, k);
                    p.sendMessage(MM.deserialize(k.equals("SWAP")
                            ? "<green>Миникарта включается клавишей «Поменять предметы в руках» (по умолчанию F)."
                            : "<yellow>Клавиша отключена, используй /" + label));
                }
            }
            case "zoom" -> {
                int z;
                try {
                    z = args.length > 1 ? Integer.parseInt(args[1]) : -1;
                } catch (NumberFormatException ex) {
                    z = -1;
                }
                if (!allowedZooms().contains(z)) {
                    p.sendMessage(MM.deserialize("<gray>/" + label + " zoom " + allowedZooms()));
                } else {
                    p.getPersistentDataContainer().set(zoomKey, PersistentDataType.INTEGER, z);
                    p.sendMessage(MM.deserialize("<green>Масштаб: " + z + " блок(ов) на пиксель."));
                }
            }
            default -> p.sendMessage(MM.deserialize(
                    "<gray>/" + label + " [on | off | key <swap|none> | zoom <число>]"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.addAll(List.of("on", "off", "key", "zoom"));
        } else if (args.length == 2) {
            if (args[0].equalsIgnoreCase("key")) out.addAll(List.of("swap", "none"));
            if (args[0].equalsIgnoreCase("zoom")) allowedZooms().forEach(z -> out.add(String.valueOf(z)));
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(prefix));
        return out;
    }
}
