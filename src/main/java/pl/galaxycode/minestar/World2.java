package pl.galaxycode.minestar;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Duele, bomby, dynie, pajeczyny, smierc, jedzenie, kowadlo, bloki. */
final class World2 implements Listener {
    private final GalaxyPlugin plugin;
    private final Set<Block> webs = new HashSet<>();
    private final Map<UUID, ItemStack> helmets = new HashMap<>();
    private final Map<UUID, Duel> duels = new HashMap<>();
    private final Set<UUID> bombed = new HashSet<>();

    private static final class Duel {
        UUID a, b;
        Location center;
        double radius;
        long end, total;
        BossBar bar;
    }

    World2(GalaxyPlugin plugin) { this.plugin = plugin; }

    static void give(Player p, ItemStack item) {
        if (item == null) return;
        p.getInventory().addItem(item).values().forEach(i -> p.getWorld().dropItemNaturally(p.getLocation(), i));
    }

    void shutdown() {
        webs.forEach(b -> { if (b.getType() == Material.COBWEB) b.setType(Material.AIR); });
        webs.clear();
        Bukkit.getOnlinePlayers().forEach(this::restoreHelmet);
        duels.values().forEach(d -> d.bar.removeAll());
        duels.clear();
    }

    void web(Location at, int radius, long ticks) {
        List<Block> placed = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                Block b = at.clone().add(x, 0, z).getBlock();
                if (b.getType() == Material.AIR) {
                    b.setType(Material.COBWEB);
                    webs.add(b);
                    placed.add(b);
                }
            }
        }
        plugin.later(ticks, () -> placed.forEach(b -> {
            if (webs.remove(b) && b.getType() == Material.COBWEB) b.setType(Material.AIR);
        }));
    }

    void pumpkin(Player p, long ms) {
        if (helmets.containsKey(p.getUniqueId())) return;
        ItemStack old = p.getInventory().getHelmet();
        helmets.put(p.getUniqueId(), old == null ? new ItemStack(Material.AIR) : old.clone());
        p.getInventory().setHelmet(plugin.items.special("pumpkinGrenadeElement"));
        plugin.later(ms / 50, () -> restoreHelmet(p));
    }

    private void restoreHelmet(Player p) {
        ItemStack old = helmets.remove(p.getUniqueId());
        if (old != null) p.getInventory().setHelmet(old);
    }

    boolean bomb(Player t) {
        if (bombed.contains(t.getUniqueId())) return false;
        if (!t.getInventory().addItem(plugin.items.special("bombElement")).isEmpty()) return false;
        bombed.add(t.getUniqueId());
        plugin.store.msg(t, "bomb");
        long ms = State.millis(plugin.store.config.getConfigurationSection("bombDuration"));
        long ticks = ThreadLocalRandom.current().nextLong(Math.min(200, ms / 50), ms / 50 + 1);
        plugin.later(ticks, () -> explode(t));
        return true;
    }

    private void explode(Player t) {
        if (!bombed.remove(t.getUniqueId()) || !t.isOnline()) return;
        if (!removeBombs(t)) return;
        t.getWorld().createExplosion(t.getLocation(), 0F);
        t.damage(8);
        plugin.state.effects(t, "bombEffect");
        plugin.store.msg(t, "bombEnded");
    }

    private boolean removeBombs(Player t) {
        boolean found = false;
        ItemStack[] content = t.getInventory().getContents();
        for (int i = 0; i < content.length; i++) {
            if ("bombElement".equals(plugin.items.id(content[i]))) {
                t.getInventory().setItem(i, null);
                found = true;
            }
        }
        if ("bombElement".equals(plugin.items.id(t.getItemOnCursor()))) {
            t.setItemOnCursor(null);
            found = true;
        }
        return found;
    }

    void duel(Player a, Player b) {
        var c = plugin.store.config;
        if (duels.containsKey(a.getUniqueId()) || duels.containsKey(b.getUniqueId())) {
            plugin.store.msg(a, "someoneIsInDuel");
            return;
        }
        if (!plugin.state.cooldown(a, "goat")) return;
        if (ThreadLocalRandom.current().nextDouble(100) >= c.getDouble("goatChance", 100)) {
            plugin.store.msg(a, "goatFailed");
            return;
        }
        Duel d = new Duel();
        d.a = a.getUniqueId();
        d.b = b.getUniqueId();
        d.center = a.getLocation();
        d.radius = c.getDouble("goatSize", 15) / 2;
        d.total = c.getLong("goatTime", 20) * 1000;
        d.end = System.currentTimeMillis() + d.total;
        d.bar = Bukkit.createBossBar("", BarColor.valueOf(c.getString("goatBossBarColor", "RED")),
                BarStyle.valueOf(c.getString("goatBossBarStyle", "SOLID")));
        d.bar.addPlayer(a);
        d.bar.addPlayer(b);
        duels.put(d.a, d);
        duels.put(d.b, d);
        b.teleport(a.getLocation());
        plugin.store.msg(a, "duelStarted", "player", b.getName());
        plugin.store.msg(b, "duelStarted", "player", a.getName());
    }

    private void endDuel(Duel d) {
        if (duels.remove(d.a) == null) return;
        duels.remove(d.b);
        d.bar.removeAll();
        for (UUID u : new UUID[]{d.a, d.b}) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) plugin.store.msg(p, "duelEnded");
        }
    }

    /** Wywolywane co 10 tickow. */
    void tick() {
        long now = System.currentTimeMillis();
        for (Duel d : new HashSet<>(duels.values())) {
            long left = d.end - now;
            if (left <= 0) {
                endDuel(d);
                continue;
            }
            d.bar.setProgress(Math.min(1, (double) left / d.total));
            d.bar.setTitle(Store.color(plugin.store.config.getString("goatBossBarTitle", "{time}")
                    .replace("{time}", State.time(left))));
            for (int i = 0; i < 40; i++) {
                double angle = Math.PI * 2 * i / 40;
                d.center.getWorld().spawnParticle(Particle.FLAME,
                        d.center.clone().add(Math.cos(angle) * d.radius, 1, Math.sin(angle) * d.radius), 1, 0, 0, 0, 0);
            }
        }
        for (var e : plugin.abilities.lassos.entrySet()) {
            Player a = Bukkit.getPlayer(e.getKey()), b = Bukkit.getPlayer(e.getValue());
            if (a != null && b != null && plugin.state.has(b, "lasso-target") && a.getWorld().equals(b.getWorld())
                    && a.getLocation().distance(b.getLocation()) > 10) {
                Abilities.pull(b, a.getLocation());
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Duel d = duels.get(e.getPlayer().getUniqueId());
        if (d == null || e.getTo() == null || !d.center.getWorld().equals(e.getTo().getWorld())) return;
        double dx = e.getTo().getX() - d.center.getX(), dz = e.getTo().getZ() - d.center.getZ();
        if (dx * dx + dz * dz > d.radius * d.radius) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        var cause = e.getCause();
        boolean escape = cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause.name().contains("CHORUS") || cause.name().contains("CONSUMABLE");
        if (escape && (duels.containsKey(e.getPlayer().getUniqueId())
                || plugin.state.has(e.getPlayer(), "block-bow"))) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPearlDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && p.getVehicle() instanceof org.bukkit.entity.EnderPearl) {
            p.leaveVehicle();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player p && plugin.state.has(p, "stick")) {
            e.setCancelled(true);
            plugin.store.msg(p, "cantUseElytra");
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if ("bombElement".equals(plugin.items.id(e.getItemDrop().getItemStack()))
                && bombed.remove(e.getPlayer().getUniqueId())) {
            e.getItemDrop().remove();
            plugin.store.msg(e.getPlayer(), "bombDropped");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        String a = plugin.items.id(e.getCurrentItem());
        // zalozonej dyni nie da sie zdjac
        if ("pumpkinGrenadeElement".equals(a)) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        restoreHelmet(p);
        if (bombed.remove(p.getUniqueId())) removeBombs(p);
        Duel d = duels.get(p.getUniqueId());
        if (d != null) endDuel(d);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Duel d = duels.get(p.getUniqueId());
        if (d != null) endDuel(d);
        bombed.remove(p.getUniqueId());
        e.getDrops().removeIf(i -> {
            String id = plugin.items.id(i);
            return "bombElement".equals(id) || "pumpkinGrenadeElement".equals(id);
        });
        ItemStack helmet = helmets.remove(p.getUniqueId());
        if (helmet != null && helmet.getType() != Material.AIR && !e.getKeepInventory()) e.getDrops().add(helmet);
        if (e.getKeepInventory()) return;

        for (ItemStack i : p.getInventory().getContents()) {
            if ("golden-skull".equals(plugin.items.id(i)) && !plugin.regions.blocked(p.getLocation(), "golden-skull")) {
                Abilities.consume(i);
                // po odrodzeniu teleport na /galaxycode-minestar-setspawn
                plugin.store.players.set("skull." + p.getUniqueId(), true);
                plugin.store.saveData();
                e.setKeepInventory(true);
                e.getDrops().clear();
                e.setKeepLevel(true);
                e.setDroppedExp(0);
                return;
            }
        }
        double memory = plugin.state.potion(p, "MEMORY");
        List<ItemStack> saved = new ArrayList<>();
        for (var it = e.getDrops().iterator(); it.hasNext(); ) {
            ItemStack i = it.next();
            boolean keep = i.hasItemMeta() && (i.getItemMeta().getPersistentDataContainer()
                    .has(plugin.items.keepKey, PersistentDataType.BYTE)
                    || "space-chestplate".equals(plugin.items.id(i))
                    || "gold-space-chestplate".equals(plugin.items.id(i)));
            if (keep || ThreadLocalRandom.current().nextDouble(100) < memory) {
                saved.add(i);
                it.remove();
            }
        }
        if (!saved.isEmpty()) {
            List<ItemStack> all = plugin.gui.bagContent("kept-" + p.getUniqueId());
            all.addAll(saved);
            plugin.store.bags.set("kept-" + p.getUniqueId(), all);
            plugin.store.saveData();
        }
        if (p.getKiller() != null && p.getKiller() != p) fillBag(p.getKiller(), e.getDrops());
    }

    private void fillBag(Player killer, List<ItemStack> drops) {
        for (ItemStack bag : killer.getInventory().getContents()) {
            String id = plugin.items.id(bag);
            if (!"kangaroo-bag".equals(id) && !"love-bag".equals(id)) continue;
            if (plugin.regions.blocked(killer.getLocation(), id)) continue;
            String uuid = bag.getItemMeta().getPersistentDataContainer()
                    .get(plugin.items.bagKey, PersistentDataType.STRING);
            if (uuid == null) continue;
            var allowed = plugin.store.config.getStringList(plugin.items.paths.get(id) + "Allowed");
            List<ItemStack> content = plugin.gui.bagContent(uuid);
            for (var it = drops.iterator(); it.hasNext() && content.size() < plugin.gui.bagRows() * 9; ) {
                ItemStack i = it.next();
                if (i.getAmount() > 0 && allowed.contains(i.getType().name())) {
                    content.add(i);
                    it.remove();
                }
            }
            plugin.store.bags.set(uuid, content);
            plugin.store.saveData();
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Location spawn = plugin.regions.spawn();
        String flag = "skull." + e.getPlayer().getUniqueId();
        boolean skull = plugin.store.players.getBoolean(flag);
        if (skull) {
            plugin.store.players.set(flag, null);
            plugin.store.saveData();
        }
        // tylko po smierci z czaszka; zwykla smierc = bez zmian
        if (spawn != null && skull) e.setRespawnLocation(spawn);
        plugin.later(1, () -> returnKept(e.getPlayer()));
    }

    private void returnKept(Player p) {
        String key = "kept-" + p.getUniqueId();
        List<ItemStack> items = plugin.gui.bagContent(key);
        if (items.isEmpty()) return;
        plugin.store.bags.set(key, null);
        plugin.store.saveData();
        items.forEach(i -> give(p, i));
    }

    /** Oddaje zachowane przedmioty, jesli gracz wyszedl bez odrodzenia przed restartem. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!e.getPlayer().isDead()) returnKept(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        String id = plugin.items.id(e.getItem());
        if (id == null) return;
        Player p = e.getPlayer();
        if (id.equals("escape-horus")) {
            e.setCancelled(true); // bez losowego teleportu z vanilli
            chorus(p, e.getHand());
            return;
        }
        if (!drink(p, id)) e.setCancelled(true);
    }

    private void chorus(Player p, EquipmentSlot hand) {
        String id = "escape-horus";
        if (plugin.regions.blocked(p.getLocation(), id)) return;
        List<Player> list = Abilities.near(p, plugin.store.config.getDouble("escapeHorusRange"));
        list.removeIf(t -> plugin.regions.blocked(t.getLocation(), id));
        if (list.isEmpty()) {
            p.sendMessage(Store.color("&cBrak graczy w pobliżu!"));
            return;
        }
        if (!plugin.state.cooldown(p, id)) return;
        plugin.store.msg(p, "escapeHorusUsage");
        Player target = list.get(ThreadLocalRandom.current().nextInt(list.size()));
        plugin.later(1, () -> {
            ItemStack held = p.getInventory().getItem(hand);
            if (!id.equals(plugin.items.id(held))) return;
            Abilities.consume(held);
            p.teleport(target);
        });
    }

    /** Dzialanie jedzenia / mikstury. false = nie zuzywaj. */
    boolean drink(Player p, String id) {
        var c = plugin.store.config;
        if (plugin.regions.blocked(p.getLocation(), id)) return false;
        if (c.isConfigurationSection("potionList." + id)) return drinkPotion(p, id);
        if (!c.isConfigurationSection("cooldowns." + id)) return true;
        if (!plugin.state.cooldown(p, id)) return false;
        switch (id) {
            case "sweet-apple", "skypvp-apple" -> {
                String key = id.equals("sweet-apple") ? "sweetApple" : "skypvpApple";
                if (ThreadLocalRandom.current().nextDouble(100) < c.getDouble(key + "Chance")) {
                    plugin.later(1, () -> State.give(p, "ABSORPTION", 20 * 120, 3));
                    plugin.store.msg(p, key + "Success");
                }
            }
            case "super-apple" -> {
                plugin.later(1, () -> plugin.state.effects(p, "superAppleEffect"));
                plugin.store.msg(p, "superAppleUsage");
            }
            case "regen-potion", "honey-syrup" -> {
                var max = State.attribute(p, "max_health");
                if (max != null) p.setHealth(max.getValue());
                plugin.store.msg(p, id.equals("regen-potion") ? "regenPotionUsage" : "honeySyrupUsage");
            }
            case "freeze-potion" -> {
                for (Player t : Abilities.near(p, c.getDouble("freezePotionRadius"))) {
                    if (plugin.regions.blocked(t.getLocation(), id)) continue;
                    State.give(t, "SLOWNESS", 100, 6);
                    t.setFreezeTicks(t.getMaxFreezeTicks());
                }
                plugin.store.msg(p, "freezePotionUsage");
            }
            default -> { }
        }
        return true;
    }

    private boolean drinkPotion(Player p, String id) {
        var c = plugin.store.config;
        String path = "potionList." + id;
        String type = c.getString(path + ".type", "");
        double power = c.getDouble(path + ".power");
        if (plugin.state.potion(p, type) > power) {
            plugin.store.msg(p, "activeHigher");
            return false;
        }
        String target = "potions." + p.getUniqueId() + "." + type;
        plugin.store.players.set(target + ".id", id);
        plugin.store.players.set(target + ".power", power);
        plugin.store.players.set(target + ".until",
                System.currentTimeMillis() + State.millis(c.getConfigurationSection(path + ".time")));
        plugin.store.saveData();
        plugin.store.msg(p, "potionActivated");
        return true;
    }

    /** Kowadlo: listy do Mikolaja, zaklecia i esencje. */
    @EventHandler
    public void onAnvil(PrepareAnvilEvent e) {
        AnvilInventory inv = e.getInventory();
        ItemStack base = inv.getItem(0), add = inv.getItem(1);
        String id = plugin.items.id(add);
        if (base == null || id == null || add.getAmount() != 1 || base.getAmount() != 1) return;
        boolean santa = id.equals("santa-letters");
        if (!santa && !id.endsWith("-spell") && !id.endsWith("-essence")) return;
        NamespacedKey key = santa ? plugin.items.keepKey : new NamespacedKey(plugin, id);
        ItemStack result = base.clone();
        ItemMeta m = result.getItemMeta();
        if (m == null || m.getPersistentDataContainer().has(key, PersistentDataType.BYTE)) return;
        m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
        for (String line : plugin.store.config.getStringList(plugin.items.paths.get(id) + "Lore")) {
            lore.add(Store.color(line));
        }
        m.setLore(lore);
        result.setItemMeta(m);
        e.setResult(result);
        plugin.later(0, () -> inv.setRepairCost(1));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        ItemStack item = e.getItemInHand();
        String id = plugin.items.id(item);
        if (id == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        String type = switch (id) {
            case "lucky-block" -> "luckyBlock";
            case "small-gift" -> "smallGift";
            case "big-gift" -> "bigGift";
            case "small-present" -> "smallPresent";
            case "big-present" -> "bigPresent";
            default -> null;
        };
        if (type == null) return;
        if (plugin.regions.blocked(e.getBlock().getLocation(), id)) {
            plugin.store.msg(p, "invalidBlock");
            return;
        }
        var c = plugin.store.config;
        int count = switch (type) {
            case "smallGift", "bigGift" -> c.getInt(type + "Count", 1);
            case "smallPresent", "bigPresent" ->
                    ThreadLocalRandom.current().nextInt(Math.max(1, c.getInt(type + "MaxCount", 1))) + 1;
            default -> 1;
        };
        List<ItemStack> won = roll(p, type, count);
        if (won.isEmpty()) {
            plugin.store.msg(p, "dropEmpty");
            return;
        }
        var hand = e.getHand();
        plugin.later(1, () -> {
            ItemStack held = p.getInventory().getItem(hand);
            if (!id.equals(plugin.items.id(held))) return;
            Abilities.consume(held);
            won.forEach(i -> give(p, i));
            plugin.store.msg(p, type + "Opened");
            if (type.equals("luckyBlock")) plugin.gui.animation(p, won.get(0));
        });
    }

    /** Losowanie wazone szansami; eliksir szczescia zwieksza liczbe sztuk. */
    private List<ItemStack> roll(Player p, String type, int count) {
        List<Map<?, ?>> drops = plugin.store.data.getMapList(type + "Items");
        double sum = 0;
        for (var d : drops) sum += ((Number) d.get("chance")).doubleValue();
        List<ItemStack> out = new ArrayList<>();
        if (sum <= 0) return out;
        double luck = plugin.state.potion(p, "LUCKY");
        for (int n = 0; n < count; n++) {
            double r = ThreadLocalRandom.current().nextDouble(sum);
            for (var d : drops) {
                r -= ((Number) d.get("chance")).doubleValue();
                if (r < 0) {
                    ItemStack item = ((ItemStack) d.get("item")).clone();
                    if (item.getMaxStackSize() > 1 && ThreadLocalRandom.current().nextDouble(100) < luck) {
                        item.setAmount(Math.min(item.getMaxStackSize(), item.getAmount() * 2));
                    }
                    out.add(item);
                    break;
                }
            }
        }
        return out;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (webs.contains(e.getBlock())) {
            e.setDropItems(false);
            return;
        }
        if (plugin.state.has(p, "curse-of-miner")) {
            e.setCancelled(true);
            return;
        }
        ItemStack tool = p.getInventory().getItemInMainHand();
        if ("dragon-axe".equals(plugin.items.id(tool))
                && !plugin.regions.blocked(e.getBlock().getLocation(), "dragon-axe")
                && ThreadLocalRandom.current().nextDouble(100) < plugin.store.config.getDouble("dragonAxeChance")) {
            e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation(), plugin.items.special("dragonShard"));
        }
        if (!tool.getType().name().endsWith("_SWORD")) stat(tool);
    }

    @EventHandler
    public void onKill(PlayerDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (k != null && k.getInventory().getItemInMainHand().getType().name().endsWith("_SWORD")) {
            stat(k.getInventory().getItemInMainHand());
        }
    }

    /** Zwieksza licznik StatTrack i podmienia linie w opisie. */
    void stat(ItemStack item) {
        if (!item.hasItemMeta()) return;
        ItemMeta m = item.getItemMeta();
        Integer n = m.getPersistentDataContainer().get(plugin.items.statKey, PersistentDataType.INTEGER);
        if (n == null) return;
        List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
        List<String> format = plugin.store.config.getStringList("statTrackLore");
        if (format.isEmpty()) return;
        String old = Store.color(format.get(0).replace("{stat}", String.valueOf(n)));
        String now = Store.color(format.get(0).replace("{stat}", String.valueOf(n + 1)));
        int index = lore.indexOf(old);
        if (index >= 0) lore.set(index, now);
        else lore.add(now);
        m.setLore(lore);
        m.getPersistentDataContainer().set(plugin.items.statKey, PersistentDataType.INTEGER, n + 1);
        item.setItemMeta(m);
    }
}
