package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.shader.Shadings;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** Materials, lights and composites, against the same arithmetic written out here. */
class ShadingAgreementTest {

    private static final float TOLERANCE = 1e-5f;
    private static final SolidStyle CLAY = new SolidStyle(new Color(0.8f, 0.4f, 0.2f, 1), 0.7f, 0, 0.5f);
    private static final SunStyle SUN = new SunStyle(0, 3, 4, new Color(1, 0.9f, 0.5f, 1), 2);
    private static final AmbientStyle SKY = new AmbientStyle(new Color(0.1f, 0.2f, 0.3f, 1));

    private static final WorldLook BALL = WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)),
            SolidStyleLayout.use("solid", CLAY));

    @Test
    void lightsAddUpOverWhatTheMaterialSays() {
        World world = new World(CoreWorld.composition());
        int object = world.add(BALL, 0, 0, 0, 1);
        var sun = SunStyleLayout.use("sun", SUN);
        var sky = AmbientStyleLayout.use("ambient", SKY);
        int dark = world.table.environment(new Environment(List.of(), List.of()));
        int day = world.table.environment(new Environment(List.of(sun), List.of()));
        int both = world.table.environment(new Environment(List.of(sky, sun), List.of()));
        float[][] got = world.shade("shade", 1e-5, shadeRow(object, 1, dark), shadeRow(object, 1, day),
                shadeRow(object, 1, both), shadeRow(object, -1, both));
        // The sun is at (0, 0.6, 0.8), so a surface facing up takes 0.6 of it, twice for its intensity.
        assertArrayEquals(new float[]{0.4f, 0.2f, 0.1f}, got[0], TOLERANCE, "only what it emits");
        assertArrayEquals(new float[]{0.4f + 0.8f * 1.2f, 0.2f + 0.4f * 0.9f * 1.2f, 0.1f + 0.2f * 0.5f * 1.2f},
                got[1], TOLERANCE, "and the sun");
        assertArrayEquals(new float[]{got[1][0] + 0.08f, got[1][1] + 0.08f, got[1][2] + 0.06f}, got[2], TOLERANCE,
                "and the sky");
        assertArrayEquals(new float[]{0.48f, 0.28f, 0.16f}, got[3], TOLERANCE, "facing away from the sun");
    }

    /** A material reads the traps its source left and its object's own values, over the material before it. */
    @Test
    void aMaterialReadsTrapsOverTheOneBefore() {
        World world = new World(CoreWorld.composition().with(TestShadelets.ALL));
        WorldLook look = WorldLook.of(BallStyleLayout.use("ball", new BallStyle(1, 0)),
                SolidStyleLayout.use("solid", CLAY), TintStyleLayout.use("tint", new TintStyle(0)));
        int faint = world.add(look, 0, 0, 0, 1, 1, 0.5f);
        int strong = world.add(look, 0, 0, 0, 1, 1, 3);
        int white = world.table.environment(new Environment(
                List.of(AmbientStyleLayout.use("ambient", new AmbientStyle(new Color(1, 1, 1, 1)))), List.of()));
        float[] a = shadeRow(faint, 1, white);
        float[] b = shadeRow(strong, 1, white);
        a[12] = b[12] = 0.25f;   // the sample's trapA
        float[][] got = world.shade("tint", 1e-5, a, b);
        assertArrayEquals(new float[]{0.4f + 0.1f, 0.2f + 0.05f, 0.1f + 0.025f}, got[0], TOLERANCE);
        assertArrayEquals(new float[]{0.4f + 0.6f, 0.2f + 0.3f, 0.1f + 0.15f}, got[1], TOLERANCE);
    }

    /** One of vexelray-shader's own models, named by its id: unlit is the albedo. */
    @Test
    void aShadingIsALight() {
        World world = new World(CoreWorld.composition().with(List.of(WorldShadelet.Light.of(Shadings.unlit()))));
        int object = world.add(BALL, 0, 0, 0, 1);
        int unlit = world.table.environment(new Environment(List.of(
                new dev.vexelray.canvas.shadelet.Look.Use("shading:" + Shadings.unlit().id(), new float[0])),
                List.of()));
        assertArrayEquals(new float[]{1.2f, 0.6f, 0.3f},
                world.shade("unlit", 1e-5, shadeRow(object, 1, unlit))[0], TOLERANCE);
    }

    @Test
    void compositesRunInOrder() {
        World world = new World(CoreWorld.composition());
        var fog = FogStyleLayout.use("fog", new FogStyle(new Color(0.5f, 0.6f, 0.7f, 1), 0.1f));
        var tone = ToneStyleLayout.use("tone", new ToneStyle(2));
        int none = world.table.environment(new Environment(List.of(), List.of()));
        int fogThenTone = world.table.environment(new Environment(
                List.of(SunStyleLayout.use("sun", SUN)), List.of(fog, tone)));
        int toneThenFog = world.table.environment(new Environment(List.of(), List.of(tone, fog)));
        float[] colour = {3, 1, 0.25f};
        float[] air = {0.5f, 0.6f, 0.7f};
        List<float[]> rows = new ArrayList<>();
        for (int environment : new int[]{none, fogThenTone, toneThenFog}) {
            rows.add(new float[]{3, 1, 0.25f, 0, 0, 1, 7, environment});
        }
        float[][] got = world.composite("composite", 1e-5, rows.toArray(float[][]::new));
        float left = (float) Math.exp(-0.7);
        float[] fogged = new float[3];
        float[] toned = new float[3];
        for (int c = 0; c < 3; c++) {
            float f = air[c] + (colour[c] - air[c]) * left;
            fogged[c] = 2 * f / (1 + 2 * f);
            float t = 2 * colour[c] / (1 + 2 * colour[c]);
            toned[c] = air[c] + (t - air[c]) * left;
        }
        assertArrayEquals(colour, got[0], TOLERANCE);
        assertArrayEquals(fogged, got[1], TOLERANCE);
        assertArrayEquals(toned, got[2], TOLERANCE);
    }

    /** {@code shade}'s arguments at the top of a unit ball, its normal up or down, seen from above. */
    private static float[] shadeRow(int object, float up, int environment) {
        return new float[]{object, 0, 1, 0, 0, up, 0, 0, 1, 0, 0, 1, 0, 0, environment, 1e-3f};
    }
}
