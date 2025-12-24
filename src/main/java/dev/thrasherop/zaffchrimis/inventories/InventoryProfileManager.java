package dev.thrasherop.zaffchrimis.inventories;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Inventory/profile persistence and switching system.
 *
 * <p><b>Purpose</b>: maintain multiple independent "inventory profiles" per player UUID (e.g. survival vs creative),
 * including inventory, armor, offhand, ender chest, XP, health/absorption, food/saturation, potion effects, and selected hotbar slot.</p>
 *
 * <p><b>Storage layout</b> (plugin data folder):
 * <ul>
 *   <li>{@code inventories/<uuid>/<profile>.json}: current snapshot for the profile</li>
 *   <li>{@code inventories/<uuid>/<profile>_history/<epochMillis>.json}: rolling history (latest 50)</li>
 *   <li>{@code inventories/<uuid>/state.json}: persisted active profile name (restart-safe)</li>
 * </ul>
 *
 * <p><b>Concurrency</b>:
 * <ul>
 *   <li>Per-player lock (UUID) prevents interleaving save/load/switch operations.</li>
 *   <li>Disk IO runs on a dedicated single-thread executor.</li>
 *   <li>Capturing and applying inventory state always happens on the server main thread.</li>
 * </ul>
 */
public class InventoryProfileManager {
    private static InventoryProfileManager instance;

    public static InventoryProfileManager getInstance() {
        if (instance == null) {
            instance = new InventoryProfileManager();
        }
        return instance;
    }

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final ConcurrentHashMap<UUID, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> activeProfiles = new ConcurrentHashMap<>();
    private final ExecutorService ioExecutor = Executors.newFixedThreadPool(1);

    private JavaPlugin plugin;
    private Path baseDir;

    private InventoryProfileManager() {
    }

    public void initialize(JavaPlugin plugin) {
        this.plugin = plugin;
        this.baseDir = plugin.getDataFolder().toPath().resolve("inventories");

        if (!plugin.getDataFolder().exists()) {
            boolean created = plugin.getDataFolder().mkdirs();
            if (!created) {
                plugin.getLogger().warning("Failed to create plugin data folder at: " + plugin.getDataFolder().getAbsolutePath());
            }
        }

        try {
            Files.createDirectories(baseDir);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to create inventories directory: " + e.getMessage());
        }
    }

    /**
     * Saves the player's current state into <uuid>/<profile>.json using an atomic write.
     * Snapshots are taken on the server thread; file IO occurs async.
     */
    public CompletableFuture<Void> saveProfile(Player player, String profileName) {
        ensureInitialized();
        UUID uuid = player.getUniqueId();
        String profile = normalizeProfileName(profileName);
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());

