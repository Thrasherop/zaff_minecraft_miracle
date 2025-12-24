package dev.thrasherop.zaffchrimis;

import org.bukkit.plugin.java.JavaPlugin;
import dev.thrasherop.zaffchrimis.managers.PluginManager;
import dev.thrasherop.zaffchrimis.listeners.PlayerListener;
import dev.thrasherop.zaffchrimis.commands.ZaffCommand;
import dev.thrasherop.zaffchrimis.commands.InvTestCommand;
import dev.thrasherop.zaffchrimis.commands.GetInvProfileCommand;
import dev.thrasherop.zaffchrimis.commands.ZtpCommand;

/**
 * Main Bukkit plugin entrypoint.
 *
 * <p><b>Responsibilities</b>:
 * <ul>
 *   <li>Initialize managers/singletons</li>
 *   <li>Register event listeners</li>
 *   <li>Register command executors/tab completers</li>
 * </ul>
 */
public class zaffchrimis extends JavaPlugin {
    
    @Override
    public void onEnable() {
        
        // Initialize managers
        PluginManager.getInstance().initialize(this);
        
        // Register listeners
        getServer().getPluginManager().registerEvents(new PlayerListener(), this);

        // Register commands
        ZaffCommand commands = new ZaffCommand();
        if (getCommand("zaff") != null) {
            getCommand("zaff").setExecutor(commands);
            getCommand("zaff").setTabCompleter(commands);
        } else {
            getLogger().severe("Command 'zaff' is missing from plugin.yml; cannot register executor.");
        }

        InvTestCommand invTest = new InvTestCommand(this);
        if (getCommand("invtest") != null) {
            getCommand("invtest").setExecutor(invTest);
            getCommand("invtest").setTabCompleter(invTest);
        } else {
            getLogger().severe("Command 'invtest' is missing from plugin.yml; cannot register executor.");
        }

        GetInvProfileCommand getInvProfile = new GetInvProfileCommand(this);
        if (getCommand("getinvprofile") != null) {
            getCommand("getinvprofile").setExecutor(getInvProfile);
            getCommand("getinvprofile").setTabCompleter(getInvProfile);
        } else {
            getLogger().severe("Command 'getinvprofile' is missing from plugin.yml; cannot register executor.");
        }

        ZtpCommand ztp = new ZtpCommand(this);
        if (getCommand("ztp") != null) {
            getCommand("ztp").setExecutor(ztp);
            getCommand("ztp").setTabCompleter(ztp);
        } else {
            getLogger().severe("Command 'ztp' is missing from plugin.yml; cannot register executor.");
        }
        
        getLogger().info("zaffchrimis has been enabled!");
    }

    @Override
    public void onDisable() {
        getLogger().info("zaffchrimis has been disabled!");
    }
    
}