package com.example.sisyphus;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// Runs every active trial: steers the creeper, tracks progress and checkpoints,
// handles resets and finishes, and saves trials to trials.yml.
public class TrialManager {

    // How far ahead on the route the creeper aims
    private static final double ROUTE_LOOKAHEAD = 4.0;
    private static final long ROLL_DELAY_MS = 60000L;

    private final SisyphusPlugin plugin;
    private final SisyphusLog log;
    private final Sabotage sabotage;
    private final File file;
    private final Map<UUID, Trial> trials = new HashMap<>();
    private final Map<UUID, Creeper> creepers = new HashMap<>();

    public TrialManager(SisyphusPlugin plugin, SisyphusLog log) {
        this.plugin = plugin;
        this.log = log;
        this.sabotage = new Sabotage(plugin);
        this.file = new File(plugin.getDataFolder(), "trials.yml");
    }

    // ---------- Config helpers ----------

    private int cfgInt(String path, int def) {
        return plugin.getConfig().getInt(path, def);
    }

    private double cfgDouble(String path, double def) {
        return plugin.getConfig().getDouble(path, def);
    }

    private double routeLength() {
        return cfgInt("route.length", 1000);
    }

    private double startHealth() {
        return cfgDouble("trial.start-health", 1.0);
    }

    // ---------- Public API ----------

    public boolean isInTrial(UUID id) {
        return trials.containsKey(id);
    }

    public Trial trialFor(UUID id) {
        return trials.get(id);
    }

    // Starts a trial. Returns an error message, or null on success.
    public String start(Player target) {
        if (trials.containsKey(target.getUniqueId())) {
            return target.getName() + " is already in a trial.";
        }
        World nether = netherWorld();
        if (nether == null) {
            return "No Nether world is loaded.";
        }
        Location spot = findGround(nether, 0, 0);
        if (spot == null) {
            return "Could not find solid ground at the Nether start point.";
        }

        Trial t = new Trial(target.getUniqueId(), target.getLocation(), spot, new Vector(1, 0, 0));
        t.setNextSabotageAt(System.currentTimeMillis() + ROLL_DELAY_MS);
        trials.put(t.getTargetId(), t);

        target.teleport(spot);
        target.setHealth(startHealth());
        spawnCreeper(t, target);
        target.sendMessage(ChatColor.RED + "You have been sentenced to the Sisyphus trial. Move the creeper "
                + (int) routeLength() + " blocks to be free.");
        log.write(target.getName() + " started a Sisyphus trial");
        save();
        return null;
    }

    // Ends a trial early. Returns false if the player is not in a trial.
    public boolean release(Player target, String by) {
        Trial t = trials.get(target.getUniqueId());
        if (t == null) {
            return false;
        }
        end(t, target, "You were released early by " + by + ".", "released by " + by);
        return true;
    }

    // Called on respawn: the trial resets to the last checkpoint, since dying counts as a failure
    public Location respawnSpot(Player target) {
        Trial t = trials.get(target.getUniqueId());
        if (t == null) {
            return null;
        }
        return routeSpot(t, t.getCheckpoint());
    }

    // Called a tick after respawn, once the player is in their checkpoint spot
    public void onRespawned(Player target) {
        Trial t = trials.get(target.getUniqueId());
        if (t == null) {
            return;
        }
        failAndReset(t, target, "You died.");
    }

    // Called when a creeper is about to explode. Returns true if it belongs to a trial,
    // in which case the explosion is the trial's failure and the caller should cancel it.
    public boolean onCreeperPrimed(Creeper c) {
        for (Map.Entry<UUID, Creeper> entry : creepers.entrySet()) {
            if (!entry.getValue().equals(c)) {
                continue;
            }
            Trial t = trials.get(entry.getKey());
            Player p = Bukkit.getPlayer(entry.getKey());
            if (t != null && p != null && p.isOnline()) {
                failAndReset(t, p, "The creeper ignited!");
            }
            return true;
        }
        return false;
    }

    // Runs every update interval (about 0.25 seconds)
    public void tick() {
        long now = System.currentTimeMillis();
        sabotage.tick(now);
        for (Trial t : new ArrayList<>(trials.values())) {
            Player p = Bukkit.getPlayer(t.getTargetId());
            if (p == null || !p.isOnline() || p.getHealth() <= 0) {
                continue;
            }
            update(t, p, now);
        }
    }

    // ---------- Per-tick logic ----------

    private void update(Trial t, Player p, long now) {
        Creeper c = creepers.get(t.getTargetId());
        if (c == null) {
            // After a restart the creeper is gone, but progress is kept
            spawnCreeper(t, p);
            return;
        }
        if (!c.isValid()) {
            failAndReset(t, p, "The creeper died.");
            return;
        }

        c.setTarget(null);

        String event = sabotage.roll(t, c, now);
        if (event != null) {
            p.sendMessage(ChatColor.RED + event);
        }

        steer(t, p, c, now);

        double along = t.alongRoute(c.getLocation());
        if (along > t.getProgress()) {
            t.setProgress(along);
        }
        checkpointIfDue(t, p);

        if (t.getProgress() >= routeLength()) {
            end(t, p, "Trial complete. You are free.", "completed");
            return;
        }
        showBar(t, p, c);
    }

    // Pushes the creeper along the route. If it falls too far behind the target, it's pulled back toward them.
    private void steer(Trial t, Player p, Creeper c, long now) {
        Location cl = c.getLocation();
        Location pl = p.getLocation();
        double speed = cfgDouble("creeper.push-strength", 0.35);
        double maxDist = cfgDouble("creeper.max-distance", 12);
        Vector dir = t.getDirection();
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());

