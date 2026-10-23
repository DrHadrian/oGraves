package de.drhadrian.oGraves;

import org.bukkit.plugin.java.JavaPlugin;

// Not final: MockBukkit subclasses the plugin class in tests.
public class Main extends JavaPlugin {

    @Override
    public void onEnable() {
        this.getSLF4JLogger().info(this.getPluginMeta().getName() + " " + this.getPluginMeta().getVersion() + " enabled.");
    }
}
