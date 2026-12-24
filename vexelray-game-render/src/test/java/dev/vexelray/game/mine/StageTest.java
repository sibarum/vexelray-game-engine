package dev.vexelray.game.mine;

import dev.supirvast.vastir.core.Expr;
import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.game.fractal.Fractals;
import dev.vexelray.game.fractal.MengerStyle;
import dev.vexelray.game.fractal.MengerStyleLayout;
import dev.vexelray.game.math.Motor;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.render.Camera;
import dev.vexelray.game.render.March;
import dev.vexelray.game.render.Pictures;
import dev.vexelray.game.render.WorldPipeline;
import dev.vexelray.game.render.WorldShaders;
import dev.vexelray.game.render.WorldStage;
import dev.vexelray.game.render.pipeline.Picture;
import dev.vexelray.game.render.pipeline.Pipeline;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Scale;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.game.shadelets.BoxStyle;
import dev.vexelray.game.shadelets.BoxStyleLayout;
import dev.vexelray.game.shadelets.CoatStyle;
import dev.vexelray.game.shadelets.CoatStyleLayout;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.Environment;
import dev.vexelray.game.shadelets.MirrorRayStyle;
import dev.vexelray.game.shadelets.MirrorRayStyleLayout;
import dev.vexelray.game.shadelets.Question;
import dev.vexelray.game.shadelets.ShadowRayStyle;
import dev.vexelray.game.shadelets.ShadowRayStyleLayout;
import dev.vexelray.game.shadelets.SkyConesStyle;
import dev.vexelray.game.shadelets.SkyConesStyleLayout;
import dev.vexelray.game.shadelets.SkyStyle;
import dev.vexelray.game.shadelets.SkyStyleLayout;
import dev.vexelray.game.shadelets.SolidStyle;
import dev.vexelray.game.shadelets.SolidStyleLayout;
import dev.vexelray.game.shadelets.SphereStyle;
import dev.vexelray.game.shadelets.SphereStyleLayout;
import dev.vexelray.game.shadelets.SunStyle;
import dev.vexelray.game.shadelets.SunStyleLayout;
import dev.vexelray.game.shadelets.ToneStyle;
import dev.vexelray.game.shadelets.ToneStyleLayout;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.game.shadelets.WorldLook;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.shader.ClipDepth;
import dev.vexelray.shader.Lens;
import dev.vexelray.target.AttachmentFormat;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static dev.vexelray.ir.Ir.v4;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a game does to the picture from outside the engine's package, by what is public and nothing else. */
class StageTest {

    private static final int W = 640;
    private static final int H = 400;
    private static final WorldComposition COMPOSITION = CoreWorld.composition().with(Fractals.ALL);
    private static final Lens LENS = new Lens(1.3, new ClipDepth(0.05, 40));

    private static WorldStage answering(Question question, Scale scale) {
        return new WorldStage("my-" + question.name().toLowerCase(), List.of(Read.of(WorldPipeline.SEEN)),
                List.of(Write.of(WorldPipeline.answer(question).at(scale))), pixel -> pixel.answer(question));
    }

    private static final WorldStage SHADOW = answering(Question.SHADOW, Scale.FULL);
    private static final WorldStage SKY = answering(Question.SKY, Scale.FULL);
    private static final WorldStage MIRROR = answering(Question.MIRROR, Scale.FULL);
    private static final WorldStage HALF = answering(Question.SKY, Scale.HALF);

    private static final double[] RED = {0.9, 0, 0};

    private static final WorldStage LINE = new WorldStage("line", List.of(Read.of(WorldPipeline.SEEN)),
            List.of(Write.over(WorldPipeline.LIGHT)), pixel -> {
        Expr parted = pixel.call(StageTest.class, "mine.svl", "parted", pixel.seen(),
                pixel.picture(WorldPipeline.SEEN, pixel.beside(1, 0)));
        pixel.leave(new Expr.Unary(dev.supirvast.vastir.core.UnaryOp.LOGICAL_NOT, parted));
        return v4(RED[0], RED[1], RED[2], 1);
    });