        Location aim;
        if (horizontalDistance(cl, pl) > maxDist) {
            aim = pl.clone();
            speed *= 1.5;
        } else {
            double along = t.alongRoute(cl);
            double lateral = t.isWandering(now)
                    ? t.getWanderSide() * cfgDouble("sabotage.wander-distance", 8)
                    : 0;
            aim = t.pointAt(along + ROUTE_LOOKAHEAD);
            aim.add(side.clone().multiply(lateral));
        }

        Vector v = aim.toVector().subtract(cl.toVector());
        v.setY(0);
        if (v.lengthSquared() > 0.01) {
            v.normalize();
            v.multiply(speed);
        } else {
            v = new Vector(0, 0, 0);
        }
        Vector current = c.getVelocity();
        c.setVelocity(new Vector(v.getX(), current.getY(), v.getZ()));
    }

    private void checkpointIfDue(Trial t, Player p) {
        double interval = Math.max(1, cfgInt("route.checkpoint-interval", 100));
        double cp = Math.floor(t.getProgress() / interval) * interval;
        if (cp > t.getCheckpoint()) {
            t.setCheckpoint(cp);
            p.sendMessage(ChatColor.GREEN + "Checkpoint saved at " + (int) cp + " blocks.");
            save();
        }
    }

    // Puts the player and creeper back at the last checkpoint and counts the attempt
    private void failAndReset(Trial t, Player p, String reason) {
        t.resetToCheckpoint();
        Creeper old = creepers.remove(t.getTargetId());
        if (old != null && old.isValid()) {
            old.remove();
        }
        p.teleport(routeSpot(t, t.getCheckpoint()));
        p.setHealth(startHealth());
        spawnCreeper(t, p);
        p.sendMessage(ChatColor.RED + reason + ChatColor.GRAY + " Back to "
                + (int) t.getCheckpoint() + " blocks. Attempt " + t.getAttempts() + ".");
        log.write(p.getName() + " reset to " + (int) t.getCheckpoint()
                + " blocks (attempt " + t.getAttempts() + "): " + reason);
        save();
    }

    // Ends a trial: removes the creeper, restores health, and returns the player to where they were
    private void end(Trial t, Player p, String message, String how) {
        trials.remove(t.getTargetId());
        Creeper c = creepers.remove(t.getTargetId());
        if (c != null && c.isValid()) {
            c.remove();
        }
        AttributeInstance maxHealth = p.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        p.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);
        p.teleport(t.getOrigin());
        p.sendMessage(ChatColor.GREEN + message);
        log.write(p.getName() + " trial " + how + " at " + (int) t.getProgress()
                + " blocks after " + t.getAttempts() + " attempts");
        save();
    }

    private void showBar(Trial t, Player p, Creeper c) {
        double dist = horizontalDistance(c.getLocation(), p.getLocation());
        String warn = dist > cfgDouble("creeper.max-distance", 12) * 0.75 ? ChatColor.RED + " | Keep up!" : "";
        String text = ChatColor.GOLD + "Sisyphus " + ChatColor.GRAY + "| "
                + ChatColor.AQUA + (int) t.getProgress() + "/" + (int) routeLength()
                + ChatColor.GRAY + " | Checkpoint " + (int) t.getCheckpoint()
                + " | Attempt " + t.getAttempts() + warn;
        p.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(text));
    }

    // ---------- Creeper and location helpers ----------

    private void spawnCreeper(Trial t, Player p) {
        Location at = p.getLocation().add(t.getDirection().multiply(-2));
        Creeper c = p.getWorld().spawn(at, Creeper.class);
        c.setCustomName(ChatColor.GREEN + "Sisyphus");
        c.setCustomNameVisible(true);
        c.setTarget(null);
        creepers.put(t.getTargetId(), c);
    }

    // A walkable spot on the route at the given distance, falling back to the raw point if no ground is found
    private Location routeSpot(Trial t, double distance) {
        Location raw = t.pointAt(distance);
        Location ground = findGround(raw.getWorld(), raw.getBlockX(), raw.getBlockZ());
        return ground != null ? ground : raw;
    }

    // Finds the highest solid block with two air blocks above it, and returns the spot standing on it
    private Location findGround(World w, int x, int z) {
        for (int y = 120; y >= 5; y--) {
            if (!w.getBlockAt(x, y, z).getType().isSolid()) {
                continue;
            }
            if (w.getBlockAt(x, y + 1, z).getType() == Material.AIR
                    && w.getBlockAt(x, y + 2, z).getType() == Material.AIR) {
                return new Location(w, x + 0.5, y + 1, z + 0.5);
            }
        }
        return null;
    }

    private World netherWorld() {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == World.Environment.NETHER) {
                return w;
            }
        }
        return null;
    }

    private double horizontalDistance(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---------- Saving and loading ----------

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Trial t : trials.values()) {
            t.saveTo(yml.createSection("trials." + t.getTargetId()));
        }
        plugin.getDataFolder().mkdirs();
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save trials.yml: " + e.getMessage());
        }
    }

    public void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yml.getConfigurationSection("trials");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            ConfigurationSection s = section.getConfigurationSection(key);
            Trial t = s == null ? null : Trial.loadFrom(s);
            if (t != null) {
                trials.put(t.getTargetId(), t);
            }
        }
    }

    // Called when the plugin turns off. Saves progress and removes the creepers and temporary blocks.
    public void shutdown() {
        save();
        for (Creeper c : creepers.values()) {
            if (c.isValid()) {
                c.remove();
            }
        }
        creepers.clear();
        sabotage.tick(Long.MAX_VALUE);
    }
}