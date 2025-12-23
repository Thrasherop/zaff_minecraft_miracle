package dev.thrasherop.zaffchrimis.inventories;

import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

public final class InventorySerialization {

    private InventorySerialization() {
    }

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


