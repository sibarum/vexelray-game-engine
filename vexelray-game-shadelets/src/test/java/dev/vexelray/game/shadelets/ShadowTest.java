package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.canvas.Color;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What stands in light's way keeps it off, as much as geometry says: of a sun by rays, of an even sky by solid angle. */
class ShadowTest {

    private static final Color WHITE = new Color(1, 1, 1, 1);
    private static final float EPS = 1e-3f;
    private static final float[] UP = {0, 1, 0};
    private static final float[] VIEW = {0.6f, 0.8f, 0};
    private static final float[] TO_SUN = {0.48f, 0.8f, 0.36f};
    private static final float SIZE = 0.1f;
    private static final float BALL_Y = 1.5f;
    private static final float RADIUS = 0.8f;

    private static final Environment SUNNY = new Environment(List.of(SunStyleLayout.use("sun",
            new SunStyle(TO_SUN[0], TO_SUN[1], TO_SUN[2], WHITE, 1, SIZE))), List.of());
    private static final Environment OVERCAST = new Environment(SkyStyleLayout.use("sky",
            new SkyStyle(WHITE, WHITE, WHITE)), List.of(), List.of());

    private static final WorldLook CHALK = WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)), chalk());

    private static Look.Use chalk() {
        return SolidStyleLayout.use("solid", new SolidStyle(WHITE, 1, 0, 0));
    }

    private static final Look.Use SHADOW = ShadowRayStyleLayout.use("shadow-ray", new ShadowRayStyle(200, 50, 0));

    private static Look.Use cones(float reach, float rest) {
        return SkyConesStyleLayout.use("sky-cones", new SkyConesStyle(6, reach, rest));
    }

    private static WorldLook box(float x, float y, float z) {
        return WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(x, y, z)), chalk());
    }

    /** The share of the light that is left at points of one object, for what the world is as {@code build} makes it. */
    private static float[] left(String name, Environment bare, Look.Use shadow, Look.Use openness,
                                java.util.function.ToIntFunction<WorldTables.Builder> build, List<float[]> points, float[] normal) {
        WorldComposition.Functions functions = CoreWorld.composition().functions(Backends.TABLES);
        float[][][] lit = new float[2][][];
        for (int k = 0; k < 2; k++) {
            WorldTables.Builder world = WorldTables.of(CoreWorld.composition());
            int object = build.applyAsInt(world);
            WorldTables tables = world.environment(k == 0 ? bare : bare.shaded(shadow, openness)).build();
            float[][] rows = points.stream().map(p -> new float[] {object, p[0], p[1], p[2], normal[0], normal[1],
                    normal[2], VIEW[0], VIEW[1], VIEW[2], 0, 1, 0, 0, tables.environment(), EPS}).toArray(float[][]::new);
            lit[k] = Backends.call(name, functions.shade(), functions.all(), tables.floats(), 2e-3, rows);
        }
        float[] share = new float[points.size()];
        for (int k = 0; k < share.length; k++) {
            assertTrue(lit[0][k][1] > 0.1, name + " is lit at all");
            share[k] = lit[1][k][1] / lit[0][k][1];
        }
        return share;
    }

    private static int floor(WorldTables.Builder world) {
        return world.add(box(50, 1, 50), 0, -1, 0, 1);
    }

    private static void ballShadow(boolean shelled) {
        List<float[]> points = new ArrayList<>();
        for (int x = -12; x <= 6; x++) {
            for (int z = -12; z <= 6; z++) {
                points.add(new float[] {x * 0.2f, 0, z * 0.2f});
            }
        }
        float[] left = left(shelled ? "shelled" : "ball", SUNNY, SHADOW, null, world -> {
            if (shelled) {
                world.shelled(CHALK, Shell.box(1.1f, 1.1f, 1.1f), 0, BALL_Y, 0, RADIUS);
            } else {
                world.add(CHALK, 0, BALL_Y, 0, RADIUS);
            }
            return floor(world);
        }, points, UP);
        int dark = 0;
        int half = 0;
        int light = 0;
        for (int k = 0; k < left.length; k++) {
            float[] p = points.get(k);
            double along = -(p[0] * TO_SUN[0] + (p[1] - BALL_Y) * TO_SUN[1] + p[2] * TO_SUN[2]);
            double off = Math.sqrt(p[0] * p[0] + (p[1] - BALL_Y) * (p[1] - BALL_Y) + p[2] * p[2] - along * along);
            // The lamp's cone is this wide where it passes the ball; at a slant to it, a little nearer.
            double miss = (off - RADIUS) / (SIZE * along);
            if (miss < -0.02) {
                assertEquals(0, left[k], 1e-6, "behind the ball at " + k);
                dark++;
            } else if (miss > 1.1) {
                assertEquals(1, left[k], 1e-3, "clear of the ball at " + k);
                light++;
            } else if (miss > 0.1 && miss < 0.9) {
                assertEquals(miss * miss * (3 - 2 * miss), left[k], 0.12, "at its edge, " + k);
                half++;
            }
        }
        assertTrue(dark > 20 && half > 5 && light > 20, dark + " dark, " + half + " half, " + light + " light");
    }

    @Test
    void aBallThrowsTheShadowItsEquationSays() {
        ballShadow(false);
    }

    @Test
    void soDoesWhatIsDrawnThroughItsShell() {
        ballShadow(true);
    }

    /** The sun is behind it, and nothing need stand in the way. A thing in its own shell does not shade the faces of it. */
    @Test
    void aFaceIsDarkOnlyIfItTurnsAway() {
        java.util.function.ToIntFunction<WorldTables.Builder> cube = world -> {
            floor(world);
            return world.shelled(WorldLook.of(FullStyleLayout.use("full", new FullStyle()), chalk()),
                    Shell.box(1, 1, 1), 0, 3, 0, 1);
        };
        List<float[]> top = List.of(new float[] {0, 4, 0}, new float[] {-0.99f, 4, -0.99f}, new float[] {0.99f, 4, 0.99f});
        for (float share : left("top", SUNNY, SHADOW, null, cube, top, UP)) {
            assertEquals(1, share, 1e-5);
        }
    }

    private static float open(String name, java.util.function.ToIntFunction<WorldTables.Builder> build, float reach) {
        return left(name, OVERCAST, null, cones(reach, 0), build, List.of(new float[] {0, 0, 0}), UP)[0];
    }

    /**
     * Of an even sky, a matt surface finds what is left by solid angle and slant: worked out for a plain, a wall and a ball. Six
     * cones are an estimate, as good as this says: a wall shuts out too much, the more the farther it runs, and so does a small
     * thing straight ahead.
     */
    @Test
    void aPointFindsAboutTheSkyThatIsLeft() {
        assertEquals(1, open("plain", ShadowTest::floor, 8), 1e-3);
        // A long wall as high as it is far takes (1 - cos 45) / 2, and one without end a half.
        near((1 + Math.sqrt(0.5)) / 2, open("wall", world -> {
            world.add(box(1, 1, 40), 2, 0, 0, 1);
            return floor(world);
        }, 8), 0.16);
        near(0.5, open("high wall", world -> {
            world.add(box(1, 60, 60), 2, 0, 0, 1);
            return floor(world);
        }, 8), 0.2);
        // One straight above takes its radius over its distance, squared.
        for (float up : new float[] {1.3f, 2, 4}) {
            near(1 - 1 / (up * up), open("ball at " + up, world -> {
                world.add(CHALK, 0, up, 0, 1);
                return floor(world);
            }, 8), 0.2);
        }
    }

    private static void near(double truth, float found, double within) {
        System.out.printf("[openness] %.3f found, %.3f in truth%n", found, truth);
        assertEquals(truth, found, within);
    }

    @Test
    void underALidIsDarkButForWhatBouncesAbout() {
        java.util.function.ToIntFunction<WorldTables.Builder> lid = world -> {
            world.add(box(40, 1, 40), 0, 2, 0, 1);
            return floor(world);
        };
        assertEquals(0, open("lid", lid, 10), 0.02);
        float rest = left("rest", OVERCAST, null, cones(10, 0.5f), lid, List.of(new float[] {0, 0, 0}), UP)[0];
        assertTrue(rest > 0.4 && rest <= 0.5, "half, but for what it would mirror: " + rest);
        // Farther off than it looks, a lid is not there.
        assertEquals(1, open("high lid", world -> {
            world.add(box(40, 1, 40), 0, 40, 0, 1);
            return floor(world);
        }, 10), 1e-3);
    }
}
