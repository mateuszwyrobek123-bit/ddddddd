package pl.galaxycode.minestar;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Uzycie przedmiotow prawym / lewym przyciskiem. */
final class Abilities implements Listener {
    private final GalaxyPlugin plugin;
    /** gracz z lassem -> cel */
    final Map<UUID, UUID> lassos = new HashMap<>();

    private final Map<UUID, Long> drops = new HashMap<>();

    private boolean isDrink(String id) {
        return id.equals("freeze-potion") || id.equals("regen-potion") || id.equals("honey-syrup")
                || plugin.store.config.isConfigurationSection("potionList." + id);
    }

    @EventHandler
    public void onDrop(org.bukkit.event.player.PlayerDropItemEvent e) {
        drops.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    /** Fajerwerka bez elytry wyrzuca w gore - bez obrazen od upadku. */
    @EventHandler(ignoreCancelled = true)
    public void onFall(org.bukkit.event.entity.EntityDamageEvent e) {
        if (e.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.FALL
                && e.getEntity() instanceof Player p && plugin.state.has(p, "no-fall")) e.setCancelled(true);
    }

    Abilities(GalaxyPlugin plugin) { this.plugin = plugin; }

    static void consume(ItemStack item) { item.setAmount(item.getAmount() - 1); }

    static List<Player> near(Player p, double radius) {
        List<Player> out = new ArrayList<>();
        for (Entity e : p.getNearbyEntities(radius, radius, radius)) {
            if (e instanceof Player t && t.getGameMode() != GameMode.CREATIVE
                    && t.getGameMode() != GameMode.SPECTATOR) out.add(t);
        }
        return out;
    }

    private List<Player> targets(Player p, double radius, String id) {
        List<Player> out = near(p, radius);
        out.removeIf(t -> plugin.regions.blocked(t.getLocation(), id));
        return out;
    }

    private double num(String key) { return plugin.store.config.getDouble(key); }

    /** Cooldown + wiadomosc o uzyciu. */
    private boolean use(Player p, String id, String message) {
        if (!plugin.state.cooldown(p, id)) return false;
        if (message != null) plugin.store.msg(p, message);
        return true;
    }

    private long duration(String key) {
        return State.millis(plugin.store.config.getConfigurationSection(key));
    }

    private void throwItem(Player p, String id, ItemStack item) {
        Snowball ball = p.launchProjectile(Snowball.class);
        ItemStack shown = item.clone();
        shown.setAmount(1);
        ball.setItem(shown);
        ball.getPersistentDataContainer().set(plugin.items.idKey, PersistentDataType.STRING, id);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        ItemStack item = e.getItem();
        String id = plugin.items.id(item);
        if (id == null || e.getAction() == Action.PHYSICAL) return;
        Player p = e.getPlayer();
        boolean right = e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (plugin.regions.blocked(p.getLocation(), id)) {
            if (right) e.setCancelled(true);
            return;
        }
        if (plugin.events.is(id)) {
            // wyrzucenie itemu (Q) tez odpala "lewy klik"
            if (!right && System.currentTimeMillis() - drops.getOrDefault(p.getUniqueId(), 0L) < 150) return;
            plugin.events.click(e, id, item, right);
            return;
        }
        if (!right) {
            if (isDrink(id)) {
                e.setCancelled(true);
                // wyrzucenie itemu (Q) tez odpala "lewy klik" - wtedy nie pijemy
                if (System.currentTimeMillis() - drops.getOrDefault(p.getUniqueId(), 0L) < 150) return;
                if (plugin.world.drink(p, id)) consume(item);
                return;
            }
            if (id.equals("witch-wand") && use(p, id, "witchWandUsage")) plugin.state.effects(p, "witchWandLeftEffect");
            return;
        }
        if (id.equals("dragon-firework")) {
            // nie anulujemy - leci jak zwykla fajerwerka, tylko wraca do slotu
            int slot = e.getHand() == EquipmentSlot.OFF_HAND ? 40 : p.getInventory().getHeldItemSlot();
            ItemStack copy = item.clone();
            plugin.later(1, () -> p.getInventory().setItem(slot, copy));
            return;
        }
        // przedmioty jedzone / pite / strzelajace obsluguje vanilla
        switch (id) {
            case "escape-horus", "sweet-apple", "skypvp-apple", "super-apple", "regen-potion", "honey-syrup", "freeze-potion",
                    "infinity-rod", "cupid-bow", "teleport-bow", "block-bow", "trident-of-destroy",
                    "lucky-block", "small-gift", "big-gift", "small-present", "big-present", "stat-track",
                    "love-arrow", "space-chestplate", "sonic-boots", "sugar-cane", "absorption-totem",
                    "chance-totem", "push-totem", "glory-sword", "dragon-axe", "piglin-axe" -> {
                if (id.equals("sugar-cane")) e.setCancelled(true);
                return;
            }
            default -> {
                if (plugin.store.config.isConfigurationSection("potionList." + id)) return;
            }
        }
        e.setCancelled(true);
        activate(p, id, item, e.getHand());
    }

    private void activate(Player p, String id, ItemStack item, EquipmentSlot hand) {
        var c = plugin.store.config;
        switch (id) {
            case "ice-wand" -> {
                if (!use(p, id, "iceWandUsage")) return;
                for (Player t : targets(p, num("iceWandRange"), id)) {
                    for (String name : c.getStringList("iceWandEffects")) {
                        var type = State.effect(name);
                        if (type != null) t.removePotionEffect(type);
                    }
                }
            }
            case "bear-fur" -> {
                if (use(p, id, "bearFurUsage")) plugin.state.start(p, id, duration("bearFurDuration"));
            }
            case "hedgehog-spikes" -> {
                if (use(p, id, "hedgehogSpikesUsage")) plugin.state.start(p, id, duration("hedgehogSpikesDuration"));
            }
            case "vampire-tooth" -> {
                if (use(p, id, null)) plugin.state.start(p, id, duration("vampireToothDuration"));
            }
            case "voodoo-doll" -> {
                if (use(p, id, null)) plugin.state.start(p, id, 8000);
            }
            case "hook" -> {
                // jak w skrypcie: samo klikniecie wystrzeliwuje, bez zarzucania zylki
                if (!use(p, id, "hookUsage")) return;
                p.setVelocity(p.getVelocity()
                        .add(p.getLocation().getDirection().multiply(1.8))
                        .add(new Vector(0, 0.45, 0)));
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1.2f, 1.4f);
                p.setCooldown(item.getType(), (int) (State.millis(
                        plugin.store.config.getConfigurationSection("cooldowns.hook")) / 50));
            }
            case "gingerbread" -> {
                if (!use(p, id, "gingerbreadUsage")) return;
                plugin.state.effects(p, "gingerbreadEffect");
                consume(item);
            }
            case "lantern" -> {
                if (use(p, id, null)) plugin.state.effects(p, "lanternEffect");
            }
            case "rubber" -> {
                if (!use(p, id, "rubberFurUsage")) return;
                clear(p, c.getInt("rubberRangeX"), c.getInt("rubberRangeY"), c.getStringList("rubberAllowedBlocks"), id);
            }
            case "cobweb-remover" -> {
                if (!use(p, id, null)) return;
                clear(p, 3, 3, List.of("COBWEB"), id);
                consume(item);
            }
            case "pandora-box" -> {
                if (!use(p, id, "pandoraBoxUsage")) return;
                var list = c.getMapList("pandoraBoxEffects");
                if (!list.isEmpty()) {
                    State.effects(p, List.of(list.get(ThreadLocalRandom.current().nextInt(list.size()))));
                }
                consume(item);
            }
            case "witch-wand" -> {
                if (!use(p, id, "witchWandUsage")) return;
                for (Player t : targets(p, num("witchWandRadius"), id)) plugin.state.effects(t, "witchWandRightEffect");
            }
            case "harry-potter-wand" -> area(p, id, "harryPotterWandUsage", "harryPotterWandRadius", "harryPotterWandEffects");
            case "zombie-brain" -> area(p, id, "zombieBrainUsage", "zombieBrainRadius", "zombieBrainEffects");
            case "yeti-eye" -> area(p, id, null, "yetiEyeRange", "yetiEyeEffects");
            case "warden-heart" -> area(p, id, null, "wardenHeartRadius", "wardenHeartEffect");
            case "ghost-escape" -> {
                if (!use(p, id, "ghostEscapeUsage")) return;
                plugin.state.effects(p, "ghostEscapeEffect");
                for (Player t : targets(p, num("ghostEscapeRadius"), id)) plugin.state.effects(t, "ghostEscapeEffect");
            }
            case "tornado" -> {
                if (!use(p, id, "tornadoUsage")) return;
                for (Player t : targets(p, num("tornadoRadius"), id)) pull(t, p.getLocation());
            }
            case "love-for-dead" -> {
                if (!use(p, id, "loveForDeadUsage")) return;
                var team = p.getScoreboard().getEntryTeam(p.getName());
                List<Player> mates = near(p, 10);
                mates.removeIf(t -> team == null || !team.hasEntry(t.getName()));
                Collections.shuffle(mates);
                mates.add(0, p);
                mates.stream().limit(c.getInt("loveForDeadAmount", 4))
                        .forEach(t -> State.give(t, "ABSORPTION", 20 * 60, 4));
            }
            case "heart", "upgraded-heart" -> heart(p, id, item);
            case "quiver" -> {
                if (!use(p, id, "quiverOpened")) return;
                int min = c.getInt("quiverMin", 50), max = c.getInt("quiverMax", 100);
                int total = ThreadLocalRandom.current().nextInt(Math.min(min, max), Math.max(min, max) + 1);
                consume(item);
                while (total > 0) {
                    World2.give(p, plugin.items.create("love-arrow", Math.min(64, total)));
                    total -= 64;
                }
            }
            case "kangaroo-bag", "love-bag" -> plugin.gui.bag(p, item);
            case "poke-ball", "teleport-snowball", "blast-of-change", "pumpkin-grenade", "block-grenade",
                    "punch-grenade" -> {
                if (!use(p, id, id.equals("pumpkin-grenade") ? "pumpkinGrenadeDropped" : null)) return;
                throwItem(p, id, item);
                consume(item);
            }
            case "witch-broom" -> {
                if (!use(p, id, "witchBroomUsage")) return;
                EnderPearl pearl = p.launchProjectile(EnderPearl.class);
                pearl.addPassenger(p);
            }
            case "broom" -> {
                Block b = p.getTargetBlockExact(50);
                if (b == null || b.getLocation().distance(p.getLocation()) > 10) {
                    plugin.store.msg(p, "broomFailed");
                    return;
                }
                Location to = b.getLocation().add(0.5, 1, 0.5);
                to.setDirection(p.getLocation().getDirection());
                if (!to.getBlock().isPassable() || plugin.regions.blocked(to, id) || !use(p, id, "broomUsage")) return;
                p.teleport(to);
            }
            case "spell-book" -> {
                var hit = p.getWorld().rayTraceEntities(p.getEyeLocation(), p.getEyeLocation().getDirection(),
                        num("spellBookRadius"), 0.5, x -> x instanceof Player && x != p);
                if (hit == null || !(hit.getHitEntity() instanceof Player t)
                        || plugin.regions.blocked(t.getLocation(), id) || !use(p, id, "spellBookUsage")) return;
                plugin.state.effects(t, "spellBookEffect");
            }
            case "bomb", "goat", "lasso", "magnifying-glass" ->
                    p.sendMessage(Store.color("&7Użyj tego przedmiotu bezpośrednio na graczu."));
            default -> { }
        }
    }

