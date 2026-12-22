package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.ir.Ir;
import dev.vexelray.surface.Field;
import dev.vexelray.surface.Surface;
import dev.vexelray.surface.SurfaceCompiler;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Shapes and what modifies them, against geometry worked out here and vexelray-surface's own compiled fields. */
class ShapeAgreementTest {

    private static final int N = 256;
    private static final double TOLERANCE = 1e-5;

    /** Says in the report whether the GPU half of every test here ran. */
    @Test
    void aDeviceIsHereToCompareWith() {
        assumeTrue(Backends.GPU, "no Vulkan compute device: the CPU was judged alone");
    }

    @Test
    void aSphereAndABoxAgreeInOneDispatcher() {
        World world = new World(CoreWorld.composition());
        int sphere = world.add(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(0.75f))), 1, 2, -3, 2);
        int box = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(0.5f, 1.25f, 0.8f))),
                -1, 0.5f, 0.25f, 1.5f);
        float[][] points = points(new Random(1), 2.2f);   // about each object, so some are inside
        float[][] rows = new float[N][];
        for (int k = 0; k < N; k++) {
            float[] centre = k % 2 == 0 ? new float[]{1, 2, -3} : new float[]{-1, 0.5f, 0.25f};
            for (int c = 0; c < 3; c++) {
                points[k][c] += centre[c];
            }
            rows[k] = row(k % 2 == 0 ? sphere : box, points[k]);
        }
        float[][] got = world.distanceAt("sphere, box", 1e-4, rows);
        float[] sphereField = surface(new Surface.Sphere(1, 2, -3, 1.5), points);
        float[] boxField = surface(new Surface.Box(-1, 0.5, 0.25, 0.75, 1.875, 1.2), points);
        int inside = 0;
        for (int k = 0; k < N; k++) {
            float[] p = points[k];
            double expected = k % 2 == 0
                    ? length(p[0] - 1, p[1] - 2, p[2] + 3) - 1.5
                    : box(p[0] + 1, p[1] - 0.5, p[2] - 0.25, 0.75, 1.875, 1.2);
            assertEquals(expected, got[k][0], TOLERANCE, "row " + k);
            assertEquals(k % 2 == 0 ? sphereField[k] : boxField[k], got[k][0], TOLERANCE, "the surface's, row " + k);
            assertEquals(1f, got[k][1], "a true distance is trusted whole");
            inside += expected < 0 ? 1 : 0;
        }
        assertTrue(inside > 5 && inside < N - 5, "points on both sides, not " + inside + " of " + N + " inside");
    }

    @Test
    void normalsPointAwayFromTheSurface() {
        World world = new World(CoreWorld.composition());
        int sphere = world.add(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1))), 1, 0, 0, 1);
        int box = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(1, 1, 1))), 0, 0, 0, 1);
        float[][] got = world.normalAt("normal", 1e-3,
                new float[]{sphere, 1, 2, 0, 0.01f}, new float[]{sphere, 3, 2, 2, 0.01f},
                new float[]{box, 0.3f, -1.5f, 0.2f, 0.01f}, new float[]{box, 1.2f, 0.1f, 0.1f, 0.01f},
                new float[]{sphere, 1, 0, 0, 0.01f});
        double third = 1 / Math.sqrt(3);
        double[][] expected = {{0, 1, 0}, {third, third, third}, {0, -1, 0}, {1, 0, 0}, {0, 0, 0}};
        for (int k = 0; k < expected.length; k++) {
            for (int c = 0; c < 3; c++) {
                assertEquals(expected[k][c], got[k][c], 1e-3, "row " + k + ", axis " + c);
            }
        }
    }

    /** One look, many objects: the radius is each object's own. */
    @Test
    void perInstanceValuesAreTheObjects() {
        World world = new World(CoreWorld.composition().with(TestShadelets.ALL));
        WorldLook look = WorldLook.of(BallStyleLayout.use("ball", new BallStyle(0.5f, 0)),
                TintStyleLayout.use("tint", new TintStyle(0)));
        assertEquals(2, world.table.instanceFloats(look));
        assertEquals(0, world.table.instanceAt(look, "ball"));
        assertEquals(1, world.table.instanceAt(look, "tint"));
        assertEquals(-1, world.table.instanceAt(look, "solid"));
        float[][] rows = new float[8][];
        for (int k = 0; k < rows.length; k++) {
            rows[k] = row(world.add(look, 0, 0, 0, 1, 0.25f * k, 9), new float[]{0, 3, 0});
        }
        float[][] got = world.distanceAt("per-instance", 1e-5, rows);
        for (int k = 0; k < rows.length; k++) {
            assertEquals(3 - 0.25 * k, got[k][0], TOLERANCE);
            assertEquals(3, got[k][2], TOLERANCE, "trapA, through a helper function");
            assertEquals(0.5, got[k][3], TOLERANCE, "trapB");
        }
    }

    /** {@code [move, fold]} mirrors a sphere that was moved; {@code [fold, move]} moves one a mirror left as it was. */
    @Test
    void modifiersReadFromTheShapeOutward() {
        World world = new World(CoreWorld.composition());
        WorldLook sphere = WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(0.5f)));
        var move = MoveStyleLayout.use("move", new MoveStyle(2, 0, 0));
        var fold = FoldStyleLayout.use("fold", new FoldStyle(1, 0, 0));
        int two = world.add(sphere.modified(move, fold), 0, 0, 0, 1);
        int one = world.add(sphere.modified(fold, move), 0, 0, 0, 1);
        float[][] points = points(new Random(2), 4);
        float[][] rows = new float[N][];
        for (int k = 0; k < N; k++) {
            rows[k] = row(k % 2 == 0 ? two : one, points[k]);
        }
        float[][] got = world.distanceAt("move, fold", 1e-4, rows);
        for (int k = 0; k < N; k++) {
            float[] p = points[k];
            double right = length(p[0] - 2, p[1], p[2]) - 0.5;
            double left = length(p[0] + 2, p[1], p[2]) - 0.5;
            assertEquals(k % 2 == 0 ? Math.min(left, right) : right, got[k][0], TOLERANCE, "row " + k);
            assertEquals(1f, got[k][1]);
        }
    }

    @Test
    void roundingMovesTheSurfaceOut() {
        World world = new World(CoreWorld.composition());
        int object = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(1, 1, 1)))
                .modified(RoundStyleLayout.use("round", new RoundStyle(0.25f))), 0, 0, 0, 2);
        float[][] got = world.distanceAt("round", 1e-5, row(object, new float[]{4, 0, 0}),
                row(object, new float[]{0, 0, 0}));
        assertEquals(1.5, got[0][0], TOLERANCE);
        assertEquals(-2.5, got[1][0], TOLERANCE);
    }

    /**
     * What a march is promised: a step of {@code distance * step} never passes the surface. A twisted box's true
     * distance is taken as the nearest of many points on it, which is never less than the truth, so a step that passes
     * one of them has broken the promise.
     */
    @Test
    void aTwistedShapesStepNeverPassesItsSurface() {
        float turn = 1.6f;
        double hx = 1.2;
        double hy = 1.5;
        double hz = 0.3;
        World world = new World(CoreWorld.composition());
        int object = world.add(WorldLook.of(BoxStyleLayout.use("box",
                        new BoxStyle((float) hx, (float) hy, (float) hz)))
                .modified(TwistStyleLayout.use("twist", new TwistStyle(turn, (float) Math.hypot(hx, hz)))),
                0, 0, 0, 1);

        List<double[]> surface = new ArrayList<>();
        int grid = 80;
        for (int a = 0; a <= grid; a++) {
            for (int b = 0; b <= grid; b++) {
                double u = 2.0 * a / grid - 1;
                double v = 2.0 * b / grid - 1;
                for (int side = -1; side <= 1; side += 2) {
                    surface.add(untwist(side * hx, u * hy, v * hz, turn));
                    surface.add(untwist(u * hx, side * hy, v * hz, turn));
                    surface.add(untwist(u * hx, v * hy, side * hz, turn));
                }
            }
        }
        float[][] points = points(new Random(3), 3);
        float[][] rows = new float[N][];
        for (int k = 0; k < N; k++) {
            rows[k] = row(object, points[k]);
        }
        float[][] got = world.distanceAt("twist", 5e-3, rows);
        int needed = 0;
        for (int k = 0; k < N; k++) {
            double nearest = Double.POSITIVE_INFINITY;
            for (double[] s : surface) {
                nearest = Math.min(nearest, length(points[k][0] - s[0], points[k][1] - s[1], points[k][2] - s[2]));
            }
            float distance = got[k][0];
            float step = got[k][1];
            assertTrue(step > 0 && step < 1, "a twist shears, so its step is cut: " + step);
            assertTrue(Math.abs(distance) * step <= nearest + 1e-5,
                    "row " + k + ": a step of " + distance * step + " where the surface is " + nearest + " away");
            needed += Math.abs(distance) > nearest + 0.05 ? 1 : 0;
        }
        assertTrue(needed > 0, "the uncut distance never overshot, so this proved nothing");
    }

    // --- geometry ---

    /** Where a point of the box went: the twist's map undone. */
    private static double[] untwist(double x, double y, double z, double turn) {
        double c = Math.cos(turn * y);
        double s = Math.sin(turn * y);
        return new double[]{c * x + s * z, y, -s * x + c * z};
    }

    private static double box(double x, double y, double z, double hx, double hy, double hz) {
        double qx = Math.abs(x) - hx;
        double qy = Math.abs(y) - hy;
        double qz = Math.abs(z) - hz;
        return length(Math.max(qx, 0), Math.max(qy, 0), Math.max(qz, 0))
                + Math.min(Math.max(qx, Math.max(qy, qz)), 0);
    }

    private static double length(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** vexelray-surface's compiled distance at each point. */
    private static float[] surface(Surface surface, float[][] points) {
        Field field = SurfaceCompiler.compile(surface);
        List<Statement> body = new ArrayList<>(field.lets());
        body.add(new Statement.Return(field.distance()));
        Function distance = new Function("field", new Type.FunctionType(Ir.F32, List.of(Ir.V3)), new Region(body));
        List<Function> module = new ArrayList<>(field.helpers());
        module.add(distance);
        float[][] got = Backends.call("surface", distance, module, new float[1], 1e-4, points);
        float[] out = new float[got.length];
        for (int k = 0; k < out.length; k++) {
            out[k] = got[k][0];
        }
        return out;
    }

    private static float[] row(int object, float[] p) {
        return new float[]{object, p[0], p[1], p[2]};
    }

    private static float[][] points(Random random, float reach) {
        float[][] points = new float[N][3];
        for (float[] p : points) {
            for (int c = 0; c < 3; c++) {
                p[c] = (random.nextFloat() * 2 - 1) * reach;
            }
        }
        return points;
    }
}
