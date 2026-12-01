package ru.example.minimap;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapCursorCollection;
import org.bukkit.map.MapPalette;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Рисует местность вокруг игрока. Контекстный: у каждого игрока свой холст. */
public final class MiniMapRenderer extends MapRenderer {

    private static final class State {
        boolean drawn;
        int x, y, z, zoom;
        String world = "";
        long lastDraw;
    }

    private final MinimapPlugin plugin;
    private final Map<UUID, State> states = new HashMap<>();
    private final Map<Integer, Byte> colorCache = new HashMap<>();

    public MiniMapRenderer(MinimapPlugin plugin) {
        super(true);
        this.plugin = plugin;
    }

    public void forget(UUID id) {
        states.remove(id);
    }

    @Override
    public void render(MapView map, MapCanvas canvas, Player player) {
        if (!plugin.isActive(player)) return;

        State st = states.computeIfAbsent(player.getUniqueId(), k -> new State());
        Location loc = player.getLocation();
        World w = loc.getWorld();
        long now = w.getGameTime();
        int zoom = plugin.zoomOf(player);

        boolean moved = !st.drawn
                || loc.getBlockX() != st.x || loc.getBlockY() != st.y || loc.getBlockZ() != st.z
                || !w.getName().equals(st.world) || zoom != st.zoom;
        boolean due = now - st.lastDraw >= plugin.updateTicks();
        boolean stale = now - st.lastDraw >= 100; // раз в 5 секунд обновляем, даже если игрок стоит (блоки могли измениться)

        if (!st.drawn || (due && (moved || stale))) {
            draw(canvas, player, zoom);
            st.drawn = true;
            st.x = loc.getBlockX();
            st.y = loc.getBlockY();
            st.z = loc.getBlockZ();
            st.zoom = zoom;
            st.world = w.getName();
            st.lastDraw = now;
        }

        // стрелка игрока в центре карты (обновляем каждый раз, это дёшево)
        float yaw = loc.getYaw();
        int dir = (int) ((yaw < 0 ? yaw - 8 : yaw + 8) * 16 / 360) & 15;
        MapCursorCollection cursors = new MapCursorCollection();
        cursors.addCursor(new MapCursor((byte) 0, (byte) 0, (byte) dir, MapCursor.Type.PLAYER, true));
        canvas.setCursors(cursors);
    }

    @SuppressWarnings("deprecation")
    private void draw(MapCanvas canvas, Player player, int zoom) {
        World w = player.getWorld();
        Location loc = player.getLocation();
        int cx = loc.getBlockX();
        int cz = loc.getBlockZ();
        int py = loc.getBlockY();

        boolean underground = w.getEnvironment() == World.Environment.NETHER
                || (w.getEnvironment() == World.Environment.NORMAL
                    && w.isChunkLoaded(cx >> 4, cz >> 4)
                    && py < w.getHighestBlockYAt(cx, cz, HeightMap.WORLD_SURFACE) - 6);

        byte unloaded = match(60, 60, 60);
        int[] prevY = new int[128];
        Arrays.fill(prevY, Integer.MIN_VALUE);

        for (int pz = 0; pz < 128; pz++) {
            int wz = cz + (pz - 64) * zoom;
            for (int px = 0; px < 128; px++) {
                int wx = cx + (px - 64) * zoom;

                if (!w.isChunkLoaded(wx >> 4, wz >> 4)) {
                    canvas.setPixel(px, pz, unloaded);
                    prevY[px] = Integer.MIN_VALUE;
                    continue;
                }

                int y = surfaceY(w, wx, wz, underground, py);
                if (y == Integer.MIN_VALUE) {
                    canvas.setPixel(px, pz, (byte) 0);
                    prevY[px] = Integer.MIN_VALUE;
                    continue;
                }

                Block b = w.getBlockAt(wx, y, wz);
                org.bukkit.Color c = b.getBlockData().getMapColor();
                double f;

                if (b.getType() == Material.WATER) {
                    int d = 1;
                    while (d < 12 && w.getBlockAt(wx, y - d, wz).getType() == Material.WATER) d++;
                    f = Math.max(0.55, 1.0 - d * 0.05);
                } else if (prevY[px] == Integer.MIN_VALUE || y == prevY[px]) {
                    f = 220.0 / 255.0;
                } else if (y > prevY[px]) {
                    f = 1.0;
                } else {
                    f = 180.0 / 255.0;
                }
                prevY[px] = y;

                canvas.setPixel(px, pz, match(
                        (int) (c.getRed() * f), (int) (c.getGreen() * f), (int) (c.getBlue() * f)));
            }
        }
    }

    private int surfaceY(World w, int x, int z, boolean underground, int py) {
        if (!underground) {
            return w.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE);
        }
        int top = Math.min(py + 2, w.getMaxHeight() - 1);
        int bottom = Math.max(py - 12, w.getMinHeight());
        for (int y = top; y >= bottom; y--) {
            if (!w.getBlockAt(x, y, z).isEmpty()) return y;
        }
        return Integer.MIN_VALUE;
    }

    @SuppressWarnings("deprecation")
    private byte match(int r, int g, int b) {
        int key = (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
        return colorCache.computeIfAbsent(key,
                k -> MapPalette.matchColor(new java.awt.Color(k)));
    }
}
