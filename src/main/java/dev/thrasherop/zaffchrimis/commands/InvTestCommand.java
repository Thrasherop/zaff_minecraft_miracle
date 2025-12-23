package dev.thrasherop.zaffchrimis.commands;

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
import java.util.concurrent.CompletableFuture;

/**
 * Implements {@code /invtest} (OP-only) which provides manual testing utilities for the inventory/profile system.
 *
 * <p><b>Purpose</b>: allow validating save/load/switch behavior without teleport/region logic.</p>
 *
 * <p><b>Access</b>: OP-only</p>
 *
 * <p><b>Outputs</b>: chat messages (success/failure). Disk IO runs async; inventory apply occurs on main thread.</p>
 */
public class InvTestCommand implements CommandExecutor, TabCompleter {

    private static final String PREFIX = "&7[&binvtest&7] &r";
    private final JavaPlugin plugin;

    public InvTestCommand(JavaPlugin plugin) {
        this.plugin = plugin;
    }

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
            case "save": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cMissing profile name."));
                    sendUsage(sender);
                    return true;
                }
                String profile = args[1];
                Player target = resolveTarget(sender, args, 2);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }

                sender.sendMessage(Utils.colorize(PREFIX + "&7Saving profile &f" + profile + "&7 for &f" + target.getName() + "&7..."));
                CompletableFuture<Void> fut = InventoryProfileManager.getInstance().saveProfile(target, profile);
                fut.whenComplete((v, ex) -> runSync(() -> {
                    if (ex != null) {
                        sender.sendMessage(Utils.colorize(PREFIX + "&cSave failed: &f" + ex.getMessage()));
                    } else {
                        sender.sendMessage(Utils.colorize(PREFIX + "&aSaved. &7(Also wrote history snapshot; keeps latest 50)"));
                    }
                }));
                return true;
            }
            case "load": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cMissing profile name."));
                    sendUsage(sender);
                    return true;
                }
                String profile = args[1];
                Player target = resolveTarget(sender, args, 2);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }

                sender.sendMessage(Utils.colorize(PREFIX + "&7Loading profile &f" + profile + "&7 for &f" + target.getName() + "&7..."));
                InventoryProfileManager.getInstance().loadProfile(target, profile, true)
                        .whenComplete((ok, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cLoad failed: &f" + ex.getMessage()));
                            } else if (Boolean.TRUE.equals(ok)) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&aLoaded. &7(If missing, created blank profile)"));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&eProfile did not exist and was not loaded."));
                            }
                        }));
                return true;
            }
            case "switch": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cUsage: /invtest switch <to> [player]"));
                    return true;
                }
                String to = args[1];
                Player target = resolveTarget(sender, args, 2);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }

                sender.sendMessage(Utils.colorize(PREFIX + "&7Switching &f" + target.getName() + "&7 -> &f" + to + "&7..."));
                InventoryProfileManager.getInstance().switchToProfile(target, to, true, false)
                        .whenComplete((ok, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cSwitch failed: &f" + ex.getMessage()));
                            } else if (Boolean.TRUE.equals(ok)) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&aSwitched. &7(Saved current active profile + loaded '" + to + "')"));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&eSwitch refused / failed. &7Try &f/invtest active " + target.getName()));
                            }
                        }));
                return true;
            }
            case "switchforce": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cUsage: /invtest switchforce <to> [player]"));
                    return true;
                }
                String to = args[1];
                Player target = resolveTarget(sender, args, 2);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }

                sender.sendMessage(Utils.colorize(PREFIX + "&eForce switching &f" + target.getName() + "&e -> &f" + to + "&e..."));
                InventoryProfileManager.getInstance().switchToProfile(target, to, true, true)
                        .whenComplete((ok, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cSwitch failed: &f" + ex.getMessage()));
                            } else if (Boolean.TRUE.equals(ok)) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&aSwitched. &7(Saved current active profile + loaded '" + to + "')"));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&eSwitch failed."));
                            }
                        }));
                return true;
            }
            case "swap": {
                if (args.length < 3) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cUsage: /invtest swap <from> <to> [player]"));
                    sender.sendMessage(Utils.colorize(PREFIX + "&7(Debug escape hatch; normally use &f/invtest switch <to>&7)"));
                    return true;
                }
                String from = args[1];
                String to = args[2];
                Player target = resolveTarget(sender, args, 3);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }

                sender.sendMessage(Utils.colorize(PREFIX + "&7Swapping &f" + target.getName() + "&7: &f" + from + " &7-> &f" + to + "&7..."));
                InventoryProfileManager.getInstance().swapProfiles(target, from, to, true, false)
                        .whenComplete((ok, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cSwap failed: &f" + ex.getMessage()));
                            } else if (Boolean.TRUE.equals(ok)) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&aSwapped. &7(Saved '" + from + "' + loaded '" + to + "')"));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&eSwap refused (active profile mismatch) or target missing."));
                                sender.sendMessage(Utils.colorize(PREFIX + "&7Check &f/invtest active " + target.getName() + " &7or use &f/invtest swapforce ..."));
                            }
                        }));
                return true;
            }
            case "swapforce": {
                if (args.length < 3) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cUsage: /invtest swapforce <from> <to> [player]"));
                    sender.sendMessage(Utils.colorize(PREFIX + "&7(Debug escape hatch; normally use &f/invtest switchforce <to>&7)"));
                    return true;
                }
                String from = args[1];
                String to = args[2];
                Player target = resolveTarget(sender, args, 3);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }

                sender.sendMessage(Utils.colorize(PREFIX + "&eForce swapping &f" + target.getName() + "&e: &f" + from + " &e-> &f" + to + "&e..."));
                InventoryProfileManager.getInstance().swapProfiles(target, from, to, true, true)
                        .whenComplete((ok, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cSwap failed: &f" + ex.getMessage()));
                            } else if (Boolean.TRUE.equals(ok)) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&aSwapped. &7(Saved '" + from + "' + loaded '" + to + "')"));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&eSwap did not run (target missing and createTargetIfMissing=false)."));
                            }
                        }));
                return true;
            }
            case "active": {
                Player target = resolveTarget(sender, args, 1);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }
                InventoryProfileManager.getInstance().getActiveProfilePersisted(target.getUniqueId())
                        .whenComplete((active, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cFailed to read active profile: &f" + ex.getMessage()));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&7Active profile for &f" + target.getName() + "&7: &f" + active));
                            }
                        }));
                return true;
            }
            case "setactive": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cUsage: /invtest setactive <profile> [player]"));
                    return true;
                }
                String profile = args[1];
                Player target = resolveTarget(sender, args, 2);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }
                InventoryProfileManager.getInstance().setActiveProfilePersisted(target.getUniqueId(), profile)
                        .whenComplete((v, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cFailed to set active profile: &f" + ex.getMessage()));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&aSet active profile for &f" + target.getName() + " &ato &f" + profile + "&a. (No inventory change)"));
                            }
                        }));
                return true;
            }
            case "listprofiles": {
                Player target = resolveTarget(sender, args, 1);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }
                List<String> profiles = InventoryProfileManager.getInstance().listProfiles(target.getUniqueId());
                if (profiles.isEmpty()) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&7No profiles found for &f" + target.getName() + "&7 yet."));
                } else {
                    sender.sendMessage(Utils.colorize(PREFIX + "&7Profiles for &f" + target.getName() + "&7: &f" + String.join("&7, &f", profiles)));
                }
                return true;
            }
            case "listhistory": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cUsage: /invtest listhistory <profile> [count] [player]"));
                    return true;
                }
                String profile = args[1];
                int count = 10;
                int playerArgIdx = 2;
                if (args.length >= 3) {
                    Integer maybe = tryParseInt(args[2]);
                    if (maybe != null) {
                        count = maybe;
                        playerArgIdx = 3;
                    }
                }
                Player target = resolveTarget(sender, args, playerArgIdx);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }
                List<String> history = InventoryProfileManager.getInstance().listHistory(target.getUniqueId(), profile, count);
                if (history.isEmpty()) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&7No history files found for profile &f" + profile + "&7."));
                } else {
                    sender.sendMessage(Utils.colorize(PREFIX + "&7History (" + Math.min(count, history.size()) + ") for &f" + profile + "&7: &f" + String.join("&7, &f", history)));
                }
                return true;
            }
            case "restore": {
                if (args.length < 2) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cUsage: /invtest restore <profile> [latest|filename] [player]"));
                    return true;
                }
                String profile = args[1];
                String snap = "latest";
                int playerArgIdx = 2;
                if (args.length >= 3) {
                    snap = args[2];
                    playerArgIdx = 3;
                }
                Player target = resolveTarget(sender, args, playerArgIdx);
                if (target == null) {
                    sender.sendMessage(Utils.colorize(PREFIX + "&cPlayer not found / not specified."));
                    return true;
                }

                sender.sendMessage(Utils.colorize(PREFIX + "&7Restoring profile &f" + profile + "&7 from history snapshot &f" + snap + "&7 for &f" + target.getName() + "&7..."));
                InventoryProfileManager.getInstance().restoreFromHistory(target, profile, snap)
                        .whenComplete((ok, ex) -> runSync(() -> {
                            if (ex != null) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&cRestore failed: &f" + ex.getMessage()));
                            } else if (Boolean.TRUE.equals(ok)) {
                                sender.sendMessage(Utils.colorize(PREFIX + "&aRestored. &7(Wrote profile file and applied it)"));
                            } else {
                                sender.sendMessage(Utils.colorize(PREFIX + "&eNo snapshot found / could not restore."));
                            }
                        }));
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
            return startsWith(args[0], List.of("save", "load", "switch", "switchforce", "swap", "swapforce", "active", "setactive", "listprofiles", "listhistory", "restore"));
        }

        if (args.length >= 2) {
            // Suggest a couple common profiles
            if (args[0].equalsIgnoreCase("save")
                    || args[0].equalsIgnoreCase("load")
                    || args[0].equalsIgnoreCase("setactive")
                    || args[0].equalsIgnoreCase("listhistory")) {
                return startsWith(args[1], List.of("survival", "creative", "default"));
            }
            if (args[0].equalsIgnoreCase("switch") || args[0].equalsIgnoreCase("switchforce")) {
                if (args.length == 2) return startsWith(args[1], List.of("survival", "creative", "default"));
            }
            if (args[0].equalsIgnoreCase("swap")) {
                if (args.length == 2) return startsWith(args[1], List.of("survival", "creative", "default"));
                if (args.length == 3) return startsWith(args[2], List.of("survival", "creative", "default"));
            }
            if (args[0].equalsIgnoreCase("swapforce")) {
                if (args.length == 2) return startsWith(args[1], List.of("survival", "creative", "default"));
                if (args.length == 3) return startsWith(args[2], List.of("survival", "creative", "default"));
            }
            if (args[0].equalsIgnoreCase("restore")) {
                if (args.length == 2) return startsWith(args[1], List.of("survival", "creative", "default"));
                if (args.length == 3) return startsWith(args[2], List.of("latest"));
            }
        }

        // Suggest online player names for the last argument positions
        if (args.length >= 2) {
            int idx = args.length - 1;
            String start = args[idx].toLowerCase();
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(start)) out.add(p.getName());
            }
            return out;
        }

        return Collections.emptyList();
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(Utils.colorize(PREFIX + "&7Usage:"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest save <profile> [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest load <profile> [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest switch <to> [player] &7(recommended)"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest switchforce <to> [player] &7(recommended)"));
        sender.sendMessage(Utils.colorize(PREFIX + "&7(Debug) &f/invtest swap <from> <to> [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&7(Debug) &f/invtest swapforce <from> <to> [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest active [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest setactive <profile> [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest listprofiles [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest listhistory <profile> [count] [player]"));
        sender.sendMessage(Utils.colorize(PREFIX + "&f/invtest restore <profile> [latest|filename] [player]"));
    }

    private Player resolveTarget(CommandSender sender, String[] args, int playerArgIndex) {
        if (args.length > playerArgIndex) {
            return Bukkit.getPlayerExact(args[playerArgIndex]);
        }
        if (sender instanceof Player) {
            return (Player) sender;
        }
        return null;
    }

    private void runSync(Runnable r) {
        if (Bukkit.isPrimaryThread()) {
            r.run();
            return;
        }
        Bukkit.getScheduler().runTask(plugin, r);
    }

    private List<String> startsWith(String prefix, List<String> values) {
        String p = (prefix == null) ? "" : prefix.toLowerCase();
        List<String> out = new ArrayList<>();
        for (String v : values) {
            if (v.startsWith(p)) out.add(v);
        }
        return out;
    }

    private Integer tryParseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return null;
        }
    }
}


