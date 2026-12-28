package pl.galaxycode.minestar;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** Wlasne regiony (bez WorldGuarda), rozdzka i spawn. */
final class Regions implements Listener {
    private final GalaxyPlugin plugin;
    private final NamespacedKey wandKey;
    private final Map<UUID, Location[]> selection = new HashMap<>();

    Regions(GalaxyPlugin plugin) {
        this.plugin = plugin;
        wandKey = new NamespacedKey(plugin, "wand");
    }

    ItemStack wand() {
        ItemStack i = new ItemStack(Material.GOLDEN_AXE);
        ItemMeta m = i.getItemMeta();
        m.setDisplayName(Store.color("&6Różdżka regionów"));
        m.setLore(List.of(Store.color("&7LPM: pozycja 1"), Store.color("&7PPM: pozycja 2")));
        m.setCustomModelData(Items.CMD);
        m.getPersistentDataContainer().set(wandKey, PersistentDataType.BYTE, (byte) 1);
        i.setItemMeta(m);
        return i;
    }

    @EventHandler
    public void onSelect(PlayerInteractEvent e) {
        ItemStack i = e.getItem();
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null || i == null || !i.hasItemMeta()
                || !i.getItemMeta().getPersistentDataContainer().has(wandKey, PersistentDataType.BYTE)
                || !e.getPlayer().hasPermission("minestar.admin")) return;
        e.setCancelled(true);
        int index = e.getAction() == Action.LEFT_CLICK_BLOCK ? 0 : 1;
        Location l = e.getClickedBlock().getLocation();
        selection.computeIfAbsent(e.getPlayer().getUniqueId(), k -> new Location[2])[index] = l;
        e.getPlayer().sendMessage(Store.color("&aPozycja " + (index + 1) + ": &f"
                + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ()));
    }

    Set<String> names() { return plugin.store.regions.getKeys(false); }

    boolean create(Player p, String name) {
        Location[] s = selection.get(p.getUniqueId());
        if (s == null || s[0] == null || s[1] == null || !s[0].getWorld().equals(s[1].getWorld())) return false;
        var r = plugin.store.regions;
        r.set(name + ".world", s[0].getWorld().getName());
        r.set(name + ".min", List.of(Math.min(s[0].getBlockX(), s[1].getBlockX()),
                Math.min(s[0].getBlockY(), s[1].getBlockY()), Math.min(s[0].getBlockZ(), s[1].getBlockZ())));
        r.set(name + ".max", List.of(Math.max(s[0].getBlockX(), s[1].getBlockX()),
                Math.max(s[0].getBlockY(), s[1].getBlockY()), Math.max(s[0].getBlockZ(), s[1].getBlockZ())));
        plugin.store.saveData();
        return true;
    }

    boolean delete(String name) {
        if (!names().contains(name)) return false;
        plugin.store.regions.set(name, null);
        plugin.store.saveData();
        return true;
    }

    boolean inside(Location l, String name) {
        ConfigurationSection s = plugin.store.regions.getConfigurationSection(name);
        if (s == null || l.getWorld() == null || !l.getWorld().getName().equals(s.getString("world"))) return false;
        List<Integer> a = s.getIntegerList("min"), b = s.getIntegerList("max");
        return l.getBlockX() >= a.get(0) && l.getBlockX() <= b.get(0)
                && l.getBlockY() >= a.get(1) && l.getBlockY() <= b.get(1)
                && l.getBlockZ() >= a.get(2) && l.getBlockZ() <= b.get(2);
    }

    Location center(String name) {
        ConfigurationSection s = plugin.store.regions.getConfigurationSection(name);
        if (s == null) return null;
        var w = plugin.getServer().getWorld(s.getString("world", ""));
        if (w == null) return null;
        List<Integer> a = s.getIntegerList("min"), b = s.getIntegerList("max");
        int x = (a.get(0) + b.get(0)) / 2, z = (a.get(2) + b.get(2)) / 2;
        return new Location(w, x + 0.5, w.getHighestBlockYAt(x, z) + 1, z + 0.5);
    }

    /** Czy przedmiot (id) jest zablokowany w tym miejscu. */
    boolean blocked(Location l, String id) {
        List<String> list = new ArrayList<>(plugin.store.config.getStringList("blockedRegions"));
        String path = plugin.items.paths.get(id);
        if (path != null) list.addAll(plugin.store.config.getStringList(path + ".blockedRegions"));
        for (String region : list) if (inside(l, region)) return true;
        return false;
    }

    void setSpawn(Location l) {
        plugin.store.data.set("spawn", l);
        plugin.store.saveData();
    }

    Location spawn() { return plugin.store.data.getLocation("spawn"); }
}
