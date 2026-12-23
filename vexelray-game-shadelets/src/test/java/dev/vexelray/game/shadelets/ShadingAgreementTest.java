package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.shader.Shadings;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Materials, lights, skies and composites, against the same arithmetic written out here. */
class ShadingAgreementTest {

    private static final float TOLERANCE = 1e-5f;
    private static final SolidStyle CLAY = new SolidStyle(new Color(0.8f, 0.4f, 0.2f, 1), 0.7f, 0, 0.5f);
    private static final SunStyle SUN = new SunStyle(0, 3, 4, new Color(1, 0.9f, 0.5f, 1), 2);
    private static final AmbientStyle AMBIENT = new AmbientStyle(new Color(0.1f, 0.2f, 0.3f, 1));

    private static final WorldLook BALL = WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)),
            SolidStyleLayout.use("solid", CLAY));

    private static final dev.vexelray.canvas.shadelet.Look.Use UNLIT =
            new dev.vexelray.canvas.shadelet.Look.Use("shading:" + Shadings.unlit().id(), new float[0]);

    /**
     * What {@code light.svl} is told of a surface, and what is done with its answer. The answers are its own tests' business:
     * here they are asked for one by one and added up.
     */
    @Test
    void lightsAddUpOverWhatTheMaterialSays() {
        World world = new World(CoreWorld.composition());
        WorldLook look = WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)),
                SolidStyleLayout.use("solid", CLAY), FinishStyleLayout.use("finish", new FinishStyle(0.4f, 0.25f, 1.8f)),
                FilmStyleLayout.use("film", new FilmStyle(400, 1.4f)), CoatStyleLayout.use("coat", new CoatStyle(0.5f, 0.1f)));
        int object = world.add(look, 0, 0, 0, 1);
        var sun = SunStyleLayout.use("sun", SUN);
        var ambient = AmbientStyleLayout.use("ambient", AMBIENT);
        var sky = SkyStyleLayout.use("sky", new SkyStyle(new Color(0.2f, 0.4f, 0.9f, 1), new Color(0.8f, 0.8f, 0.7f, 1),
                new Color(0.2f, 0.1f, 0, 1)));
        int dark = world.table.environment(new Environment(List.of(), List.of()));
        int day = world.table.environment(new Environment(List.of(sun), List.of()));
        int dull = world.table.environment(new Environment(List.of(ambient), List.of()));
        int under = world.table.environment(new Environment(sky, List.of(), List.of()));
        int all = world.table.environment(new Environment(sky, List.of(ambient, sun), List.of()));
        float[][] got = world.shade("shade", 1e-3, shadeRow(object, 1, dark), shadeRow(object, 1, day),
                shadeRow(object, 1, dull), shadeRow(object, 1, under), shadeRow(object, 1, all));
        assertArrayEquals(new float[]{0.4f, 0.2f, 0.1f}, got[0], TOLERANCE, "only what it emits");
        for (int c = 0; c < 3; c++) {
            assertEquals(got[1][c] + got[2][c] + got[3][c] - 2 * got[0][c], got[4][c], 1e-4f, "they add up");
        }

        float[] straight = lighting("straightOn", new float[] {0.8f, 0.4f, 0.2f, 0.25f, 1.8f, 400, 1.4f, COS});
        float[] once = new float[3];
        float[] evenly = new float[3];
        float[] around = new float[3];
        float[] over = lighting("skyOver", new float[] {0, 1, 0, 0.2f, 0.4f, 0.9f, 0.8f, 0.8f, 0.7f, 0.2f, 0.1f, 0});
        float[] mirror = seen(0.4f);
        float[] glaze = seen(0.1f);
        float[] shine = lighting("mirrored", new float[] {straight[0], straight[1], straight[2], COS, 0.4f});
        float taken = 0.5f * lighting("mirrored", new float[] {0.04f, 0.04f, 0.04f, COS, 0.1f})[0];
        float[] toward = {0, 0.6f, 0.8f};
        float[] bright = highlight(toward, straight, 0.4f);
        float[] gloss = highlight(toward, new float[] {0.04f, 0.04f, 0.04f}, 0.1f);
        float[] clay = {0.8f, 0.4f, 0.2f};
        float[] warm = {1, 0.9f, 0.5f};
        float[] dim = {0.1f, 0.2f, 0.3f};
        for (int c = 0; c < 3; c++) {
            float matt = (1 - shine[c]) * clay[c] * 0.75f;
            once[c] = got[0][c] + 2 * warm[c] * ((bright[c] + matt * 0.6f) * (1 - taken) + 0.5f * gloss[c]);
            evenly[c] = got[0][c] + dim[c] * ((shine[c] + matt) * (1 - taken) + taken);
            around[c] = got[0][c] + (shine[c] * mirror[c] + matt * over[c]) * (1 - taken) + taken * glaze[c];
        }
        assertArrayEquals(once, got[1], 1e-4f, "and the sun, at (0, 0.6, 0.8) and twice as strong as its colour");
        assertArrayEquals(evenly, got[2], 1e-4f, "and light from everywhere");
        assertArrayEquals(around, got[3], 1e-4f, "and the sky: a matt part, a mirror and a coat, each its own way");
    }

    /** The eye is off to a side, in {@link #shadeRow}. */
    private static final float COS = 0.8f;

    private static float[] lighting(String function, float[] row) {
        return Backends.call(function, Lighting.CODE.function(function), Lighting.CODE.with(function), new float[1], 1e-3,
                row)[0];
    }

    private static float[] highlight(float[] toward, float[] straight, float roughness) {
        return lighting("highlight", new float[] {0, 1, 0, 0.6f, COS, 0, toward[0], toward[1], toward[2], straight[0],
                straight[1], straight[2], roughness});
    }

    private static float[] seen(float roughness) {
        float[] d = lighting("mostlyAlong", new float[] {0, 1, 0, 0.6f, COS, 0, roughness});
        return lighting("skyAlong", new float[] {d[0], d[1], d[2], roughness, 0.2f, 0.4f, 0.9f, 0.8f, 0.8f, 0.7f, 0.2f, 0.1f, 0});
    }

    /** The world's own answer for a ray that meets nothing, and black where it has no sky. */
    @Test
    void aSkyIsWhatIsThere() {
        World world = new World(CoreWorld.composition());
        int even = world.table.environment(new Environment(
                SkyStyleLayout.use("sky", SkyStyle.even(new Color(0.2f, 0.5f, 1, 1))), List.of(), List.of()));
        int none = world.table.environment(new Environment(List.of(), List.of()));
        float[][] got = world.skyAt("sky", 1e-5, new float[] {even, 0, 1, 0, 0}, new float[] {even, 0.6f, -0.8f, 0, 0.7f},
                new float[] {none, 0, 1, 0, 0});
        assertArrayEquals(new float[] {0.2f, 0.5f, 1}, got[0], TOLERANCE);
        assertArrayEquals(new float[] {0.2f, 0.5f, 1}, got[1], TOLERANCE);
        assertArrayEquals(new float[] {0, 0, 0}, got[2], 0);
    }

    /** A material reads the traps its source left and its object's own values, over the material before it. */
    @Test
    void aMaterialReadsTrapsOverTheOneBefore() {
        World world = new World(CoreWorld.composition().with(TestShadelets.ALL)
                .with(List.of(WorldShadelet.Light.of(Shadings.unlit()))));
        WorldLook look = WorldLook.of(BallStyleLayout.use("ball", new BallStyle(1, 0)),
                SolidStyleLayout.use("solid", CLAY), TintStyleLayout.use("tint", new TintStyle(0)));
        int faint = world.add(look, 0, 0, 0, 1, 1, 0.5f);
        int strong = world.add(look, 0, 0, 0, 1, 1, 3);
        int white = world.table.environment(new Environment(List.of(UNLIT), List.of()));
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
        int unlit = world.table.environment(new Environment(List.of(UNLIT), List.of()));
        assertArrayEquals(new float[]{1.2f, 0.6f, 0.3f},
                world.shade("unlit", 1e-5, shadeRow(object, 1, unlit))[0], TOLERANCE);
    }

    @Test
    void compositesOfTheAirAndOfTheDisplayAreEachTheirOwn() {
        World world = new World(CoreWorld.composition());
        var fog = FogStyleLayout.use("fog", new FogStyle(new Color(0.5f, 0.6f, 0.7f, 1), 0.1f));
        var thicker = FogStyleLayout.use("fog", new FogStyle(new Color(0.1f, 0.2f, 0.3f, 1), 0.2f));
        var tone = ToneStyleLayout.use("tone", new ToneStyle(2));
        int none = world.table.environment(new Environment(List.of(), List.of()));
        int all = world.table.environment(new Environment(
                List.of(SunStyleLayout.use("sun", SUN)), List.of(fog, thicker, tone)));
        float[] colour = {3, 1, 0.25f};
        List<float[]> rows = new ArrayList<>();
        for (int environment : new int[]{none, all}) {
            rows.add(new float[]{3, 1, 0.25f, 0, 0, 1, 7, environment});
        }
        float[][] air = world.air("air", 1e-5, rows.toArray(float[][]::new));
        float[][] shown = world.displayed("displayed", 1e-5, rows.toArray(float[][]::new));
        float[] near = {0.5f, 0.6f, 0.7f};
        float[] far = {0.1f, 0.2f, 0.3f};
        float[] fogged = new float[3];
        float[] toned = new float[3];
        for (int c = 0; c < 3; c++) {
            double first = near[c] + (colour[c] - near[c]) * Math.exp(-0.7);
            fogged[c] = (float) (far[c] + (first - far[c]) * Math.exp(-1.4));
            toned[c] = 2 * colour[c] / (1 + 2 * colour[c]);
        }
        assertArrayEquals(colour, air[0], TOLERANCE);
        assertArrayEquals(colour, shown[0], TOLERANCE);
        assertArrayEquals(fogged, air[1], TOLERANCE, "in order, and no tone");
        assertArrayEquals(toned, shown[1], TOLERANCE, "and no fog");
        assertThrows(IllegalArgumentException.class,
                () -> world.table.environment(new Environment(List.of(), List.of(tone, fog))));
    }

    /** {@code shade}'s arguments at the top of a unit ball, its normal up or down, seen from a side. */
    private static float[] shadeRow(int object, float up, int environment) {
        return new float[]{object, 0, 1, 0, 0, up, 0, 0.6f, COS, 0, 0, 1, 0, 0, environment, 1e-3f};
    }
}