    /** Where the engine's display has red it has blue, green red and blue green, and no tone. */
    private static final WorldStage SWAPPED = new WorldStage("swapped",
            List.of(Read.of(WorldPipeline.SEEN), Read.of(WorldPipeline.LIGHT)), List.of(),
            pixel -> pixel.call(StageTest.class, "mine.svl", "swapped", pixel.picture(WorldPipeline.LIGHT)));

    private static final class Shaders extends WorldShaders {
        Shaders(WorldStage... stages) {
            super(COMPOSITION, LENS, March.DEFAULT, March.DEFAULT, stages);
        }
    }

    private static final WorldShaders ALL = new Shaders(SHADOW, SKY, MIRROR);
    private static final WorldShaders LOOKS = new Shaders(HALF, LINE, SWAPPED);

    private static WorldTables tables(boolean toned) {
        WorldTables.Builder world = WorldTables.of(COMPOSITION);
        world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(8, 1, 8)),
                SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(0.6f, 0.6f, 0.5f), 0.9f, 0, 0))), 0, -2, 0, 1);
        world.add(WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(3)),
                SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(0.8f, 0.5f, 0.3f), 0.7f, 0, 0))), 0.6f, 0, 0, 1);
        world.add(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)),
                SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(1, 0.7f, 0.3f), 0.2f, 1, 0)),
                CoatStyleLayout.use("coat", new CoatStyle(1, 0.05f))), -1.3f, -0.4f, 0.1f, 0.6f);
        Look.Use shadow = ShadowRayStyleLayout.use("shadow-ray", new ShadowRayStyle(64, 20, 0.5f));
        List<Look.Use> tone = toned ? List.of(ToneStyleLayout.use("tone", new ToneStyle(1.2f))) : List.of();
        return world.environment(new Environment(
                SkyStyleLayout.use("sky", new SkyStyle(Color.rgb(0.1f, 0.2f, 0.7f), Color.rgb(0.5f, 0.7f, 1), Color.rgb(0.2f, 0.1f, 0.1f))),
                List.of(SunStyleLayout.use("sun", new SunStyle(0.45f, 0.8f, -0.55f, Color.WHITE, toned ? 3 : 0.4f, 0.01f))), tone)
                .shaded(shadow, SkyConesStyleLayout.use("sky-cones", new SkyConesStyle(6, 4, 0.6f)))
                .mirroring(MirrorRayStyleLayout.use("mirror-ray", new MirrorRayStyle(64, 20, 0.5f)))).build();
    }

    private static WorldPipeline world(WorldShaders shaders, WorldTables tables) {
        float[] n = new float[Camera.FLOATS];
        Camera.write(Motor.looking(new Vec(2.1f, 1.5f, -3.4f), new Vec(-0.2f, -0.4f, 0.1f), new Vec(0.1f, 1, 0)), (i, v) -> n[i] = v);
        return new WorldPipeline(shaders, tables, i -> n[i]);
    }

    private static Pictures.Picture draw(Pipeline pipeline) {
        return Pictures.draw(W, H, pipeline.technique());
    }

    /** The pixels more than {@code levels} from one another, by a channel. */
    private static int apart(String what, Pictures.Picture a, Pictures.Picture b, int levels) {
        int[] by = new int[256];
        for (int k = 0; k < W * H; k++) {
            int worst = 0;
            for (int c = 0; c < 3; c++) {
                worst = Math.max(worst, Math.abs((a.rgba()[4 * k + c] & 0xFF) - (b.rgba()[4 * k + c] & 0xFF)));
            }
            by[worst]++;
        }
        System.out.printf("[stage] %s: of %d pixels %d differ, %d by more than 1 level, %d by more than 4, %d by more than 16%n", what,
                W * H, W * H - by[0], Arrays.stream(by, 2, 256).sum(), Arrays.stream(by, 5, 256).sum(),
                Arrays.stream(by, 17, 256).sum());
        return Arrays.stream(by, levels + 1, 256).sum();
    }

    /** Each answer worked out in a pass of its own, and all three at once, light the world as when the light asks. */
    @Test
    void anAnswerFromAPictureIsTheOneInLine() {
        WorldPipeline world = world(ALL, tables(true));
        Pictures.Picture inLine = draw(world.standard());
        Pipeline all = world.standard();
        for (WorldStage stage : List.of(SHADOW, SKY, MIRROR)) {
            assertTrue(apart(stage.name(), draw(world.standard().before("light", world.pass(stage))), inLine, 1) <= W * H * 5e-4);
            all = all.before("light", world.pass(stage));
        }
        assertTrue(apart("all three", draw(all), inLine, 1) <= W * H * 5e-4);
    }

    /** At a quarter of the pixels it is nearly the same, edges and all. */
    @Test
    void anAnswerAtHalfTheSizeKeepsItsEdges() {
        WorldPipeline world = world(LOOKS, tables(true));
        Pictures.Picture inLine = draw(world.standard());
        Pictures.Picture half = draw(world.standard().before("light", world.pass(HALF)));
        int far = apart("half the size", half, inLine, 16);
        assertTrue(far <= W * H * 1e-3, far + " pixels are far off");
    }

    /** A line over the light where one thing ends and another begins, and nothing else touched. */
    @Test
    void aStageDrawsOverThePictureInPlaces() {
        WorldPipeline world = world(LOOKS, tables(false));
        Pictures.Picture bare = draw(world.standard());
        Pictures.Picture lined = draw(world.standard().after("light", world.pass(LINE)));
        int line = 0;
        for (int k = 0; k < W * H; k++) {
            boolean same = bare.rgba()[4 * k] == lined.rgba()[4 * k] && bare.rgba()[4 * k + 1] == lined.rgba()[4 * k + 1]
                    && bare.rgba()[4 * k + 2] == lined.rgba()[4 * k + 2];
            if (!same) {
                line++;
                for (int c = 0; c < 3; c++) {
                    assertEquals(RED[c], lined.linear(k % W, k / W, c), 6e-3);
                }
            }
        }
        // Each of the ball and the sponge has two sides over some rows.
        assertTrue(line > H / 2 && line < 8 * H, line + " pixels of line");
    }

    /** Another display: the engine's light through a game's last stage, encoded as every host takes it. */
    @Test
    void aStageTakesTheDisplaysPlace() {
        WorldPipeline world = world(LOOKS, tables(false));
        Pictures.Picture engines = draw(world.standard());
        Pictures.Picture ours = draw(world.standard().replace("display", world.pass(SWAPPED)));
        for (int k = 0; k < W * H; k++) {
            byte[] e = {engines.rgba()[4 * k + 2], engines.rgba()[4 * k], engines.rgba()[4 * k + 1]};
            byte[] o = {ours.rgba()[4 * k], ours.rgba()[4 * k + 1], ours.rgba()[4 * k + 2]};
            assertArrayEquals(e, o, "pixel " + k);
        }
    }

    private static void refused(String saying, org.junit.jupiter.api.function.Executable made) {
        String said = assertThrows(IllegalArgumentException.class, made).getMessage();
        assertTrue(said.contains(saying), said);
    }

    @Test
    void whatCannotBeIsRefusedByName() {
        refused("'my-sky' is not among", () -> world(new Shaders(LINE), tables(false)).pass(SKY));
        refused("two stages are named 'line'", () -> new Shaders(LINE, LINE));
        refused("two stages draw the answer 'sky'", () -> new Shaders(SKY, new WorldStage("other", HALF.reads(), HALF.writes(), HALF.code())));
        refused("if it is there", () -> new WorldStage("maybe", List.of(Read.ifThere(WorldPipeline.AIR)), List.of(), p -> v4(0, 0, 0, 0)));
        refused("draws one colour", () -> new WorldStage("two", List.of(), List.of(Write.of(WorldPipeline.AIR), Write.of(WorldPipeline.LIGHT)),
                p -> v4(0, 0, 0, 0)));
        refused("the answer of that name", () -> new Shaders(new WorldStage("coarse", List.of(),
                List.of(Write.of(new Picture("sky", AttachmentFormat.RGBA32F))), p -> v4(0, 0, 0, 0))));
        refused("does not say it reads 'air'", () -> new Shaders(new WorldStage("blind", List.of(), List.of(),
                p -> p.picture(WorldPipeline.AIR))).shaders());
    }
}
