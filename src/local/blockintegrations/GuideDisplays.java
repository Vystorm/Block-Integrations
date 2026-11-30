package local.blockintegrations;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * EXPERIMENTAL picture style {@code guide.picture-style: displays} (2.52.0): the selected build as small real blocks in
 * front of the picture area of the pinned guide screen, drawn by the client with its own textures. Block displays,
 * hidden from everyone but the viewer, stand at the viewer's eye like the panel's own text displays and use the same
 * camera-facing billboard, so they keep their place in the view; each is turned to a fixed isometric angle and moved to
 * its cell. The map widget under them shows only the plain background (and keeps Core's hole in the panel on 26.3
 * clients). Whether the panel's see-through layers draw over them can only be judged in a client.
 *
 * <p>{@link #plan} is pure (positions, sizes, rotation); {@link Model} spawns and removes the entities. Server thread.
 */
final class GuideDisplays {
    private GuideDisplays() {
    }

    /** Distance of the model's centre from the eye in blocks; the panel lies at 1.0, so the blocks are in front of it. */
    static final double DISTANCE = 0.8;
    /** Isometric view: turned 45 degrees about the vertical, then tilted 30 degrees towards the viewer. */
    static final float YAW = (float) Math.toRadians(45), TILT = (float) Math.toRadians(30);

    /** One block of the model: the cell, where its display goes in the view, and its scale. */
    record Placed(GuidePictures.Cell cell, int step, Vector3f translation, float scale) {
    }

    static Quaternionf rotation() {
        return new Quaternionf().rotateX(TILT).rotateY(YAW);
    }

    /**
     * Where every block goes: {@code (cx, cy)} is the centre of the picture area in view units (x right, y up, from the
     * view's centre), {@code width} x {@code height} its size in view units. The model is scaled to fill 80 % of the
     * area and centred on its projected box.
     */
    static List<Placed> plan(List<List<GuidePictures.Cell>> steps, double cx, double cy, double width, double height) {
        List<GuidePictures.Cell> all = new ArrayList<>();
        steps.forEach(all::addAll);
        Quaternionf r = rotation();
        // projected box of the model at block size 1
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (GuidePictures.Cell cell : all)
            for (int corner = 0; corner < 8; corner++) {
                Vector3f p = new Vector3f(cell.x() + (corner & 1), cell.y() + (corner >> 1 & 1), cell.z() + (corner >> 2 & 1));
                r.transform(p);
                minX = Math.min(minX, p.x);
                maxX = Math.max(maxX, p.x);
                minY = Math.min(minY, p.y);
                maxY = Math.max(maxY, p.y);
            }
        float b = (float) Math.min(width * 0.8 / (maxX - minX), height * 0.8 / (maxY - minY));
        float midX = (minX + maxX) / 2, midY = (minY + maxY) / 2;
        // the client draws in perspective (nearer blocks larger): measure what it shows and correct size and centre
        double atX = cx, atY = cy;
        List<Placed> out = place(steps, r, atX, atY, midX, midY, b);
        for (int round = 0; round < 4; round++) {
            double[] box = projected(out, r);
            double k = Math.min(width * 0.8 / (box[2] - box[0]), height * 0.8 / (box[3] - box[1]));
            b *= (float) Math.min(1.0, k);
            out = place(steps, r, atX, atY, midX, midY, b);
            box = projected(out, r);
            atX += cx - (box[0] + box[2]) / 2;
            atY += cy - (box[1] + box[3]) / 2;
            out = place(steps, r, atX, atY, midX, midY, b);
        }
        return out;
    }

    private static List<Placed> place(List<List<GuidePictures.Cell>> steps, Quaternionf r, double cx, double cy, float midX, float midY, float b) {
        float d = (float) DISTANCE;
        List<Placed> out = new ArrayList<>();
        for (int step = 0; step < steps.size(); step++)
            for (GuidePictures.Cell cell : steps.get(step)) {
                Vector3f corner = r.transform(new Vector3f(cell.x(), cell.y(), cell.z()));
                // view position of the cell's corner, the model's projected centre on the area's centre, all at distance d
                Vector3f t = new Vector3f((float) ((cx + (corner.x - midX) * b) * d), (float) ((cy + (corner.y - midY) * b) * d),
                        -d + corner.z * b * d);
                out.add(new Placed(cell, step, t, b * d));
            }
        return out;
    }

    /** {minX, minY, maxX, maxY} of the model as the eye sees it, in panel units at distance 1. */
    static double[] projected(List<Placed> plan, Quaternionf r) {
        double[] box = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (Placed placed : plan)
            for (int corner = 0; corner < 8; corner++) {
                Vector3f p = new Vector3f(corner & 1, corner >> 1 & 1, corner >> 2 & 1).mul(placed.scale());
                r.transform(p).add(placed.translation());
                double sx = p.x / -p.z, sy = p.y / -p.z;
                box[0] = Math.min(box[0], sx);
                box[1] = Math.min(box[1], sy);
                box[2] = Math.max(box[2], sx);
                box[3] = Math.max(box[3], sy);
            }
        return box;
    }

    /** Block data of a model block (buttons lie on the floor as in the trap; everything else its default state). */
    static BlockData data(Material material) {
        if (material.name().endsWith("_BUTTON"))
            return org.bukkit.Bukkit.createBlockData("minecraft:" + material.name().toLowerCase(java.util.Locale.ROOT) + "[face=floor]");
        return material.createBlockData();
    }

    /** The spawned model of one viewer; built step by step, then shown whole, then built again. */
    static final class Model {
        private final Plugin plugin;
        private final Player viewer;
        private final List<Placed> plan;
        private final List<BlockDisplay> spawned = new ArrayList<>();
        private int step = -1;

        Model(Plugin plugin, Player viewer, List<Placed> plan) {
            this.plugin = plugin;
            this.viewer = viewer;
            this.plan = plan;
        }

        int steps() {
            return plan.stream().mapToInt(Placed::step).max().orElse(-1) + 1;
        }

        List<BlockDisplay> spawned() {
            return List.copyOf(spawned);
        }

        /** Shows the next build step; after the last one starts again with the first. */
        void next() {
            if (!viewer.isOnline()) {
                remove();
                return;
            }
            step = step + 1 >= steps() ? 0 : step + 1;
            if (step == 0) remove();
            Location eye = viewer.getEyeLocation();
            for (Placed placed : plan) {
                if (placed.step() != step) continue;
                BlockDisplay display = eye.getWorld().spawn(eye, BlockDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setVisibleByDefault(false);
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setBlock(data(placed.cell().material()));
                    d.setTransformation(new Transformation(placed.translation(), rotation(),
                            new Vector3f(placed.scale(), placed.scale(), placed.scale()), new Quaternionf()));
                });
                viewer.showEntity(plugin, display);
                spawned.add(display);
            }
        }

        boolean finished() {
            return step == steps() - 1;
        }

        void remove() {
            for (BlockDisplay display : spawned) if (display.isValid()) display.remove();
            spawned.clear();
        }
    }
}
