package pl.galaxycode.minestar;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Wszystkie menu i wpisywanie wartosci na czacie. */
final class Gui implements Listener {
    private final GalaxyPlugin plugin;
    private final Map<UUID, Consumer<String>> prompts = new ConcurrentHashMap<>();

    Gui(GalaxyPlugin plugin) { this.plugin = plugin; }

    private static final class Menu implements InventoryHolder {
        final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
        Consumer<ItemStack> own;
        Inventory inv;

        @Override
        public Inventory getInventory() { return inv; }

        void set(int slot, ItemStack item, Consumer<ClickType> action) {
            if (slot < 0 || slot >= inv.getSize()) return;
            inv.setItem(slot, item);
            if (action != null) actions.put(slot, action);
        }
    }

    private record Entry(ItemStack icon, Consumer<ClickType> action) { }

    private Menu menu(String title, int rows) {
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, rows * 9, Store.color(title));
        return m;
    }

    private ConfigurationSection cfg(String path) { return plugin.store.config.getConfigurationSection(path); }

    private ItemStack named(Material type, String name, String... lore) {
        ItemStack i = new ItemStack(type);
        ItemMeta m = i.getItemMeta();
        if (m == null) return i;
        m.setDisplayName(Store.color(name));
        m.setLore(Arrays.stream(lore).map(Store::color).toList());
        i.setItemMeta(m);
        return i;
    }

    /** Ikona z configu z podmiana placeholderow. */
    private ItemStack icon(ConfigurationSection s, String... args) {
        ItemStack i = Items.build(s, Items.CMD);
        ItemMeta m = i.getItemMeta();
        if (m == null) return i;
        m.setCustomModelData(null); // przyciski menu bez tekstur z paczki
        if (m.hasDisplayName()) m.setDisplayName(fill(m.getDisplayName(), args));
        if (m.hasLore()) m.setLore(m.getLore().stream().map(l -> fill(l, args)).toList());
        i.setItemMeta(m);
        return i;
    }

    private static String fill(String s, String... args) {
        for (int i = 0; i + 1 < args.length; i += 2) s = s.replace("{" + args[i] + "}", args[i + 1]);
        return s;
    }

    /** Menu ze stronami wg konfiguracji: <key>Menu, <key>PreviousPage, ... */
    private Menu paged(Player p, String menuKey, String prefix, String ignoredKey, List<Entry> entries, int page,
                       Consumer<Integer> open) {
        ConfigurationSection s = cfg(menuKey);
        Menu m = menu(s.getString("title", "Menu"), s.getInt("rows", 6));
        List<Integer> ignored = plugin.store.config.getIntegerList(ignoredKey);
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < m.inv.getSize(); i++) if (!ignored.contains(i)) free.add(i);
        for (int i = 0; i < free.size() && page * free.size() + i < entries.size(); i++) {
            Entry e = entries.get(page * free.size() + i);
            m.set(free.get(i), e.icon(), e.action());
        }
        for (Map<?, ?> raw : s.getMapList("items")) {
            var temp = new org.bukkit.configuration.MemoryConfiguration().createSection("x", raw);
            m.set(temp.getInt("slot"), icon(temp.getConfigurationSection("itemStack")), null);
        }
        if (page > 0 && cfg(prefix + "PreviousPage") != null) {
            m.set(cfg(prefix + "PreviousPage").getInt("slot"), icon(cfg(prefix + "PreviousPage.itemStack")),
                    c -> open.accept(page - 1));
        }
        if ((page + 1) * free.size() < entries.size() && cfg(prefix + "NextPage") != null) {
            m.set(cfg(prefix + "NextPage").getInt("slot"), icon(cfg(prefix + "NextPage.itemStack")),
                    c -> open.accept(page + 1));
        }
        p.openInventory(m.inv);
        return m;
    }

    private void back(Menu m, String slotKey, Runnable action) {
        int slot = plugin.store.config.getInt(slotKey, 49);
        ItemStack current = slot < m.inv.getSize() ? m.inv.getItem(slot) : null;
        m.set(slot, current != null ? current : named(Material.BARRIER, "&cPowrót"), c -> action.run());
    }

    private void ask(Player p, String message, Consumer<String> then) {
        p.closeInventory();
        plugin.store.msg(p, message);
        prompts.put(p.getUniqueId(), then);
    }

    private Double number(Player p, String text) {
        try {
            double d = Double.parseDouble(text.replace(',', '.').trim());
            if (Double.isFinite(d) && d >= 0) return d;
        } catch (NumberFormatException ignored) {
            // komunikat nizej
        }
        plugin.store.msg(p, "numberIsNotValid");
        return null;
    }

    private void changed() {
        plugin.store.saveConfig();
        plugin.items.index();
    }

    // ---------- przedmioty ----------

    void items(Player p, int page) {
        List<Entry> entries = new ArrayList<>();
        plugin.items.paths.keySet().forEach(id -> {
            ItemStack i = plugin.items.create(id, 1);
            ItemMeta meta = i.getItemMeta();
            List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
            lore.add("");
            lore.add(Store.color("&aLPM &7- edytuj, &ePPM &7- odbierz"));
            meta.setLore(lore);
            i.setItemMeta(meta);
            entries.add(new Entry(i, c -> {
                if (c.isRightClick()) World2.give(p, plugin.items.create(id, 1));
                else editor(p, id);
            }));
        });
        Menu m = paged(p, "itemsCreatorMenu", "itemsCreator", "itemsCreatorIgnoredSlots", entries, page,
                n -> items(p, n));
        back(m, "itemsCreatorReturnSlot", p::closeInventory);
        m.set(plugin.store.config.getInt("itemsCreatorSettingsSlot", 51),
                named(Material.COMPARATOR, "&6Ustawienia", "&7Cooldowny i dropy"), c -> settings(p));
    }

    private void settings(Player p) {
        Menu m = menu("&8Ustawienia", 3);
        m.set(10, named(Material.CLOCK, "&6Cooldowny"), c -> cooldowns(p, 0));
        String[] types = {"luckyBlock", "smallGift", "bigGift", "smallPresent", "bigPresent"};
        String[] names = {"LUCKY_BLOCK", "SMALL_GIFT", "BIG_GIFT", "SMALL_PRESENT", "BIG_PRESENT"};
        for (int i = 0; i < types.length; i++) {
            String type = types[i];
            String name = plugin.store.config.getString("dropNames." + names[i], type);
            m.set(12 + i, named(Material.CHEST, "&6Drop: " + name), c -> drop(p, type, name));
        }
        m.set(22, named(Material.BARRIER, "&cPowrót"), c -> items(p, 0));
        p.openInventory(m.inv);
    }

    void editor(Player p, String id) {
        String path = plugin.items.paths.get(id);
        if (path == null) return;
        String item = path + ".item";
        var c = plugin.store.config;
        String metaKey = item + (c.contains(item + ".meta") ? ".meta" : ".item-meta");
        String typeKey = item + (c.contains(item + ".type") ? ".type" : ".material");
        ConfigurationSection s = cfg("itemEditorMenu");
        Menu m = menu(s.getString("title", "Edytor"), s.getInt("rows", 3));
        String name = Items.text(c.getString(metaKey + ".display-name", id));
        for (Map<?, ?> raw : s.getMapList("items")) {
            var t = new org.bukkit.configuration.MemoryConfiguration().createSection("x", raw);
            m.set(t.getInt("slot"), icon(t.getConfigurationSection("itemStack"), "name", name,
                    "type", c.getString(typeKey, ""), "cmd", String.valueOf(c.getInt(path + ".cmd", Items.CMD))), null);
        }
        m.actions.put(c.getInt("itemEditorNameSlot"), k -> ask(p, "provideName", text -> {
            c.set(metaKey + ".display-name", text);
            changed();
            editor(p, id);
        }));
        m.actions.put(c.getInt("itemEditorLoreSlot"), k -> lore(p, id, metaKey, 0));
        m.actions.put(c.getInt("itemEditorTypeSlot"), k -> types(p, id, typeKey, 0));
        m.actions.put(c.getInt("itemEditorCmdSlot"), k -> ask(p, "provideCmd", text -> {
            Double n = number(p, text);
            if (n != null) {
                c.set(path + ".cmd", n.intValue());
                changed();
            }
            editor(p, id);
        }));
        m.actions.put(c.getInt("itemEditorRegionSlot"), k -> blocked(p, id, path, 0));
        m.actions.put(c.getInt("itemEditorConfirmSlot"), k -> items(p, 0));
        List<String> extra = extras(path);
        if (!extra.isEmpty()) {
            m.set(22, named(Material.COMPARATOR, "&6Specjalne ustawienia"), k -> special(p, id, extra));
        }
        p.openInventory(m.inv);
    }

    /** Liczbowe ustawienia przedmiotu, np. goatSize, goatDuration. */
    private List<String> extras(String path) {
        List<String> out = new ArrayList<>();
        for (String k : plugin.store.config.getKeys(false)) {
            if (k.startsWith(path) && k.length() > path.length() && Character.isUpperCase(k.charAt(path.length()))) {
                if (plugin.store.config.get(k) instanceof Number || k.endsWith("Duration")) out.add(k);
            }
        }
        return out;
    }

    private void special(Player p, String id, List<String> keys) {
        var c = plugin.store.config;
        Menu m = menu("&8Specjalne ustawienia", 3);
        int slot = 0;
        for (String key : keys) {
            boolean duration = c.isConfigurationSection(key);
            String value = duration ? State.time(State.millis(cfg(key))) : String.valueOf(c.get(key));
            String message = key.equals("goatSize") ? "provideGoatSize"
                    : duration ? "provideGoatDuration" : "provideValue";
            m.set(slot++, named(Material.PAPER, "&6" + key, "&7Obecnie: &f" + value,
                    duration ? "&7Wpisujesz sekundy" : ""), k -> ask(p, message, text -> {
                Double n = number(p, text);
                if (n != null) {
                    if (duration) {
                        c.set(key + ".seconds", n.longValue());
                        for (String unit : new String[]{".minutes", ".hours", ".days"}) c.set(key + unit, 0);
                    } else if (c.get(key) instanceof Integer) {
                        c.set(key, n.intValue());
                    } else {
                        c.set(key, n);
                    }
                    changed();
                }
                special(p, id, keys);
            }));
        }
        m.set(22, named(Material.BARRIER, "&cPowrót"), k -> editor(p, id));
        p.openInventory(m.inv);
    }

    private void lore(Player p, String id, String metaKey, int page) {
        var c = plugin.store.config;
        List<String> lines = new ArrayList<>(c.getStringList(metaKey + ".lore"));
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            int index = i;
            entries.add(new Entry(icon(cfg("itemsLoreEditorPresenter"), "line", Items.text(lines.get(i))), click -> {
                if (click.isShiftClick()) {
                    lines.remove(index);
                    c.set(metaKey + ".lore", lines);
                    changed();
                    lore(p, id, metaKey, page);
                } else {
                    ask(p, "provideLoreLine", text -> {
                        lines.set(index, text);
                        c.set(metaKey + ".lore", lines);
                        changed();
                        lore(p, id, metaKey, page);
                    });
                }
            }));
        }
        Menu m = paged(p, "itemsLoreEditorMenu", "itemsLoreEditor", "itemsLoreEditorIgnoredSlots", entries, page,
                n -> lore(p, id, metaKey, n));
        back(m, "itemsLoreEditorReturnSlot", () -> editor(p, id));
        int add = c.getInt("itemsLoreEditorAddLineSlot", 51);
        m.actions.put(add, k -> ask(p, "provideLoreLine", text -> {
            lines.add(text);
            c.set(metaKey + ".lore", lines);
            changed();
            lore(p, id, metaKey, page);
        }));
    }

    private void types(Player p, String id, String typeKey, int page) {
        List<Entry> entries = new ArrayList<>();
        for (Material type : Material.values()) {
            if (type.name().startsWith("LEGACY_") || !type.isItem() || type.isAir()) continue;
            ItemStack i = icon(cfg("itemsTypeEditorPresenter"), "type", type.name());
            i.setType(type);
            entries.add(new Entry(i, c -> {
                plugin.store.config.set(typeKey, type.name());
                changed();
                editor(p, id);
            }));
        }
        Menu m = paged(p, "itemsTypeEditorMenu", "itemsTypeEditor", "itemsTypeEditorIgnoredSlots", entries, page,
                n -> types(p, id, typeKey, n));
        back(m, "itemsTypeEditorReturnSlot", () -> editor(p, id));
    }

    private void blocked(Player p, String id, String path, int page) {
        var c = plugin.store.config;
        List<String> list = new ArrayList<>(c.getStringList(path + ".blockedRegions"));
        List<Entry> entries = new ArrayList<>();
        for (String region : list) {
            entries.add(new Entry(icon(cfg("blockedRegionsPresenter"), "name", region), k -> {
                list.remove(region);
                c.set(path + ".blockedRegions", list);
                changed();
                blocked(p, id, path, 0);
            }));
        }
        Menu m = paged(p, "blockedRegionsMenu", "blockedRegions", "blockedRegionsIgnoredSlots", entries, page,
                n -> blocked(p, id, path, n));
        back(m, "blockedRegionsReturnSlot", () -> editor(p, id));
        m.actions.put(51, k -> ask(p, "provideRegion", text -> {
            if (!list.contains(text)) list.add(text);
            c.set(path + ".blockedRegions", list);
            changed();
            plugin.store.msg(p, "regionAdded");
            blocked(p, id, path, 0);
        }));
    }

    void cooldowns(Player p, int page) {
        var c = plugin.store.config;
        List<Entry> entries = new ArrayList<>();
        for (String id : cfg("cooldowns").getKeys(false)) {
            String name = Store.color(c.getString("cooldownNoticeNames." + id, id));
            String value = State.time(State.millis(cfg("cooldowns." + id)));
            entries.add(new Entry(icon(cfg("itemsCooldownsPresenter"), "name", name, "cooldown", value),
                    k -> ask(p, "provideCooldown", text -> {
                        Double n = number(p, text);
                        if (n != null) {
                            long s = n.longValue();
                            c.set("cooldowns." + id + ".days", s / 86400);
                            c.set("cooldowns." + id + ".hours", s % 86400 / 3600);
                            c.set("cooldowns." + id + ".minutes", s % 3600 / 60);
                            c.set("cooldowns." + id + ".seconds", s % 60);
                            changed();
                            plugin.store.msg(p, "cooldownChanged");
                        }
                        cooldowns(p, page);
                    })));
        }
        Menu m = paged(p, "itemsCooldownsMenu", "itemsCooldowns", "itemsCooldownsIgnoredSlots", entries, page,
                n -> cooldowns(p, n));
        back(m, "itemsCooldownsReturnSlot", () -> settings(p));
    }

    // ---------- dropy ----------

    void drop(Player p, String type, String name) {
        var c = plugin.store.config;
        List<Map<?, ?>> drops = new ArrayList<>(plugin.store.data.getMapList(type + "Items"));
        Menu m = menu(c.getString("dropMenu.title", "Drop z {name}").replace("{name}", name),
                c.getInt("dropMenu.rows", 6));
        for (Map<?, ?> raw : c.getMapList("dropMenu.items")) {
            var t = new org.bukkit.configuration.MemoryConfiguration().createSection("x", raw);
            m.set(t.getInt("slot"), icon(t.getConfigurationSection("itemStack")), null);
        }
        List<Integer> ignored = c.getIntegerList("dropIgnoredSlots");
        int index = 0;
        for (int slot = 0; slot < m.inv.getSize() && index < drops.size(); slot++) {
            if (ignored.contains(slot)) continue;
            int i = index++;
            ItemStack shown = ((ItemStack) drops.get(i).get("item")).clone();
            ItemMeta meta = shown.getItemMeta();
            List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
            for (String line : c.getStringList("additionalLore")) {
                lore.add(Store.color(line.replace("{chance}", String.valueOf(drops.get(i).get("chance")))));
            }
            lore.add(Store.color("&aLPM &7- szansa, &cPPM &7- usuń"));
            meta.setLore(lore);
            shown.setItemMeta(meta);
            m.set(slot, shown, click -> {
                if (click.isRightClick()) {
                    drops.remove(i);
                    saveDrop(type, drops);
                    drop(p, type, name);
                } else {
                    ask(p, "provideChance", text -> {
                        Double n = number(p, text);
                        if (n != null) {
                            drops.set(i, Map.of("item", drops.get(i).get("item"), "chance", n));
                            saveDrop(type, drops);
                            plugin.store.msg(p, "chanceAdded");
                        }
                        drop(p, type, name);
                    });
                }
            });
        }
        // klikniecie przedmiotu w swoim ekwipunku dodaje go do dropu
        m.own = item -> {
            int capacity = m.inv.getSize() - (int) ignored.stream().filter(s -> s < m.inv.getSize()).count();
            if (drops.size() >= capacity) return;
            drops.add(Map.of("item", item.clone(), "chance", 10.0));
            saveDrop(type, drops);
            drop(p, type, name);
        };
        p.openInventory(m.inv);
    }

    private void saveDrop(String type, List<Map<?, ?>> drops) {
        plugin.store.data.set(type + "Items", drops);
        plugin.store.saveData();
    }

    void animation(Player p, ItemStack won) {
        Menu m = menu(plugin.store.config.getString("animationMenu.title", "Losowanie..."), 3);
        p.openInventory(m.inv);
        Material[] colors = {Material.RED_STAINED_GLASS_PANE, Material.YELLOW_STAINED_GLASS_PANE,
                Material.LIME_STAINED_GLASS_PANE, Material.LIGHT_BLUE_STAINED_GLASS_PANE};
        for (int step = 0; step < 8; step++) {
            int s = step;
            plugin.later(1 + step * 4L, () -> {
                for (int i = 9; i < 18; i++) m.set(i, named(colors[(i + s) % colors.length], " "), null);
                if (s == 7) m.set(13, won.clone(), null);
            });
        }
    }

    // ---------- torby, eliksiry, powiadomienia ----------

    @SuppressWarnings("unchecked")
    List<ItemStack> bagContent(String uuid) {
        List<?> list = plugin.store.bags.getList(uuid);
        return list == null ? new ArrayList<>() : new ArrayList<>((List<ItemStack>) list);
    }

    int bagRows() {
        return Math.max(1, Math.min(6, plugin.store.config.getInt("bagRows", 2)));
    }

    void bag(Player p, ItemStack bag) {
        String uuid = bag.getItemMeta().getPersistentDataContainer()
                .get(plugin.items.bagKey, PersistentDataType.STRING);
        if (uuid == null) return;
        List<ItemStack> content = bagContent(uuid);
        // tytul = oryginalna kolorowa nazwa przedmiotu
        String title = bag.getItemMeta().getDisplayName();
        // starsza, pelniejsza torba pokazuje wiecej rzedow, zeby nic nie przepadlo
        int rows = Math.min(6, Math.max(bagRows(), (content.size() + 8) / 9));
        Menu m = menu(title, rows);
        for (int i = 0; i < content.size() && i < rows * 9; i++) {
            int index = i;
            m.set(i, content.get(i), c -> {
                List<ItemStack> now = bagContent(uuid);
                if (index >= now.size() || p.getInventory().firstEmpty() < 0) return;
                p.getInventory().addItem(now.remove(index));
                plugin.store.bags.set(uuid, now);
                plugin.store.saveData();
                bag(p, bag);
            });
        }
        p.openInventory(m.inv);
    }

    void potions(Player p) {
        var c = plugin.store.config;
        Menu m = menu(c.getString("activePotionsMenu.title", "Eliksiry"), c.getInt("activePotionsMenu.rows", 6));
        int slot = 10;
        for (String type : new String[]{"HEALTH", "STRENGTH", "DURABILITY", "MEMORY", "LUCKY"}) {
            if (plugin.state.potion(p, type) <= 0) continue;
            String path = "potions." + p.getUniqueId() + "." + type;
            ItemStack i = plugin.items.create(plugin.store.players.getString(path + ".id", ""), 1);
            if (i == null) continue;
            ItemMeta meta = i.getItemMeta();
            List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
            long left = plugin.store.players.getLong(path + ".until") - System.currentTimeMillis();
            for (String line : c.getStringList("potionAdditionalLore")) {
                lore.add(Store.color(line.replace("{time}", State.time(left))));
            }
            meta.setLore(lore);
            i.setItemMeta(meta);
            m.set(slot++, i, null);
        }
        m.set(c.getInt("activePotionsMenuReturnSlot", 49), named(Material.BARRIER, "&cZamknij"),
                k -> p.closeInventory());
        p.openInventory(m.inv);
    }

    void notices(Player p) {
        var c = plugin.store.config;
        Menu m = menu(c.getString("noticeMenu.title", "Powiadomienia"), c.getInt("noticeMenu.rows", 3));
        String[][] options = {{"noticeMenuToggleAllSlot", "all"}, {"noticeMenuToggleCooldownsSlot", "cooldowns"},
                {"noticeMenuToggleDurationsSlot", "durations"}};
        for (String[] o : options) {
            int slot = c.getInt(o[0]);
            boolean on = plugin.state.enabled(p, o[1]);
            String status = Store.color(on ? "&aWłączone" : "&cWyłączone");
            for (Map<?, ?> raw : c.getMapList("noticeMenu.items")) {
                var t = new org.bukkit.configuration.MemoryConfiguration().createSection("x", raw);
                if (t.getInt("slot") != slot) continue;
                m.set(slot, icon(t.getConfigurationSection("itemStack"), "status", status), k -> {
                    plugin.store.players.set("notices." + p.getUniqueId() + "." + o[1], !on);
                    plugin.store.saveData();
                    plugin.store.msg(p, "actionbarToggle", "status", on ? "OFF" : "ON");
                    notices(p);
                });
            }
        }
        p.openInventory(m.inv);
    }

    // ---------- regiony ----------

    void regions(Player p, int page) {
        List<Entry> entries = new ArrayList<>();
        List<String> global = plugin.store.config.getStringList("blockedRegions");
        for (String name : plugin.regions.names()) {
            entries.add(new Entry(named(Material.MAP, "&6" + name,
                    global.contains(name) ? "&cItemy zablokowane" : "&aItemy dozwolone", "&7Kliknij, aby edytować"),
                    c -> region(p, name)));
        }
        Menu m = paged(p, "blockedRegionsMenu", "blockedRegions", "blockedRegionsIgnoredSlots", entries, page,
                n -> regions(p, n));
        back(m, "blockedRegionsReturnSlot", p::closeInventory);
        m.actions.put(51, c -> ask(p, "provideRegion", text -> {
            String name = text.trim().toLowerCase();
            if (name.matches("[a-z0-9_-]+") && plugin.regions.create(p, name)) plugin.store.msg(p, "regionAdded");
            else p.sendMessage(Store.color("&cZaznacz 2 punkty różdżką i podaj nazwę (a-z, 0-9, _ -)."));
            regions(p, 0);
        }));
    }

    private void region(Player p, String name) {
        var c = plugin.store.config;
        List<String> global = new ArrayList<>(c.getStringList("blockedRegions"));
        boolean isBlocked = global.contains(name);
        Menu m = menu("&8Region: " + name, 3);
        m.set(10, named(Material.ENDER_PEARL, "&bTeleportuj"), k -> {
            var to = plugin.regions.center(name);
            if (to != null) p.teleport(to);
        });
        m.set(12, named(Material.GOLDEN_AXE, "&eNadpisz zaznaczeniem"), k -> {
            p.sendMessage(Store.color(plugin.regions.create(p, name) ? "&aZapisano." : "&cZaznacz 2 punkty."));
            p.closeInventory();
        });
        m.set(14, named(isBlocked ? Material.RED_DYE : Material.LIME_DYE,
                isBlocked ? "&cItemy zablokowane" : "&aItemy dozwolone", "&7Kliknij, aby przełączyć"), k -> {
            if (isBlocked) global.remove(name);
            else global.add(name);
            c.set("blockedRegions", global);
            changed();
            region(p, name);
        });
        m.set(16, named(Material.TNT, "&4Usuń", "&7Shift + klik"), k -> {
            if (!k.isShiftClick()) return;
            plugin.regions.delete(name);
            regions(p, 0);
        });
        m.set(22, named(Material.BARRIER, "&cPowrót"), k -> regions(p, 0));
        p.openInventory(m.inv);
    }

    // ---------- zdarzenia ----------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack current = e.getCurrentItem();
        ClickType click = e.getClick();
        int raw = e.getRawSlot();
        // otwieranie innego menu dopiero w nastepnym ticku
        plugin.later(1, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() != m) return;
            if (raw >= m.inv.getSize()) {
                if (m.own != null && current != null && !current.getType().isAir()) m.own.accept(current);
            } else {
                Consumer<ClickType> action = m.actions.get(raw);
                if (action != null) action.accept(click);
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent e) {
        Consumer<String> then = prompts.remove(e.getPlayer().getUniqueId());
        if (then == null) return;
        e.setCancelled(true);
        String text = e.getMessage();
        if (!text.equalsIgnoreCase("anuluj")) plugin.later(1, () -> then.accept(text));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { prompts.remove(e.getPlayer().getUniqueId()); }
}
