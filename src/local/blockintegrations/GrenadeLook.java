package local.blockintegrations;

import java.lang.reflect.Method;
import java.util.List;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Writes the custom model data string that the pack's snowball definition selects on ({@link GrenadeModels}). Item
 * components with strings exist since 1.21.4; on older servers (Paper 1.20.6) the grenade simply stays a snowball
 * with its coloured name. Reached by reflection only, so nothing here links against the newer API.
 */
final class GrenadeLook {
    private static final Method GET, SET, STRINGS;

    static {
        Method get = null, set = null, strings = null;
        try {
            Class<?> component = Class.forName("org.bukkit.inventory.meta.components.CustomModelDataComponent");
            get = ItemMeta.class.getMethod("getCustomModelDataComponent");
            set = ItemMeta.class.getMethod("setCustomModelDataComponent", component);
            strings = component.getMethod("setStrings", List.class);
        } catch (ReflectiveOperationException | LinkageError older) {
            get = set = strings = null;
        }
        GET = get;
        SET = set;
        STRINGS = strings;
    }

    private GrenadeLook() {}

    /** Whether this server knows custom model data strings. */
    static boolean available() { return GET != null; }

    /** Sets the model string; false when this server has no such component. */
    static boolean apply(ItemMeta meta, String model) {
        if (GET == null) return false;
        try {
            Object component = GET.invoke(meta);
            STRINGS.invoke(component, List.of(model));
            SET.invoke(meta, component);
            return true;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }
}
