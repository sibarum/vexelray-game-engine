package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.canvas.shadelet.StyleView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.v4;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a surface asks of the world is answered by whoever the world names: a game's own, nobody, or a number worked out before. */
class AnswersTest {

    private static final Color WHITE = new Color(1, 1, 1, 1);
    private static final float EPS = 1e-3f;
    private static final float[] UP = {0, 1, 0};
    private static final float[] VIEW = {0.6f, 0.8f, 0};
    private static final double[] TINT = {0.5, 0.25, 1};

    private static final WorldShadelet.Shadow BALLS = new WorldShadelet.Shadow() {
        @Override
        public String name() {
            return "balls";
        }

        @Override
        public Expr reaching(WorldShadelet.Asker at, WorldShadelet.Cast to, StyleView style, Space space) {
            return space.call(AnswersTest.class, "answers.svl", "pastBalls", at.seen(), at.but(), at.position(), to.toward());
        }
    };

    private static WorldShadelet.Openness part(String name, double r, double g, double b, double all) {
        return new WorldShadelet.Openness() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Expr left(WorldShadelet.Asker at, StyleView style, Space space) {
                return v4(r, g, b, all);
            }
        };
    }

    private static final WorldShadelet.Mirror TINTED = new WorldShadelet.Mirror() {
        @Override
        public String name() {
            return "tinted";
        }

        @Override
        public Expr found(WorldShadelet.Asker at, WorldShadelet.Look look, StyleView style, Space space) {
            return space.call(AnswersTest.class, "answers.svl", "tinted", look.sky());
        }
    };

    private static final WorldShadelet.Mirror DARK = new WorldShadelet.Mirror() {
        @Override
        public String name() {
            return "dark";
        }

        @Override
        public Expr found(WorldShadelet.Asker at, WorldShadelet.Look look, StyleView style, Space space) {
            return v3(0, 0, 0);
        }
    };

    private static final WorldComposition OURS = CoreWorld.composition().with(List.of(BALLS, part("half", 0.5, 0.25, 1, 0.5),
            TINTED, DARK));

    private static final Look.Use SKY = SkyStyleLayout.use("sky", new SkyStyle(new Color(0.1f, 0.3f, 0.9f, 1),
            new Color(0.6f, 0.7f, 0.9f, 1), new Color(0.2f, 0.1f, 0, 1)));
    private static final Look.Use SUN = SunStyleLayout.use("sun", new SunStyle(0.48f, 0.8f, 0.36f, WHITE, 1, 0.02f));
    private static final Look.Use LOW = SunStyleLayout.use("sun", new SunStyle(-0.6f, 0.5f, 0.1f, WHITE, 0.7f, 0.1f));
    private static final Look.Use RAY = ShadowRayStyleLayout.use("shadow-ray", new ShadowRayStyle(100, 50, 0));
    private static final Look.Use CONES = SkyConesStyleLayout.use("sky-cones", new SkyConesStyle(6, 8, 0.5f));
    private static final Look.Use MIRROR = MirrorRayStyleLayout.use("mirror-ray", new MirrorRayStyle(100, 50, 0));

    private static Look.Use of(String name) {
        return Look.Use.of(name);
    }

    /** A floor whose top is at 0, and a ball in a shell over it. */
    private record Scene(WorldTables tables, int floor, int ball) {

        static Scene of(WorldComposition composition, float roughness, float metallic, float coat, Environment environment) {
            WorldTables.Builder world = WorldTables.of(composition);
            int floor = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(20, 1, 20)),
                    SolidStyleLayout.use("solid", new SolidStyle(new Color(0.8f, 0.6f, 0.4f, 1), roughness, metallic, 0)),
                    CoatStyleLayout.use("coat", new CoatStyle(coat, 0.1f))), 0, -1, 0, 1);
            int ball = world.shelled(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)),
                            SolidStyleLayout.use("solid", new SolidStyle(WHITE, 1, 0, 0))), Shell.box(1.1f, 1.1f, 1.1f),
                    0, 1.5f, 0, 0.8f);
            return new Scene(world.environment(environment).build(), floor, ball);
        }

        float[] row(int object, float[] p, float[] n, float[] view) {
            return new float[] {object, p[0], p[1], p[2], n[0], n[1], n[2], view[0], view[1], view[2], 0, 1, 0, 0,
                    tables.environment(), EPS};
        }

        float[] onFloor(float x, float z) {
            return row(floor, new float[] {x, 0, z}, UP, VIEW);
        }
    }

    private static final WorldComposition.Functions FUNCTIONS = OURS.functions(Backends.TABLES);

    private static float[][] shade(String name, Scene scene, float[]... rows) {
        return Backends.call(name, FUNCTIONS.shade(), FUNCTIONS.all(), scene.tables.floats(), 2e-3, rows);
    }

    private static float[] one(String name, Environment environment) {
        Scene scene = Scene.of(OURS, 0.4f, 0, 0, environment);
        return shade(name, scene, scene.onFloor(3, 3))[0];
    }

    /** Three answers of a game's own, one of them code in its own file that goes over what there is to see. */
    @Test
    void aGameAnswersItself() {
        Environment sunny = new Environment(List.of(SUN), List.of());
        Scene bare = Scene.of(OURS, 1, 0, 0, sunny);
        Scene shaded = Scene.of(OURS, 1, 0, 0, sunny.shaded(of("balls"), null));
        // The ray to the sun goes by the ball's middle from here, and well past it from there.
        float[] behind = {-1.5f * 0.6f, -1.5f * 0.45f};
        float[][] lit = shade("sun", bare, bare.onFloor(behind[0], behind[1]), bare.onFloor(3, 3));
        float[][] left = shade("balls", shaded, shaded.onFloor(behind[0], behind[1]), shaded.onFloor(3, 3));
        assertTrue(lit[0][0] > 0.1);
        assertArrayEquals(new float[3], left[0], 0);
        assertArrayEquals(lit[1], left[1], 0);

        Environment overcast = new Environment(SKY, List.of(), List.of());
        float[] all = one("nobody", overcast);
        float[] matt = one("dark", overcast.mirroring(of("dark")));
        float[] half = one("half", overcast.shaded(null, of("half")));
        float[] tinted = one("tinted", overcast.mirroring(of("tinted")));
        for (int c = 0; c < 3; c++) {
            float mirrored = all[c] - matt[c];
            assertTrue(mirrored > 1e-3 && matt[c] > 0.05, "both are there to be told apart");
            assertEquals(matt[c] * TINT[c] + mirrored * 0.5, half[c], 1e-5, "of the sky, by colour, and the mirror by the whole");
            assertEquals(matt[c] + mirrored * TINT[c], tinted[c], 1e-5);
        }
    }

    /** What is seen in a mirror asks others, and the thing itself is none the darker for it. */
    @Test
    void whatIsInAMirrorAsksItsOwn() {
        WorldShadelet.Shadow never = new WorldShadelet.Shadow() {
            @Override
            public String name() {
                return "never";
            }

            @Override
            public Expr reaching(WorldShadelet.Asker at, WorldShadelet.Cast to, StyleView style, Space space) {
                return f(0);
            }
        };
        WorldComposition.Functions functions = CoreWorld.composition().with(List.of(never)).functions(Backends.TABLES);
        Environment sunny = new Environment(List.of(SunStyleLayout.use("sun", new SunStyle(0, 0.5f, 1, WHITE, 1))), List.of());
        float[][][] got = new float[2][][];
        for (int k = 0; k < 2; k++) {
            Scene scene = Scene.of(CoreWorld.composition().with(List.of(never)), 0, 1, 0,
                    k == 0 ? sunny.mirroring(MIRROR) : sunny.mirroring(MIRROR, of("never"), null));
            // A look down at the floor whose mirror looks back up at the lit side of the ball, and one at the ball.
            float[] low = {0, 0.6f, -0.8f};
            float[] at = {0, 0, 2};
            got[k] = Backends.call("in a mirror", functions.shade(), functions.all(), scene.tables.floats(), 2e-3,
                    scene.row(scene.floor, at, UP, new float[] {0, 0.6f, 0.8f}),
                    scene.row(scene.ball, new float[] {0, 1.5f, 0.8f}, new float[] {0, 0, 1}, new float[] {-low[0], -low[1], -low[2]}));
        }
        assertTrue(got[0][0][0] > 0.05, "the mirror shows the ball: " + got[0][0][0]);
        assertEquals(0, got[1][0][0], 1e-4, "but for the glint of the sun on the floor itself");
        assertArrayEquals(got[0][1], got[1][1], 0);
    }

    /** Answered ahead by its own function and handed in, as a pass would that keeps it in a picture, it is the same light. */
    @Test
    void anAnswerHandedInIsAsGoodAsOneAskedInLine() {
        // A light that throws no shadow stands between two that do, and is counted.
        Environment environment = new Environment(SKY, List.of(SUN, AmbientStyleLayout.use("ambient",
                new AmbientStyle(new Color(0.1f, 0, 0, 1))), LOW), List.of()).shaded(RAY, CONES).mirroring(MIRROR);
        Scene scene = Scene.of(OURS, 0.2f, 0.5f, 0.7f, environment);
        List<float[]> points = new ArrayList<>();
        for (int x = -3; x <= 3; x++) {
            for (int z = -2; z <= 2; z++) {
                points.add(scene.onFloor(x * 0.5f, z * 0.5f));
            }
        }
        float[][] rows = points.toArray(float[][]::new);
        float[] tables = scene.tables.floats();
        float[][] inLine = shade("in line", scene, rows);
        float[][] handed = new float[rows.length][];
        for (int k = 0; k < rows.length; k++) {
            handed[k] = rows[k];
        }
        for (Question question : Question.values()) {
            Function asked = FUNCTIONS.asked().get(question);
            List<Function> module = new ArrayList<>(FUNCTIONS.all());
            module.add(asked);
            float[][] answers = Backends.call(question.name(), asked, module, tables, 5e-3, rows);
            float least = 1;
            float most = 0;
            for (int k = 0; k < rows.length; k++) {
                float[] both = new float[handed[k].length + 4];
                System.arraycopy(handed[k], 0, both, 0, handed[k].length);
                System.arraycopy(answers[k], 0, both, handed[k].length, 4);
                handed[k] = both;
                least = Math.min(least, answers[k][0]);
                most = Math.max(most, answers[k][0]);
            }
            assertTrue(most - least > 0.1, question + " is not the same all over: " + least + " to " + most);
        }
        WorldComposition.Functions given = OURS.functions(Backends.TABLES, EnumSet.allOf(Question.class));
        float[][] got = Backends.call("handed in", given.shade(), given.all(), tables, 2e-3, handed);
        for (int k = 0; k < rows.length; k++) {
            assertArrayEquals(inLine[k], got[k], 1e-6f, "point " + k);
        }
    }

    /** A game that wants none of it leaves the code out, and a world that names them all the same is lit as if by nobody. */
    @Test
    void aCompositionWithoutThemHasNobody() {
        WorldComposition plain = WorldComposition.of(CoreWorld.ALL.stream().filter(s -> !(s instanceof WorldShadelet.Shadow
                || s instanceof WorldShadelet.Openness || s instanceof WorldShadelet.Mirror)).toList());
        WorldComposition.Functions functions = plain.functions(Backends.TABLES);
        assertTrue(functions.all().size() < FUNCTIONS.all().size());
        Environment environment = new Environment(SKY, List.of(SUN), List.of());
        Scene without = Scene.of(plain, 0.2f, 0.5f, 0.7f, environment.shaded(RAY, CONES).mirroring(MIRROR));
        Scene nobody = Scene.of(OURS, 0.2f, 0.5f, 0.7f, environment);
        float[][] got = Backends.call("without", functions.shade(), functions.all(), without.tables.floats(), 2e-3,
                without.onFloor(0, 0), without.onFloor(-0.9f, -0.7f));
        float[][] wanted = shade("nobody", nobody, nobody.onFloor(0, 0), nobody.onFloor(-0.9f, -0.7f));
        assertArrayEquals(wanted[0], got[0], 1e-6f);
        assertArrayEquals(wanted[1], got[1], 1e-6f);
    }

    @Test
    void twoFunctionsOfOneNameAreRefused() {
        WorldComposition clash = CoreWorld.composition().with(List.of(new WorldShadelet.Shadow() {
            @Override
            public String name() {
                return "clash";
            }

            @Override
            public Expr reaching(WorldShadelet.Asker at, WorldShadelet.Cast to, StyleView style, Space space) {
                return space.call(AnswersTest.class, "clash.svl", "reaching", i(1));
            }
        }));
        var refused = assertThrows(IllegalArgumentException.class, () -> clash.functions(Backends.TABLES));
        assertTrue(refused.getMessage().contains("'reaching'"), refused.getMessage());
    }
}
