package dev.thrasherop.zaffchrimis.commands;

import dev.thrasherop.zaffchrimis.config.Config;
import dev.thrasherop.zaffchrimis.inventories.InventoryProfileManager;
import dev.thrasherop.zaffchrimis.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Implements {@code /getinvprofile}.
 *
 * <p><b>Purpose</b>: display the player's currently active inventory profile as persisted in
 * {@code inventories/<uuid>/state.json}.</p>
 *
 * <p><b>Access</b>:
 * <ul>
 *   <li>Players can query their own profile (no args).</li>
 *   <li>OPs can query other online players by name.</li>
 *   <li>Console must provide a player name.</li>
 * </ul>
 */
public class GetInvProfileCommand implements CommandExecutor, TabCompleter {

    private static final String PREFIX = "&7[&binv&7] &r";
    private final JavaPlugin plugin;

    public GetInvProfileCommand(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player target;

        // Access control: only "authorized_users_of_zaff" may use this command (console allowed).
        if (sender instanceof Player) {
            Player p = (Player) sender;
            boolean authorized = false;
            for (String name : Config.getInstance().getAuthorizedUsersOfZaff()) {
                if (name != null && name.equalsIgnoreCase(p.getName())) {
                    authorized = true;
                    break;
                }
            }
            if (!authorized) {
                sender.sendMessage(Utils.colorize(PREFIX + "&cYou are not authorized to use this command."));
                return true;
            }
        }

        if (args.length >= 1) {
            // Still require OP to query other players, in addition to being authorized above.
            if (!sender.isOp()) {
                sender.sendMessage(Utils.colorize(PREFIX + "&cYou must be a server operator to check other players."));
                return true;
            }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found (must be online)."));
                return true;
            }
        } else {
            if (!(sender instanceof Player)) {
                sender.sendMessage(Utils.colorize(PREFIX + "&cConsole usage: /getinvprofile <player>"));
                return true;
            }
            target = (Player) sender;
        }

        InventoryProfileManager.getInstance().getActiveProfilePersisted(target.getUniqueId())
                .whenComplete((active, ex) -> runSync(() -> {
                    if (ex != null) {
                        sender.sendMessage(Utils.colorize(PREFIX + "&cFailed to read active profile: &f" + ex.getMessage()));
                        return;
                    }
                    sender.sendMessage(Utils.colorize(PREFIX + "&7Active inventory profile for &f" + target.getName() + "&7: &f" + active));
                }));

        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.isOp()) {
            String start = args[0].toLowerCase();
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(start)) out.add(p.getName());
            }
            return out;
        }
        return Collections.emptyList();
    }

    private void runSync(Runnable r) {
        if (Bukkit.isPrimaryThread()) {
            r.run();
            return;
        }
        Bukkit.getScheduler().runTask(plugin, r);
    }
}


