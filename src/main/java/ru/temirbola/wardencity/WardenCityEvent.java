package ru.temirbola.wardencity;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class WardenCityEvent extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private final Map<String, TextDisplay> displays = new HashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private File dataFile;
    private YamlConfiguration data;
    private Location pos1;
    private Location pos2;
    private boolean regionCreated;
    private BukkitTask displayTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadData();
        loadRegion();
        Objects.requireNonNull(getCommand("warden")).setExecutor(this);
        Objects.requireNonNull(getCommand("warden")).setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
        startDisplays();
        getLogger().info("WardenCityEvent enabled.");
    }

    @Override
    public void onDisable() {
        if (displayTask != null) displayTask.cancel();
        displays.values().forEach(d -> { if (d != null && d.isValid()) d.remove(); });
        saveData();
        saveRegion();
    }

    private void loadData() {
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            try {
                getDataFolder().mkdirs();
                dataFile.createNewFile();
            } catch (IOException e) {
                getLogger().severe("Cannot create data.yml: " + e.getMessage());
            }
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
        for (String uuidText : data.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(uuidText);
                ConfigurationSection section = data.getConfigurationSection(uuidText);
                if (section == null) continue;
                Map<String, Long> entries = new HashMap<>();
                for (String key : section.getKeys(false)) entries.put(key, section.getLong(key));
                cooldowns.put(uuid, entries);
            } catch (IllegalArgumentException ignored) {
                getLogger().warning("Invalid UUID in data.yml: " + uuidText);
            }
        }
    }

    private void saveData() {
        if (data == null) return;
        for (UUID uuid : cooldowns.keySet()) {
            for (Map.Entry<String, Long> entry : cooldowns.get(uuid).entrySet()) {
                data.set(uuid + "." + entry.getKey(), entry.getValue());
            }
        }
        try { data.save(dataFile); }
        catch (IOException e) { getLogger().severe("Cannot save data.yml: " + e.getMessage()); }
    }

    private void loadRegion() {
        if (!getConfig().isConfigurationSection("region")) return;
        pos1 = readLocation(getConfig().getConfigurationSection("region.pos1"));
        pos2 = readLocation(getConfig().getConfigurationSection("region.pos2"));
        regionCreated = getConfig().getBoolean("region.created", false);
    }

    private Location readLocation(ConfigurationSection s) {
        if (s == null) return null;
        World world = Bukkit.getWorld(s.getString("world", ""));
        if (world == null) return null;
        return new Location(world, s.getInt("x"), s.getInt("y"), s.getInt("z"));
    }

    private void writeLocation(String path, Location loc) {
        if (loc == null) { getConfig().set(path, null); return; }
        getConfig().set(path + ".world", loc.getWorld().getName());
        getConfig().set(path + ".x", loc.getBlockX());
        getConfig().set(path + ".y", loc.getBlockY());
        getConfig().set(path + ".z", loc.getBlockZ());
    }

    private void saveRegion() {
        writeLocation("region.pos1", pos1);
        writeLocation("region.pos2", pos2);
        getConfig().set("region.created", regionCreated);
        saveConfig();
    }

    private String locationKey(Location loc) {
        return loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ();
    }

    private Location parseLocation(String key) {
        String[] p = key.split(",", 4);
        if (p.length != 4) return null;
        World world = Bukkit.getWorld(p[0]);
        if (world == null) return null;
        try { return new Location(world, Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])); }
        catch (NumberFormatException e) { return null; }
    }

    private List<String> getChestKeys() {
        return new ArrayList<>(getConfig().getStringList("chests"));
    }

    private boolean isInside(Location loc) {
        if (!regionCreated || pos1 == null || pos2 == null || !Objects.equals(pos1.getWorld(), loc.getWorld())
                || !Objects.equals(pos2.getWorld(), loc.getWorld())) return false;
        return loc.getBlockX() >= Math.min(pos1.getBlockX(), pos2.getBlockX())
                && loc.getBlockX() <= Math.max(pos1.getBlockX(), pos2.getBlockX())
                && loc.getBlockY() >= Math.min(pos1.getBlockY(), pos2.getBlockY())
                && loc.getBlockY() <= Math.max(pos1.getBlockY(), pos2.getBlockY())
                && loc.getBlockZ() >= Math.min(pos1.getBlockZ(), pos2.getBlockZ())
                && loc.getBlockZ() <= Math.max(pos1.getBlockZ(), pos2.getBlockZ());
    }

    @EventHandler
    public void onChestUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        Block block = event.getClickedBlock();
        if (!(block.getState() instanceof Chest)) return;
        String key = locationKey(block.getLocation());
        if (!getChestKeys().contains(key)) return;
        Player player = event.getPlayer();
        if (!player.hasPermission("wardencity.use")) {
            event.setCancelled(true);
            player.sendMessage(color("&cУ тебя нет права использовать эти сундуки."));
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        long until = cooldowns.getOrDefault(player.getUniqueId(), Collections.emptyMap()).getOrDefault(key, 0L);
        if (until > now) {
            event.setCancelled(true);
            player.sendMessage(color("&cСундук восстановится через &e" + formatTime(until - now) + "&c."));
            return;
        }
        List<ItemStack> loot = rollLoot();
        if (loot.isEmpty()) {
            event.setCancelled(true);
            player.sendMessage(color("&cЛут пока не настроен."));
            return;
        }
        Inventory inventory = ((Chest) block.getState()).getBlockInventory();
        inventory.clear();
        for (ItemStack item : loot) {
            Map<Integer, ItemStack> leftovers = inventory.addItem(item);
            leftovers.values().forEach(left -> block.getWorld().dropItemNaturally(block.getLocation().add(.5, .5, .5), left));
        }
        cooldowns.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>())
                .put(key, now + Math.max(1, getConfig().getLong("cooldown-seconds", 900)));
        saveData();
        player.sendMessage(color("&aТы активировал сундук! &7Следующая награда будет доступна через "
                + formatTime(getConfig().getLong("cooldown-seconds", 900)) + "."));
    }

    private List<ItemStack> rollLoot() {
        List<Map<?, ?>> entries = getConfig().getMapList("loot.entries");
        int min = Math.max(1, getConfig().getInt("rolls.min", 2));
        int max = Math.max(min, getConfig().getInt("rolls.max", 5));
        int rolls = min + new Random().nextInt(max - min + 1);
        List<ItemStack> result = new ArrayList<>();
        Random random = new Random();
        for (int i = 0; i < rolls && !entries.isEmpty(); i++) {
            for (Map<?, ?> entry : entries) {
                double chance = ((Number) (entry.containsKey("chance") ? entry.get("chance") : 100)).doubleValue();
                if (random.nextDouble() * 100 >= chance) continue;
                Material material = Material.matchMaterial(String.valueOf(entry.get("material")));
                if (material == null || !material.isItem()) continue;
                int low = Math.max(1, ((Number) (entry.containsKey("min") ? entry.get("min") : 1)).intValue());
                int high = Math.max(low, ((Number) (entry.containsKey("max") ? entry.get("max") : 1)).intValue());
                result.add(new ItemStack(material, low + random.nextInt(high - low + 1)));
                break;
            }
        }
        return result;
    }

    private void startDisplays() {
        displayTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (!getConfig().getBoolean("display.enabled", true)) {
                displays.values().forEach(d -> { if (d != null && d.isValid()) d.remove(); });
                displays.clear();
                return;
            }
            Set<String> active = new HashSet<>(getChestKeys());
            for (String key : active) {
                Location base = parseLocation(key);
                if (base == null || !(base.getBlock().getState() instanceof Chest)) continue;
                TextDisplay display = displays.get(key);
                if (display == null || !display.isValid()) {
                    Location at = base.clone().add(.5, getConfig().getDouble("display.height", 1.35), .5);
                    display = base.getWorld().spawn(at, TextDisplay.class, entity -> {
                        entity.setBillboard(Display.Billboard.CENTER);
                        entity.setSeeThrough(true);
                        entity.setShadowed(true);
                        entity.setPersistent(false);
                    });
                    displays.put(key, display);
                }
                long nearest = Long.MAX_VALUE;
                long now = System.currentTimeMillis() / 1000L;
                for (Map<String, Long> playerData : cooldowns.values()) {
                    long until = playerData.getOrDefault(key, 0L);
                    if (until > now) nearest = Math.min(nearest, until);
                }
                if (nearest == Long.MAX_VALUE) display.setText(color("&aГотов"));
                else display.setText(color("&c" + formatTime(nearest - now)));
            }
            for (String key : new HashSet<>(displays.keySet())) {
                if (!active.contains(key)) {
                    TextDisplay old = displays.remove(key);
                    if (old != null && old.isValid()) old.remove();
                }
            }
        }, 20L, Math.max(20L, getConfig().getLong("display.update-ticks", 20)));
    }

    private String formatTime(long seconds) {
        long h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        if (h > 0) return h + "ч " + m + "м";
        if (m > 0) return m + "м " + s + "с";
        return s + "с";
    }

    private String color(String s) { return ChatColor.translateAlternateColorCodes('&', s); }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission("wardencity.admin")) return true;
        sender.sendMessage(color("&cНедостаточно прав: wardencity.admin"));
        return false;
    }

    private Block targetChest(Player player) {
        Block block = player.getTargetBlockExact(6);
        if (block == null || !(block.getState() instanceof Chest)) return null;
        return block;
    }

    private void openLootGui(Player player) {
        List<Map<?, ?>> entries = getConfig().getMapList("loot.entries");
        Inventory gui = Bukkit.createInventory(null, 54, color("&8Warden &7| &5Настройка лута"));
        int slot = 0;
        for (int i = 0; i < entries.size() && slot < 45; i++) {
            Map<?, ?> entry = entries.get(i);
            Material mat = Material.matchMaterial(String.valueOf(entry.get("material")));
            if (mat == null) continue;
            ItemStack icon = new ItemStack(mat);
            ItemMeta meta = icon.getItemMeta();
            meta.setDisplayName(color("&f#" + (i + 1) + " &d" + mat.name()));
            meta.setLore(List.of(color("&7Шанс: &e" + entry.get("chance") + "%"),
                    color("&7Количество: &e" + entry.get("min") + "-" + entry.get("max")),
                    color("&cНажми, чтобы удалить")));
            icon.setItemMeta(meta);
            gui.setItem(slot++, icon);
        }
        ItemStack add = new ItemStack(Material.EMERALD);
        ItemMeta addMeta = add.getItemMeta();
        addMeta.setDisplayName(color("&aДобавить предмет из руки"));
        addMeta.setLore(List.of(color("&7Возьми предмет в руку и введи:"),
                color("&f/warden add <шанс> [мин] [макс]")));
        add.setItemMeta(addMeta);
        gui.setItem(49, add);
        ItemStack settings = new ItemStack(Material.CLOCK);
        ItemMeta settingsMeta = settings.getItemMeta();
        settingsMeta.setDisplayName(color("&eНастройки"));
        settingsMeta.setLore(List.of(color("&7КД: &f" + getConfig().getLong("cooldown-seconds", 900) + " сек"),
                color("&7Выдача: &f" + getConfig().getInt("rolls.min", 2) + "-" + getConfig().getInt("rolls.max", 5)),
                color("&7Команды: /warden cooldown, /warden rolls")));
        settings.setItemMeta(settingsMeta);
        gui.setItem(53, settings);
        player.openInventory(gui);
    }

    @EventHandler
    public void onGuiClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!event.getView().getTitle().equals(color("&8Warden &7| &5Настройка лута"))) return;
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= 45) return;
        List<Map<?, ?>> entries = getConfig().getMapList("loot.entries");
        int index = slot;
        if (index >= entries.size()) return;
        List<Map<String, Object>> updated = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (i == index) continue;
            Map<String, Object> copy = new LinkedHashMap<>();
            entries.get(i).forEach((k, v) -> copy.put(String.valueOf(k), v));
            updated.add(copy);
        }
        getConfig().set("loot.entries", updated);
        saveConfig();
        player.sendMessage(color("&aЗапись лута #" + (index + 1) + " удалена."));
        openLootGui(player);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(color("&5&lWardenCityEvent &7— команды"));
            sender.sendMessage(color("&e/warden pos1 &7и &e/warden pos2 &7— точки региона"));
            sender.sendMessage(color("&e/warden create &7— создать регион"));
            sender.sendMessage(color("&e/warden chest add|remove|list"));
            sender.sendMessage(color("&e/warden gui &7— меню лута"));
            sender.sendMessage(color("&e/warden add <шанс> [мин] [макс]"));
            sender.sendMessage(color("&e/warden remove <id>"));
            sender.sendMessage(color("&e/warden cooldown <сек> &7| &e/warden rolls <мин> <макс>"));
            sender.sendMessage(color("&e/warden info &7| &e/warden reload"));
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("chest") && args.length >= 2 && args[1].equalsIgnoreCase("list")) {
            if (!admin(sender)) return true;
            List<String> keys = getChestKeys();
            sender.sendMessage(color("&dЗарегистрировано сундуков: &f" + keys.size()));
            for (int i = 0; i < keys.size(); i++) sender.sendMessage(color("&7" + (i + 1) + ". &f" + keys.get(i)));
            return true;
        }
        if (!(sender instanceof Player player) && !sub.equals("reload")) {
            sender.sendMessage("This command requires a player.");
            return true;
        }
        Player player = sender instanceof Player p ? p : null;
        if (!sub.equals("reload") && !admin(sender)) return true;

        switch (sub) {
            case "pos1", "pos2" -> {
                if (player == null) return true;
                Block target = player.getTargetBlockExact(6);
                if (target == null) { sender.sendMessage(color("&cПосмотри на блок в пределах 6 блоков.")); return true; }
                if (sub.equals("pos1")) pos1 = target.getLocation(); else pos2 = target.getLocation();
                saveRegion();
                sender.sendMessage(color("&a" + sub + " установлена: " + locationKey(target.getLocation())));
            }
            case "create" -> {
                if (pos1 == null || pos2 == null) { sender.sendMessage(color("&cСначала установи pos1 и pos2.")); return true; }
                if (!pos1.getWorld().equals(pos2.getWorld())) { sender.sendMessage(color("&cТочки должны быть в одном мире.")); return true; }
                regionCreated = true; saveRegion();
                sender.sendMessage(color("&aРегион города Варденов создан."));
            }
            case "chest" -> {
                if (player == null || args.length < 2) return true;
                Block target = targetChest(player);
                if (target == null) { sender.sendMessage(color("&cПосмотри на сундук в пределах 6 блоков.")); return true; }
                List<String> keys = getChestKeys();
                String key = locationKey(target.getLocation());
                if (args[1].equalsIgnoreCase("add")) {
                    if (!isInside(target.getLocation())) { sender.sendMessage(color("&cСундук должен быть внутри созданного региона.")); return true; }
                    if (!keys.contains(key)) keys.add(key);
                    getConfig().set("chests", keys); saveConfig();
                    sender.sendMessage(color("&aСундук зарегистрирован."));
                } else if (args[1].equalsIgnoreCase("remove")) {
                    keys.remove(key); getConfig().set("chests", keys); saveConfig();
                    TextDisplay display = displays.remove(key); if (display != null && display.isValid()) display.remove();
                    sender.sendMessage(color("&aСундук удалён из списка."));
                }
            }
            case "gui" -> { if (player != null) openLootGui(player); }
            case "add" -> {
                if (player == null || args.length < 2) { sender.sendMessage(color("&cИспользование: /warden add <шанс> [мин] [макс]")); return true; }
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) { sender.sendMessage(color("&cВозьми предмет в основную руку.")); return true; }
                try {
                    double chance = Double.parseDouble(args[1]);
                    int min = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                    int max = args.length > 3 ? Integer.parseInt(args[3]) : min;
                    if (chance <= 0 || chance > 100 || min < 1 || max < min || max > 64) throw new NumberFormatException();
                    List<Map<String, Object>> entries = new ArrayList<>();
                    for (Map<?, ?> old : getConfig().getMapList("loot.entries")) {
                        Map<String, Object> copy = new LinkedHashMap<>(); old.forEach((k,v) -> copy.put(String.valueOf(k),v)); entries.add(copy);
                    }
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("material", hand.getType().name()); entry.put("chance", chance); entry.put("min", min); entry.put("max", max);
                    entries.add(entry); getConfig().set("loot.entries", entries); saveConfig();
                    sender.sendMessage(color("&aДобавлено: " + hand.getType() + ", шанс " + chance + "%, количество " + min + "-" + max));
                } catch (NumberFormatException ex) { sender.sendMessage(color("&cПроверь шанс и количество. Шанс 0-100, количество 1-64.")); }
            }
            case "remove" -> {
                if (args.length < 2) { sender.sendMessage(color("&cИспользование: /warden remove <id>")); return true; }
                try {
                    int id = Integer.parseInt(args[1]) - 1;
                    List<Map<?, ?>> old = getConfig().getMapList("loot.entries");
                    if (id < 0 || id >= old.size()) throw new NumberFormatException();
                    List<Map<?, ?>> updated = new ArrayList<>(old); updated.remove(id);
                    getConfig().set("loot.entries", updated); saveConfig();
                    sender.sendMessage(color("&aЗапись лута удалена."));
                } catch (NumberFormatException ex) { sender.sendMessage(color("&cНеверный ID записи.")); }
            }
            case "cooldown" -> {
                if (args.length < 2) { sender.sendMessage(color("&cИспользование: /warden cooldown <сек>")); return true; }
                try {
                    long seconds = Long.parseLong(args[1]);
                    if (seconds < 1) throw new NumberFormatException();
                    getConfig().set("cooldown-seconds", seconds); saveConfig();
                    sender.sendMessage(color("&aПерсональный КД установлен: " + seconds + " сек."));
                } catch (NumberFormatException ex) { sender.sendMessage(color("&cУкажи число секунд больше нуля.")); }
            }
            case "rolls" -> {
                if (args.length < 3) { sender.sendMessage(color("&cИспользование: /warden rolls <мин> <макс>")); return true; }
                try {
                    int min = Integer.parseInt(args[1]), max = Integer.parseInt(args[2]);
                    if (min < 1 || max < min || max > 27) throw new NumberFormatException();
                    getConfig().set("rolls.min", min); getConfig().set("rolls.max", max); saveConfig();
                    sender.sendMessage(color("&aКоличество попыток лута: " + min + "-" + max));
                } catch (NumberFormatException ex) { sender.sendMessage(color("&cУкажи диапазон от 1 до 27.")); }
            }
            case "info" -> {
                sender.sendMessage(color("&5WardenCityEvent &7v" + getDescription().getVersion()));
                sender.sendMessage(color("&7Регион создан: &f" + regionCreated));
                sender.sendMessage(color("&7Сундуков: &f" + getChestKeys().size()));
                sender.sendMessage(color("&7Записей лута: &f" + getConfig().getMapList("loot.entries").size()));
                sender.sendMessage(color("&7КД: &f" + getConfig().getLong("cooldown-seconds", 900) + " сек."));
            }
            case "reload" -> {
                if (!admin(sender)) return true;
                reloadConfig(); loadRegion(); if (displayTask != null) displayTask.cancel(); startDisplays();
                sender.sendMessage(color("&aКонфигурация перезагружена."));
            }
            default -> sender.sendMessage(color("&cНеизвестная команда. /warden help"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return Arrays.asList("help","pos1","pos2","create","chest","gui","add","remove","cooldown","rolls","info","reload");
        if (args.length == 2 && args[0].equalsIgnoreCase("chest")) return Arrays.asList("add","remove","list");
        return Collections.emptyList();
    }
}
