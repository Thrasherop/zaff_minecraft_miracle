package dev.thrasherop.zaffchrimis.inventories;

import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

/**
 * Utility for serializing/deserializing Bukkit {@link ItemStack} arrays to/from Base64 strings.
 *
 * <p><b>Purpose</b>: preserve complex {@link ItemStack} meta (enchantments, names, lore, NBT-like data)
 * while keeping {@link dev.thrasherop.zaffchrimis.inventories.PlayerProfileData} as JSON-friendly.</p>
 *
 * <p><b>Inputs</b>: {@link ItemStack} arrays</p>
 * <p><b>Outputs</b>: Base64 strings or {@link ItemStack} arrays</p>
 */
public final class InventorySerialization {

    private InventorySerialization() {
    }

    /**
     * Serializes an {@link ItemStack} array into a Base64 string.
     *
     * @param items inventory contents (may be {@code null})
     * @return Base64 representation; empty string on failure
     */
    public static String itemStacksToBase64(ItemStack[] items) {
        if (items == null) return "";

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             BukkitObjectOutputStream oos = new BukkitObjectOutputStream(baos)) {

            // Arrays are Serializable; BukkitObjectOutputStream handles ItemStack meta correctly.
            oos.writeObject(items);
            oos.flush();

            return Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (IOException e) {
            // If serialization fails, return empty to avoid crashing call sites.
            return "";
        }
    }

    /**
     * Deserializes a Base64 string back into an {@link ItemStack} array.
     *
     * @param base64 Base64 representation (may be {@code null}/empty)
     * @return deserialized array; empty array on failure
     */
    public static ItemStack[] itemStacksFromBase64(String base64) {
        if (base64 == null || base64.isEmpty()) return new ItemStack[0];

        byte[] data;
        try {
            data = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            return new ItemStack[0];
        }

        try (ByteArrayInputStream bais = new ByteArrayInputStream(data);
             BukkitObjectInputStream ois = new BukkitObjectInputStream(bais)) {

            Object obj = ois.readObject();
            if (obj instanceof ItemStack[]) {
                return (ItemStack[]) obj;
            }
            return new ItemStack[0];
        } catch (IOException | ClassNotFoundException e) {
            return new ItemStack[0];
        }
    }
}


