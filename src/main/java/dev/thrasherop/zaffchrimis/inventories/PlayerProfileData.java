package dev.thrasherop.zaffchrimis.inventories;

import java.util.ArrayList;
import java.util.List;

public class PlayerProfileData {

    // Increment if you ever need to migrate formats later.
    public int version = 1;

    // For debugging / visibility.
    public long saved_at_epoch_ms = 0L;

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


