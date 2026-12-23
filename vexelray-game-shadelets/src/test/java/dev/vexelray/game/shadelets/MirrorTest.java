package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.canvas.Color;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A mirror shows what is there: on a flat one, each point sends to the eye what the thing its ray meets sends to it, where
 * that is worked out here from the ball's own equation.
 */
class MirrorTest {

    private static final Color WHITE = new Color(1, 1, 1, 1);
    private static final float BALL_Y = 1.5f;
    private static final float RADIUS = 0.8f;
    private static final float EPS = 1e-3f;

    private static final Environment SCENE = new Environment(
            SkyStyleLayout.use("sky", new SkyStyle(new Color(0.1f, 0.3f, 0.9f, 1), new Color(0.6f, 0.7f, 0.9f, 1),
                    new Color(0.2f, 0.1f, 0, 1))),
            List.of(SunStyleLayout.use("sun", new SunStyle(0.3f, 1, 0.2f, WHITE, 1))), List.of());

    private static final class Scene {
        final WorldTables tables;
        final WorldComposition.Functions functions = CoreWorld.composition().functions(Backends.TABLES);
        final int floor;
        final int ball;

        /** A floor whose top is at 0 and a matt ball over it, the ball whole or in a shell that is drawn instead. */
        Scene(float roughness, float metallic, CoatStyle coat, Look.Use mirror, boolean shelled) {
            WorldTables.Builder world = WorldTables.of(CoreWorld.composition());
            floor = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(20, 1, 20)),
                    SolidStyleLayout.use("solid", new SolidStyle(metallic > 0 ? WHITE : new Color(0, 0, 0, 1), roughness,
                            metallic, 0)), CoatStyleLayout.use("coat", coat)), 0, -1, 0, 1);
            WorldLook clay = WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)),
                    SolidStyleLayout.use("solid", new SolidStyle(new Color(0.9f, 0.3f, 0.1f, 1), 1, 0, 0)));
            ball = shelled ? world.shelled(clay, Shell.box(1.1f, 1.1f, 1.1f), 0, BALL_Y, 0, RADIUS)
                    : world.add(clay, 0, BALL_Y, 0, RADIUS);
            tables = world.environment(SCENE.mirroring(mirror)).build();
        }

        float[][] shade(String name, List<float[]> rows) {
            return Backends.call(name, functions.shade(), functions.all(), tables.floats(), 2e-3,
                    rows.toArray(float[][]::new));
        }

        float[][] sky(List<float[]> rows) {
            return Backends.call("sky", functions.skyAt(), functions.all(), tables.floats(), 1e-3,
                    rows.toArray(float[][]::new));
        }

        float[] row(int object, float[] p, float[] n, float[] view, float distance) {
            return new float[] {object, p[0], p[1], p[2], n[0], n[1], n[2], view[0], view[1], view[2], distance, 1, 0, 0,
                    tables.environment(), EPS};
        }
    }

    private static final Look.Use FAR = MirrorRayStyleLayout.use("mirror-ray", new MirrorRayStyle(200, 50, 0));
    private static final CoatStyle BARE = new CoatStyle(0, 0);

    /** Points of the floor under one eye, and the ray each sends up. */
    private static List<float[]> floorPoints() {
        List<float[]> points = new ArrayList<>();
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                points.add(new float[] {x * 0.31f, 0, z * 0.31f});
            }
        }
        return points;
    }

    private static final float[] UP = {0, 1, 0};
    private static final float[] VIEW = {0.48f, 0.8f, 0.36f};
    private static final float[] ALONG = {-0.48f, 0.8f, -0.36f};

    /** How far up its ray a point meets the ball, below 0 if it does not; and how near an edge it comes, squared. */
    private static double[] ball(float[] p) {
        double b = ALONG[0] * p[0] + ALONG[1] * (p[1] - BALL_Y) + ALONG[2] * p[2];
        double c = p[0] * p[0] + (p[1] - BALL_Y) * (p[1] - BALL_Y) + p[2] * p[2] - RADIUS * RADIUS;
        double inside = b * b - c;
        return new double[] {inside < 0 ? -1 : -b - Math.sqrt(inside), inside};
    }

    private static void mirrors(Scene scene, float share, String what) {
        List<float[]> floor = new ArrayList<>();
        List<float[]> met = new ArrayList<>();
        List<float[]> sky = new ArrayList<>();
        List<Boolean> hits = new ArrayList<>();
        for (float[] p : floorPoints()) {
            double[] hit = ball(p);
            if (Math.abs(hit[1]) < 0.06) {
                continue;   // an outline, where a ray this wide tells no more than that it is one
            }
            floor.add(scene.row(scene.floor, p, UP, VIEW, 0));
            float t = (float) Math.max(hit[0], 0);
            float[] at = {p[0] + ALONG[0] * t, p[1] + ALONG[1] * t, p[2] + ALONG[2] * t};
            float[] n = {at[0] / RADIUS, (at[1] - BALL_Y) / RADIUS, at[2] / RADIUS};
            hits.add(hit[1] > 0);
            met.add(scene.row(scene.ball, at, n, new float[] {-ALONG[0], -ALONG[1], -ALONG[2]}, 0));
            sky.add(new float[] {scene.tables.environment(), ALONG[0], ALONG[1], ALONG[2], 0});
        }
        float[][] got = scene.shade(what, floor);
        float[][] ball = scene.shade("itself", met);
        float[][] above = scene.sky(sky);
        long seen = hits.stream().filter(h -> h).count();
        assertTrue(seen > 20 && seen < got.length - 20, "some see the ball and some the sky: " + seen);
        for (int k = 0; k < got.length; k++) {
            float[] there = hits.get(k) ? ball[k] : above[k];
            for (int c = 0; c < 3; c++) {
                assertEquals(share * there[c], got[k][c], 0.02, what + " " + k + (hits.get(k) ? ", the ball" : ", the sky"));
            }
        }
    }

    @Test
    void aFlatMirrorShowsWhatIsThere() {
        mirrors(new Scene(0, 1, BARE, FAR, false), 1, "mirror");
    }

    /** What is drawn through its shell is in the world all the same. */
    @Test
    void itShowsWhatIsDrawnThroughItsShell() {
        mirrors(new Scene(0, 1, BARE, FAR, true), 1, "shelled");
    }

    /** A coat is a mirror of its own, over a surface too rough to be one, that shows as little as a coat does. */
    @Test
    void aCoatMirrorsToo() {
        Scene bare = new Scene(1, 0, BARE, FAR, false);
        Scene coated = new Scene(1, 0, new CoatStyle(1, 0), FAR, false);
        // Straight down on the point below the ball, and from there on a clear sky: the coat's share is the same.
        float[] under = coated.row(coated.floor, new float[] {0, 0, 0}, UP, UP, 0);
        float[] open = coated.row(coated.floor, new float[] {9, 0, 9}, UP, UP, 0);
        float[][] got = coated.shade("coat", List.of(under, open));
        float[][] without = bare.shade("no coat", List.of(under, open));
        float[] ball = coated.shade("the ball", List.of(coated.row(coated.ball, new float[] {0, BALL_Y - RADIUS, 0},
                new float[] {0, -1, 0}, new float[] {0, -1, 0}, 0)))[0];
        float[] sky = coated.sky(List.of(new float[] {coated.tables.environment(), 0, 1, 0, 0}))[0];
        for (int c = 0; c < 3; c++) {
            // 0.04 of it, and as much less of what is under the coat.
            assertEquals(0.04 * (ball[c] - sky[c]) , (got[0][c] - without[0][c]) - (got[1][c] - without[1][c]), 2e-3);
        }
    }

    /** With nothing said of mirrors, or on a surface too rough, the ball might as well not be there. */
    @Test
    void withoutARayItIsTheSky() {
        for (Scene scene : List.of(new Scene(0, 1, BARE, null, false), new Scene(0.7f, 1, BARE, FAR, false))) {
            float[][] got = scene.shade("no ray", List.of(scene.row(scene.floor, new float[] {0, 0, 0}, UP, UP, 0),
                    scene.row(scene.floor, new float[] {15, 0, 15}, UP, UP, 0)));
            for (int c = 0; c < 3; c++) {
                assertEquals(got[1][c], got[0][c], 1e-5);
            }
        }
    }
}
