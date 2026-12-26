package com.harrisonaltt.sidebarmanager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SidebarManagerPlugin extends JavaPlugin implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, String> chatEdits = new ConcurrentHashMap<>();
    private File playersFile;
    private FileConfiguration playersConfig;
    private boolean placeholderApi;
    private Object vaultEconomy;

    private static final class EditorHolder implements InventoryHolder {
        private Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }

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

    private boolean isVisible(Player player) { return playersConfig.getBoolean(player.getUniqueId().toString(), true); }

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
            vaultEconomy = registration == null ? null : registration.getProvider();
        } catch (ReflectiveOperationException | LinkageError ignored) { vaultEconomy = null; }
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(this, () -> applySidebar(event.getPlayer()));
    }
    @EventHandler public void onQuit(PlayerQuitEvent event) {
        boards.remove(event.getPlayer().getUniqueId());
        chatEdits.remove(event.getPlayer().getUniqueId());
    }

    private void refreshAll() {
        if (!getConfig().getBoolean("enabled", true)) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (boards.containsKey(player.getUniqueId())) {
                    boards.remove(player.getUniqueId());
                    player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
                }
            }
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) if (isVisible(player)) updateSidebar(player);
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
        if (board == null) { applySidebar(player); return; }
        Objective objective = board.getObjective("sidebar");
        if (objective == null) return;
        objective.displayName(color(getConfig().getString("title", "&6&l SERVER")));
        List<String> lines = getConfig().getStringList("lines");
        int score = lines.size();
        for (int index = 0; index < lines.size(); index++) {
            String teamName = "line" + (index + 1);
            String entry = uniqueEntry(index);
            Team team = board.getTeam(teamName);
            if (team == null) team = board.registerNewTeam(teamName);
            for (String oldEntry : new ArrayList<>(team.getEntries())) {
                if (!oldEntry.equals(entry)) team.removeEntry(oldEntry);
            }
            if (!team.hasEntry(entry)) team.addEntry(entry);
            team.prefix(color(limit(render(player, lines.get(index) == null ? "" : lines.get(index)), 64)));
            objective.getScore(entry).setScore(score--);
        }
        for (Team team : new ArrayList<>(board.getTeams())) {
            if (!team.getName().startsWith("line")) continue;
            try {
                int lineNumber = Integer.parseInt(team.getName().substring(4));
                if (lineNumber > lines.size()) {
                    for (String entry : new ArrayList<>(team.getEntries())) board.resetScores(entry);
                    team.unregister();
                }
            } catch (NumberFormatException ignored) { }
        }
    }

    private String uniqueEntry(int index) {
        ChatColor[] colors = ChatColor.values();
        return colors[index / colors.length % colors.length].toString() + colors[index % colors.length];
    }

    private String render(Player player, String input) {
        String result = input.replace("%player%", player.getName())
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
        result = result.replace("%vault_balance%", vaultBalance(player, true)).replace("%vault_balance_raw%", vaultBalance(player, false));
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
            return formatted ? String.valueOf(vaultEconomy.getClass().getMethod("format", double.class).invoke(vaultEconomy, balance)) : new DecimalFormat("0.00").format(balance);
        } catch (ReflectiveOperationException | RuntimeException ex) { return ""; }
    }

    private String tps() {
        try { return new DecimalFormat("0.00").format(Math.min(20.0, Bukkit.getTPS()[0])); }
        catch (Throwable ignored) { return "N/A"; }
    }
    private String format(double value) { return new DecimalFormat("0.#").format(value); }
    private String limit(String value, int max) { return value.length() <= max ? value : value.substring(0, max); }

    private Component color(String input) {
        String value = input == null ? "" : input;
        Matcher matcher = HEX.matcher(value);
        StringBuffer converted = new StringBuffer();
        while (matcher.find()) {
            String hex = matcher.group(1);
            StringBuilder codes = new StringBuilder("§x");
            for (char c : hex.toCharArray()) codes.append('§').append(c);
            matcher.appendReplacement(converted, Matcher.quoteReplacement(codes.toString()));
        }
        matcher.appendTail(converted);
        return LEGACY.deserialize(ChatColor.translateAlternateColorCodes('&', converted.toString()));
    }

    private ItemStack menuItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
        if (lore != null) meta.setLore(lore.stream().map(s -> ChatColor.translateAlternateColorCodes('&', s)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private void openEditor(Player player) {
        EditorHolder holder = new EditorHolder();
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text("Sidebar Editor"));
        holder.inventory = inv;
        inv.setItem(4, menuItem(Material.NAME_TAG, "&e&lEdit Sidebar Title", List.of("&7Current: " + getConfig().getString("title", ""), "&aClick, then type the new title in chat.")));
        List<String> lines = getConfig().getStringList("lines");
        for (int i = 0; i < Math.min(lines.size(), 28); i++) {
            inv.setItem(10 + i, menuItem(Material.PAPER, "&fLine " + (i + 1), List.of("&7" + lines.get(i), "&aClick to edit this line in chat.")));
        }
        inv.setItem(45, menuItem(Material.LIME_DYE, "&a&lAdd Line", List.of("&7Adds a new line at the bottom.")));
        inv.setItem(46, menuItem(Material.RED_DYE, "&c&lRemove Last Line", List.of("&7Removes the final configured line.")));
        inv.setItem(49, menuItem(Material.BARRIER, "&cClose", List.of()));
        inv.setItem(53, menuItem(Material.BOOK, "&bHelp", List.of("&7Click a paper to edit a line.", "&7Click the name tag to edit the title.", "&7Type your new text in chat.", "&7Use &f& &7for colors and &f&#RRGGBB &7for hex.")));
        player.openInventory(inv);
    }

    private void prompt(Player player, String action) {
        chatEdits.put(player.getUniqueId(), action);
        player.closeInventory();
        player.sendMessage(ChatColor.YELLOW + "Type the new value in chat. Type cancel to stop.");
    }

    @EventHandler
    public void onEditorClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !(event.getInventory().getHolder() instanceof EditorHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (slot == 4) { prompt(player, "title"); return; }
        if (slot >= 10 && slot < 38) {
            int line = slot - 10;
            if (line < getConfig().getStringList("lines").size()) prompt(player, "line:" + line);
            return;
        }
        if (slot == 45) { prompt(player, "add"); return; }
        if (slot == 46) {
            List<String> lines = new ArrayList<>(getConfig().getStringList("lines"));
            if (!lines.isEmpty()) {
                lines.remove(lines.size() - 1);
                getConfig().set("lines", lines);
                saveConfig();
                refreshOnline();
                player.sendMessage(ChatColor.GREEN + "Removed the last sidebar line.");
                openEditor(player);
            } else player.sendMessage(ChatColor.RED + "There are no lines to remove.");
            return;
        }
        if (slot == 49) player.closeInventory();
    }

    @EventHandler
    public void onChatEdit(AsyncChatEvent event) {
        String action = chatEdits.remove(event.getPlayer().getUniqueId());
        if (action == null) return;
        event.setCancelled(true);
        String value = PLAIN.serialize(event.message());
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> {
            if (value.equalsIgnoreCase("cancel")) {
                player.sendMessage(ChatColor.YELLOW + "Sidebar edit cancelled.");
                openEditor(player);
                return;
            }
            if (action.equals("title")) getConfig().set("title", value);
            else if (action.equals("add")) {
                List<String> lines = new ArrayList<>(getConfig().getStringList("lines"));
                if (lines.size() >= 28) { player.sendMessage(ChatColor.RED + "The editor supports up to 28 lines."); openEditor(player); return; }
                lines.add(value);
                getConfig().set("lines", lines);
            } else if (action.startsWith("line:")) {
                int index = Integer.parseInt(action.substring(5));
                List<String> lines = new ArrayList<>(getConfig().getStringList("lines"));
                if (index >= 0 && index < lines.size()) lines.set(index, value);
                getConfig().set("lines", lines);
            }
            saveConfig();
            refreshOnline();
            player.sendMessage(ChatColor.GREEN + "Sidebar updated and saved.");
            openEditor(player);
        });
    }

    private void refreshOnline() {
        for (Player online : Bukkit.getOnlinePlayers()) if (isVisible(online)) {
            if (!boards.containsKey(online.getUniqueId())) applySidebar(online);
            else updateSidebar(online);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(ChatColor.GOLD + "Sidebar Manager: /sidebar <editor|toggle|on|off|reload|preview|info|all|player>");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("editor") || sub.equals("edit")) {
            if (!(sender instanceof Player player)) { sender.sendMessage("Use this command in-game."); return true; }
            if (!player.hasPermission("sidebar.admin")) { player.sendMessage(ChatColor.RED + "No permission."); return true; }
            openEditor(player);
            return true;
        }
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
            if (sender instanceof Player player) { player.sendMessage(ChatColor.GOLD + "Refreshing your live sidebar."); updateSidebar(player); }
            else sender.sendMessage("Preview is available in-game.");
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
