package dev.vexelray.game.fractal;

import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.World;
import dev.vexelray.game.shadelets.WorldLook;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sponge against the one a grid of little cubes makes, which is exact and has none of the shadelet's arithmetic. */
class MengerTest {

    private final World world = new World(CoreWorld.composition().with(Fractals.ALL));

    private int sponge(int levels, float x, float y, float z, float scale) {
        return world.add(WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(levels))), x, y, z, scale);
    }

    /** Whether little cube {@code (x, y, z)} of {@code 3^levels} a side is kept: no level has two middles. */
    private static boolean kept(int x, int y, int z, int levels) {
        for (int k = 0; k < levels; k++) {
            int middles = (x % 3 == 1 ? 1 : 0) + (y % 3 == 1 ? 1 : 0) + (z % 3 == 1 ? 1 : 0);
            if (middles >= 2) {
                return false;
            }
            x /= 3;
            y /= 3;
            z /= 3;
        }
        return true;
    }

    private static boolean solid(double x, double y, double z, int levels) {
        int side = (int) Math.pow(3, levels);
        int cx = (int) Math.floor((x + 1) / 2 * side);
        int cy = (int) Math.floor((y + 1) / 2 * side);
        int cz = (int) Math.floor((z + 1) / 2 * side);
        return Math.min(cx, Math.min(cy, cz)) >= 0 && Math.max(cx, Math.max(cy, cz)) < side && kept(cx, cy, cz, levels);
    }

    /** The true distance to the nearest little cube that is (not) kept; outside the big cube counts as not kept. */
    private static double nearest(double[] p, int levels, boolean wanted) {
        int side = (int) Math.pow(3, levels);
        double size = 2.0 / side;
        double best = wanted ? Double.POSITIVE_INFINITY
                : 1 - Math.max(Math.abs(p[0]), Math.max(Math.abs(p[1]), Math.abs(p[2])));
        for (int x = 0; x < side; x++) {
            for (int y = 0; y < side; y++) {
                for (int z = 0; z < side; z++) {
                    if (kept(x, y, z, levels) == wanted) {
                        best = Math.min(best, Math.sqrt(sq(gap(p[0], x, size)) + sq(gap(p[1], y, size))
                                + sq(gap(p[2], z, size))));
                    }
                }
            }
        }
        return best;
    }

    private static double gap(double p, int cell, double size) {
        double low = cell * size - 1;
        return Math.max(0, Math.max(low - p, p - low - size));
    }

    private static double sq(double v) {
        return v * v;
    }

    @Test
    void itIsTheSpongeAndItsDistanceNeverOvershoots() {
        Random random = new Random(1);
        int levels = 2;
        int object = sponge(levels, 0, 0, 0, 1);
        float[][] rows = new float[1500][];
        for (int k = 0; k < rows.length; k++) {
            float reach = k % 4 == 0 ? 2.5f : 1.05f;
            rows[k] = new float[] {object, (random.nextFloat() * 2 - 1) * reach, (random.nextFloat() * 2 - 1) * reach,
                    (random.nextFloat() * 2 - 1) * reach};
        }
        float[][] got = world.distanceAt("menger", 1e-5, rows);
        int inside = 0;
        double shortest = 1;
        for (int k = 0; k < rows.length; k++) {
            double[] p = {rows[k][1], rows[k][2], rows[k][3]};
            boolean solid = solid(p[0], p[1], p[2], levels);
            double truth = nearest(p, levels, !solid);
            assertEquals(1f, got[k][1]);
            assertEquals(solid, got[k][0] < 0, "row " + k + " is " + got[k][0]);
            assertTrue(Math.abs(got[k][0]) <= truth + 1e-6, "row " + k + ": " + got[k][0] + " of " + truth);
            if (truth > 1e-3) {
                shortest = Math.min(shortest, Math.abs(got[k][0]) / truth);
            }
            inside += solid ? 1 : 0;
        }
        assertTrue(inside > 200 && inside < rows.length - 200, "both sides: " + inside);
        assertTrue(shortest > 0.4, "short of the truth, but not by so much that a march crawls: " + shortest);
    }

    /** A sponge keeps 20 of every 27 parts, so its volume says whether every level was carved, and rightly. */
    @Test
    void itsVolumeIsTwentyTwentySeventhsALevel() {
        Random random = new Random(2);
        for (int levels : new int[] {0, 1, 4}) {
            int object = sponge(levels, 0, 0, 0, 1);
            float[][] rows = new float[20_000][];
            for (int k = 0; k < rows.length; k++) {
                rows[k] = new float[] {object, random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1,
                        random.nextFloat() * 2 - 1};
            }
            float[][] got = world.distanceAt("menger volume " + levels, 1e-5, rows);
            int inside = 0;
            for (int k = 0; k < rows.length; k++) {
                boolean solid = got[k][0] < 0;
                inside += solid ? 1 : 0;
                if (Math.abs(got[k][0]) > 1e-5) {
                    assertEquals(solid(rows[k][1], rows[k][2], rows[k][3], levels), solid, "row " + k);
                }
            }
            assertEquals(Math.pow(20 / 27.0, levels), inside / (double) rows.length, 0.015, levels + " levels");
        }
    }

    @Test
    void itsTrapsSayWhichLevelAndHowNearAMiddle() {
        int object = sponge(2, 5, 0, 0, 3);
        List<float[]> rows = new ArrayList<>();
        rows.add(new float[] {object, 5, 0, 0});                    // the middle of all, in the first level's cross
        rows.add(new float[] {object, 5 + 3 * 2 / 3f, 0, 3 * 2 / 3f});  // the middle of an edge's cell: the second's
        rows.add(new float[] {object, 5 + 6, 0.9f * 3, 0.9f * 3});     // off a corner of a face
        float[][] got = world.distanceAt("menger traps", 1e-4, rows.toArray(float[][]::new));
        assertEquals(1.0, got[0][0], 1e-5, "a third of a half, times the object's scale");
        assertEquals(0.5, got[0][2], 1e-6);
        assertEquals(0, got[0][3], 1e-5);
        assertEquals(1 / 3.0, got[1][0], 1e-5);
        assertEquals(1, got[1][2], 1e-6);
        assertEquals(0, got[1][3], 1e-5);
        assertEquals(3, got[2][0], 1e-5);
        assertEquals(0, got[2][2], 1e-6, "the cube's own face");
    }

    @Test
    void whatCannotBeCarvedIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new MengerStyle(-1));
        assertThrows(IllegalArgumentException.class, () -> new MengerStyle(13));
        assertThrows(IllegalArgumentException.class, () -> new MengerStyle(Float.NaN));
    }
}
