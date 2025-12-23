package dev.thrasherop.zaffchrimis.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Plugin configuration singleton backed by {@code config.json} inside the plugin data folder.
 *
 * <p><b>Storage</b>: {@code plugins/zaffchrimis/config.json}</p>
 *
 * <p><b>Responsibilities</b>:
 * <ul>
 *   <li>Load config on startup (create default file if missing)</li>
 *   <li>Save updates back to disk</li>
 *   <li>Expose strongly-typed accessors for config fields</li>
 * </ul>
 *
 * <p><b>Current fields</b>:
 * <ul>
 *   <li>{@code authorized_users_of_zaff}: string array of usernames</li>
 * </ul>
 */
public class Config {
    private static Config instance;

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private JavaPlugin plugin;
    private Path configPath;

    private ConfigData data = new ConfigData();

    public static Config getInstance() {
        if (instance == null) {
            instance = new Config();
        }
        return instance;
    }

    private Config() {
    }

    /**
     * Initializes this config instance.
     *
     * <p><b>Inputs</b>: the plugin instance (used for data folder path + logging)</p>
     * <p><b>Side effects</b>: creates the plugin data folder and {@code config.json} if missing</p>
     */
    public void initialize(JavaPlugin plugin) {
        this.plugin = plugin;
        this.configPath = plugin.getDataFolder().toPath().resolve("config.json");

        // Ensure plugin folder exists
        if (!plugin.getDataFolder().exists()) {
            boolean created = plugin.getDataFolder().mkdirs();
            if (!created) {
                plugin.getLogger().warning("Failed to create plugin data folder at: " + plugin.getDataFolder().getAbsolutePath());
            }
        }

        // Create file if missing
        if (!Files.exists(configPath)) {
            plugin.getLogger().info("config.json not found; creating default config at: " + configPath.toAbsolutePath());
            this.data = new ConfigData();
            save();
            return;
        }

        load();
    }

    /**
     * Reloads configuration from disk.
     *
     * <p><b>Side effects</b>: overwrites in-memory config with file contents</p>
     */
    public void reload() {
        ensureInitialized();
        load();
    }

    /**
     * Saves the current in-memory config to disk.
     *
     * <p><b>Side effects</b>: writes {@code config.json} (pretty-printed JSON)</p>
     */
    public void save() {
        ensureInitialized();

        try (BufferedWriter writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
            gson.toJson(this.data, writer);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save config.json: " + e.getMessage());
        }
    }

    /**
     * Returns the configured list of usernames authorized for "zaff" features.
     *
     * <p><b>Returns</b>: immutable view of the list (never {@code null})</p>
     */
    public List<String> getAuthorizedUsersOfZaff() {
        ensureInitialized();
        if (data.authorized_users_of_zaff == null) {
            data.authorized_users_of_zaff = new ArrayList<>();
        }
        return Collections.unmodifiableList(data.authorized_users_of_zaff);
    }

    /**
     * Adds a username to {@code authorized_users_of_zaff} and immediately saves.
     *
     * <p><b>Inputs</b>: {@code username} (trimmed; must not be blank)</p>
     * <p><b>Returns</b>: {@code true} if added, {@code false} if invalid or already present</p>
     */
    public boolean addAuthorizedUserOfZaff(String username) {
        ensureInitialized();
        if (username == null) return false;
        String trimmed = username.trim();
        if (trimmed.isEmpty()) return false;

        if (data.authorized_users_of_zaff == null) {
            data.authorized_users_of_zaff = new ArrayList<>();
        }
        if (data.authorized_users_of_zaff.contains(trimmed)) return false;

        data.authorized_users_of_zaff.add(trimmed);
        save();
        return true;
    }

    /**
     * Removes a username from {@code authorized_users_of_zaff} and saves if removal occurred.
     *
     * <p><b>Inputs</b>: {@code username} (exact match)</p>
     * <p><b>Returns</b>: {@code true} if removed, {@code false} if not present</p>
     */
    public boolean removeAuthorizedUserOfZaff(String username) {
        ensureInitialized();
        if (username == null) return false;
        if (data.authorized_users_of_zaff == null) return false;

        boolean removed = data.authorized_users_of_zaff.remove(username);
        if (removed) {
            save();
        }
        return removed;
    }

    private void load() {
        try (BufferedReader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
            ConfigData loaded = gson.fromJson(reader, ConfigData.class);
            if (loaded == null) {
                loaded = new ConfigData();
            }
            if (loaded.authorized_users_of_zaff == null) {
                loaded.authorized_users_of_zaff = new ArrayList<>();
            }
            this.data = loaded;
        } catch (JsonSyntaxException e) {
            plugin.getLogger().warning("config.json is invalid JSON; backing it up and recreating a fresh one. Error: " + e.getMessage());
            backupAndReset();
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to load config.json: " + e.getMessage());
        }
    }

    private void backupAndReset() {
        try {
            Path backupPath = configPath.resolveSibling("config.json.bak");
            Files.copy(configPath, backupPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // If backup fails, still attempt to recreate a valid config
        }

        this.data = new ConfigData();
        save();
    }

    private void ensureInitialized() {
        if (plugin == null || configPath == null) {
            throw new IllegalStateException("Config not initialized yet. Call Config.getInstance().initialize(plugin) during onEnable().");
        }
    }

    private static class ConfigData {
        public List<String> authorized_users_of_zaff = new ArrayList<>();
    }
}


