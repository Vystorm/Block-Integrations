package local.blockintegrations;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/**
 * A number per item type read from a config section (2.51.0): the fuel table of the chunk loader and the mega torch
 * the XP table of the XP burner ({@code xp-burner.values}, XP points per item), which is also the fuel of the chunk loader and
 * the mega torch.
 * Keys are material names in any case; a key with {@code *} is a pattern over all material names ({@code "*_log"}).
 * Exact names win over patterns, the first matching pattern wins among patterns. Names this server does not know (newer
 * blocks on an older server) are skipped quietly. Items not in the table have no value ({@link #value} answers 0).
 */
final class MaterialValues {
    private final Map<Material, Double> exact = new EnumMap<>(Material.class);
    private final Map<String, Double> patterns = new LinkedHashMap<>();
    private final Map<Material, Double> resolved = java.util.Collections.synchronizedMap(new EnumMap<>(Material.class));

    private Map<Material, Double> defaults = Map.of();

    private MaterialValues() {
    }

    /** Keep explicit zero prices so a fallback cannot re-enable a refused item. */
    static MaterialValues of(Map<String, ? extends Number> values) {
        MaterialValues table = new MaterialValues();
        values.forEach((key, number) -> table.put(key, number == null ? 0.0D : number.doubleValue()));
        return table;
    }

    /** Look up exact overrides, wildcard overrides, and then bundled material prices. */
    static MaterialValues read(ConfigurationSection section, Map<String, ? extends Number> defaults) {
        if (section == null || section.getKeys(false).isEmpty()) return of(defaults);
        MaterialValues table = new MaterialValues();
        table.defaults = of(defaults).exact;
        for (String key : section.getKeys(false)) table.put(key, section.getDouble(key, 0.0D));
        // Technical materials stay refused even under a broad wildcard or positive fallback.
        table.defaults.forEach((material, price) -> {
            if (price == 0) table.exact.put(material, 0.0);
        });
        return table;
    }

    private void put(String key, double value) {
        if (key == null || key.isBlank() || !Double.isFinite(value)) return;
        String name = key.trim().toUpperCase(Locale.ROOT);
        value = Math.max(0, value);
        if (name.indexOf('*') >= 0) {
            patterns.putIfAbsent(name, value);
            return;
        }
        Material material = Material.getMaterial(name);
        if (material != null) exact.put(material, value);
    }

    /** The value of one item of this type, 0 when it is not in the table. */
    double value(Material material) {
        return value(material, 0);
    }

    double value(Material material, double fallback) {
        if (material == null) return 0.0D;
        Double known = exact.get(material);
        if (known != null) return known;
        Double cached = resolved.get(material);
        if (cached != null) return cached;
        double found = defaults.getOrDefault(material, Double.NaN);
        String name = material.name();
        if (!name.startsWith("LEGACY_")) for (Map.Entry<String, Double> pattern : patterns.entrySet()) {
            if (matches(pattern.getKey(), name)) {
                found = pattern.getValue();
                break;
            }
        }
        if (Double.isNaN(found)) return fallback;
        resolved.put(material, found);
        return found;
    }

    boolean accepts(Material material) {
        return value(material) > 0.0D;
    }

    /** Number of entries as written (exact names plus patterns), for the status line. */
    int size() {
        return exact.size() + patterns.size();
    }

    /** {@code *} stands for any run of characters (also none). */
    static boolean matches(String pattern, String name) {
        List<String> parts = List.of(pattern.split("\\*", -1));
        int at = 0;
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);
            if (i == 0) {
                if (!name.startsWith(part)) return false;
                at = part.length();
                continue;
            }
            if (i == parts.size() - 1) return name.length() - part.length() >= at && name.endsWith(part);
            int found = name.indexOf(part, at);
            if (found < 0) return false;
            at = found + part.length();
        }
        return at == name.length();
    }
}