        // Capture snapshot on main thread, then write async.
        return captureOnMain(player).thenAcceptAsync(snapshot -> {
            lock.lock();
            try {
                if (snapshot == null) return;
                if (!player.isOnline()) return;
                Path file = profilePath(uuid, profile);
                writeJsonAtomic(file, snapshot);
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    /**
     * Loads <uuid>/<profile>.json and applies it to the player.
     * If missing and createIfMissing==true, creates a blank profile and applies it.
     */
    public CompletableFuture<Boolean> loadProfile(Player player, String profileName, boolean createIfMissing) {
        ensureInitialized();
        UUID uuid = player.getUniqueId();
        String profile = normalizeProfileName(profileName);
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());

        return CompletableFuture.supplyAsync(() -> {
            lock.lock();
            try {
                if (!player.isOnline()) return false;
                Path file = profilePath(uuid, profile);
                if (!Files.exists(file)) {
                    if (!createIfMissing) return false;
                    PlayerProfileData blank = createBlank();
                    writeJsonAtomic(file, blank);
                    // Apply blank on main thread
                    runSyncBlocking(() -> {
                        if (player.isOnline()) apply(player, blank);
                    });
                    setActiveProfilePersistedLocked(uuid, profile);
                    return true;
                }

                PlayerProfileData data = readJson(file);
                if (data == null) {
                    if (!createIfMissing) return false;
                    PlayerProfileData blank = createBlank();
                    writeJsonAtomic(file, blank);
                    runSyncBlocking(() -> {
                        if (player.isOnline()) apply(player, blank);
                    });
                    setActiveProfilePersistedLocked(uuid, profile);
                    return true;
                }

                runSyncBlocking(() -> {
                    if (player.isOnline()) {
                        apply(player, data);
                    }
                });
                setActiveProfilePersistedLocked(uuid, profile);
                return true;
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    /**
     * Saves the player's current state into {@code fromProfile}, then loads {@code toProfile}.
     * If {@code force} is false, this will refuse to overwrite {@code fromProfile} unless it matches
     * the persisted active profile in inventories/<uuid>/state.json (restart-safe).
     */
    public CompletableFuture<Boolean> swapProfiles(Player player, String fromProfile, String toProfile, boolean createTargetIfMissing, boolean force) {
        ensureInitialized();
        UUID uuid = player.getUniqueId();
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());
        String from = normalizeProfileName(fromProfile);
        String to = normalizeProfileName(toProfile);

        // Snapshot current state on main thread, then do the transactional swap async.
        return captureOnMainWithMapCarry(player).thenApplyAsync(result -> {
            lock.lock();
            try {
                if (result == null || result.data == null) return false;
                if (!player.isOnline()) return false;

                String persistedActive = getActiveProfilePersistedLocked(uuid);
                if (!force && persistedActive != null && !persistedActive.equalsIgnoreCase(from)) {
                    // Refuse to overwrite the wrong profile.
                    return false;
                }
                if (persistedActive == null) {
                    // First run / no state file yet; trust caller.
                    setActiveProfilePersistedLocked(uuid, from);
                }

                // Save current into "from"
                writeJsonAtomic(profilePath(uuid, from), result.data);

                // Load target and apply
                Path toFile = profilePath(uuid, to);
                PlayerProfileData target = Files.exists(toFile) ? readJson(toFile) : null;
                if (target == null) {
                    if (!createTargetIfMissing) return false;
                    target = createBlank();
                }

                // Carry over map items between profiles (so custom map art can travel).
                List<ItemStack> carryMaps = result.carryoverMaps;
                if (carryMaps != null && !carryMaps.isEmpty()) {
                    List<ItemStack> leftover = mergeMapCarryoverIntoProfile(target, carryMaps);
                    // Save the updated target profile (with merged maps) before applying.
                    writeJsonAtomic(toFile, target);
                    if (leftover != null && !leftover.isEmpty()) {
                        // If the destination has no space, skip transferring the remaining maps.
                    }
                } else {
                    // Ensure file exists if it was missing.
                    if (!Files.exists(toFile)) writeJsonAtomic(toFile, target);
                }

                PlayerProfileData finalTarget = target;
                runSyncBlocking(() -> {
                    if (player.isOnline()) {
                        apply(player, finalTarget);
                    }
                });
                setActiveProfilePersistedLocked(uuid, to);
                return true;
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    // Backwards-compatible overload (force=false)
    public CompletableFuture<Boolean> swapProfiles(Player player, String fromProfile, String toProfile, boolean createTargetIfMissing) {
        return swapProfiles(player, fromProfile, toProfile, createTargetIfMissing, false);
    }

    /**
     * Switches the player to {@code toProfile} by saving their current state into the *persisted*
     * active profile (inventories/<uuid>/state.json) and then loading {@code toProfile}.
     *
     * This is the "production-safe" API: callers don't need to pass a from-profile.
     */
    public CompletableFuture<Boolean> switchToProfile(Player player, String toProfile, boolean createTargetIfMissing, boolean force) {
        ensureInitialized();
        UUID uuid = player.getUniqueId();
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());
        String to = normalizeProfileName(toProfile);

        return captureOnMainWithMapCarry(player).thenApplyAsync(result -> {
            lock.lock();
            try {
                if (result == null || result.data == null) return false;
                if (!player.isOnline()) return false;

                String active = getActiveProfilePersistedLocked(uuid);
                if (active == null || active.isEmpty()) {
                    active = "default";
                    setActiveProfilePersistedLocked(uuid, active);
                }

                // If already in the target profile, just ensure the profile exists and mark active.
                if (active.equalsIgnoreCase(to)) {
                    Path toFile = profilePath(uuid, to);
                    if (!Files.exists(toFile)) {
                        writeJsonAtomic(toFile, result.data);
                    }
                    setActiveProfilePersistedLocked(uuid, to);
                    return true;
                }

                // Save current into active
                writeJsonAtomic(profilePath(uuid, active), result.data);

                // Load target and apply
                Path toFile = profilePath(uuid, to);
                PlayerProfileData target = Files.exists(toFile) ? readJson(toFile) : null;
                if (target == null) {
                    if (!createTargetIfMissing) return false;
                    target = createBlank();
                }

                // Carry over map items between profiles (so custom map art can travel).
                List<ItemStack> carryMaps = result.carryoverMaps;
                if (carryMaps != null && !carryMaps.isEmpty()) {
                    List<ItemStack> leftover = mergeMapCarryoverIntoProfile(target, carryMaps);
                    writeJsonAtomic(toFile, target);
                    if (leftover != null && !leftover.isEmpty()) {
                        // If the destination has no space, skip transferring the remaining maps.
                    }
                } else {
                    if (!Files.exists(toFile)) writeJsonAtomic(toFile, target);
                }

                PlayerProfileData finalTarget = target;
                runSyncBlocking(() -> {
                    if (player.isOnline()) apply(player, finalTarget);
                });
                setActiveProfilePersistedLocked(uuid, to);
                return true;
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    public CompletableFuture<Boolean> switchToProfile(Player player, String toProfile, boolean createTargetIfMissing) {
        return switchToProfile(player, toProfile, createTargetIfMissing, false);
    }

    /**
     * Returns the last profile this manager applied to the player (in-memory).
     * Defaults to "default" if unknown.
     */
    public String getActiveProfile(UUID uuid) {
        if (uuid == null) return "default";
        return activeProfiles.getOrDefault(uuid, "default");
    }

    public void setActiveProfile(UUID uuid, String profileName) {
        if (uuid == null) return;
        activeProfiles.put(uuid, normalizeProfileName(profileName));
    }

    public CompletableFuture<String> getActiveProfilePersisted(UUID uuid) {
        ensureInitialized();
        if (uuid == null) return CompletableFuture.completedFuture("default");
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());
        return CompletableFuture.supplyAsync(() -> {
            lock.lock();
            try {
                String p = getActiveProfilePersistedLocked(uuid);
                return (p == null) ? "default" : p;
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    public CompletableFuture<Void> setActiveProfilePersisted(UUID uuid, String profileName) {
        ensureInitialized();
        if (uuid == null) return CompletableFuture.completedFuture(null);
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());
        String p = normalizeProfileName(profileName);
        return CompletableFuture.runAsync(() -> {
            lock.lock();
            try {
                setActiveProfilePersistedLocked(uuid, p);
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    public CompletableFuture<Boolean> restoreFromHistory(Player player, String profileName, String snapshotNameOrLatest) {
        ensureInitialized();
        UUID uuid = player.getUniqueId();
        String profile = normalizeProfileName(profileName);
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());

        return CompletableFuture.supplyAsync(() -> {
            lock.lock();
            try {
                if (!player.isOnline()) return false;

                Path historyDir = baseDir.resolve(uuid.toString()).resolve(profile + "_history");
                if (!Files.isDirectory(historyDir)) return false;

                Path snapshotFile = resolveHistorySnapshot(historyDir, snapshotNameOrLatest);
                if (snapshotFile == null || !Files.exists(snapshotFile)) return false;

                PlayerProfileData data = readJson(snapshotFile);
                if (data == null) return false;

                // Write back to the main profile file, then apply
                Path profileFile = profilePath(uuid, profile);
                writeJsonAtomic(profileFile, data);

                runSyncBlocking(() -> {
                    if (player.isOnline()) {
                        apply(player, data);
                    }
                });
                setActiveProfilePersistedLocked(uuid, profile);

                return true;
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    private Path resolveHistorySnapshot(Path historyDir, String snapshotNameOrLatest) {
        String s = snapshotNameOrLatest == null ? "" : snapshotNameOrLatest.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("latest")) {
            List<Path> files = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(historyDir, "*.json")) {
                for (Path p : ds) files.add(p);
            } catch (IOException ignored) {
                return null;
            }
            if (files.isEmpty()) return null;
            files.sort((a, b) -> {
                long at = parseEpochFromFilename(a.getFileName().toString());
                long bt = parseEpochFromFilename(b.getFileName().toString());
                return Long.compare(bt, at); // newest first
            });
            return files.get(0);
        }

        // Allow "1700000000000" or "1700000000000.json"
        if (!s.endsWith(".json")) s = s + ".json";
        return historyDir.resolve(s);
    }

    /**
     * Reads the profile JSON for a UUID/profile and returns its stored last location, if any.
     *
     * <p><b>Returns</b>: {@code null} if the profile file does not exist, is invalid, or has no location.</p>
     */
    public CompletableFuture<PlayerProfileData.LocationData> getLastLocationData(UUID uuid, String profileName) {
        ensureInitialized();
        if (uuid == null) return CompletableFuture.completedFuture(null);
        String profile = normalizeProfileName(profileName);
        ReentrantLock lock = locks.computeIfAbsent(uuid, k -> new ReentrantLock());

        return CompletableFuture.supplyAsync(() -> {
            lock.lock();
            try {
                Path file = profilePath(uuid, profile);
                if (!Files.exists(file)) return null;
                PlayerProfileData data = readJson(file);
                if (data == null) return null;
                return data.last_location;
            } finally {
                lock.unlock();
            }
        }, ioExecutor);
    }

    public List<String> listProfiles(UUID uuid) {
        ensureInitialized();
        if (uuid == null) return List.of();

        Path dir = baseDir.resolve(uuid.toString());
        if (!Files.isDirectory(dir)) return List.of();

        List<String> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                if (!name.endsWith(".json")) continue;
                if (name.equalsIgnoreCase("state.json")) continue;
                if (name.endsWith(".bak.json")) continue;
                if (name.endsWith(".tmp.json")) continue;
                // Remove ".json"
                out.add(name.substring(0, name.length() - 5));
            }
        } catch (IOException ignored) {
            return List.of();
        }

        out.sort(String::compareToIgnoreCase);
        return out;
    }

    public List<String> listHistory(UUID uuid, String profileName, int limit) {
        ensureInitialized();
        if (uuid == null) return List.of();

        String profile = normalizeProfileName(profileName);
        Path historyDir = baseDir.resolve(uuid.toString()).resolve(profile + "_history");
        if (!Files.isDirectory(historyDir)) return List.of();

        int max = (limit <= 0) ? 50 : Math.min(limit, 200);
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(historyDir, "*.json")) {
            for (Path p : ds) files.add(p);
        } catch (IOException ignored) {
            return List.of();
        }

        files.sort((a, b) -> {
            long at = parseEpochFromFilename(a.getFileName().toString());
            long bt = parseEpochFromFilename(b.getFileName().toString());
            return Long.compare(bt, at); // newest first
        });

        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(max, files.size()); i++) {
            out.add(files.get(i).getFileName().toString());
        }
        return out;
    }

    private PlayerProfileData capture(Player player) {
        PlayerProfileData data = new PlayerProfileData();
        data.saved_at_epoch_ms = Instant.now().toEpochMilli();

        // Track last known location while this profile is active.
        data.last_location = toLocationData(player.getLocation());

        ItemStack[] contents = player.getInventory().getContents();
        ItemStack[] armor = player.getInventory().getArmorContents();
        ItemStack[] offhand = player.getInventory().getExtraContents(); // typically includes offhand (len 1)
        ItemStack[] ender = player.getEnderChest().getContents();

        data.inventory_base64 = InventorySerialization.itemStacksToBase64(contents);
        data.armor_base64 = InventorySerialization.itemStacksToBase64(armor);
        data.offhand_base64 = InventorySerialization.itemStacksToBase64(offhand);
        data.enderchest_base64 = InventorySerialization.itemStacksToBase64(ender);
        data.held_hotbar_slot = player.getInventory().getHeldItemSlot();

        data.xp_level = player.getLevel();
        data.xp_total = player.getTotalExperience();
        data.xp_progress = player.getExp();

        data.health = player.getHealth();
        data.absorption = player.getAbsorptionAmount();

        data.food_level = player.getFoodLevel();
        data.saturation = player.getSaturation();

        Collection<PotionEffect> effects = player.getActivePotionEffects();
        data.potion_effects = new ArrayList<>();
        for (PotionEffect e : effects) {
            PlayerProfileData.PotionEffectData ped = new PlayerProfileData.PotionEffectData();
            PotionEffectType type = e.getType();
            NamespacedKey key = type.getKey();
            ped.type = (key != null ? key.toString() : "");
            ped.duration = e.getDuration();
            ped.amplifier = e.getAmplifier();
            ped.ambient = e.isAmbient();
            ped.particles = e.hasParticles();
            ped.icon = e.hasIcon();
            data.potion_effects.add(ped);
        }

        return data;
    }

    private static class CaptureWithMaps {
        public final PlayerProfileData data;
        public final List<ItemStack> carryoverMaps;

        private CaptureWithMaps(PlayerProfileData data, List<ItemStack> carryoverMaps) {
            this.data = data;
            this.carryoverMaps = carryoverMaps;
        }
    }

    /**
     * Captures player state on the main thread, but strips map items from the saved profile data and returns them
     * as a carryover list to be merged into the destination profile.
     *
     * <p>This allows custom map artwork created in one profile/world to be taken back to the other.</p>
     */
    private CaptureWithMaps captureWithMapCarry(Player player) {
        PlayerProfileData data = new PlayerProfileData();
        data.saved_at_epoch_ms = Instant.now().toEpochMilli();
        data.last_location = toLocationData(player.getLocation());

        ItemStack[] contents = cloneOrEmpty(player.getInventory().getContents());
        ItemStack[] armor = cloneOrEmpty(player.getInventory().getArmorContents());
        ItemStack[] offhand = cloneOrEmpty(player.getInventory().getExtraContents());
        ItemStack[] ender = cloneOrEmpty(player.getEnderChest().getContents());

        List<ItemStack> maps = new ArrayList<>();
        // IMPORTANT: do NOT strip maps out of the saved profile (we want creative to keep copies).
        // We only *copy* map items into the target profile during switching.
        collectMaps(contents, maps);
        collectMaps(offhand, maps);
        collectMaps(ender, maps);

        data.inventory_base64 = InventorySerialization.itemStacksToBase64(contents);
        data.armor_base64 = InventorySerialization.itemStacksToBase64(armor);
        data.offhand_base64 = InventorySerialization.itemStacksToBase64(offhand);
        data.enderchest_base64 = InventorySerialization.itemStacksToBase64(ender);
        data.held_hotbar_slot = player.getInventory().getHeldItemSlot();

        data.xp_level = player.getLevel();
        data.xp_total = player.getTotalExperience();
        data.xp_progress = player.getExp();

        data.health = player.getHealth();
        data.absorption = player.getAbsorptionAmount();

        data.food_level = player.getFoodLevel();
        data.saturation = player.getSaturation();

        Collection<PotionEffect> effects = player.getActivePotionEffects();
        data.potion_effects = new ArrayList<>();
        for (PotionEffect e : effects) {
            PlayerProfileData.PotionEffectData ped = new PlayerProfileData.PotionEffectData();
            PotionEffectType type = e.getType();
            NamespacedKey key = type.getKey();
            ped.type = (key != null ? key.toString() : "");
            ped.duration = e.getDuration();
            ped.amplifier = e.getAmplifier();
            ped.ambient = e.isAmbient();
            ped.particles = e.hasParticles();
            ped.icon = e.hasIcon();
            data.potion_effects.add(ped);
        }

        return new CaptureWithMaps(data, maps);
    }

    private CompletableFuture<CaptureWithMaps> captureOnMainWithMapCarry(Player player) {
        if (Bukkit.isPrimaryThread()) {
            return CompletableFuture.completedFuture(player.isOnline() ? captureWithMapCarry(player) : null);
        }
        CompletableFuture<CaptureWithMaps> cf = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                cf.complete(null);
                return;
            }
            cf.complete(captureWithMapCarry(player));
        });
        return cf;
    }

    private static ItemStack[] cloneOrEmpty(ItemStack[] arr) {
        if (arr == null) return new ItemStack[0];
        return arr.clone();
    }

    private static void collectMaps(ItemStack[] items, List<ItemStack> out) {
        if (items == null) return;
        for (int i = 0; i < items.length; i++) {
            ItemStack it = items[i];
            if (isMapItem(it)) {
                out.add(it.clone());
            }
        }
    }

    private static boolean isMapItem(ItemStack it) {
        if (it == null) return false;
        Material t = it.getType();
        // Custom artwork is on filled maps; only carry these.
        return t == Material.FILLED_MAP;
    }

    /**
     * Merges carried map items into the target profile (inventory -> offhand -> ender chest).
     *
     * <p><b>Returns</b>: leftover map items that could not fit anywhere (may be empty).</p>
     */
    private List<ItemStack> mergeMapCarryoverIntoProfile(PlayerProfileData target, List<ItemStack> carry) {
        if (carry == null || carry.isEmpty()) return List.of();

        // Dedupe by map ID so repeated switching doesn't create infinite duplicates.
        List<ItemStack> remaining = new ArrayList<>();

        // Inventory first
        ItemStack[] inv = InventorySerialization.itemStacksFromBase64(target.inventory_base64);
        if (inv.length == 0) inv = new ItemStack[41];
        // Offhand / ender are read below; build an "already have" set now.
        ItemStack[] off = InventorySerialization.itemStacksFromBase64(target.offhand_base64);
        if (off.length == 0) off = new ItemStack[1];
        ItemStack[] ender = InventorySerialization.itemStacksFromBase64(target.enderchest_base64);
        if (ender.length == 0) ender = new ItemStack[27];

        Set<Integer> existingMapIds = new HashSet<>();
        collectExistingMapIds(existingMapIds, inv);
        collectExistingMapIds(existingMapIds, off);
        collectExistingMapIds(existingMapIds, ender);

        for (ItemStack it : carry) {
            Integer id = getMapId(it);
            if (id == null) continue;
            if (existingMapIds.contains(id)) continue;
            existingMapIds.add(id);
            remaining.add(it);
        }

        remaining = fillIntoFirstEmpty(inv, remaining);
        target.inventory_base64 = InventorySerialization.itemStacksToBase64(inv);

        // Offhand next (if it's a single-slot array)
        if (!remaining.isEmpty()) {
            if (off.length >= 1 && (off[0] == null || off[0].getType() == Material.AIR)) {
                off[0] = remaining.remove(0);
            }
            target.offhand_base64 = InventorySerialization.itemStacksToBase64(off);
        }

        // Ender chest last (still "with the player" but profiled)
        if (!remaining.isEmpty()) {
            remaining = fillIntoFirstEmpty(ender, remaining);
            target.enderchest_base64 = InventorySerialization.itemStacksToBase64(ender);
        }

        return remaining;
    }

    private void collectExistingMapIds(Set<Integer> ids, ItemStack[] items) {
        if (items == null) return;
        for (ItemStack it : items) {
            Integer id = getMapId(it);
            if (id != null) ids.add(id);
        }
    }

    private Integer getMapId(ItemStack it) {
        if (it == null) return null;
        if (it.getType() != Material.FILLED_MAP) return null;
        if (!(it.getItemMeta() instanceof org.bukkit.inventory.meta.MapMeta)) return null;
        org.bukkit.inventory.meta.MapMeta meta = (org.bukkit.inventory.meta.MapMeta) it.getItemMeta();
        org.bukkit.map.MapView view = meta.getMapView();
        if (view == null) return null;
        return view.getId();
    }

    private List<ItemStack> fillIntoFirstEmpty(ItemStack[] slots, List<ItemStack> items) {
        if (items.isEmpty()) return items;
        List<ItemStack> remaining = new ArrayList<>(items);

        for (int i = 0; i < slots.length && !remaining.isEmpty(); i++) {
            ItemStack cur = slots[i];
            if (cur == null || cur.getType() == Material.AIR) {
                slots[i] = remaining.remove(0);
            }
        }

        return remaining;
    }


    private void apply(Player player, PlayerProfileData data) {
        // Inventories
        ItemStack[] inv = InventorySerialization.itemStacksFromBase64(data.inventory_base64);
        ItemStack[] armor = InventorySerialization.itemStacksFromBase64(data.armor_base64);
        ItemStack[] offhand = InventorySerialization.itemStacksFromBase64(data.offhand_base64);
        ItemStack[] ender = InventorySerialization.itemStacksFromBase64(data.enderchest_base64);

        player.getInventory().setContents(fit(player.getInventory().getSize(), inv));
        player.getInventory().setArmorContents(fit(4, armor));
        player.getInventory().setExtraContents(fit(1, offhand));
        player.getEnderChest().setContents(fit(player.getEnderChest().getSize(), ender));
        player.getInventory().setHeldItemSlot(clampSlot(data.held_hotbar_slot));

        // XP
        player.setLevel(data.xp_level);
        player.setExp(clamp01(data.xp_progress));
        player.setTotalExperience(Math.max(0, data.xp_total));

        // Health/absorption
        double maxHealth = player.getMaxHealth();
        double health = Math.max(0.0, Math.min(data.health, maxHealth));
        player.setHealth(health);
        player.setAbsorptionAmount(Math.max(0.0, data.absorption));

        // Food
        player.setFoodLevel(Math.max(0, Math.min(20, data.food_level)));
        player.setSaturation(Math.max(0.0f, data.saturation));

        // Potion effects
        for (PotionEffect existing : player.getActivePotionEffects()) {
            player.removePotionEffect(existing.getType());
        }
        if (data.potion_effects != null) {
            for (PlayerProfileData.PotionEffectData ped : data.potion_effects) {
                PotionEffectType type = null;
                if (ped.type != null && !ped.type.isEmpty()) {
                    type = PotionEffectType.getByKey(NamespacedKey.fromString(ped.type));
                }
                if (type == null) continue;
                PotionEffect effect = new PotionEffect(
                        type,
                        Math.max(0, ped.duration),
                        Math.max(0, ped.amplifier),
                        ped.ambient,
                        ped.particles,
                        ped.icon
                );
                player.addPotionEffect(effect);
            }
        }

        player.updateInventory();
    }

    /**
     * Converts stored {@link PlayerProfileData.LocationData} into a Bukkit {@link Location}.
     *
     * <p><b>Returns</b>: {@code null} if world is missing/unloaded or data is null.</p>
     */
    public Location toBukkitLocation(PlayerProfileData.LocationData data) {
        ensureInitialized();
        if (data == null) return null;
        if (data.world == null || data.world.isEmpty()) return null;
        World w = Bukkit.getWorld(data.world);
        if (w == null) return null;
        return new Location(w, data.x, data.y, data.z, data.yaw, data.pitch);
    }

    private PlayerProfileData.LocationData toLocationData(Location loc) {
        if (loc == null || loc.getWorld() == null) return null;
        PlayerProfileData.LocationData out = new PlayerProfileData.LocationData();
        out.world = loc.getWorld().getName();
        out.x = loc.getX();
        out.y = loc.getY();
        out.z = loc.getZ();
        out.yaw = loc.getYaw();
        out.pitch = loc.getPitch();
        return out;
    }

    private PlayerProfileData createBlank() {
        PlayerProfileData blank = new PlayerProfileData();
        blank.saved_at_epoch_ms = Instant.now().toEpochMilli();
        // Leave base64 fields empty => treated as empty arrays
        blank.xp_level = 0;
        blank.xp_total = 0;
        blank.xp_progress = 0.0f;
        blank.health = 20.0;
        blank.absorption = 0.0;
        blank.food_level = 20;
        blank.saturation = 5.0f;
        blank.potion_effects = new ArrayList<>();
        return blank;
    }

    private void writeJsonAtomic(Path file, PlayerProfileData data) {
        try {
            Files.createDirectories(file.getParent());
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to create profile directory: " + e.getMessage());
            return;
        }

        String json = gson.toJson(data);

        // Write the "current" profile file
        writeStringAtomic(file, json);

        // Also keep a rolling history (last 50) per profile
        writeHistorySnapshot(file, json);
    }

    private void writeStringAtomic(Path file, String contents) {
        Path tmp = file.resolveSibling(file.getFileName().toString() + ".tmp");

        try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            writer.write(contents);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to write tmp file: " + tmp + " error=" + e.getMessage());
            return;
        }

        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                plugin.getLogger().severe("Failed to move file into place: " + file + " error=" + ex.getMessage());
            }
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to move file into place: " + file + " error=" + e.getMessage());
        }
    }

    private void writeHistorySnapshot(Path profileFile, String json) {
        // profileFile is like: <base>/<uuid>/<profile>.json
        String filename = profileFile.getFileName().toString();
        String profileBase = filename.endsWith(".json") ? filename.substring(0, filename.length() - 5) : filename;
        Path historyDir = profileFile.getParent().resolve(profileBase + "_history");

        try {
            Files.createDirectories(historyDir);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to create profile history directory: " + historyDir + " error=" + e.getMessage());
            return;
        }

        // Use epoch millis so lexical sort == chronological sort.
        String stamp = String.valueOf(Instant.now().toEpochMilli());
        Path snapshotFile = historyDir.resolve(stamp + ".json");
        writeStringAtomic(snapshotFile, json);

        cleanupHistory(historyDir, 50);
    }

    private void cleanupHistory(Path historyDir, int keepLatest) {
        if (keepLatest <= 0) return;

        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(historyDir, "*.json")) {
            for (Path p : ds) {
                files.add(p);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to scan history directory for cleanup: " + historyDir + " error=" + e.getMessage());
            return;
        }

        if (files.size() <= keepLatest) return;

        files.sort((a, b) -> {
            long at = parseEpochFromFilename(a.getFileName().toString());
            long bt = parseEpochFromFilename(b.getFileName().toString());
            return Long.compare(bt, at); // newest first
        });

        for (int i = keepLatest; i < files.size(); i++) {
            try {
                Files.deleteIfExists(files.get(i));
            } catch (IOException ignored) {
            }
        }
    }

    private long parseEpochFromFilename(String name) {
        // "1700000000000.json" -> 1700000000000
        try {
            int dot = name.indexOf('.');
            String base = (dot >= 0) ? name.substring(0, dot) : name;
            return Long.parseLong(base);
        } catch (Exception e) {
            return 0L;
        }
    }

    private PlayerProfileData readJson(Path file) {
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            PlayerProfileData data = gson.fromJson(reader, PlayerProfileData.class);
            if (data == null) return null;
            if (data.potion_effects == null) data.potion_effects = new ArrayList<>();
            return data;
        } catch (JsonSyntaxException e) {
            plugin.getLogger().warning("Invalid JSON in profile file: " + file + " error=" + e.getMessage());
            backupBadProfile(file);
            return null;
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to read profile file: " + file + " error=" + e.getMessage());
            return null;
        }
    }

    private void backupBadProfile(Path file) {
        try {
            Path backup = file.resolveSibling(file.getFileName().toString() + ".bak");
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }

    private Path profilePath(UUID uuid, String profile) {
        return baseDir.resolve(uuid.toString()).resolve(profile + ".json");
    }

    private Path statePath(UUID uuid) {
        return baseDir.resolve(uuid.toString()).resolve("state.json");
    }

    private String getActiveProfilePersistedLocked(UUID uuid) {
        String cached = activeProfiles.get(uuid);
        if (cached != null && !cached.isEmpty()) return cached;

        PlayerStateData state = readState(uuid);
        if (state == null) return null;

        String p = normalizeProfileName(state.active_profile);
        activeProfiles.put(uuid, p);
        return p;
    }

    private void setActiveProfilePersistedLocked(UUID uuid, String profile) {
        String p = normalizeProfileName(profile);
        activeProfiles.put(uuid, p);
        PlayerStateData state = new PlayerStateData();
        state.active_profile = p;
        state.updated_at_epoch_ms = Instant.now().toEpochMilli();
        writeState(uuid, state);
    }

    private PlayerStateData readState(UUID uuid) {
        Path file = statePath(uuid);
        if (!Files.exists(file)) return null;

        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            PlayerStateData state = gson.fromJson(reader, PlayerStateData.class);
            if (state == null) return null;
            if (state.active_profile == null) state.active_profile = "default";
            return state;
        } catch (JsonSyntaxException e) {
            plugin.getLogger().warning("Invalid JSON in state file: " + file + " error=" + e.getMessage());
            backupBadState(file);
            return null;
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to read state file: " + file + " error=" + e.getMessage());
            return null;
        }
    }

    private void writeState(UUID uuid, PlayerStateData state) {
        Path file = statePath(uuid);
        try {
            Files.createDirectories(file.getParent());
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to create state directory: " + e.getMessage());
            return;
        }
        String json = gson.toJson(state);
        writeStringAtomic(file, json);
    }

    private void backupBadState(Path file) {
        try {
            Path backup = file.resolveSibling(file.getFileName().toString() + ".bak");
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }

    private String normalizeProfileName(String profileName) {
        String p = (profileName == null ? "" : profileName.trim());
        if (p.isEmpty()) return "default";
        p = p.toLowerCase();
        // Keep it filesystem-safe
        return p.replaceAll("[^a-z0-9_-]", "_");
    }

    private CompletableFuture<PlayerProfileData> captureOnMain(Player player) {
        if (Bukkit.isPrimaryThread()) {
            return CompletableFuture.completedFuture(player.isOnline() ? capture(player) : null);
        }
        CompletableFuture<PlayerProfileData> cf = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                cf.complete(null);
                return;
            }
            cf.complete(capture(player));
        });
        return cf;
    }

    private void runSyncBlocking(Runnable r) {
        if (Bukkit.isPrimaryThread()) {
            r.run();
            return;
        }
        CompletableFuture<Void> cf = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                r.run();
            } finally {
                cf.complete(null);
            }
        });
        cf.join();
    }

    private void ensureInitialized() {
        if (plugin == null || baseDir == null) {
            throw new IllegalStateException("InventoryProfileManager not initialized yet. Call InventoryProfileManager.getInstance().initialize(plugin) during onEnable().");
        }
    }

    private static float clamp01(float v) {
        if (v < 0.0f) return 0.0f;
        if (v > 1.0f) return 1.0f;
        return v;
    }

    private static int clampSlot(int slot) {
        if (slot < 0) return 0;
        if (slot > 8) return 8;
        return slot;
    }

    private static ItemStack[] fit(int size, ItemStack[] in) {
        if (size <= 0) return new ItemStack[0];
        ItemStack[] out = new ItemStack[size];
        if (in == null) return out;
        System.arraycopy(in, 0, out, 0, Math.min(in.length, size));
        return out;
    }

    private static class PlayerStateData {
        public String active_profile = "default";
        public long updated_at_epoch_ms = 0L;
    }
}


