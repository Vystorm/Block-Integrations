package local.blockintegrations;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/**
 * The grenades' item models for Core's resource pack (2.50.0). Every model is plain JSON that only REFERS to vanilla
 * block textures (a small cube of the fill block with a TNT band and fuse); the plugin ships no picture.
 * <p>
 * The item stays a snowball: {@code assets/minecraft/items/snowball.json} selects on the first custom model data
 * string ({@code blockintegrations:<id>}, set by {@link GrenadeLook}) and falls back to the vanilla snowball model, so
 * a plain snowball looks as before and a client without the pack shows a grenade as a snowball. Item model
 * definitions exist since Minecraft 1.21.4; older clients ignore the file.
 */
final class GrenadeModels {
    static final String NAMESPACE = "blockintegrations";
    static final String MODULE = "blockintegrations-grenades";
    static final String SNOWBALL = "assets/minecraft/items/snowball.json";

    private GrenadeModels() {}

    /** Model data string of a type, as written into the item. */
    static String modelString(GrenadeType type) { return NAMESPACE + ":" + type.id(); }

    static String modelPath(GrenadeType type) { return "assets/" + NAMESPACE + "/models/item/grenade_" + type.id() + ".json"; }

    /** Every file of the module (path in the pack -> UTF-8 bytes). */
    static Map<String, byte[]> files() {
        Map<String, byte[]> files = new TreeMap<>();
        StringBuilder cases = new StringBuilder();
        for (GrenadeType type : GrenadeType.values()) {
            files.put(modelPath(type), model(type).getBytes(StandardCharsets.UTF_8));
            if (!cases.isEmpty()) cases.append(',');
            cases.append("{\"when\":\"").append(modelString(type)).append("\",\"model\":{\"type\":\"minecraft:model\",\"model\":\"")
                    .append(NAMESPACE).append(":item/grenade_").append(type.id()).append('"');
            if (type == GrenadeType.FILL_GRASS)
                cases.append(",\"tints\":[{\"type\":\"minecraft:grass\",\"temperature\":0.5,\"downfall\":1.0}]");
            cases.append("}}");
        }
        String snowball = "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:custom_model_data\",\"index\":0,"
                + "\"cases\":[" + cases + "],"
                + "\"fallback\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/snowball\"}}}";
        files.put(SNOWBALL, snowball.getBytes(StandardCharsets.UTF_8));
        return files;
    }

    /** A 6x6x6 cube of the type's block textures, a TNT band around its middle and a fuse (or plant) on top. */
    static String model(GrenadeType type) {
        String side = "minecraft:block/" + type.side, top = "minecraft:block/" + type.top, bottom = "minecraft:block/" + type.bottom;
        boolean tintTop = type == GrenadeType.FILL_GRASS;
        StringBuilder json = new StringBuilder();
        json.append("{\"textures\":{\"particle\":\"").append(side).append("\",\"side\":\"").append(side).append("\",\"top\":\"").append(top)
                .append("\",\"bottom\":\"").append(bottom).append("\",\"band\":\"minecraft:block/tnt_side\",\"fuse\":\"minecraft:block/tnt_top\"");
        if (type.plant != null) json.append(",\"plant\":\"minecraft:block/").append(type.plant).append('"');
        json.append("},\"elements\":[");
        // body
        json.append("{\"from\":[5,3,5],\"to\":[11,9,11],\"faces\":{")
                .append(face("north", "#side", "5,7,11,13", false)).append(',')
                .append(face("south", "#side", "5,7,11,13", false)).append(',')
                .append(face("east", "#side", "5,7,11,13", false)).append(',')
                .append(face("west", "#side", "5,7,11,13", false)).append(',')
                .append(face("up", "#top", "5,5,11,11", tintTop)).append(',')
                .append(face("down", "#bottom", "5,5,11,11", false)).append("}},");
        // TNT band: the label row of the TNT side
        json.append("{\"from\":[4.75,5,4.75],\"to\":[11.25,7,11.25],\"faces\":{")
                .append(face("north", "#band", "0,7,16,9", false)).append(',')
                .append(face("south", "#band", "0,7,16,9", false)).append(',')
                .append(face("east", "#band", "0,7,16,9", false)).append(',')
                .append(face("west", "#band", "0,7,16,9", false)).append("}}");
        if (type.plant == null) {
            // fuse
            json.append(",{\"from\":[7.5,9,7.5],\"to\":[8.5,11,8.5],\"faces\":{")
                    .append(face("north", "#fuse", "7,6,8,8", false)).append(',')
                    .append(face("south", "#fuse", "7,6,8,8", false)).append(',')
                    .append(face("east", "#fuse", "7,6,8,8", false)).append(',')
                    .append(face("west", "#fuse", "7,6,8,8", false)).append(',')
                    .append(face("up", "#fuse", "7,7,8,8", false)).append("}}");
        } else {
            // a small crossed plant on top
            json.append(",{\"from\":[5,9,8],\"to\":[11,14,8],\"rotation\":{\"origin\":[8,9,8],\"axis\":\"y\",\"angle\":45},\"faces\":{")
                    .append(face("north", "#plant", "0,0,16,16", false)).append(',')
                    .append(face("south", "#plant", "0,0,16,16", false)).append("}}");
            json.append(",{\"from\":[8,9,5],\"to\":[8,14,11],\"rotation\":{\"origin\":[8,9,8],\"axis\":\"y\",\"angle\":45},\"faces\":{")
                    .append(face("east", "#plant", "0,0,16,16", false)).append(',')
                    .append(face("west", "#plant", "0,0,16,16", false)).append("}}");
        }
        json.append("],\"display\":{")
                .append("\"gui\":{\"rotation\":[30,225,0],\"translation\":[0,1.5,0],\"scale\":[1.1,1.1,1.1]},")
                .append("\"ground\":{\"rotation\":[0,0,0],\"translation\":[0,2,0],\"scale\":[0.6,0.6,0.6]},")
                .append("\"fixed\":{\"rotation\":[0,0,0],\"translation\":[0,1,0],\"scale\":[1,1,1]},")
                .append("\"thirdperson_righthand\":{\"rotation\":[75,45,0],\"translation\":[0,2.5,0],\"scale\":[0.6,0.6,0.6]},")
                .append("\"thirdperson_lefthand\":{\"rotation\":[75,45,0],\"translation\":[0,2.5,0],\"scale\":[0.6,0.6,0.6]},")
                .append("\"firstperson_righthand\":{\"rotation\":[0,45,0],\"translation\":[0,2,0],\"scale\":[0.8,0.8,0.8]},")
                .append("\"firstperson_lefthand\":{\"rotation\":[0,225,0],\"translation\":[0,2,0],\"scale\":[0.8,0.8,0.8]}}}");
        return json.toString();
    }

    private static String face(String name, String texture, String uv, boolean tint) {
        return "\"" + name + "\":{\"uv\":[" + uv + "],\"texture\":\"" + texture + "\"" + (tint ? ",\"tintindex\":0" : "") + "}";
    }
}
