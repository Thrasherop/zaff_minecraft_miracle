package dev.thrasherop.zaffchrimis.managers;

import dev.thrasherop.zaffchrimis.config.Config;
import dev.thrasherop.zaffchrimis.inventories.InventoryProfileManager;
import dev.thrasherop.zaffchrimis.locations.DefaultLocations;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Lightweight singleton responsible for initializing other plugin managers/singletons.
 *
 * <p><b>Inputs</b>: the plugin instance (for data folder access + scheduler + logging)</p>
 * <p><b>Side effects</b>: initializes {@link Config} and {@link InventoryProfileManager}</p>
 */
public class PluginManager {
    private static PluginManager instance;
    
    public static PluginManager getInstance() {
        if (instance == null) {
            instance = new PluginManager();
        }
        return instance;
    }
    
    public void initialize(JavaPlugin plugin) {
        // Initialize your managers here
        Config.getInstance().initialize(plugin);
        InventoryProfileManager.getInstance().initialize(plugin);
        DefaultLocations.getInstance().initialize(plugin);
    }
}