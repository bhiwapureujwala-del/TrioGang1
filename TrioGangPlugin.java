package com.triogang.plugin;

import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.*;

public final class TrioGangPlugin extends JavaPlugin implements Listener {
    private NamespacedKey maceKey;
    private File playersFile;
    private org.bukkit.configuration.file.YamlConfiguration playerData;
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Long> jumpCooldowns = new HashMap<>();
    private final Map<String, Long> lastPairKills = new HashMap<>();
    private boolean running;

    @Override public void onEnable() {
        saveDefaultConfig();
        maceKey = new NamespacedKey(this, "triogang_mace_level");
        playersFile = new File(getDataFolder(), "players.yml");
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        loadPlayerData();
        running = getConfig().getBoolean("event-running", false);
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("TrioGang enabled.");
    }

    @Override public void onDisable() { savePlayerData(); }

    private void loadPlayerData() {
        playerData = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(playersFile);
        if (playerData.getConfigurationSection("players") != null) {
            for (String id : Objects.requireNonNull(playerData.getConfigurationSection("players")).getKeys(false)) {
                try { kills.put(UUID.fromString(id), Math.max(0, playerData.getInt("players." + id + ".kills", 0))); }
                catch (IllegalArgumentException ignored) { }
            }
        }
        if (playerData.getConfigurationSection("anti-farm") != null) {
            for (String key : Objects.requireNonNull(playerData.getConfigurationSection("anti-farm")).getKeys(false))
                lastPairKills.put(key, playerData.getLong("anti-farm." + key));
        }
    }

    private void savePlayerData() {
        if (playerData == null) return;
        for (Map.Entry<UUID, Integer> entry : kills.entrySet())
            playerData.set("players." + entry.getKey() + ".kills", entry.getValue());
        for (Map.Entry<String, Long> entry : lastPairKills.entrySet())
            playerData.set("anti-farm." + entry.getKey(), entry.getValue());
        playerData.set("event-running", running);
        try { playerData.save(playersFile); }
        catch (Exception ex) { getLogger().severe("Could not save players.yml: " + ex.getMessage()); }
        getConfig().set("event-running", running);
        saveConfig();
    }

