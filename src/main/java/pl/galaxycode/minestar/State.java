package pl.galaxycode.minestar;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

/** Cooldowny, czasy trwania, efekty pasywne i atrybuty. */
final class State {
    private final GalaxyPlugin plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID, Map<String, Long>> active = new HashMap<>();

    State(GalaxyPlugin plugin) { this.plugin = plugin; }

    static long millis(ConfigurationSection s) {
        if (s == null) return 0;
        return 1000L * (s.getLong("seconds") + 60 * s.getLong("minutes")
                + 3600 * s.getLong("hours") + 86400 * s.getLong("days"));
    }

    static String time(long ms) {
        long s = (ms + 999) / 1000;
        long d = s / 86400, h = s % 86400 / 3600, m = s % 3600 / 60;
        return (d > 0 ? d + "d " : "") + (h > 0 ? h + "h " : "") + (m > 0 ? m + "m " : "") + (s % 60) + "s";
    }

    /** true, jesli mozna uzyc (i startuje cooldown). */
    boolean cooldown(Player p, String id) {
        var map = cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        long now = System.currentTimeMillis();
        long left = map.getOrDefault(id, 0L) - now;
        if (left > 0) {
            plugin.store.msg(p, "activeCooldown", "time", time(left));
            return false;
        }
        map.put(id, now + millis(plugin.store.config.getConfigurationSection("cooldowns." + id)));
        return true;
    }

    void start(Player p, String id, long ms) {
        active.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(id, System.currentTimeMillis() + ms);
    }

    boolean has(Player p, String id) {
        var map = active.get(p.getUniqueId());
        return map != null && map.getOrDefault(id, 0L) > System.currentTimeMillis();
    }

    static PotionEffectType effect(String name) {
        String n = switch (name.toUpperCase()) {
            case "HEAL" -> "instant_health";
            case "DAMAGE_RESISTANCE" -> "resistance";
            case "INCREASE_DAMAGE" -> "strength";
            case "SLOW" -> "slowness";
            case "CONFUSION" -> "nausea";
            default -> name.toLowerCase();
        };
        return PotionEffectType.getByKey(NamespacedKey.minecraft(n));
    }

    static void give(Player p, String type, int ticks, int amplifier) {
        PotionEffectType t = effect(type);
        if (t != null) p.addPotionEffect(new PotionEffect(t, ticks, amplifier));
    }

    static void effects(Player p, List<Map<?, ?>> list) {
        for (Map<?, ?> m : list) {
            give(p, String.valueOf(m.get("type")), ((Number) m.get("duration")).intValue(),
                    ((Number) m.get("amplifier")).intValue());
        }
    }

    void effects(Player p, String path) {
        var c = plugin.store.config;
        if (c.isList(path)) {
            effects(p, c.getMapList(path));
        } else if (c.isConfigurationSection(path)) {
            give(p, c.getString(path + ".type", ""), c.getInt(path + ".duration"), c.getInt(path + ".amplifier"));
        }
    }

