package pl.galaxycode.minestar;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Umiejetnosci eventowek - wszystko ustawiane w config.yml (sekcja eventItems). */
final class EventItems implements Listener {
    private final GalaxyPlugin plugin;

    EventItems(GalaxyPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickHeld, 40L, 40L);
    }

    boolean is(String id) { return plugin.store.config.isConfigurationSection("eventItems." + id); }

    private ConfigurationSection spec(String id) {
        return plugin.store.config.getConfigurationSection("eventItems." + id);
    }

    private String ability(String id) { return spec(id).getString("ability", "NONE"); }

    boolean drinkable(String id) { return spec(id).getBoolean("drink"); }

    /** Zapis efektu: nazwa:sekundy:poziom */
    private void apply(Player p, ConfigurationSection s) {
        for (String line : s.getStringList("effects")) {
            String[] a = line.split(":");
            if (a.length < 3) continue;
            try {
                State.give(p, a[0], Integer.parseInt(a[1].trim()) * 20, Integer.parseInt(a[2].trim()) - 1);
            } catch (NumberFormatException ignored) {
                // zly wpis w configu
            }
        }
    }

    private List<Player> targets(Player p, double radius, String id) {
        List<Player> list = Abilities.near(p, radius);
        list.removeIf(t -> plugin.regions.blocked(t.getLocation(), id));
        return list;
    }

    private static boolean chance(double percent) {
        return ThreadLocalRandom.current().nextDouble(100) < percent;
    }

    private static void push(Player t, Player from, double power) {
        Vector v = t.getLocation().toVector().subtract(from.getLocation().toVector()).setY(0);
        if (v.lengthSquared() < 0.01) v.setX(1);
        t.setVelocity(v.normalize().multiply(power).setY(0.5));
    }

    /** right = prawy przycisk; lewy dziala tylko na miksturach. */
    void click(PlayerInteractEvent e, String id, ItemStack item, boolean right) {
        String type = ability(id);
        if (type.equals("ARMOR") || type.equals("TOTEM") || type.equals("HELD") || type.equals("MELEE")) return;
        if (!right && !drinkable(id)) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        ConfigurationSection s = spec(id);
        double radius = s.getDouble("radius", 6);
        double power = s.getDouble("power", 1);

        Player aimed = null;
        if (type.equals("TARGET")) {
            var hit = p.getWorld().rayTraceEntities(p.getEyeLocation(), p.getEyeLocation().getDirection(),
                    radius, 0.5, x -> x instanceof Player && x != p);
            if (hit == null || !(hit.getHitEntity() instanceof Player t)
                    || plugin.regions.blocked(t.getLocation(), id)) return;
            aimed = t;
        }
        if (!plugin.state.cooldown(p, id)) return;

        switch (type) {
            case "USE" -> apply(p, s);
            case "HEAL" -> {
                var max = State.attribute(p, "max_health");
                if (max != null) p.setHealth(Math.min(max.getValue(), p.getHealth() + power * 2));
                apply(p, s);
            }
            case "AREA" -> targets(p, radius, id).forEach(t -> apply(t, s));
            case "PUSH" -> targets(p, radius, id).forEach(t -> {
                push(t, p, power);
                apply(t, s);
            });
            case "PULL" -> targets(p, radius, id).forEach(t -> {
                Abilities.pull(t, p.getLocation());
                apply(t, s);
            });
            case "TARGET" -> {
                if (s.getBoolean("pull")) Abilities.pull(aimed, p.getLocation());
                apply(aimed, s);
            }
            case "DASH" -> p.setVelocity(p.getLocation().getDirection().multiply(power).setY(0.35));
            case "LEAP" -> {
                p.setVelocity(p.getVelocity().setY(power));
                plugin.state.start(p, "no-fall", 8000);
            }
            case "THROW" -> {
                Snowball ball = p.launchProjectile(Snowball.class);
                ItemStack shown = item.clone();
                shown.setAmount(1);
                ball.setItem(shown);
                ball.getPersistentDataContainer().set(plugin.items.idKey, PersistentDataType.STRING, id);
            }
            case "LOOT" -> {
                List<String> pool = s.getStringList("pool");
                if (pool.isEmpty()) return;
                ItemStack won = plugin.items.create(pool.get(ThreadLocalRandom.current().nextInt(pool.size())), 1);
                if (won == null) return;
                World2.give(p, won);
            }
            default -> {
                return;
            }
        }
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f);
        if (s.getBoolean("consume")) Abilities.consume(item);
    }

    /** Trafienie rzuconym przedmiotem. */
    void hit(Player shooter, String id, Player target) {
        if (!is(id) || target == null) return;
        ConfigurationSection s = spec(id);
        apply(target, s);
        if (s.getDouble("power") > 0) push(target, shooter, s.getDouble("power"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMelee(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof Player t)) return;
        String id = plugin.items.id(p.getInventory().getItemInMainHand());
        if (id == null || !is(id) || !ability(id).equals("MELEE")) return;
        if (plugin.regions.blocked(p.getLocation(), id) || plugin.regions.blocked(t.getLocation(), id)) return;
        ConfigurationSection s = spec(id);
        if (!chance(s.getDouble("chance", 100))) return;
        apply(t, s);
        if (s.getDouble("power") > 0) plugin.later(1, () -> push(t, p, s.getDouble("power")));
    }

    @EventHandler(ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getHand() == null) return;
        String id = plugin.items.id(p.getInventory().getItem(e.getHand()));
        if (id == null || !is(id) || plugin.regions.blocked(p.getLocation(), id)) return;
        ConfigurationSection s = spec(id);
        if (chance(s.getDouble("chance", 100))) plugin.later(1, () -> apply(p, s));
    }

    private void tickHeld() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            held(p, p.getInventory().getItem(EquipmentSlot.HAND));
            held(p, p.getInventory().getItem(EquipmentSlot.OFF_HAND));
        }
    }

    private void held(Player p, ItemStack item) {
        String id = plugin.items.id(item);
        if (id == null || !is(id) || !ability(id).equals("HELD")) return;
        if (!plugin.regions.blocked(p.getLocation(), id)) apply(p, spec(id));
    }
}