    private String msg(String path) {
        return ChatColor.translateAlternateColorCodes('&', getConfig().getString("messages." + path, ""));
    }
    private void send(CommandSender sender, String path) { sender.sendMessage(msg("prefix") + msg(path)); }
    private void sendRaw(CommandSender sender, String value) { sender.sendMessage(msg("prefix") + ChatColor.translateAlternateColorCodes('&', value)); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp() && !(sender instanceof org.bukkit.command.ConsoleCommandSender)) {
            send(sender, "no-permission"); return true;
        }
        if (args.length == 0) { sender.sendMessage("/TrioGang SMP <start|stop|restart|normal> | /TrioGang give <player> <mace>"); return true; }
        if (args[0].equalsIgnoreCase("give")) {
            if (args.length != 3) { sender.sendMessage("Usage: /TrioGang give <player> <normal|bronze|emerald|diamond|god>"); return true; }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { send(sender, "player-not-found"); return true; }
            int level = parseLevel(args[2]);
            if (level < 0) { send(sender, "invalid-mace"); return true; }
            kills.put(target.getUniqueId(), level);
            replaceMace(target, level);
            savePlayerData();
            String text = msg("given").replace("%mace%", maceName(level)).replace("%player%", target.getName());
            sendRaw(sender, text); return true;
        }
        if (!args[0].equalsIgnoreCase("SMP")) { sender.sendMessage("Unknown command. Use /TrioGang SMP or /TrioGang give."); return true; }
        if (args.length != 2) { sender.sendMessage("Usage: /TrioGang SMP <start|stop|restart|normal>"); return true; }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "start" -> startEvent();
            case "stop" -> { running = false; savePlayerData(); send(sender, "event-stopped"); }
            case "restart" -> { resetOnlinePlayers(); running = true; savePlayerData(); send(sender, "event-restarted"); }
            case "normal" -> { resetOnlinePlayers(); savePlayerData(); send(sender, "normal-reset"); }
            default -> sender.sendMessage("Usage: /TrioGang SMP <start|stop|restart|normal>");
        }
        return true;
    }

    private void startEvent() {
        running = true;
        for (UUID id : new ArrayList<>(kills.keySet())) kills.put(id, 0);
        for (Player player : Bukkit.getOnlinePlayers()) { kills.put(player.getUniqueId(), 0); replaceMace(player, 0); }
        savePlayerData();
        Bukkit.broadcastMessage(msg("prefix") + msg("event-started"));
    }

    private void resetOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) { kills.put(player.getUniqueId(), 0); replaceMace(player, 0); }
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (running) {
            int count = kills.getOrDefault(player.getUniqueId(), 0);
            replaceMace(player, levelForKills(count));
        }
    }

    @EventHandler public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        // Remove dropped custom maces so a reset cannot be bypassed by picking up the old one.
        event.getDrops().removeIf(this::isTrioMace);
        if (!running || killer == null || killer.equals(victim)) return;
        ItemStack weapon = killer.getInventory().getItemInMainHand();
        int weaponLevel = maceLevel(weapon);
        if (weaponLevel < 0) return;

        String pair = killer.getUniqueId() + ":" + victim.getUniqueId();
        long now = System.currentTimeMillis();
        long cooldown = getConfig().getLong("anti-farm.repeat-kill-cooldown-seconds", 600) * 1000L;
        long previous = lastPairKills.getOrDefault(pair, 0L);
        if (now - previous < cooldown) {
            send(killer, "invalid-mace"); // generic anti-farm notice; no progression is awarded
        } else {
            lastPairKills.put(pair, now);
            int next = Math.min(4, kills.getOrDefault(killer.getUniqueId(), 0) + 1);
            kills.put(killer.getUniqueId(), next);
            int nextLevel = levelForKills(next);
            replaceMace(killer, nextLevel);
            if (nextLevel > weaponLevel) {
                sendRaw(killer, msg("upgraded").replace("%mace%", maceName(nextLevel)));
            }
            if (weaponLevel == 4) {
                String reason = getConfig().getString("god.ban-message", "Permanently banned by TrioGang GOD MACE.");
                Bukkit.getBanList(BanList.Type.NAME).addBan(victim.getName(), ChatColor.translateAlternateColorCodes('&', reason), null, "TrioGang");
                Bukkit.broadcastMessage(msg("prefix") + msg("god-ban").replace("%victim%", victim.getName()).replace("%killer%", killer.getName()));
                Bukkit.getScheduler().runTask(this, () -> victim.kickPlayer(ChatColor.translateAlternateColorCodes('&', reason)));
            }
        }
        if (weaponLevel != 4) {
            kills.put(victim.getUniqueId(), 0);
            Bukkit.getScheduler().runTaskLater(this, () -> replaceMace(victim, 0), 1L);
            send(victim, "reset");
        }
        savePlayerData();
    }

    @EventHandler public void onUseGodMace(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        if (maceLevel(player.getInventory().getItemInMainHand()) != 4) return;
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        long ready = jumpCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < ready) {
            long seconds = Math.max(1, (ready - now + 999) / 1000);
            sendRaw(player, msg("cooldown").replace("%seconds%", String.valueOf(seconds))); return;
        }
        double strength = getConfig().getDouble("god.jump-strength", 2.25);
        Vector velocity = player.getVelocity();
        player.setVelocity(new Vector(velocity.getX(), strength, velocity.getZ()));
        jumpCooldowns.put(player.getUniqueId(), now + getConfig().getLong("god.jump-cooldown-seconds", 30) * 1000L);
        if (getConfig().getBoolean("god.sounds", true)) player.playSound(player.getLocation(), Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 0.8f);
        if (getConfig().getBoolean("god.particles", true)) player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation(), 30, 0.6, 0.2, 0.6, 0.08);
    }

    private void replaceMace(Player player, int level) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (isTrioMace(contents[slot])) player.getInventory().setItem(slot, null);
        }
        player.getInventory().setItemInMainHand(createMace(level));
    }

    private ItemStack createMace(int level) {
        ItemStack item = new ItemStack(Material.MACE);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', switch (level) {
            case 1 -> "&6Bronze Mace"; case 2 -> "&aEmerald Mace"; case 3 -> "&bDiamond Mace"; case 4 -> "&e&lGOD MACE"; default -> "&fNormal Mace";
        }));
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(maceKey, PersistentDataType.INTEGER, level);
        if (level >= 1) meta.addEnchant(Enchantment.WIND_BURST, level == 4 ? 6 : level, true);
        if (level == 2) meta.addEnchant(Enchantment.DENSITY, 2, true);
        if (level == 3) meta.addEnchant(Enchantment.DENSITY, 4, true);
        if (level == 4) meta.addEnchant(Enchantment.DENSITY, 15, true);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isTrioMace(ItemStack item) { return maceLevel(item) >= 0; }
    private int maceLevel(ItemStack item) {
        if (item == null || item.getType() != Material.MACE || !item.hasItemMeta()) return -1;
        Integer level = item.getItemMeta().getPersistentDataContainer().get(maceKey, PersistentDataType.INTEGER);
        return level != null && level >= 0 && level <= 4 ? level : -1;
    }
    private int parseLevel(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) { case "normal" -> 0; case "bronze" -> 1; case "emerald" -> 2; case "diamond" -> 3; case "god" -> 4; default -> -1; };
    }
    private int levelForKills(int count) { return count >= 4 ? 4 : Math.max(0, count); }
    private String maceName(int level) { return switch (level) { case 1 -> "Bronze Mace"; case 2 -> "Emerald Mace"; case 3 -> "Diamond Mace"; case 4 -> "GOD MACE"; default -> "Normal Mace"; }; }
}