    static AttributeInstance attribute(Player p, String name) {
        Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(name));
        if (a == null) a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("generic." + name));
        if (a == null) a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("player." + name));
        return a == null ? null : p.getAttribute(a);
    }

    void modify(Player p, String attribute, String key, double value, AttributeModifier.Operation op) {
        AttributeInstance i = attribute(p, attribute);
        if (i == null) return;
        NamespacedKey nk = new NamespacedKey(plugin, key);
        for (AttributeModifier m : new ArrayList<>(i.getModifiers())) {
            if (m.getKey().equals(nk)) {
                if (m.getAmount() == value) return;
                i.removeModifier(m);
            }
        }
        if (value != 0) i.addModifier(new AttributeModifier(nk, value, op, EquipmentSlotGroup.ANY));
    }

    /** Sumuje dzialajace eliksiry danego typu. */
    double potion(Player p, String type) {
        String path = "potions." + p.getUniqueId() + "." + type;
        if (plugin.store.players.getLong(path + ".until") < System.currentTimeMillis()) return 0;
        return plugin.store.players.getDouble(path + ".power");
    }

    boolean enchanted(ItemStack item, String spell) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer()
                .has(new NamespacedKey(plugin, spell), PersistentDataType.BYTE);
    }

    int armorWith(Player p, String spell) {
        int n = 0;
        for (ItemStack a : p.getInventory().getArmorContents()) if (enchanted(a, spell)) n++;
        return n;
    }

    void tick() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            expire(p, now);
            passive(p);
            notices(p, now);
        }
        plugin.world.tick();
    }

    private void expire(Player p, long now) {
        var map = active.get(p.getUniqueId());
        if (map == null) return;
        for (var it = map.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getValue() > now) continue;
            it.remove();
            String id = e.getKey();
            String name = plugin.store.config.getString("durationNoticeNames." + id);
            if (name != null) plugin.store.msg(p, "durationEnded", "name", Store.color(name));
            if (id.equals("block-bow")) plugin.store.msg(p, "blockBowEnded");
            if (id.equals("lasso-target")) plugin.store.msg(p, "lassoEnded");
        }
    }

    private void passive(Player p) {
        var inv = p.getInventory();
        String off = plugin.items.id(inv.getItemInOffHand());
        double hp = plugin.store.players.getInt("hearts." + p.getUniqueId()) * 2;
        if (off != null) {
            if (plugin.store.config.isList("offHandItemsEffects." + off)) {
                effects(p, "offHandItemsEffects." + off);
            }
            hp += plugin.store.config.getDouble("offHandItemsAttributes." + off + ".MAX_HEALTH");
        }
        String chest = plugin.items.id(inv.getChestplate());
        if (chest != null) effects(p, "chestplateItemsEffects." + chest);
        String boots = plugin.items.id(inv.getBoots());
        if (boots != null) effects(p, "bootsItemsEffects." + boots);

        hp += potion(p, "HEALTH") * 2;
        hp += armorWith(p, "life-spell") * 4;
        if (has(p, "hearth-debuff")) hp -= plugin.store.config.getDouble("hearthAbsorptionAmount", 8);
        modify(p, "max_health", "health", hp, AttributeModifier.Operation.ADD_NUMBER);

        modify(p, "attack_speed", "speed_spell",
                enchanted(inv.getItemInMainHand(), "speed-spell") ? 0.5 : 0, AttributeModifier.Operation.ADD_NUMBER);
        modify(p, "jump_strength", "bunny", has(p, "bunny-ears") ? -1 : 0, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        if (armorWith(p, "regeneration-essence") > 0) give(p, "REGENERATION", 60, 0);
        if (armorWith(p, "speed-essence") > 0) give(p, "SPEED", 40, 0);
    }

    private void notices(Player p, long now) {
        var c = plugin.store.config;
        if (!c.getBoolean("actionbar", true) || !enabled(p, "all")) return;
        List<String> parts = new ArrayList<>();
        collect(parts, p, "cooldowns", cooldowns.get(p.getUniqueId()), now, "cooldownNotice");
        collect(parts, p, "durations", active.get(p.getUniqueId()), now, "durationNotice");
        if (!parts.isEmpty()) Store.actionbar(p, String.join(c.getString("noticeSeparator", " | "), parts));
    }

    private void collect(List<String> out, Player p, String toggle, Map<String, Long> map, long now, String prefix) {
        if (map == null || !enabled(p, toggle)) return;
        var c = plugin.store.config;
        map.forEach((id, until) -> {
            String name = c.getString(prefix + "Names." + id);
            if (name != null && until > now) {
                out.add(c.getString(prefix + "Format", "{name} {time}")
                        .replace("{name}", name).replace("{time}", time(until - now)));
            }
        });
    }

    boolean enabled(Player p, String what) {
        return plugin.store.players.getBoolean("notices." + p.getUniqueId() + "." + what, true);
    }
}
