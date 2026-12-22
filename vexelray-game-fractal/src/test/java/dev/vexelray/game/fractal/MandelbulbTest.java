package dev.vexelray.game.fractal;

import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.World;
import dev.vexelray.game.shadelets.WorldLook;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Mandelbulb against its definition, iterated here in doubles, and what is known of it exactly. */
class MandelbulbTest {

    private final World world = new World(CoreWorld.composition().with(Fractals.ALL));

    private int bulb(int power, int iterations) {
        return world.add(WorldLook.of(MandelbulbStyleLayout.use("mandelbulb",
                new MandelbulbStyle(power, iterations))), 0, 0, 0, 1);
    }

    /** {@code |z|} after the iterations, or past 2 as soon as it is. */
    private static double orbit(double cx, double cy, double cz, int power, int iterations) {
        double x = cx;
        double y = cy;
        double z = cz;
        double r = Math.sqrt(x * x + y * y + z * z);
        for (int k = 0; k < iterations && r <= 2; k++) {
            double down = power * Math.atan2(Math.hypot(x, y), z);
            double round = power * Math.atan2(y, x);
            double far = Math.pow(r, power);
            x = far * Math.sin(down) * Math.cos(round) + cx;
            y = far * Math.sin(down) * Math.sin(round) + cy;
            z = far * Math.cos(down) + cz;
            r = Math.sqrt(x * x + y * y + z * z);
        }
        return r;
    }

    private static float[][] about(Random random, int object, int count, double reach) {
        float[][] rows = new float[count][];
        for (int k = 0; k < count; k++) {
            rows[k] = new float[] {object, (float) ((random.nextDouble() * 2 - 1) * reach),
                    (float) ((random.nextDouble() * 2 - 1) * reach), (float) ((random.nextDouble() * 2 - 1) * reach)};
        }
        return rows;
    }

    /**
     * What is solid is what the definition says, and nothing of the other side is as near as a step claims. The balls are
     * searched on their skins and inside; the estimate taken whole would break this, which is counted, so the test
     * is known to be able to fail.
     */
    @Test
    void itIsTheBulbAndItsStepNeverPassesTheSurface() {
        Random random = new Random(1);
        int broken = 0;
        for (int[] shape : new int[][] {{2, 5}, {3, 6}, {8, 2}, {8, 6}, {12, 4}}) {
            int power = shape[0];
            int iterations = shape[1];
            float[][] rows = about(random, bulb(power, iterations), 1500, 1.25);
            // A GPU's trigonometry is only as good as Vulkan asks, and an orbit magnifies what it lacks.
            float[][] got = world.distanceAt("mandelbulb " + power + "/" + iterations, 2e-2, rows);
            int inside = 0;
            for (int k = 0; k < rows.length; k++) {
                double[] p = {rows[k][1], rows[k][2], rows[k][3]};
                float distance = got[k][0];
                float step = got[k][1];
                String where = power + "/" + iterations + " row " + k + ": " + distance + " * " + step;
                boolean solid = orbit(p[0], p[1], p[2], power, iterations) <= 2;
                assertTrue(step > 0 && step <= 1, where);
                double clear = Math.abs(distance) * (double) step - 2e-6;    // less what single precision places a point by
                if (clear <= 0) {
                    continue;
                }
                assertEquals(solid, distance <= 0, where);
                inside += solid ? 1 : 0;
                for (int probe = 0; probe < 100; probe++) {
                    double[] u = {random.nextGaussian(), random.nextGaussian(), random.nextGaussian()};
                    double length = Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
                    double near = clear * (probe % 2 == 0 ? 1 : Math.cbrt(random.nextDouble())) / length;
                    assertEquals(solid, orbit(p[0] + u[0] * near, p[1] + u[1] * near, p[2] + u[2] * near, power,
                            iterations) <= 2, where);
                    double whole = Math.abs(distance) / length;
                    broken += solid == orbit(p[0] + u[0] * whole, p[1] + u[1] * whole, p[2] + u[2] * whole, power,
                            iterations) <= 2 ? 0 : 1;
                }
            }
            assertTrue(inside > 50, power + "/" + iterations + " had " + inside + " inside");
        }
        assertTrue(broken > 100, "the estimate taken whole overshot only " + broken + " times, so this proved little");
    }

    /**
     * Along its poles the bulb is a real map, {@code x -> x^n + c}. Up, that escapes past {@code (n - 1) n^(-n/(n-1))}; down,
     * for an even power, past {@code -2^(1/(n-1))}. Many iterations end a little outside each.
     */
    @Test
    void itsPolesAreWhereTheRealMapSays() {
        int power = 8;
        int object = bulb(power, MandelbulbStyle.MOST);
        double up = (power - 1) * Math.pow(power, -power / (power - 1.0));
        double down = Math.pow(2, 1 / (power - 1.0));
        float[][] got = world.distanceAt("mandelbulb poles", 2e-2,
                new float[] {object, 0, 0, (float) (up - 0.001)}, new float[] {object, 0, 0, (float) (up + 0.05)},
                new float[] {object, 0, 0, (float) (-down + 0.0001)}, new float[] {object, 0, 0, (float) (-down - 0.001)},
                new float[] {object, 0, 0, 0}, new float[] {object, 5, 0, 0});
        assertTrue(got[0][0] <= 0, "below the top: " + got[0][0]);
        assertTrue(got[1][0] > 0, "above it: " + got[1][0]);
        assertTrue(got[2][0] <= 0, "above the bottom: " + got[2][0]);
        assertTrue(got[3][0] > 0, "below it: " + got[3][0]);
        assertTrue(got[4][0] < -0.1, "deep in the middle: " + got[4][0]);
        assertEquals(5 - Math.pow(4, 1 / 8.0), got[5][0], 1e-5, "far off, to the ball it is in");
        assertEquals(1f, got[5][1]);
    }

    /** Few enough iterations that what a GPU's sine lacks is not magnified past seeing. */
    @Test
    void aFewIterationsAgreeOnTheGpu() {
        Random random = new Random(3);
        float[][] rows = about(random, bulb(8, 2), 2000, 1.3);
        int solid = 0;
        for (float[] sample : world.distanceAt("mandelbulb few", 1e-3, rows)) {
            solid += sample[0] <= 0 ? 1 : 0;
        }
        assertTrue(solid > 300, "solid " + solid);
    }

    @Test
    void whatIsNoBulbIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new MandelbulbStyle(1.5f, 4));
        assertThrows(IllegalArgumentException.class, () -> new MandelbulbStyle(8, 0));
        assertThrows(IllegalArgumentException.class, () -> new MandelbulbStyle(8, 13));
        assertThrows(IllegalArgumentException.class, () -> new MandelbulbStyle(Float.NaN, 4));
    }
}
