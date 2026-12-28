package pl.galaxycode.minestar;

import org.bukkit.plugin.java.JavaPlugin;

public final class GalaxyPlugin extends JavaPlugin {
    Store store;
    Items items;
    State state;
    Regions regions;
    Gui gui;
    Abilities abilities;
    EventItems events;
    Combat combat;
    World2 world;

    @Override
    public void onEnable() {
        store = new Store(this);
        store.load();
        items = new Items(this);
        regions = new Regions(this);
        state = new State(this);
        gui = new Gui(this);
        abilities = new Abilities(this);
        events = new EventItems(this);
        combat = new Combat(this);
        world = new World2(this);
        for (var l : new org.bukkit.event.Listener[]{regions, gui, abilities, events, combat, world}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        Commands commands = new Commands(this);
        for (String name : getDescription().getCommands().keySet()) {
            getCommand(name).setExecutor(commands);
            getCommand(name).setTabCompleter(commands);
        }
        getServer().getScheduler().runTaskTimer(this, state::tick, 10L, 10L);
    }

    @Override
    public void onDisable() {
        if (world != null) world.shutdown();
        if (store != null) store.saveData();
    }

    void later(long ticks, Runnable task) {
        getServer().getScheduler().runTaskLater(this, task, ticks);
    }
}
