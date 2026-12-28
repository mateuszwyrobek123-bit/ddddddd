package pl.galaxycode.minestar;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Budowanie i rozpoznawanie przedmiotow. */
final class Items {
    static final int CMD = 1001;
    private final GalaxyPlugin plugin;
    final NamespacedKey idKey, statKey, bagKey, keepKey;
    /** id przedmiotu -> sciezka sekcji w configu */
    final Map<String, String> paths = new LinkedHashMap<>();

    Items(GalaxyPlugin plugin) {
        this.plugin = plugin;
        idKey = new NamespacedKey(plugin, "item");
        statKey = new NamespacedKey(plugin, "stat");
        bagKey = new NamespacedKey(plugin, "bag");
        keepKey = new NamespacedKey(plugin, "keep");
        index();
    }

    void index() {
        paths.clear();
        var c = plugin.store.config;
        for (String k : c.getKeys(false)) {
            if (c.isConfigurationSection(k + ".item") && c.isString(k + ".name")) {
                paths.put(c.getString(k + ".name"), k);
            }
        }
        ConfigurationSection events = c.getConfigurationSection("eventItems");
        if (events != null) {
            for (String k : events.getKeys(false)) paths.put(k, "eventItems." + k);
        }
        ConfigurationSection potions = c.getConfigurationSection("potionList");
        if (potions != null) {
            for (String k : potions.getKeys(false)) paths.put(k, "potionList." + k);
        }
    }

    ItemStack create(String id, int amount) {
        String path = paths.get(id);
        if (path == null) return null;
        var c = plugin.store.config;
        ItemStack item = build(c.getConfigurationSection(path + ".item"), c.getInt(path + ".cmd", CMD));
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id);
        if (id.equals("pumpkin-grenade")) meta.setMaxStackSize(1);
        if (id.equals("kangaroo-bag") || id.equals("love-bag")) {
            meta.getPersistentDataContainer().set(bagKey, PersistentDataType.STRING, UUID.randomUUID().toString());
        }
        if (id.equals("space-chestplate") || id.equals("gold-space-chestplate")) {
            meta.setUnbreakable(true);
            wornTexture(meta, "star", EquipmentSlot.CHEST);
        }
        String worn = c.getString(path + ".worn", "");
        if (!worn.isEmpty()) {
            String type = item.getType().name();
            wornTexture(meta, worn, type.endsWith("_HELMET") ? EquipmentSlot.HEAD
                    : type.endsWith("_LEGGINGS") ? EquipmentSlot.LEGS
                    : type.endsWith("_BOOTS") ? EquipmentSlot.FEET : EquipmentSlot.CHEST);
        }
        String skin = c.getString(path + ".skin", "");
        if (!skin.isEmpty() && meta instanceof SkullMeta skull) applySkin(skull, skin);
        item.setItemMeta(meta);
        item.setAmount(Math.max(1, amount));
        return item;
    }

    /**
     * Tekstura zbroi na graczu (assets/galaxycode/equipment w paczce). Dziala od 1.21.2 -
     * przez refleksje, bo plugin jest budowany na API 1.21.
     */
    private static void wornTexture(ItemMeta meta, String name, EquipmentSlot slot) {
        try {
            Class<?> type = Class.forName("org.bukkit.inventory.meta.components.EquippableComponent");
            Object equippable = ItemMeta.class.getMethod("getEquippable").invoke(meta);
            type.getMethod("setSlot", EquipmentSlot.class).invoke(equippable, slot);
            type.getMethod("setModel", NamespacedKey.class).invoke(equippable, new NamespacedKey("galaxycode", name));
            ItemMeta.class.getMethod("setEquippable", type).invoke(meta, equippable);
        } catch (ReflectiveOperationException ignored) {
            // 1.21 - 1.21.1: gra nie ma tekstur zbroi per przedmiot
        }
    }

    /** Tekstura glowy - tylko adresy textures.minecraft.net. */
    private static void applySkin(SkullMeta meta, String url) {
        try {
            var profile = Bukkit.createPlayerProfile(UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)));
            var textures = profile.getTextures();
            textures.setSkin(URI.create(url).toURL());
            profile.setTextures(textures);
            meta.setOwnerProfile(profile);
        } catch (IllegalArgumentException | MalformedURLException ignored) {
            // zly adres w configu - zostaje zwykla glowa
        }
    }

    /** Elementy pomocnicze: bombElement, pumpkinGrenadeElement, dragonShard. */
    ItemStack special(String key) {
        ItemStack item = build(plugin.store.config.getConfigurationSection(key), CMD);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, key);
        item.setItemMeta(meta);
        return item;
    }

    String id(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    static ItemStack build(ConfigurationSection s, int cmd) {
        if (s == null) return new ItemStack(Material.BARRIER);
        Material type = Material.matchMaterial(s.getString("type", s.getString("material", "STONE")));
        ItemStack item = new ItemStack(type == null ? Material.STONE : type);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        ConfigurationSection m = s.getConfigurationSection(s.contains("meta") ? "meta" : "item-meta");
        if (m != null) {
            if (m.contains("display-name")) meta.setDisplayName(text(m.getString("display-name")));
            if (m.contains("lore")) {
                List<String> lore = new ArrayList<>();
                for (String line : m.getStringList("lore")) lore.add(text(line));
                meta.setLore(lore);
            }
            for (String key : new String[]{"enchants", "enchantments"}) {
                ConfigurationSection e = m.getConfigurationSection(key);
                if (e == null) continue;
                for (String name : e.getKeys(false)) {
                    Enchantment enchant = enchant(name);
                    if (enchant != null) meta.addEnchant(enchant, e.getInt(name), true);
                }
            }
            List<String> flags = new ArrayList<>(m.getStringList("ItemFlags"));
            flags.addAll(m.getStringList("item-flags"));
            for (String f : flags) {
                try {
                    meta.addItemFlags(ItemFlag.valueOf(f));
                } catch (IllegalArgumentException ignored) {
                    // flaga nieznana w tej wersji
                }
            }
        }
        // ukrywa opisy z gry: "Brak efektow", "Czas lotu: 1" itp.
        try {
            meta.addItemFlags(ItemFlag.valueOf("HIDE_ADDITIONAL_TOOLTIP"));
        } catch (IllegalArgumentException ignored) {
        }
        meta.setCustomModelData(cmd > 0 ? cmd : CMD);
        item.setItemMeta(meta);
        return item;
    }

    private static Enchantment enchant(String name) {
        String n = name.toLowerCase().replace("minecraft:", "");
        n = switch (n) {
            case "damage_all" -> "sharpness";
            case "protection_environmental" -> "protection";
            default -> n;
        };
        return Enchantment.getByKey(NamespacedKey.minecraft(n));
    }

    /** Obsluguje zwykly tekst z & oraz JSON {"text":"","extra":[...]}. */
    static String text(String raw) {
        if (raw == null || raw.equals("\"\"")) return "";
        if (raw.startsWith("{\"")) {
            try {
                JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
                StringBuilder b = new StringBuilder(o.has("text") ? o.get("text").getAsString() : "");
                if (o.has("extra")) {
                    for (JsonElement e : o.getAsJsonArray("extra")) {
                        b.append(e.isJsonPrimitive() ? e.getAsString() : e.getAsJsonObject().get("text").getAsString());
                    }
                }
                return Store.color(b.toString());
            } catch (RuntimeException ignored) {
                return Store.color(raw);
            }
        }
        return Store.color(raw);
    }
}
