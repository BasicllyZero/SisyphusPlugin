package com.example.sisyphus;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// A chest menu for the Sisyphus settings. Left-click raises a value, right-click lowers it,
// and shift changes it by the big step. Changes are saved to config.yml right away.
public class ConfigMenu implements Listener {

    public static final String TITLE = ChatColor.DARK_RED + "Sisyphus Config";

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 17};

    private static class Setting {
        final String path;
        final String label;
        final Material icon;
        final boolean whole;   // true for whole numbers, false for decimals
        final double def;
        final double step;
        final double bigStep;
        final double min;
        final double max;

        Setting(String path, String label, Material icon, boolean whole,
                double def, double step, double bigStep, double min, double max) {
            this.path = path;
            this.label = label;
            this.icon = icon;
            this.whole = whole;
            this.def = def;
            this.step = step;
            this.bigStep = bigStep;
            this.min = min;
            this.max = max;
        }
    }

    private final List<Setting> settings = Arrays.asList(
            new Setting("route.length", "Route length (blocks)", Material.PAPER, true,
                    1000, 100, 500, 100, 10000),
            new Setting("route.checkpoint-interval", "Checkpoint every (blocks)", Material.BOOK, true,
                    100, 50, 250, 50, 1000),
            new Setting("trial.start-health", "Starting health", Material.POTION, false,
                    1.0, 0.5, 2.0, 0.5, 20.0),
            new Setting("creeper.max-distance", "Max creeper distance", Material.ENDER_PEARL, false,
                    12, 1, 4, 4, 40),
            new Setting("creeper.push-strength", "Creeper push speed", Material.FEATHER, false,
                    0.35, 0.05, 0.2, 0.1, 1.5),
            new Setting("sabotage.chance-per-minute", "Sabotage chance per minute", Material.REDSTONE, false,
                    0.15, 0.05, 0.2, 0.0, 1.0),
            new Setting("sabotage.wander-distance", "Wander distance (blocks)", Material.EYE_OF_ENDER, false,
                    8, 1, 4, 2, 20),
            new Setting("sabotage.gust-strength", "Gust strength", Material.FIREWORK, false,
                    1.2, 0.2, 0.6, 0.0, 5.0)
    );

    private final SisyphusPlugin plugin;

    public ConfigMenu(SisyphusPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, TITLE);
        render(inv);
        p.openInventory(inv);
    }

    private void render(Inventory inv) {
        for (int i = 0; i < settings.size() && i < SLOTS.length; i++) {
            inv.setItem(SLOTS[i], itemFor(settings.get(i)));
        }
    }

    private ItemStack itemFor(Setting s) {
        ItemStack item = new ItemStack(s.icon);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.AQUA + s.label);

        List<String> lore = new ArrayList<>();
        lore.add(ChatColor.WHITE + "Current: " + ChatColor.GOLD + format(s));
        lore.add(ChatColor.GRAY + "Left click: +" + stepText(s.step, s) + "   Right click: -" + stepText(s.step, s));
        lore.add(ChatColor.GRAY + "Shift + click: +/-" + stepText(s.bigStep, s));
        lore.add(ChatColor.DARK_GRAY + "Range: " + stepText(s.min, s) + " to " + stepText(s.max, s));
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private double value(Setting s) {
        return plugin.getConfig().getDouble(s.path, s.def);
    }

    private String format(Setting s) {
        return stepText(value(s), s);
    }

    private String stepText(double v, Setting s) {
        return s.whole ? String.valueOf((long) Math.round(v)) : String.format("%.2f", v);
    }

    private void adjust(Setting s, int direction, boolean big) {
        double amount = big ? s.bigStep : s.step;
        double next = value(s) + direction * amount;
        next = Math.max(s.min, Math.min(s.max, next));
        if (s.whole) {
            plugin.getConfig().set(s.path, (int) Math.round(next));
        } else {
            plugin.getConfig().set(s.path, Math.round(next * 100) / 100.0);
        }
        plugin.saveConfig();
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!TITLE.equals(event.getView().getTitle())) {
            return;
        }
        event.setCancelled(true);
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= event.getView().getTopInventory().getSize()) {
            return;
        }
        for (int i = 0; i < settings.size() && i < SLOTS.length; i++) {
            if (SLOTS[i] != raw) {
                continue;
            }
            Setting s = settings.get(i);
            boolean big = event.isShiftClick();
            if (event.isLeftClick()) {
                adjust(s, 1, big);
            } else if (event.isRightClick()) {
                adjust(s, -1, big);
            } else {
                return;
            }
            render(event.getView().getTopInventory());
            return;
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (TITLE.equals(event.getView().getTitle())) {
            event.setCancelled(true);
        }
    }
}