package dev.thrasherop.zaffchrimis.commands;

import dev.thrasherop.zaffchrimis.config.Config;
import dev.thrasherop.zaffchrimis.inventories.InventoryProfileManager;
import dev.thrasherop.zaffchrimis.locations.DefaultLocations;
import dev.thrasherop.zaffchrimis.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Implements {@code /ztp}.
 *
 * <p><b>Purpose</b>: toggles an authorized user between two profiles/areas: {@code survival} and {@code creative}.</p>
 *
 * <p><b>Flow</b>:
 * <ul>
 *   <li>Determine current active profile (persisted in {@code inventories/<uuid>/state.json})</li>
 *   <li>Switch inventory profile to the other one (saving current state into the active profile)</li>
 *   <li>Teleport to the target profile's last location, or fall back to {@code default_locations.json}</li>
 * </ul>
 *
 * <p><b>Access</b>: only players listed in {@code config.json -> authorized_users_of_zaff}</p>
 */
public class ZtpCommand implements CommandExecutor, TabCompleter {

    private static final String PREFIX = "&7[&dztp&7] &r";
    private final JavaPlugin plugin;

    public ZtpCommand(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("This command can only be used by a player.");
            return true;
        }

        Player player = (Player) sender;
        if (!isAuthorized(player.getName())) {
            player.sendMessage(Utils.colorize(PREFIX + "&cYou are not authorized to use this command."));
            return true;
        }

        // Determine where we're going based on the persisted active profile.
        InventoryProfileManager.getInstance().getActiveProfilePersisted(player.getUniqueId())
                .whenComplete((active, ex) -> {
                    if (ex != null) {
                        runSync(() -> player.sendMessage(Utils.colorize(PREFIX + "&cFailed to determine current profile: &f" + ex.getMessage())));
                        return;
                    }

                    String from = (active == null ? "survival" : active.toLowerCase());
                    String to = from.equals("creative") ? "survival" : "creative";

                    // Decide teleport target:
                    // - If the target profile has a last_location, use it
                    // - Otherwise, use default_locations.json for that profile
                    InventoryProfileManager.getInstance().getLastLocationData(player.getUniqueId(), to)
                            .whenComplete((ld, ex2) -> {
                                if (ex2 != null) {
                                    runSync(() -> player.sendMessage(Utils.colorize(PREFIX + "&cFailed to read target profile location: &f" + ex2.getMessage())));
                                    return;
                                }

                                Location teleportTo = null;
                                if (ld != null) {
                                    teleportTo = InventoryProfileManager.getInstance().toBukkitLocation(ld);
                                }
                                if (teleportTo == null) {
                                    teleportTo = DefaultLocations.getInstance().getDefaultLocationForProfile(to);
                                }

                                Location finalTeleportTo = teleportTo;

                                runSync(() -> player.sendMessage(Utils.colorize(PREFIX + "&7Switching &f" + from + " &7-> &f" + to + "&7...")));

                                InventoryProfileManager.getInstance().switchToProfile(player, to, true, false)
                                        .whenComplete((ok, ex3) -> {
                                            if (ex3 != null) {
                                                runSync(() -> player.sendMessage(Utils.colorize(PREFIX + "&cSwitch failed: &f" + ex3.getMessage())));
                                                return;
                                            }
                                            if (!Boolean.TRUE.equals(ok)) {
                                                runSync(() -> player.sendMessage(Utils.colorize(PREFIX + "&cSwitch failed.")));
                                                return;
                                            }

                                            if (finalTeleportTo == null) {
                                                runSync(() -> player.sendMessage(Utils.colorize(PREFIX + "&eSwitched profiles, but no teleport location is configured/loaded.")));
                                                return;
                                            }

                                    // If we're crossing worlds, ensure map data exists in the destination world.
                                    World fromWorld = player.getWorld();
                                    World toWorld = finalTeleportTo.getWorld();

                                    if (toWorld != null && fromWorld != null && !fromWorld.getName().equals(toWorld.getName())) {
                                        Set<Integer> mapIds = collectMapIds(player);
                                        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                                            copyMapDataFiles(fromWorld, toWorld, mapIds);
                                            runSync(() -> {
                                                // Switch gamemode to match the target profile.
                                                player.setGameMode(to.equals("creative") ? GameMode.CREATIVE : GameMode.SURVIVAL);
                                                player.teleport(finalTeleportTo);
                                                player.sendMessage(Utils.colorize(PREFIX + "&aTeleported to &f" + to + "&a."));
                                            });
                                        });
                                    } else {
                                        runSync(() -> {
                                            // Switch gamemode to match the target profile.
                                            player.setGameMode(to.equals("creative") ? GameMode.CREATIVE : GameMode.SURVIVAL);
                                            player.teleport(finalTeleportTo);
                                            player.sendMessage(Utils.colorize(PREFIX + "&aTeleported to &f" + to + "&a."));
                                        });
                                    }
                                        });
                            });
                });

        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private boolean isAuthorized(String playerName) {
        for (String name : Config.getInstance().getAuthorizedUsersOfZaff()) {
            if (name != null && name.equalsIgnoreCase(playerName)) return true;
        }
        return false;
    }

    private void runSync(Runnable r) {
        if (Bukkit.isPrimaryThread()) {
            r.run();
            return;
        }
        Bukkit.getScheduler().runTask(plugin, r);
    }

    private Set<Integer> collectMapIds(Player player) {
        Set<Integer> ids = new HashSet<>();
        addMapIds(ids, player.getInventory().getContents());
        addMapIds(ids, player.getInventory().getExtraContents());
        addMapIds(ids, player.getEnderChest().getContents());
        return ids;
    }

    private void addMapIds(Set<Integer> ids, ItemStack[] items) {
        if (items == null) return;
        for (ItemStack it : items) {
            if (it == null) continue;
            if (it.getType() != Material.FILLED_MAP) continue;
            if (!(it.getItemMeta() instanceof MapMeta)) continue;
            MapMeta meta = (MapMeta) it.getItemMeta();
            MapView view = meta.getMapView();
            if (view == null) continue;
            ids.add(view.getId());
        }
    }

    /**
     * Copies map data files ({@code map_<id>.dat}) from one world folder to another if missing.
     *
     * <p>This is required on multi-world servers because map data is stored per-world on disk.</p>
     */
    private void copyMapDataFiles(World fromWorld, World toWorld, Set<Integer> mapIds) {
        if (mapIds == null || mapIds.isEmpty()) return;
        try {
            Path fromData = fromWorld.getWorldFolder().toPath().resolve("data");
            Path toData = toWorld.getWorldFolder().toPath().resolve("data");
            Files.createDirectories(toData);

            for (Integer id : mapIds) {
                if (id == null) continue;
                Path src = fromData.resolve("map_" + id + ".dat");
                Path dst = toData.resolve("map_" + id + ".dat");
                if (!Files.exists(src)) continue;
                if (Files.exists(dst)) continue; // don't overwrite existing map data
                try {
                    Files.copy(src, dst, StandardCopyOption.COPY_ATTRIBUTES);
                } catch (IOException ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }
}


