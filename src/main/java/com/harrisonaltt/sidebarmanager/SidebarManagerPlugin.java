package com.harrisonaltt.sidebarmanager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SidebarManagerPlugin extends JavaPlugin implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private File playersFile;
    private FileConfiguration playersConfig;
    private boolean placeholderApi;
    private Object vaultEconomy;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadPlayerPreferences();
        placeholderApi = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
        setupVault();
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("sidebar") != null) getCommand("sidebar").setExecutor(this);
        long interval = Math.max(1L, getConfig().getLong("refresh-ticks", 20L));
        Bukkit.getScheduler().runTaskTimer(this, this::refreshAll, interval, interval);
        for (Player player : Bukkit.getOnlinePlayers()) applySidebar(player);
        getLogger().info("Sidebar Manager enabled.");
    }

    @Override
    public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        boards.clear();
        savePlayerPreferences();
    }

    private void loadPlayerPreferences() {
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        playersFile = new File(getDataFolder(), "players.yml");
        if (!playersFile.exists()) {
            try { playersFile.createNewFile(); } catch (IOException ex) { getLogger().warning("Could not create players.yml: " + ex.getMessage()); }
        }
        playersConfig = YamlConfiguration.loadConfiguration(playersFile);
    }

    private void savePlayerPreferences() {
        if (playersConfig == null || playersFile == null) return;
        try { playersConfig.save(playersFile); } catch (IOException ex) { getLogger().severe("Could not save player preferences: " + ex.getMessage()); }
    }

    private boolean isVisible(Player player) {
        return playersConfig.getBoolean(player.getUniqueId().toString(), true);
    }

    private void setVisible(Player player, boolean visible) {
        playersConfig.set(player.getUniqueId().toString(), visible);
        savePlayerPreferences();
        if (visible) applySidebar(player);
        else {
            boards.remove(player.getUniqueId());
            player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    private void setupVault() {
        try {
            Class<?> economyClass = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> registration = Bukkit.getServicesManager().getRegistration((Class) economyClass);
            if (registration != null) vaultEconomy = registration.getProvider();
        } catch (ReflectiveOperationException | LinkageError ignored) {
            vaultEconomy = null;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(this, () -> applySidebar(event.getPlayer()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        boards.remove(event.getPlayer().getUniqueId());
    }

    private void refreshAll() {
        if (!getConfig().getBoolean("enabled", true)) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (boards.containsKey(player.getUniqueId())) setVisible(player, false);
            }
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isVisible(player)) updateSidebar(player);
        }
    }

    private void applySidebar(Player player) {
        if (!getConfig().getBoolean("enabled", true) || !isVisible(player)) {
            player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            boards.remove(player.getUniqueId());
            return;
        }
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective objective = board.registerNewObjective("sidebar", "dummy", color(getConfig().getString("title", "&6&l SERVER")));
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        boards.put(player.getUniqueId(), board);
        player.setScoreboard(board);
        updateSidebar(player);
    }

    private void updateSidebar(Player player) {
        Scoreboard board = boards.get(player.getUniqueId());
        if (board == null) {
            applySidebar(player);
            return;
        }
        Objective objective = board.getObjective("sidebar");
        if (objective == null) return;
        objective.displayName(color(getConfig().getString("title", "&6&l SERVER")));
        for (Team team : board.getTeams()) team.unregister();
        int score = getConfig().getStringList("lines").size();
        int index = 0;
        for (String configured : getConfig().getStringList("lines")) {
            String rendered = render(player, configured == null ? "" : configured);
            String entry = uniqueEntry(index++);
            Team team = board.registerNewTeam("line" + index);
            team.addEntry(entry);
            team.prefix(color(limit(rendered, 64)));
            objective.getScore(entry).setScore(score--);
        }
    }

    private String uniqueEntry(int index) {
        ChatColor[] colors = ChatColor.values();
        return colors[index / colors.length % colors.length].toString() + colors[index % colors.length];
    }

    private String render(Player player, String input) {
        String result = input
                .replace("%player%", player.getName())
                .replace("%world%", player.getWorld().getName())
                .replace("%online%", String.valueOf(Bukkit.getOnlinePlayers().size()))
                .replace("%max_players%", String.valueOf(Bukkit.getMaxPlayers()))
                .replace("%health%", format(player.getHealth()))
                .replace("%max_health%", format(player.getMaxHealth()))
                .replace("%food%", String.valueOf(player.getFoodLevel()))
                .replace("%level%", String.valueOf(player.getLevel()))
                .replace("%ping%", String.valueOf(player.getPing()))
                .replace("%tps%", tps())
                .replace("%date%", LocalDateTime.now().format(DateTimeFormatter.ofPattern(getConfig().getString("date-format", "MM/dd/yyyy"), Locale.US)))
                .replace("%time%", LocalDateTime.now().format(DateTimeFormatter.ofPattern(getConfig().getString("time-format", "hh:mm a"), Locale.US)));
        result = result.replace("%vault_balance%", vaultBalance(player, true));
        result = result.replace("%vault_balance_raw%", vaultBalance(player, false));
        if (placeholderApi) {
            try {
                Class<?> api = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
                Method method = api.getMethod("setPlaceholders", OfflinePlayer.class, String.class);
                result = (String) method.invoke(null, player, result);
            } catch (ReflectiveOperationException | LinkageError ignored) { }
        }
        return result;
    }

    private String vaultBalance(Player player, boolean formatted) {
        if (vaultEconomy == null) return "";
        try {
            double balance = ((Number) vaultEconomy.getClass().getMethod("getBalance", OfflinePlayer.class).invoke(vaultEconomy, player)).doubleValue();
            if (formatted) return String.valueOf(vaultEconomy.getClass().getMethod("format", double.class).invoke(vaultEconomy, balance));
            return new DecimalFormat("0.00").format(balance);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return "";
        }
    }

    private String tps() {
        try {
            double value = Bukkit.getTPS()[0];
            return new DecimalFormat("0.00").format(Math.min(20.0, value));
        } catch (Throwable ignored) {
            return "N/A";
        }
    }

    private String format(double value) {
        return new DecimalFormat("0.#").format(value);
    }

    private String limit(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private Component color(String input) {
        String value = input == null ? "" : input;
        Matcher matcher = HEX.matcher(value);
        StringBuffer out = new StringBuffer();
        while (matcher.find()) matcher.appendReplacement(out, "<#" + matcher.group(1) + ">");
        matcher.appendTail(out);
        String legacy = ChatColor.translateAlternateColorCodes('&', out.toString().replaceAll("<#[A-Fa-f0-9]{6}>", ""));
        // Rebuild hex codes as legacy RGB sequences for broad scoreboard compatibility.
        Matcher hexMatcher = HEX.matcher(value);
        StringBuffer converted = new StringBuffer();
        while (hexMatcher.find()) {
            String hex = hexMatcher.group(1);
            StringBuilder codes = new StringBuilder("§x");
            for (char c : hex.toCharArray()) codes.append('§').append(c);
            hexMatcher.appendReplacement(converted, Matcher.quoteReplacement(codes.toString()));
        }
        hexMatcher.appendTail(converted);
        legacy = ChatColor.translateAlternateColorCodes('&', converted.toString());
        return LEGACY.deserialize(legacy);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(ChatColor.GOLD + "Sidebar Manager: /sidebar <toggle|on|off|reload|preview|info|all|player>");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("reload")) {
            if (!sender.hasPermission("sidebar.admin")) { sender.sendMessage(ChatColor.RED + "No permission."); return true; }
            reloadConfig();
            placeholderApi = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
            setupVault();
            for (Player player : Bukkit.getOnlinePlayers()) applySidebar(player);
            sender.sendMessage(ChatColor.GREEN + "Sidebar configuration reloaded.");
            return true;
        }
        if (sub.equals("toggle") || sub.equals("on") || sub.equals("off")) {
            if (!(sender instanceof Player player)) { sender.sendMessage("This command is for players."); return true; }
            if (!player.hasPermission("sidebar.use")) { player.sendMessage(ChatColor.RED + "No permission."); return true; }
            boolean target = sub.equals("on") || (sub.equals("toggle") && !isVisible(player));
            if (sub.equals("off")) target = false;
            setVisible(player, target);
            player.sendMessage(target ? ChatColor.GREEN + "Sidebar enabled." : ChatColor.YELLOW + "Sidebar disabled.");
            return true;
        }
        if (!sender.hasPermission("sidebar.admin")) { sender.sendMessage(ChatColor.RED + "No permission."); return true; }
        if (sub.equals("preview")) {
            if (sender instanceof Player player) {
                player.sendMessage(ChatColor.GOLD + "Sidebar preview uses your current live placeholders.");
                updateSidebar(player);
            } else sender.sendMessage("Preview is available in-game.");
            return true;
        }
        if (sub.equals("info")) {
            sender.sendMessage(ChatColor.GOLD + "Sidebar Manager " + getPluginMeta().getVersion());
            sender.sendMessage(ChatColor.GRAY + "Enabled: " + getConfig().getBoolean("enabled") + " | Refresh: " + getConfig().getLong("refresh-ticks") + " ticks");
            sender.sendMessage(ChatColor.GRAY + "Vault: " + (vaultEconomy != null) + " | PlaceholderAPI: " + placeholderApi);
            return true;
        }
        if (sub.equals("all") && args.length >= 2) {
            boolean enabled = args[1].equalsIgnoreCase("on");
            if (!enabled && !args[1].equalsIgnoreCase("off")) { sender.sendMessage(ChatColor.RED + "Use /sidebar all <on|off>."); return true; }
            for (Player player : Bukkit.getOnlinePlayers()) setVisible(player, enabled);
            sender.sendMessage(ChatColor.GREEN + "Sidebar " + (enabled ? "enabled" : "disabled") + " for all online players.");
            return true;
        }
        if (sub.equals("player") && args.length >= 3) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage(ChatColor.RED + "Player not found or offline."); return true; }
            boolean enabled = args[2].equalsIgnoreCase("on");
            if (!enabled && !args[2].equalsIgnoreCase("off")) { sender.sendMessage(ChatColor.RED + "Use /sidebar player <name> <on|off>."); return true; }
            setVisible(target, enabled);
            sender.sendMessage(ChatColor.GREEN + "Sidebar " + (enabled ? "enabled" : "disabled") + " for " + target.getName() + ".");
            return true;
        }
        sender.sendMessage(ChatColor.RED + "Unknown subcommand. Use /sidebar for help.");
        return true;
    }
}
