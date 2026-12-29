package work.mcwws.ultimateshopstash.util;

import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.Art;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.inventory.ItemStack;

public final class PaintingVariant {
    private static final String PREFIX = "painting/";

    private PaintingVariant() {
    }

    public static boolean isKey(String key) {
        return key.startsWith(PREFIX);
    }

    public static String key(Art art) {
        NamespacedKey key = Registry.ART.getKey(art);
        // Restrict the storage key to vanilla names that are safe as YAML path segments.
        return key != null && key.getNamespace().equals("minecraft") && key.getKey().matches("[a-z0-9_]+")
                ? PREFIX + key.getKey() : null;
    }

    public static String style(String key) {
        return key.substring(PREFIX.length());
    }

    public static ItemStack stack(String key) {
        if (!isKey(key)) return null;
        String style = style(key);
        if (!style.matches("[a-z0-9_]+")) return null;
        Art art = Registry.ART.get(NamespacedKey.minecraft(style));
        if (art == null) return null;
        ItemStack painting = new ItemStack(Material.PAINTING);
        painting.setData(DataComponentTypes.PAINTING_VARIANT, art);
        return painting;
    }
}
