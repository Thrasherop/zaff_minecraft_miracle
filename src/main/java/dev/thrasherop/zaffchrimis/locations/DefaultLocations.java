package dev.thrasherop.zaffchrimis.locations;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import dev.thrasherop.zaffchrimis.inventories.InventoryProfileManager;
import dev.thrasherop.zaffchrimis.inventories.PlayerProfileData;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Singleton backing {@code default_locations.json} in the plugin data folder.
 *
 * <p><b>Purpose</b>: provide fallback teleport locations for each profile when a player has no
 * last-known location recorded in their profile file.</p>
 *
 * <p><b>Storage</b>: {@code plugins/zaffchrimis/default_locations.json}</p>
 *
 * <p><b>Fields</b>:
 * <ul>
 *   <li>{@code survival}: location</li>
 *   <li>{@code creative}: location</li>
 * </ul>
 */
public class DefaultLocations {
    private static DefaultLocations instance;

    public static DefaultLocations getInstance() {
        if (instance == null) {
            instance = new DefaultLocations();
        }
        return instance;
    }

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private JavaPlugin plugin;
    private Path path;

    private Data data = new Data();

    private DefaultLocations() {
    }

    /**
     * Initializes and loads (or creates) {@code default_locations.json}.
     */
    public void initialize(JavaPlugin plugin) {
        this.plugin = plugin;
        this.path = plugin.getDataFolder().toPath().resolve("default_locations.json");

        if (!plugin.getDataFolder().exists()) {
            boolean created = plugin.getDataFolder().mkdirs();
            if (!created) {
                plugin.getLogger().warning("Failed to create plugin data folder at: " + plugin.getDataFolder().getAbsolutePath());
            }
        }

        if (!Files.exists(path)) {
            plugin.getLogger().info("default_locations.json not found; creating default file at: " + path.toAbsolutePath());
            this.data = new Data();
            save();
            return;
        }

        load();
    }

    /**
     * Returns the default location for a profile name (typically {@code survival} or {@code creative}).
     *
     * <p><b>Returns</b>: Bukkit {@link Location} or {@code null} if world is not loaded.</p>
     */
    public Location getDefaultLocationForProfile(String profileName) {
        ensureInitialized();
        String p = normalize(profileName);
        PlayerProfileData.LocationData ld = null;
        if (p.equals("creative")) ld = data.creative;
        else ld = data.survival; // default

        return InventoryProfileManager.getInstance().toBukkitLocation(ld);
    }

    public void save() {
        ensureInitialized();
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            gson.toJson(this.data, writer);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save default_locations.json: " + e.getMessage());
        }
    }

    private void load() {
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            Data loaded = gson.fromJson(reader, Data.class);
            if (loaded == null) loaded = new Data();
            if (loaded.survival == null) loaded.survival = new PlayerProfileData.LocationData();
            if (loaded.creative == null) loaded.creative = new PlayerProfileData.LocationData();
            this.data = loaded;
        } catch (JsonSyntaxException e) {
            plugin.getLogger().warning("default_locations.json is invalid JSON; backing it up and recreating a fresh one. Error: " + e.getMessage());
            backupAndReset();
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to load default_locations.json: " + e.getMessage());
        }
    }

    private void backupAndReset() {
        try {
            Path backupPath = path.resolveSibling("default_locations.json.bak");
            Files.copy(path, backupPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
        this.data = new Data();
        save();
    }

    private void ensureInitialized() {
        if (plugin == null || path == null) {
            throw new IllegalStateException("DefaultLocations not initialized yet. Call DefaultLocations.getInstance().initialize(plugin) during onEnable().");
        }
    }

    private String normalize(String profileName) {
        String p = (profileName == null ? "" : profileName.trim().toLowerCase());
        if (p.isEmpty()) return "survival";
        return p;
    }

    private static class Data {
        public PlayerProfileData.LocationData survival = new PlayerProfileData.LocationData();
        public PlayerProfileData.LocationData creative = new PlayerProfileData.LocationData();
    }
}


