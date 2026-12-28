package pl.galaxycode.minestar;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

final class Commands implements TabExecutor {
    private final GalaxyPlugin plugin;

    Commands(GalaxyPlugin plugin) { this.plugin = plugin; }

    private static void say(CommandSender s, String text) { s.sendMessage(Store.color(text)); }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase();
        if (name.equals("galaxycode-give")) {
            giveCommand(sender, args);
            return true;
        }
        if (name.equals("galaxycode-minestar-og-items") && args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("minestar.reload")) {
                say(sender, "&cNie masz uprawnień.");
                return true;
            }
            plugin.store.saveData();
            plugin.store.load();
            plugin.items.index();
            say(sender, "&aOdświeżono konfigurację!");
            if (sender instanceof Player p) plugin.store.msg(p, "reload");
            return true;
        }
        // reszta /ms-gui tylko dla admina (komenda nie ma permisji w plugin.yml, zeby dzialal sam reload)
        if (name.equals("galaxycode-minestar-og-items") && !sender.hasPermission("minestar.admin")) {
            say(sender, "&cNie masz uprawnień.");
            return true;
        }
        if (!(sender instanceof Player p)) {
            say(sender, "&cTylko dla gracza.");
            return true;
        }
        switch (name) {
            case "galaxycode-minestar-og-items" -> {
                String sub = args.length > 0 ? args[0].toLowerCase() : "gui";
                switch (sub) {
                    case "gui" -> {
                        fetchSkull(p);
                        plugin.gui.items(p, 0);
                    }
                    case "cooldowns" -> plugin.gui.cooldowns(p, 0);
                    case "resethearts" -> {
                        Player t = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : p;
                        if (t == null) {
                            say(p, "&cNie ma takiego gracza.");
                        } else {
                            plugin.store.players.set("hearts." + t.getUniqueId(), null);
                            plugin.store.saveData();
                            plugin.store.msg(p, "heartsReset", "player", t.getName());
                        }
                    }
                    case "drop" -> {
                        List<String> types = List.of("luckyBlock", "smallGift", "bigGift", "smallPresent", "bigPresent");
                        if (args.length > 1 && types.contains(args[1])) plugin.gui.drop(p, args[1], args[1]);
                        else say(p, "&cUżycie: drop " + types);
                    }
                    case "skull" -> skull(p, args.length > 1 ? args[1] : null);
                    default -> say(p, "&c/" + label + " gui|reload|cooldowns|drop|resethearts|skull");
                }
            }
            case "galaxycode-minestar-wand" -> World2.give(p, plugin.regions.wand());
            case "galaxycode-minestar-create" -> {
                if (args.length != 1 || !args[0].matches("[A-Za-z0-9_-]+")) {
                    say(p, "&c/" + label + " <nazwa>");
                } else if (plugin.regions.create(p, args[0].toLowerCase())) {
                    plugin.store.msg(p, "regionAdded");
                } else {
                    say(p, "&cNajpierw zaznacz dwa punkty różdżką w jednym świecie.");
                }
            }
            case "galaxycode-minestar-delete" -> {
                if (args.length != 1) say(p, "&c/" + label + " <nazwa>");
                else say(p, plugin.regions.delete(args[0].toLowerCase()) ? "&aUsunięto region." : "&cBrak regionu.");
            }
            case "galaxycode-minestar-panel" -> plugin.gui.regions(p, 0);
            case "galaxycode-minestar-setspawn" -> {
                plugin.regions.setSpawn(p.getLocation());
                plugin.store.msg(p, "locationSet");
            }
            case "galaxycode-minestar-spawn" -> {
                var spawn = plugin.regions.spawn();
                if (spawn == null) say(p, "&cSpawn nie jest ustawiony.");
                else p.teleport(spawn);
            }
            case "galaxycode-minestar-effects" -> plugin.gui.potions(p);
            case "galaxycode-minestar-notices" -> plugin.gui.notices(p);
            case "galaxycode-minestar-stattrack" -> stattrack(p);
            default -> { return false; }
        }
        return true;
    }

    private boolean fetchingSkull;

    /**
     * Pobiera teksture Zlotej Czaszki sama, raz: uruchamia komende SkinsRestorer,
     * czyta otrzymana glowe i zapisuje jej teksture w configu.
     */
    private void fetchSkull(Player p) {
        if (fetchingSkull || !plugin.store.config.getString("goldenSkull.skin", "").isEmpty()
                || Bukkit.getPluginManager().getPlugin("SkinsRestorer") == null) return;
        String source = plugin.store.config.getString("goldenSkullSource", "");
        if (source.isEmpty()) return;
        fetchingSkull = true;
        ItemStack[] before = p.getInventory().getStorageContents();
        boolean[] empty = new boolean[before.length];
        for (int i = 0; i < before.length; i++) empty[i] = before[i] == null || before[i].getType().isAir();
        p.performCommand("skinsrestorer:skull " + source);
        // pobranie skorki chwile trwa
        plugin.later(100, () -> {
            fetchingSkull = false;
            if (!p.isOnline()) return;
            ItemStack[] now = p.getInventory().getStorageContents();
            for (int i = 0; i < now.length; i++) {
                if (!empty[i] || now[i] == null || !(now[i].getItemMeta() instanceof SkullMeta m)
                        || plugin.items.id(now[i]) != null || m.getOwnerProfile() == null
                        || m.getOwnerProfile().getTextures().getSkin() == null) continue;
                plugin.store.config.set("goldenSkull.skin", m.getOwnerProfile().getTextures().getSkin().toString());
                plugin.store.saveConfig();
                p.getInventory().setItem(i, null);
                say(p, "&aPobrano teksturę Złotej Czaszki.");
                return;
            }
        });
    }

    /** Zapisuje teksture dla Zlotej Czaszki: z trzymanej glowy albo z adresu. */
    private void skull(Player p, String url) {
        if (url == null && p.getInventory().getItemInMainHand().getItemMeta() instanceof SkullMeta m
                && m.getOwnerProfile() != null && m.getOwnerProfile().getTextures().getSkin() != null) {
            url = m.getOwnerProfile().getTextures().getSkin().toString();
        }
        if (url == null || !url.matches("https?://textures\\.minecraft\\.net/texture/[0-9a-fA-F]+")) {
            say(p, "&cTrzymaj w ręce głowę z teksturą albo podaj adres textures.minecraft.net");
            return;
        }
        plugin.store.config.set("goldenSkull.skin", url);
        plugin.store.saveConfig();
        say(p, "&aZapisano teksturę Złotej Czaszki. Weź nową z /ms-gui.");
    }

    private void stattrack(Player p) {
        ItemStack held = p.getInventory().getItemInMainHand();
        String type = held.getType().name();
        ItemMeta m = held.getItemMeta();
        if (m == null || !(type.endsWith("_SWORD") || type.endsWith("_PICKAXE") || type.endsWith("_AXE")
                || type.endsWith("_SHOVEL") || type.endsWith("_HOE"))
                || m.getPersistentDataContainer().has(plugin.items.statKey, PersistentDataType.INTEGER)) {
            plugin.store.msg(p, "wrongItem");
            return;
        }
        for (ItemStack i : p.getInventory().getContents()) {
            if (!"stat-track".equals(plugin.items.id(i))) continue;
            Abilities.consume(i);
            m.getPersistentDataContainer().set(plugin.items.statKey, PersistentDataType.INTEGER, -1);
            held.setItemMeta(m);
            plugin.world.stat(held);
            return;
        }
        plugin.store.msg(p, "doNotHaveItem");
    }

    private void giveCommand(CommandSender sender, String[] args) {
        if (args.length < 2 || !plugin.items.paths.containsKey(args[1])) {
            say(sender, "&c/galaxycode-give <gracz|all|random> <item> [ilość]");
            return;
        }
        int amount = 1;
        if (args.length > 2) {
            try {
                amount = Math.max(1, Math.min(2304, Integer.parseInt(args[2])));
            } catch (NumberFormatException e) {
                say(sender, "&cZła ilość.");
                return;
            }
        }
        List<Player> targets = new ArrayList<>(Bukkit.getOnlinePlayers());
        String mode = args[0].toLowerCase();
        String suffix = "GivePlayer";
        if (mode.equals("all")) {
            suffix = "GiveAll";
        } else if (mode.equals("random")) {
            suffix = "GiveRandom";
            if (!targets.isEmpty()) {
                Collections.shuffle(targets);
                targets = List.of(targets.get(0));
            }
        } else {
            Player t = Bukkit.getPlayerExact(args[0]);
            targets = t == null ? List.of() : List.of(t);
        }
        if (targets.isEmpty()) {
            say(sender, "&cNie ma takiego gracza.");
            return;
        }
        String id = args[1];
        String prefix = switch (id) {
            case "lucky-block" -> "luckyBlock";
            case "small-gift" -> "smallGift";
            case "big-gift" -> "bigGift";
            case "small-present" -> "smallPresent";
            case "big-present" -> "bigPresent";
            default -> null;
        };
        for (Player t : targets) {
            int left = amount;
            while (left > 0) {
                ItemStack item = plugin.items.create(id, 1);
                int n = Math.min(left, item.getMaxStackSize());
                item.setAmount(n);
                World2.give(t, item);
                left -= n;
            }
        }
        if (prefix != null) {
            if (suffix.equals("GiveRandom")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    plugin.store.msg(p, prefix + suffix, "player", targets.get(0).getName(), "count", amount);
                }
            } else {
                for (Player p : targets) {
                    plugin.store.msg(p, prefix + suffix, "player", sender.getName(), "count", amount);
                }
            }
        }
        say(sender, "&aDano " + amount + "x " + id + " (" + targets.size() + " graczy).");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String name = command.getName().toLowerCase();
        if (name.equals("galaxycode-give")) {
            if (args.length == 1) {
                out.add("all");
                out.add("random");
                Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
            } else if (args.length == 2) {
                out.addAll(plugin.items.paths.keySet());
            }
        } else if (name.equals("galaxycode-minestar-og-items") && args.length == 1) {
            out.addAll(List.of("gui", "reload", "cooldowns", "drop", "resethearts", "skull"));
        } else if (name.equals("galaxycode-minestar-delete") && args.length == 1) {
            out.addAll(plugin.regions.names());
        }
        String start = args.length == 0 ? "" : args[args.length - 1].toLowerCase();
        out.removeIf(s -> !s.toLowerCase().startsWith(start));
        return out;
    }
}