    private void area(Player p, String id, String message, String radius, String effects) {
        if (!use(p, id, message)) return;
        for (Player t : targets(p, num(radius), id)) plugin.state.effects(t, effects);
    }

    static void pull(Entity target, Location to) {
        Vector v = to.toVector().subtract(target.getLocation().toVector());
        if (v.lengthSquared() < 0.01) return;
        target.setVelocity(v.normalize().multiply(Math.min(2.5, 0.4 + v.length() * 0.15)).setY(0.5));
    }

    private void clear(Player p, int range, int height, List<String> allowed, String id) {
        Location base = p.getLocation();
        for (int x = -range; x <= range; x++) {
            for (int y = -height; y <= height; y++) {
                for (int z = -range; z <= range; z++) {
                    Block b = base.clone().add(x, y, z).getBlock();
                    if (allowed.contains(b.getType().name()) && !plugin.regions.blocked(b.getLocation(), id)) {
                        b.setType(Material.AIR);
                    }
                }
            }
        }
    }

    private void heart(Player p, String id, ItemStack item) {
        String path = "hearts." + p.getUniqueId();
        int extra = plugin.store.players.getInt(path);
        var max = State.attribute(p, "max_health");
        int total = max == null ? 10 + extra : (int) (max.getValue() / 2);
        boolean upgraded = id.equals("upgraded-heart");
        if (upgraded) {
            int min = plugin.store.config.getInt("upgradedHeartLimit", 30);
            if (total < min) {
                plugin.store.msg(p, "upgradedHeartMin", "min", min);
                return;
            }
        } else {
            int limit = plugin.store.config.getInt("heartLimit", 20);
            if (total >= limit) {
                plugin.store.msg(p, "heartLimit", "limit", limit);
                return;
            }
        }
        plugin.store.players.set(path, extra + 1);
        plugin.store.saveData();
        consume(item);
        plugin.store.msg(p, upgraded ? "upgradedHeartUsed" : "heartUsed");
    }

    @EventHandler
    public void onEntity(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Player t)) return;
        Player p = e.getPlayer();
        String id = plugin.items.id(p.getInventory().getItemInMainHand());
        if (id == null || plugin.regions.blocked(p.getLocation(), id) || plugin.regions.blocked(t.getLocation(), id)) return;
        if (id.equals("lasso")) {
            e.setCancelled(true);
            if (t.getUniqueId().equals(lassos.get(p.getUniqueId())) && plugin.state.has(t, "lasso-target")) {
                pull(t, p.getLocation());
            } else if (use(p, id, "lassoUsage")) {
                long ms = duration("lassoDuration");
                lassos.put(p.getUniqueId(), t.getUniqueId());
                plugin.state.start(p, "lasso", ms);
                plugin.state.start(t, "lasso-target", ms);
                plugin.store.msg(t, "lasso");
            }
        } else if (id.equals("goat")) {
            e.setCancelled(true);
            plugin.world.duel(p, t);
        }
    }
}
