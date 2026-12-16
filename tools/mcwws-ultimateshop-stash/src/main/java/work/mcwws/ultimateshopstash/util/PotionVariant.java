package work.mcwws.ultimateshopstash.util;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.HashMap;
import java.util.Map;

/** Use the same product IDs as the brewing shop for storage and withdrawal. */
public record PotionVariant(Material bottle, PotionType type) {
    private static final Map<String, PotionVariant> BY_KEY = new HashMap<>();

    static {
        for (Material bottle : new Material[]{Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION}) {
            for (PotionType type : PotionType.values()) {
                PotionVariant variant = new PotionVariant(bottle, type);
                BY_KEY.put(variant.key(), variant);
            }
        }
    }

    public static PotionVariant lookup(String key) {
        return BY_KEY.get(Messages.normalizeKey(key));
    }

    public String key() {
        String form = Messages.normalizeKey(bottle.name());
        String effect = type.getKey().getKey();
        return switch (effect) {
            case "water" -> form.replace("potion", "water_bottle");
            case "awkward", "mundane", "thick" -> effect + "_" + form;
            default -> {
                String suffix = effect.startsWith("long_") ? "_extended"
                        : effect.startsWith("strong_") ? "_2" : "_1";
                String base = effect.replaceFirst("^(long_|strong_)", "");
                base = switch (base) {
                    case "turtle_master" -> "the_turtle_master";
                    case "infested" -> "infestation";
                    case "wind_charged" -> "wind_charging";
                    default -> base;
                };
                if (form.equals("potion") && effect.equals("weakness")) suffix = "";
                yield form + "_of_" + base + suffix;
            }
        };
    }

    public ItemStack stack() {
        ItemStack result = new ItemStack(bottle);
        PotionMeta meta = (PotionMeta) result.getItemMeta();
        meta.setBasePotionType(type);
        result.setItemMeta(meta);
        return result;
    }
}
