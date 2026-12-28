package pl.galaxycode.minestar;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Walka, pociski, totemy. */
final class Combat implements Listener {
    private final GalaxyPlugin plugin;

    Combat(GalaxyPlugin plugin) { this.plugin = plugin; }

    private static boolean chance(double percent) {
        return ThreadLocalRandom.current().nextDouble(100) < percent;
    }

    private long duration(String key) {
        return State.millis(plugin.store.config.getConfigurationSection(key));
    }

    private String tag(Entity e) {
        return e.getPersistentDataContainer().get(plugin.items.idKey, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDefend(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Entity source = e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Entity s ? s : e.getDamager();
        var state = plugin.state;
        String chestId = plugin.items.id(victim.getInventory().getChestplate());
        boolean blockedHit = ("space-chestplate".equals(chestId) || "gold-space-chestplate".equals(chestId))
                && chance(plugin.store.config.getDouble("spaceChestplateChance"));
        blockedHit |= chance(state.potion(victim, "DURABILITY"));
        if (state.has(victim, "hedgehog-spikes") && chance(50)) {
            blockedHit = true;
            if (source instanceof LivingEntity l && l != victim) l.damage(e.getDamage());
        }
        if (blockedHit) {
            e.setCancelled(true);
            plugin.store.msg(victim, "attackBlocked");
            return;
        }
        // bez zrodla obrazen, zeby dwie laleczki nie odbijaly sie w nieskonczonosc
        if (state.has(victim, "voodoo-doll") && source instanceof Player a && a != victim) a.damage(2);
        if (state.has(victim, "bear-fur")) e.setDamage(e.getDamage() * 0.5);
        int essence = state.armorWith(victim, "depreciation-essence");
        if (essence > 0) e.setDamage(e.getDamage() * (1 - 0.05 * essence));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        Player p;
        if (e.getDamager() instanceof Player d) p = d;
        else if (e.getDamager() instanceof Trident tr && tr.getShooter() instanceof Player d) p = d;
        else return;
        var state = plugin.state;
        e.setDamage(e.getDamage() + state.potion(p, "STRENGTH"));
        if (state.has(p, "vampire-tooth")) {
            var max = State.attribute(p, "max_health");
            double limit = max == null ? 20 : max.getValue();
            p.setHealth(Math.min(limit, p.getHealth() + e.getFinalDamage() * 0.25));
        }
        if (!(e.getEntity() instanceof Player t)) return;

        if (state.has(p, "carousel-target")) {
            Location l = p.getLocation();
            l.setYaw(l.getYaw() + 180);
            plugin.later(1, () -> p.teleport(l));
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (state.enchanted(hand, "fire-essence")) t.setFireTicks(60);
        if (state.enchanted(hand, "wither-essence")) State.give(t, "WITHER", 60, 0);

        String id = e.getDamager() instanceof Trident ? "trident-of-destroy" : plugin.items.id(hand);
        if (id == null || plugin.regions.blocked(p.getLocation(), id) || plugin.regions.blocked(t.getLocation(), id)) return;
        var c = plugin.store.config;
        switch (id) {
            case "hearth-absorption" -> {
                if (!state.cooldown(p, id)) return;
                state.start(t, "hearth-debuff", duration("hearthAbsorptionDuration"));
                state.start(p, id, duration("hearthAbsorptionDuration"));
                plugin.store.msg(p, "hearthAbsorptionUsage");
                plugin.store.msg(t, "hearthAbsorption");
            }
            case "bomb" -> {
                if (!state.cooldown(p, id) || !plugin.world.bomb(t)) return;
                Abilities.consume(hand);
                plugin.store.msg(p, "bombUsage");
            }
            case "magnifying-glass" -> inspect(p, t);
            case "curse-of-miner" -> {
                if (!state.cooldown(p, id)) return;
                state.start(t, id, duration("curseOfMinerDuration"));
                plugin.store.msg(p, "curseOfMinerUsage");
                plugin.store.msg(t, "curseOfMiner");
            }
            case "trident-of-destroy" -> {
                if (!state.cooldown(p, id)) return;
                for (int i = 0; i < 3; i++) {
                    plugin.later(1 + i * 10L, () -> t.getWorld().strikeLightning(t.getLocation()));
                }
                if (chance(20)) damageArmor(t);
                plugin.store.msg(p, "tridentOfDestroyUsage");
                plugin.store.msg(t, "tridentOfDestroy");
            }
            case "piglin-axe" -> {
                if (!state.cooldown(p, id)) return;
                for (int i = 0; i < 3; i++) {
                    plugin.later(1 + i * 10L, () -> t.getWorld().strikeLightning(t.getLocation()));
                }
                var fire = State.effect("FIRE_RESISTANCE");
                if (fire != null && chance(c.getDouble("piglinAxeChance"))) t.removePotionEffect(fire);
                plugin.store.msg(p, "piglinAxeUsage");
                plugin.store.msg(t, "piglinAxe");
            }
            case "stick" -> {
                if (!state.cooldown(p, id)) return;
                state.start(t, id, duration("stickDuration"));
                t.setGliding(false);
                plugin.store.msg(p, "stickUsage");
                plugin.store.msg(t, "stick");
            }
            case "glory-sword" -> {
                if (chance(c.getDouble("glorySwordChance"))) plugin.world.web(t.getLocation(), 0, 100);
            }
            case "bunny-ears" -> {
                if (!state.cooldown(p, id)) return;
                Location l = t.getLocation();
                l.setYaw(l.getYaw() + 180);
                t.teleport(l);
                state.start(t, id, duration("bunnyEarsDuration"));
                Abilities.consume(hand);
                plugin.store.msg(p, "bunnyEarsUsage");
                plugin.store.msg(t, "bunnyEars");
            }
            case "banana-peel" -> {
                List<ItemStack> content = Arrays.asList(t.getInventory().getStorageContents());
                Collections.shuffle(content);
                t.getInventory().setStorageContents(content.toArray(new ItemStack[0]));
                Abilities.consume(hand);
            }
            case "carousel" -> {
                if (state.cooldown(p, id)) state.start(t, "carousel-target", 8000);
            }
            default -> { }
        }
    }

    private void inspect(Player p, Player t) {
        int totems = 0, apples = 0;
        for (ItemStack i : t.getInventory().getContents()) {
            if (i == null) continue;
            if (i.getType() == Material.TOTEM_OF_UNDYING) totems += i.getAmount();
            if (i.getType() == Material.ENCHANTED_GOLDEN_APPLE) apples += i.getAmount();
        }
        var inv = t.getInventory();
        plugin.store.msg(p, "magnifyingGlassUsage", "player", t.getName(), "totems", totems, "apples", apples,
                "helmet_usage", wear(inv.getHelmet()), "chestplate_usage", wear(inv.getChestplate()),
                "leggings_usage", wear(inv.getLeggings()), "boots_usage", wear(inv.getBoots()));
    }

    private static String wear(ItemStack i) {
        if (i == null || !(i.getItemMeta() instanceof Damageable d) || i.getType().getMaxDurability() == 0) return "brak";
        return (100 * d.getDamage() / i.getType().getMaxDurability()) + "%";
    }

    private static void damageArmor(Player t) {
        ItemStack[] armor = t.getInventory().getArmorContents();
        for (ItemStack i : armor) {
            if (i == null || i.getType().getMaxDurability() == 0) continue;
            ItemMeta m = i.getItemMeta();
            if (m.isUnbreakable() || !(m instanceof Damageable d)) continue;
            int max = i.getType().getMaxDurability();
            d.setDamage(Math.min(max - 1, d.getDamage() + max / 10));
            i.setItemMeta(m);
        }
        t.getInventory().setArmorContents(armor);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        String id = plugin.items.id(e.getBow());
        String ammo = plugin.items.id(e.getConsumable());
        if (id == null) {
            if ("love-arrow".equals(ammo)) e.setCancelled(true);
            return;
        }
        if (id.equals("cupid-bow")) {
            String region = plugin.store.config.getString("cupidBowRegion", "event");
            if (!plugin.regions.inside(p.getLocation(), region)) {
                e.setCancelled(true);
                plugin.store.msg(p, "cupidBowFailed");
                return;
            }
            if (!"love-arrow".equals(ammo)) {
                e.setCancelled(true);
                plugin.store.msg(p, "cupidBowWrongArrow");
                return;
            }
        } else if (plugin.regions.blocked(p.getLocation(), id) || !plugin.state.cooldown(p, id)) {
            e.setCancelled(true);
            return;
        }
        e.getProjectile().getPersistentDataContainer().set(plugin.items.idKey, PersistentDataType.STRING, id);
    }

    @EventHandler
    public void onHit(ProjectileHitEvent e) {
        Projectile pr = e.getEntity();
        String id = tag(pr);
        if (id == null || !(pr.getShooter() instanceof Player p)) return;
        Location at = pr.getLocation();
        if (plugin.regions.blocked(at, id)) return;
        Player t = e.getHitEntity() instanceof Player x && x != p ? x : null;
        var c = plugin.store.config;
        switch (id) {
            case "teleport-bow" -> {
                Location to = at.clone();
                to.setDirection(p.getLocation().getDirection());
                p.teleport(to);
                pr.remove();
            }
            case "block-bow" -> {
                if (t == null) return;
                Abilities.pull(t, p.getLocation());
                plugin.state.start(t, id, duration("blockBowDuration"));
                State.give(t, "SLOWNESS", (int) (duration("blockBowDuration") / 50), 3);
            }
            case "poke-ball" -> {
                if (t != null && chance(c.getDouble("pokeBallChance"))) {
                    t.teleport(p.getLocation());
                    plugin.store.msg(p, "pokeBallSuccess");
                } else {
                    plugin.store.msg(p, "pokeBallFailed");
                }
            }
            case "teleport-snowball" -> {
                if (t == null || !chance(c.getDouble("teleportSnowballChance"))) return;
                p.teleport(t.getLocation());
                plugin.state.effects(t, "teleportSnowballEffect");
            }
            case "blast-of-change" -> {
                if (t == null) return;
                Location mine = p.getLocation(), theirs = t.getLocation();
                p.teleport(theirs);
                t.teleport(mine);
                plugin.store.msg(p, "blastOfChangePlayer");
                plugin.store.msg(t, "blastOfChangeTarget", "player", p.getName());
            }
            case "pumpkin-grenade" -> {
                double r = c.getDouble("pumpkinGrenadeRange");
                for (Entity x : pr.getNearbyEntities(r, r, r)) {
                    if (x instanceof Player v && v != p) {
                        plugin.world.pumpkin(v, duration("pumpkinGrenadeDuration"));
                    }
                }
                plugin.store.msg(p, "pumpkinGrenadeEnded");
            }
            case "block-grenade" -> plugin.world.web(at, 1, 100);
            case "punch-grenade" -> {
                for (Entity x : pr.getNearbyEntities(5, 5, 5)) {
                    if (!(x instanceof Player v)) continue;
                    var push = v.getLocation().toVector().subtract(at.toVector()).setY(0);
                    if (push.lengthSquared() < 0.01) push.setX(1);
                    v.setVelocity(push.normalize().multiply(1.8).setY(0.6));
                }
            }
            default -> plugin.events.hit(p, id, t);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        Player p = e.getPlayer();
        String id = plugin.items.id(p.getInventory().getItemInMainHand());
        if (id == null || e.getState() == PlayerFishEvent.State.FISHING
                || plugin.regions.blocked(p.getLocation(), id)) return;
 else if (id.equals("infinity-rod") && e.getCaught() instanceof Player t) {
            if (plugin.regions.blocked(t.getLocation(), id) || !plugin.state.cooldown(p, id)) return;
            Abilities.pull(t, p.getLocation());
            plugin.store.msg(p, "infinityRodUsage");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getHand() == null) return;
        ItemStack used = p.getInventory().getItem(e.getHand());
        String id = plugin.items.id(used);
        if (id == null || plugin.regions.blocked(p.getLocation(), id)) return;
        ItemStack copy = used.clone();
        copy.setAmount(1);
        plugin.later(1, () -> {
            if (id.equals("absorption-totem") && chance(50)) State.give(p, "ABSORPTION", 20 * 30, 2);
            if (id.equals("chance-totem") && chance(25)) World2.give(p, copy);
            if (id.equals("push-totem") && chance(25)) {
                for (Player t : Abilities.near(p, 6)) {
                    var v = t.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
                    if (v.lengthSquared() > 0.01) t.setVelocity(v.normalize().multiply(1.6).setY(0.6));
                }
            }
        });
    }
}
