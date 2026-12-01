package ru.example.accessories;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

public final class AccessoriesPlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final Map<String, Accessory> accessories = new LinkedHashMap<>();
    private final Map<UUID, List<ItemDisplay>> displays = new HashMap<>();
    private NamespacedKey storageKey;
    private boolean hideFromOwner;

    // ------------------------------------------------------------------ жизненный цикл

    @Override
    public void onEnable() {
        saveDefaultConfig();
        storageKey = new NamespacedKey(this, "equipped");
        loadAccessories();

        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("accessory");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        // Пассажир не поворачивается вместе с игроком сам, поэтому подкручиваем поворот
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (var entry : displays.entrySet()) {
                Player p = Bukkit.getPlayer(entry.getKey());
                if (p == null) continue;
                float yaw = p.getLocation().getYaw();
                for (ItemDisplay d : entry.getValue()) {
                    if (d.isValid()) d.setRotation(yaw, 0f);
                }
            }
        }, 1L, 2L);

        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    @Override
    public void onDisable() {
        for (UUID id : new ArrayList<>(displays.keySet())) {
            clear(id);
        }
    }

    // ------------------------------------------------------------------ конфиг

    private void loadAccessories() {
        accessories.clear();
        reloadConfig();
        hideFromOwner = getConfig().getBoolean("hide-from-owner", true);

        ConfigurationSection root = getConfig().getConfigurationSection("accessories");
        if (root == null) return;

        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;

            Material mat = Material.matchMaterial(s.getString("material", "PAPER"));
            if (mat == null) {
                getLogger().warning("Аксессуар '" + id + "': неизвестный material, пропускаю");
                continue;
            }

            List<Double> off = s.getDoubleList("offset");
            Vector3f offset = off.size() >= 3
                    ? new Vector3f(off.get(0).floatValue(), off.get(1).floatValue(), off.get(2).floatValue())
                    : new Vector3f();

            ItemDisplay.ItemDisplayTransform transform;
            try {
                transform = ItemDisplay.ItemDisplayTransform.valueOf(
                        s.getString("transform", "NONE").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                getLogger().warning("Аксессуар '" + id + "': неизвестный transform, ставлю NONE");
                transform = ItemDisplay.ItemDisplayTransform.NONE;
            }

            accessories.put(id, new Accessory(
                    id,
                    s.getString("name", id),
                    s.getString("slot", "HEAD").toUpperCase(Locale.ROOT),
                    mat,
                    s.getInt("custom-model-data", 0),
                    s.getString("item-model", null),
                    s.getString("permission", null),
                    offset,
                    (float) s.getDouble("scale", 1.0),
                    transform
            ));
        }
        getLogger().info("Загружено аксессуаров: " + accessories.size());
    }

    public Map<String, Accessory> accessories() {
        return accessories;
    }

    public boolean hasAccess(Player p, Accessory a) {
        return a.permission() == null || a.permission().isBlank() || p.hasPermission(a.permission());
    }

    // ------------------------------------------------------------------ хранение

    public Set<String> getEquipped(Player p) {
        String raw = p.getPersistentDataContainer().get(storageKey, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return new LinkedHashSet<>();
        return new LinkedHashSet<>(Arrays.asList(raw.split(",")));
    }

    private void save(Player p, Set<String> equipped) {
        if (equipped.isEmpty()) {
            p.getPersistentDataContainer().remove(storageKey);
        } else {
            p.getPersistentDataContainer().set(storageKey, PersistentDataType.STRING, String.join(",", equipped));
        }
    }

    /** Надевает/снимает аксессуар. Возвращает true, если после вызова он надет. */
    public boolean toggle(Player p, Accessory a) {
        Set<String> eq = getEquipped(p);
        boolean now;
        if (eq.remove(a.id())) {
            now = false;
        } else {
            // один аксессуар на слот + чистим удалённые из конфига
            eq.removeIf(id -> {
                Accessory other = accessories.get(id);
                return other == null || other.slot().equals(a.slot());
            });
            eq.add(a.id());
            now = true;
        }
        save(p, eq);
        refresh(p);
        return now;
    }

    // ------------------------------------------------------------------ отображение

    public void clear(UUID id) {
        List<ItemDisplay> list = displays.remove(id);
        if (list == null) return;
        for (ItemDisplay d : list) {
            if (d.isValid()) d.remove();
        }
    }

    public void refresh(Player p) {
        clear(p.getUniqueId());
        if (!p.isOnline() || p.isDead()) return;

        List<ItemDisplay> list = new ArrayList<>();
        for (String id : getEquipped(p)) {
            Accessory a = accessories.get(id);
            if (a == null) continue;

            ItemDisplay d = p.getWorld().spawn(p.getLocation(), ItemDisplay.class, e -> {
                e.setPersistent(false);
                e.setItemStack(a.buildItem());
                e.setItemDisplayTransform(a.transform());
                e.setInterpolationDuration(0);
                e.setTransformation(new Transformation(
                        new Vector3f(a.offset()),
                        new AxisAngle4f(),
                        new Vector3f(a.scale()),
                        new AxisAngle4f()
                ));
            });
            p.addPassenger(d);
            if (hideFromOwner) p.hideEntity(this, d);
            list.add(d);
        }
        if (!list.isEmpty()) displays.put(p.getUniqueId(), list);
    }

    private void refreshLater(Player p, long ticks) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (p.isOnline()) refresh(p);
        }, ticks);
    }

    // ------------------------------------------------------------------ события

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        refreshLater(e.getPlayer(), 5L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clear(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        clear(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        refreshLater(e.getPlayer(), 2L);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        // при телепорте пассажиры сбрасываются, поэтому пересоздаём
        clear(e.getPlayer().getUniqueId());
        refreshLater(e.getPlayer(), 3L);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        clear(e.getPlayer().getUniqueId());
        refreshLater(e.getPlayer(), 3L);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof AccessoryMenu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;

        Accessory a = menu.at(e.getSlot());
        if (a == null) return;
        if (!hasAccess(p, a)) {
            p.sendMessage(MM.deserialize("<red>У тебя нет доступа к этому аксессуару."));
            return;
        }
        boolean on = toggle(p, a);
        p.sendMessage(MM.deserialize((on ? "<green>Надето: " : "<yellow>Снято: ") + a.name()));
        menu.render(p);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof AccessoryMenu) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ команды

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("accessories.admin")) {
                sender.sendMessage(MM.deserialize("<red>Нет прав."));
                return true;
            }
            loadAccessories();
            for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
            sender.sendMessage(MM.deserialize("<green>Конфиг перезагружен. Аксессуаров: " + accessories.size()));
            return true;
        }

        if (!(sender instanceof Player p)) {
            sender.sendMessage("Только для игроков.");
            return true;
        }
        if (!p.hasPermission("accessories.use")) {
            p.sendMessage(MM.deserialize("<red>Нет прав."));
            return true;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("menu")) {
            new AccessoryMenu(this, p).open(p);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "equip" -> {
                Accessory a = args.length > 1 ? accessories.get(args[1]) : null;
                if (a == null) {
                    p.sendMessage(MM.deserialize("<red>Такого аксессуара нет."));
                } else if (!hasAccess(p, a)) {
                    p.sendMessage(MM.deserialize("<red>У тебя нет доступа к этому аксессуару."));
                } else if (getEquipped(p).contains(a.id())) {
                    p.sendMessage(MM.deserialize("<yellow>Уже надето."));
                } else {
                    toggle(p, a);
                    p.sendMessage(MM.deserialize("<green>Надето: " + a.name()));
                }
            }
            case "unequip" -> {
                if (args.length > 1 && args[1].equalsIgnoreCase("all")) {
                    save(p, new LinkedHashSet<>());
                    refresh(p);
                    p.sendMessage(MM.deserialize("<yellow>Все аксессуары сняты."));
                } else {
                    Accessory a = args.length > 1 ? accessories.get(args[1]) : null;
                    if (a == null || !getEquipped(p).contains(a.id())) {
                        p.sendMessage(MM.deserialize("<red>Этот аксессуар не надет."));
                    } else {
                        toggle(p, a);
                        p.sendMessage(MM.deserialize("<yellow>Снято: " + a.name()));
                    }
                }
            }
            default -> p.sendMessage(MM.deserialize(
                    "<gray>/" + label + " [menu | equip <id> | unequip <id|all> | reload]"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.addAll(List.of("menu", "equip", "unequip"));
            if (sender.hasPermission("accessories.admin")) out.add("reload");
        } else if (args.length == 2) {
            if (args[0].equalsIgnoreCase("equip")) out.addAll(accessories.keySet());
            if (args[0].equalsIgnoreCase("unequip")) {
                out.add("all");
                out.addAll(accessories.keySet());
            }
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(prefix));
        return out;
    }
}
