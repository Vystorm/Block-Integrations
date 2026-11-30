package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The experimental block display picture (2.52.0): for every pictured entry, every corner of every block, seen from
 * the eye through the camera-facing billboard, lies inside the picture area of the guide screen and in front of the
 * panel, and the model has one display per block of the build.
 */
class GuideDisplaysTest {
    @Test
    void everyBlockLiesInsideThePictureAreaAndInFrontOfThePanel() {
        double cx = 0.3, cy = -0.05, width = 0.7, height = 0.463;
        for (GuideBook.Spec spec : GuideBook.SPECS) {
            List<List<GuidePictures.Cell>> steps = GuideLegend.steps(spec);
            if (steps == null) continue;
            List<GuideDisplays.Placed> plan = GuideDisplays.plan(steps, cx, cy, width, height);
            assertEquals(steps.stream().mapToInt(List::size).sum(), plan.size(), spec.id());
            double minX = 9, maxX = -9, minY = 9, maxY = -9;
            for (GuideDisplays.Placed placed : plan) {
                for (int corner = 0; corner < 8; corner++) {
                    Vector3f p = new Vector3f(corner & 1, corner >> 1 & 1, corner >> 2 & 1).mul(placed.scale());
                    GuideDisplays.rotation().transform(p);
                    p.add(placed.translation());
                    assertTrue(p.z < -0.5 && p.z > -1.0, spec.id() + ": depth " + p.z + " between the eye and the panel (1.0)");
                    double sx = p.x / -p.z, sy = p.y / -p.z; // where the client draws it, in panel units at distance 1
                    minX = Math.min(minX, sx);
                    maxX = Math.max(maxX, sx);
                    minY = Math.min(minY, sy);
                    maxY = Math.max(maxY, sy);
                }
            }
            assertTrue(minX >= cx - width / 2 && maxX <= cx + width / 2, spec.id() + " x " + minX + ".." + maxX);
            assertTrue(minY >= cy - height / 2 && maxY <= cy + height / 2, spec.id() + " y " + minY + ".." + maxY);
            assertTrue(maxX - minX > width * 0.5 || maxY - minY > height * 0.5, spec.id() + ": the model fills the area");
        }
    }
}
