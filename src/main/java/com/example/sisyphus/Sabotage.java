package com.example.sisyphus;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Creeper;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

// Random events that set a trial back or slow it down.
// Lava and fire are temporary: tick() removes them once they expire.
public class Sabotage {

    private static final long LAVA_MS = 10000L;
    private static final long FIRE_MS = 12000L;
    private static final long WANDER_MS = 6000L;
    private static final long ROLL_EVERY_MS = 60000L;

    private final SisyphusPlugin plugin;
    private final Random random = new Random();
    private final List<TempBlock> temps = new ArrayList<>();

    private static class TempBlock {
        final Location loc;
        final long expiresAt;

        TempBlock(Location loc, long expiresAt) {
            this.loc = loc;
            this.expiresAt = expiresAt;
        }
    }

    public Sabotage(SisyphusPlugin plugin) {
        this.plugin = plugin;
    }

    private int cfgInt(String path, int def) {
        return Math.max(0, plugin.getConfig().getInt(path, def));
    }

    private double cfgDouble(String path, double def) {
        return plugin.getConfig().getDouble(path, def);
    }

    // Called on each trial update. Rolls once a minute. Returns a message for the target, or null.
    public String roll(Trial t, Creeper c, long now) {
        if (!t.canSabotage(now)) {
            return null;
        }
        t.setNextSabotageAt(now + ROLL_EVERY_MS);
        if (random.nextDouble() >= cfgDouble("sabotage.chance-per-minute", 0.15)) {
            return null;
        }

        int lava = cfgInt("sabotage.weight-lava", 1);
        int fire = cfgInt("sabotage.weight-fire", 1);
        int gust = cfgInt("sabotage.weight-gust", 1);
        int wander = cfgInt("sabotage.weight-wander", 1);
        int total = lava + fire + gust + wander;
        if (total <= 0) {
            return null;
        }

        int pick = random.nextInt(total);
        if (pick < lava) {
            return lavaStrip(t, c, now);
        }
        pick -= lava;
        if (pick < fire) {
            return firePatch(c, now);
        }
        pick -= fire;
        if (pick < gust) {
            return gust(t, c);
        }
        return wander(t, now);
    }

    // A line of lava across the route, a few blocks ahead of the creeper
    private String lavaStrip(Trial t, Creeper c, long now) {
        World w = c.getWorld();
        int width = Math.max(1, cfgInt("sabotage.lava-width", 3));
        Vector dir = t.getDirection();
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        Location ahead = c.getLocation().add(dir.clone().multiply(6));
        int y = c.getLocation().getBlockY();
        int half = width / 2;
        int placed = 0;
        for (int i = -half; i <= half; i++) {
            Location spot = ahead.clone().add(side.clone().multiply(i));
            Block b = w.getBlockAt(spot.getBlockX(), y, spot.getBlockZ());
            if (b.getType() != Material.AIR) {
                continue;
            }
            b.setType(Material.LAVA);
            temps.add(new TempBlock(b.getLocation(), now + LAVA_MS));
            placed++;
        }
        return placed > 0 ? "Lava is spilling across the route ahead!" : null;
    }

    // Fire on open ground around the creeper
    private String firePatch(Creeper c, long now) {
        World w = c.getWorld();
        int r = Math.max(1, cfgInt("sabotage.fire-radius", 2));
        int cx = c.getLocation().getBlockX();
        int cy = c.getLocation().getBlockY();
        int cz = c.getLocation().getBlockZ();
        int placed = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) {
                    continue;
                }
                Block feet = w.getBlockAt(cx + dx, cy, cz + dz);
                Block below = w.getBlockAt(cx + dx, cy - 1, cz + dz);
                if (feet.getType() == Material.AIR && below.getType().isSolid()) {
                    feet.setType(Material.FIRE);
                    temps.add(new TempBlock(feet.getLocation(), now + FIRE_MS));
                    placed++;
                }
            }
        }
        return placed > 0 ? "Fire breaks out around the creeper!" : null;
    }

    // Shoves the creeper backwards along the route
    private String gust(Trial t, Creeper c) {
        double strength = cfgDouble("sabotage.gust-strength", 1.2);
        Vector push = t.getDirection().multiply(-strength);
        push.setY(0.3);
        c.setVelocity(push);
        return "A gust of wind shoves the creeper back!";
    }

    // The creeper drifts to one side of the route for a few seconds
    private String wander(Trial t, long now) {
        int side = random.nextBoolean() ? 1 : -1;
        t.startWander(side, now + WANDER_MS);
        return "The creeper is wandering off the route!";
    }

    // Removes expired lava and fire. Pass Long.MAX_VALUE to remove everything (on shutdown).
    public void tick(long now) {
        Iterator<TempBlock> it = temps.iterator();
        while (it.hasNext()) {
            TempBlock tb = it.next();
            if (now < tb.expiresAt) {
                continue;
            }
            restore(tb.loc);
            it.remove();
        }
    }

    private void restore(Location loc) {
        World w = loc.getWorld();
        if (w == null || !w.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            return;
        }
        Block b = loc.getBlock();
        Material type = b.getType();
        if (type == Material.LAVA || type == Material.STATIONARY_LAVA || type == Material.FIRE) {
            b.setType(Material.AIR);
        }
    }
}