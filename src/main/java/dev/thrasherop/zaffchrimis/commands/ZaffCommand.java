package dev.thrasherop.zaffchrimis.commands;

import dev.thrasherop.zaffchrimis.config.Config;
import dev.thrasherop.zaffchrimis.utils.Utils;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Implements the {@code /zaff} command.
 *
 * <p><b>Purpose</b>: manage the {@code authorized_users_of_zaff} list in {@code config.json}.</p>
 *
 * <p><b>Access</b>: OP-only</p>
 *
 * <p><b>Subcommands</b>:
 * <ul>
 *   <li>{@code /zaff add <player>}</li>
 *   <li>{@code /zaff remove <player>}</li>
 *   <li>{@code /zaff list}</li>
 * </ul>
 */
public class ZaffCommand implements CommandExecutor, TabCompleter {

    private static final String PREFIX = "&7[&czaff&7] &r";

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(Utils.colorize(PREFIX + "&cYou must be a server operator to use this command."));
            return true;
        }

        if (args.length < 1) {
            sendUsage(sender);
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "add": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cMissing player name."));
                    sendUsage(sender);
                    return true;
                }
                String player = args[1];
                boolean added = Config.getInstance().addAuthorizedUserOfZaff(player);
                if (added) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&aAdded &f" + player + " &ato authorized_users_of_zaff."));
                } else {
                    sender.sendMessage(Utils.colorize(PREFIX + "&e" + player + " &fis already authorized (or the name was invalid)."));
                }
                return true;
            }
            case "remove": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cMissing player name."));
                    sendUsage(sender);
                    return true;
                }
                String player = args[1];
                boolean removed = Config.getInstance().removeAuthorizedUserOfZaff(player);
                if (removed) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&aRemoved &f" + player + " &afrom authorized_users_of_zaff."));
                } else {
                    sender.sendMessage(Utils.colorize(PREFIX + "&e" + player + " &fwas not in authorized_users_of_zaff."));
                }
                return true;
            }
            case "list": {
                List<String> users = Config.getInstance().getAuthorizedUsersOfZaff();
                if (users.isEmpty()) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&7authorized_users_of_zaff is currently empty."));
                    return true;
                }
                sender.sendMessage(Utils.colorize(PREFIX + "&7authorized_users_of_zaff (" + users.size() + "): &f" + String.join("&7, &f", users)));
                return true;
            }
            default: {
                sendUsage(sender);
                return true;
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.isOp()) return Collections.emptyList();

        if (args.length == 1) {
            String start = args[0].toLowerCase();
            List<String> subs = List.of("add", "remove", "list");
            List<String> out = new ArrayList<>();
            for (String s : subs) {
                if (s.startsWith(start)) out.add(s);
            }
            return out;
        }

        // Suggest known authorized users for "remove"
        if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            String start = args[1].toLowerCase();
            List<String> out = new ArrayList<>();
            for (String u : Config.getInstance().getAuthorizedUsersOfZaff()) {
                if (u.toLowerCase().startsWith(start)) out.add(u);
            }
            return out;
        }

        return Collections.emptyList();
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(Utils.colorize(PREFIX + "&7Usage: &f/zaff add <player>&7, &f/zaff remove <player>&7, &f/zaff list"));
    }
}


