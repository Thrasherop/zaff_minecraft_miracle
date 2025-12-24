package dev.thrasherop.zaffchrimis.inventories;

import java.util.ArrayList;
import java.util.List;

/**
 * JSON-serializable snapshot of a player's "profile state".
 *
 * <p><b>Purpose</b>: store separate inventories (and related player state) for different contexts
 * such as "survival" vs "creative".</p>
 *
 * <p><b>Storage</b>: managed by {@link InventoryProfileManager} in:
 * {@code plugins/zaffchrimis/inventories/<uuid>/<profile>.json}</p>
 *
 * <p><b>Notes</b>:
 * <ul>
 *   <li>Inventories are stored as Base64 Bukkit serialization strings.</li>
 *   <li>Extra fields allow future migrations via {@link #version}.</li>
 * </ul>
 */
public class PlayerProfileData {

    // Increment if you ever need to migrate formats later.
    public int version = 1;

    // For debugging / visibility.
    public long saved_at_epoch_ms = 0L;

    // Last known location while this profile was active (used for /ztp toggling)
    public LocationData last_location = null;

    // Inventory snapshots as Base64 Bukkit serialization
    public String inventory_base64 = "";
    public String armor_base64 = "";
    public String offhand_base64 = "";
    public String enderchest_base64 = "";

    // Hotbar selection
    public int held_hotbar_slot = 0;

    // XP
    public int xp_level = 0;
    public int xp_total = 0;
    public float xp_progress = 0.0f;

    // Health
    public double health = 20.0;
    public double absorption = 0.0;

    // Food
    public int food_level = 20;
    public float saturation = 5.0f;

    // Potion effects
    public List<PotionEffectData> potion_effects = new ArrayList<>();

    /**
     * JSON-friendly representation of a Bukkit location.
     */
    public static class LocationData {
        public String world = "world";
        public double x = 0.0;
        public double y = 64.0;
        public double z = 0.0;
        public float yaw = 0.0f;
        public float pitch = 0.0f;
    }

    /**
     * JSON-friendly representation of a potion effect.
     *
     * <p><b>type</b> is stored as a namespaced key string (e.g. {@code minecraft:speed}).</p>
     */
    public static class PotionEffectData {
        // Stored as NamespacedKey string, e.g. "minecraft:speed"
        public String type = "";
        public int duration = 0;
        public int amplifier = 0;
        public boolean ambient = false;
        public boolean particles = true;
        public boolean icon = true;
    }
}


