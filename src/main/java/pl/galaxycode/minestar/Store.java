package pl.galaxycode.minestar;

import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pliki YAML i wiadomosci. */
final class Store {
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private final GalaxyPlugin plugin;
    YamlConfiguration config, messages, data, players, regions, bags;

    Store(GalaxyPlugin plugin) { this.plugin = plugin; }

    void load() {
        for (String f : new String[]{"config.yml", "message.yml", "data.yml"}) {
            if (!file(f).exists()) plugin.saveResource(f, false);
        }
        config = loadConfig();
        messages = YamlConfiguration.loadConfiguration(file("message.yml"));
        data = YamlConfiguration.loadConfiguration(file("data.yml"));
        players = YamlConfiguration.loadConfiguration(file("players.yml"));
        regions = YamlConfiguration.loadConfiguration(file("regions.yml"));
        bags = YamlConfiguration.loadConfiguration(file("bags.yml"));
    }

    /** Usuwa znaczniki "==: ItemMeta", zeby Bukkit nie deserializowal starego formatu (v: 4189). */
    private YamlConfiguration loadConfig() {
        YamlConfiguration y = new YamlConfiguration();
        try {
            String text = Files.readString(file("config.yml").toPath(), StandardCharsets.UTF_8);
            y.loadFromString(text.replaceAll("(?m)^\\s*==: ItemMeta\\s*$\\n?", ""));
        } catch (Exception e) {
            plugin.getLogger().severe("Blad w config.yml: " + e.getMessage());
        }
        return y;
    }

    private File file(String name) { return new File(plugin.getDataFolder(), name); }

    private void save(YamlConfiguration y, String name) {
        try {
            y.save(file(name));
        } catch (IOException e) {
            plugin.getLogger().severe("Nie mozna zapisac " + name + ": " + e.getMessage());
        }
    }

    void saveConfig() { save(config, "config.yml"); }

    void saveData() {
        save(data, "data.yml");
        save(players, "players.yml");
        save(regions, "regions.yml");
        save(bags, "bags.yml");
    }

    static String color(String s) {
        if (s == null) return "";
        Matcher m = HEX.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            StringBuilder rep = new StringBuilder("&x");
            for (char c : m.group(1).toCharArray()) rep.append('&').append(c);
            m.appendReplacement(out, rep.toString());
        }
        m.appendTail(out);
        return ChatColor.translateAlternateColorCodes('&', out.toString());
    }

    static void actionbar(Player p, String text) {
        p.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(color(text)));
    }

    /** Wysyla wiadomosc z message.yml; args to pary: klucz, wartosc. */
    void msg(Player p, String key, Object... args) {
        ConfigurationSection s = messages.getConfigurationSection(key);
        if (s == null) return;
        String text = s.getString("message", "");
        for (int i = 0; i + 1 < args.length; i += 2) {
            text = text.replace("{" + args[i] + "}", String.valueOf(args[i + 1]));
        }
        String[] parts = text.split("%NEWLINE%", 2);
        String second = parts.length > 1 ? parts[1] : "";
        switch (s.getString("type", "CHAT")) {
            case "NOTHING" -> { }
            case "ACTIONBAR" -> actionbar(p, text);
            case "SUBTITLE" -> p.sendTitle(" ", color(text), 5, 40, 10);
            case "TITLE" -> p.sendTitle(color(text), "", 5, 40, 10);
            case "TITLE_SUBTITLE" -> p.sendTitle(color(parts[0]), color(second), 5, 40, 10);
            default -> p.sendMessage(color(text.replace("%NEWLINE%", "\n")));
        }
    }
}
