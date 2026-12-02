package com.example.sisyphus;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class SisyphusPlugin extends JavaPlugin implements Listener {

    private SisyphusLog log;
    private TrialManager trials;
    private ConfigMenu configMenu;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        log = new SisyphusLog(getDataFolder(), getLogger());
        trials = new TrialManager(this, log);
        trials.load();
        configMenu = new ConfigMenu(this);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(configMenu, this);
        getCommand("sisyphus").setExecutor(this);

        // Trial update: steering, checkpoints, sabotage rolls, action bar
        long interval = Math.max(1L, getConfig().getLong("trial.update-interval-ticks", 5L));
        Bukkit.getScheduler().runTaskTimer(this, trials::tick, 20L, interval);
        // Autosave every 5 minutes
        Bukkit.getScheduler().runTaskTimer(this, trials::save, 6000L, 6000L);

        getLogger().info("SisyphusPlugin enabled.");
    }

    @Override
    public void onDisable() {
        if (trials != null) {
            trials.shutdown();
        }
    }

    // ---------- Commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(ChatColor.RED + "Admins only.");
            return true;
        }
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "release":
                release(sender, args);
                break;
            case "status":
                status(sender, args);
                break;
            case "config":
                if (sender instanceof Player) {
                    configMenu.open((Player) sender);
                } else {
                    sender.sendMessage("The config menu is for players only. Edit config.yml instead.");
                }
                break;
            default:
                start(sender, args[0]);
                break;
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "Sisyphus commands:");
        sender.sendMessage(ChatColor.GRAY + "/sisyphus <player>  start a trial");
        sender.sendMessage(ChatColor.GRAY + "/sisyphus release <player>  end a trial early");
        sender.sendMessage(ChatColor.GRAY + "/sisyphus status <player>  show progress");
        sender.sendMessage(ChatColor.GRAY + "/sisyphus config  open the config menu");
    }

    private void start(CommandSender sender, String name) {
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "That player is not online.");
            return;
        }
        String error = trials.start(target);
        if (error != null) {
            sender.sendMessage(ChatColor.RED + error);
        } else {
            sender.sendMessage(ChatColor.GREEN + "Sisyphus trial started for " + target.getName() + ".");
        }
    }

    private void release(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Usage: /sisyphus release <player>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "That player is not online.");
            return;
        }
        if (trials.release(target, sender.getName())) {
            sender.sendMessage(ChatColor.GREEN + "Released " + target.getName() + ".");
        } else {
            sender.sendMessage(ChatColor.RED + target.getName() + " is not in a trial.");
        }
    }

    private void status(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Usage: /sisyphus status <player>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "That player is not online.");
            return;
        }
        Trial t = trials.trialFor(target.getUniqueId());
        if (t == null) {
            sender.sendMessage(ChatColor.GRAY + target.getName() + " is not in a trial.");
            return;
        }
        sender.sendMessage(ChatColor.GOLD + target.getName() + " is at "
                + ChatColor.AQUA + (int) t.getProgress() + " blocks"
                + ChatColor.GOLD + ", last checkpoint " + (int) t.getCheckpoint()
                + ", attempt " + t.getAttempts() + ".");
    }

    // ---------- Events ----------

    // A creeper that is about to explode during a trial counts as a failure, so the explosion is cancelled
    @EventHandler
    public void onPrime(ExplosionPrimeEvent event) {
        Entity e = event.getEntity();
        if (!(e instanceof Creeper)) {
            return;
        }
        if (trials.onCreeperPrimed((Creeper) e)) {
            event.setCancelled(true);
        }
    }

    // Dying in a trial sends the player to their checkpoint, which counts as a failed attempt
    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (!trials.isInTrial(p.getUniqueId())) {
            return;
        }
        Location spot = trials.respawnSpot(p);
        if (spot != null) {
            event.setRespawnLocation(spot);
        }
        Bukkit.getScheduler().runTaskLater(this, () -> trials.onRespawned(p), 2L);
    }

    // Trial progress is saved on every change. Saving here also covers a player who logs out mid-trial.
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        trials.save();
    }
}