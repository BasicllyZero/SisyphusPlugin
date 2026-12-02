package com.example.sisyphus;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.Vector;

import java.util.UUID;

// One active punishment. Holds the route and progress. TrialManager handles the creeper and the player.
public class Trial {

    private final UUID targetId;
    private final Location origin;   // where the target was before the trial, restored on release
    private final Location start;    // route start in the Nether
    private final Vector direction;  // horizontal unit vector along the route
    private double progress;         // blocks along the route reached so far
    private double checkpoint;       // last saved checkpoint, in blocks along the route
    private int attempts;            // starts at 1, goes up on every reset
    private long wanderUntil;        // millis; the creeper drifts sideways until this time
    private int wanderSide;          // +1 or -1
    private long nextSabotageAt;     // millis before which no new sabotage can start

    public Trial(UUID targetId, Location origin, Location start, Vector direction) {
        this.targetId = targetId;
        this.origin = origin.clone();
        this.start = start.clone();
        Vector d = direction.clone();
        d.setY(0);
        this.direction = d.normalize();
        this.attempts = 1;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public Location getOrigin() {
        return origin.clone();
    }

    public Location getStart() {
        return start.clone();
    }

    public Vector getDirection() {
        return direction.clone();
    }

    public double getProgress() {
        return progress;
    }

    public void setProgress(double progress) {
        this.progress = Math.max(0, progress);
    }

    public double getCheckpoint() {
        return checkpoint;
    }

    public void setCheckpoint(double checkpoint) {
        this.checkpoint = Math.max(0, checkpoint);
    }

    public int getAttempts() {
        return attempts;
    }

    // Puts progress back to the last checkpoint after a failure and counts the attempt
    public void resetToCheckpoint() {
        progress = checkpoint;
        wanderUntil = 0;
        attempts++;
    }

    // Point on the route, the given number of blocks from the start, at the start's height
    public Location pointAt(double distance) {
        return start.clone().add(direction.clone().multiply(distance));
    }

    // Blocks along the route for a location (height is ignored)
    public double alongRoute(Location loc) {
        Vector v = loc.toVector().subtract(start.toVector());
        v.setY(0);
        return v.dot(direction);
    }

    // Blocks to the side of the route for a location (positive or negative)
    public double sideOfRoute(Location loc) {
        Vector v = loc.toVector().subtract(start.toVector());
        v.setY(0);
        Vector side = new Vector(-direction.getZ(), 0, direction.getX());
        return v.dot(side);
    }

    public boolean isWandering(long now) {
        return now < wanderUntil;
    }

    public int getWanderSide() {
        return wanderSide;
    }

    public void startWander(int side, long until) {
        this.wanderSide = side;
        this.wanderUntil = until;
    }

    public boolean canSabotage(long now) {
        return now >= nextSabotageAt;
    }

    public void setNextSabotageAt(long at) {
        this.nextSabotageAt = at;
    }

    // ---------- Saving and loading ----------

    public void saveTo(ConfigurationSection s) {
        s.set("target", targetId.toString());
        writeLocation(s, "origin", origin);
        writeLocation(s, "start", start);
        s.set("dir-x", direction.getX());
        s.set("dir-z", direction.getZ());
        s.set("progress", progress);
        s.set("checkpoint", checkpoint);
        s.set("attempts", attempts);
    }

    // Returns null if the saved data is incomplete or the world is not loaded
    public static Trial loadFrom(ConfigurationSection s) {
        String target = s.getString("target");
        Location origin = readLocation(s, "origin");
        Location start = readLocation(s, "start");
        if (target == null || origin == null || start == null) {
            return null;
        }
        Vector dir = new Vector(s.getDouble("dir-x"), 0, s.getDouble("dir-z"));
        if (dir.lengthSquared() < 0.01) {
            return null;
        }
        Trial t = new Trial(UUID.fromString(target), origin, start, dir);
        t.setProgress(s.getDouble("progress"));
        t.setCheckpoint(s.getDouble("checkpoint"));
        t.attempts = s.getInt("attempts", 1);
        return t;
    }

    private static void writeLocation(ConfigurationSection s, String key, Location l) {
        s.set(key + ".world", l.getWorld().getName());
        s.set(key + ".x", l.getX());
        s.set(key + ".y", l.getY());
        s.set(key + ".z", l.getZ());
        s.set(key + ".yaw", (double) l.getYaw());
        s.set(key + ".pitch", (double) l.getPitch());
    }

    private static Location readLocation(ConfigurationSection s, String key) {
        String worldName = s.getString(key + ".world");
        World world = worldName == null ? null : Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }
        return new Location(world,
                s.getDouble(key + ".x"),
                s.getDouble(key + ".y"),
                s.getDouble(key + ".z"),
                (float) s.getDouble(key + ".yaw"),
                (float) s.getDouble(key + ".pitch"));
    }
}