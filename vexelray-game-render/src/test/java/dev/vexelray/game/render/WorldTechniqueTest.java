package dev.vexelray.game.render;

import dev.supirvast.vastir.core.Builtin;
import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.core.EntryPoint;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.InterfaceVar;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.ShaderStage;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.type.Type;
import dev.supirvast.vulkan.Vk;
import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.engine.FrameContext;
import dev.vexelray.engine.RenderTechnique;
import dev.vexelray.engine.TechniqueContext;
import dev.vexelray.engine.vulkan.VulkanTechniqueContext;
import dev.vexelray.game.fractal.Fractals;
import dev.vexelray.game.fractal.MengerStyle;
import dev.vexelray.game.fractal.MengerStyleLayout;
import dev.vexelray.game.fractal.Twin;
import dev.vexelray.game.math.Motor;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.Environment;
import dev.vexelray.game.shadelets.SphereStyle;
import dev.vexelray.game.shadelets.SphereStyleLayout;
import dev.vexelray.game.shadelets.SkyStyle;
import dev.vexelray.game.shadelets.SkyStyleLayout;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.game.shadelets.WorldLook;
import dev.vexelray.game.shadelets.WorldShadelet;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.ir.Ir;
import dev.vexelray.shader.ClipDepth;
import dev.vexelray.shader.ComposedShader;
import dev.vexelray.shader.Lens;
import dev.vexelray.vulkan.present.DrawCommands;
import dev.vexelray.vulkan.present.GraphicsPipeline;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The marched picture against the CPU twin: through every pixel the twin casts the camera's own ray, and what it meets, and
 * how far off, is what was drawn there. On a real device; skipped where there is none.
 */
class WorldTechniqueTest {

    /** Large, so that half a pixel, where the march stops, is as fine as the twin's answer; every {@link #EACH}th is asked. */
    private static final int W = 900;
    private static final int H = 600;
    private static final int EACH = 10;
    private static final int ASKED = (W / EACH) * (H / EACH);
    private static final double FAR = 40;
    private static final Lens LENS = new Lens(1.3, new ClipDepth(0.05, FAR));

    /** Draws a surface's distance from the eye, over {@link #SPAN}, in place of its colour. */
    private static final WorldShadelet.Composite DISTANCE = new WorldShadelet.Composite() {
        @Override
        public String name() {
            return "distance";
        }

        @Override
        public StyleLayout style() {
            return CoreWorld.TONE.style();
        }

        @Override
        public Expr composite(Expr colour, WorldShadelet.Ray ray, StyleView style) {
            Expr d = Ir.mul(ray.distance(), Ir.f(1 / SPAN));
            return Ir.v3(d, d, d);
        }
    };
    private static final double SPAN = 8;

    private static final WorldComposition COMPOSITION =
            CoreWorld.composition().with(Fractals.ALL).with(List.of(DISTANCE));

    private static final WorldShader SHADER = new WorldShader(COMPOSITION, LENS, March.DEFAULT) {
    };

    /** Off to a side, and rolled, so an axis or a sign mistaken anywhere shows. */
    private static final Camera CAMERA =
            new Camera(Motor.looking(new Vec(2.1f, 1.5f, -2.9f), new Vec(0.2f, -0.1f, 0.1f), new Vec(0.3f, 1, 0.1f)), LENS);

    private static Camera.Numbers numbers(Camera camera) {
        float[] n = new float[Camera.FLOATS];
        Camera.write(camera.placement(), (i, v) -> n[i] = v);
        return i -> n[i];
    }

    private record Scene(WorldTables tables, List<Integer> objects) {

        /** The nearest hit of the ray through a pixel's middle, as near as the twin is asked to come. */
        Optional<Twin.Hit> cast(Twin twin, Camera.Ray ray) {
            Optional<Twin.Hit> best = Optional.empty();
            for (int object : objects) {
                Optional<Twin.Hit> hit = twin.cast(object, ray.from().x(), ray.from().y(), ray.from().z(),
                        ray.along().x(), ray.along().y(), ray.along().z(), (float) FAR, 2e-3f);
                if (hit.isPresent() && (best.isEmpty() || hit.get().along() < best.get().along())) {
                    best = hit;
                }
            }
            return best;
        }
    }

    private static Scene scene() {
        WorldTables.Builder world = WorldTables.of(COMPOSITION);
        int sponge = world.add(WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(3))), 0.4f, 0, 0, 1.2f);
        int ball = world.add(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1))), -1.4f, 0.6f, 0.2f, 0.7f);
        world.environment(new Environment(List.of(), List.of(Look.Use.of("distance", 1f))));
        return new Scene(world.build(), List.of(sponge, ball));
    }

    @Test
    void everyPixelIsWhatTheTwinMeetsAlongTheCamerasRay() {
        Scene scene = scene();
        Pictures.Picture picture = Pictures.draw(W, H,
                new WorldTechnique(SHADER, scene.tables(), numbers(CAMERA)));
        Twin twin = new Twin(COMPOSITION);
        twin.tables(scene.tables().floats());
        int hits = 0;
        int off = 0;
        double worst = 0;
        for (int y = EACH / 2; y < H; y += EACH) {
            for (int x = EACH / 2; x < W; x += EACH) {
                Optional<Twin.Hit> hit = scene.cast(twin, CAMERA.ray(x + 0.5, y + 0.5, W, H));
                double drawn = picture.linear(x, y, 0) * SPAN;
                double expected = hit.map(h -> (double) h.along()).orElse(SPAN);
                hits += hit.isPresent() ? 1 : 0;
                double d = Math.abs(drawn - expected);
                if (d > 0.05) {
                    off++;
                } else {
                    worst = Math.max(worst, d);
                }
            }
        }
        System.out.printf("[picture] %d of %d pixels meet something; %d differ, the rest by %.3f at most%n", hits, ASKED,
                off, worst);
        assertTrue(hits > ASKED / 6 && hits < ASKED, "the view holds both the things and the sky: " + hits);
        // An outline a ray only grazes may fall either way: the march stops within half a pixel, the twin nearer.
        assertTrue(off < ASKED / 50, off + " pixels are not what the twin meets");
    }

    /** A second technique, a wall square to the view, hides exactly what is behind it and nothing nearer. */
    @Test
    void anotherTechniqueHidesWhatIsBehindItAndIsHiddenByWhatIsNearer() {
        double wall = 3.0;
        Scene scene = scene();
        Pictures.Picture picture = Pictures.draw(W, H,
                new WorldTechnique(SHADER, scene.tables(), numbers(CAMERA)), new Wall(wall));
        Twin twin = new Twin(COMPOSITION);
        twin.tables(scene.tables().floats());
        Vec forward = CAMERA.placement().turn().apply(Vec.Z);
        int nearer = 0;
        int behind = 0;
        int off = 0;
        for (int y = EACH / 2; y < H; y += EACH) {
            for (int x = EACH / 2; x < W; x += EACH) {
                Camera.Ray ray = CAMERA.ray(x + 0.5, y + 0.5, W, H);
                double depth = scene.cast(twin, ray).map(h -> h.along() * ray.along().dot(forward)).orElse(FAR);
                if (Math.abs(depth - wall) < 0.03) {
                    continue;
                }
                boolean shown = picture.linear(x, y, 0) == 0 && picture.linear(x, y, 2) == 1;
                nearer += depth < wall ? 1 : 0;
                behind += depth < FAR && depth > wall ? 1 : 0;
                off += shown == depth > wall ? 0 : 1;
            }
        }
        System.out.printf("[depth] %d pixels in front of the wall, %d behind it, %d the wrong way%n", nearer, behind, off);
        assertTrue(nearer > 200 && behind > 200, "the wall stands in the middle of things: " + nearer + ", " + behind);
        assertTrue(off < ASKED / 50, off + " pixels are on the wrong side of the wall");
    }

    /** With nothing set and nothing in it, a world is its sky, encoded as every target of the stack takes colour. */
    @Test
    void anEmptyWorldIsItsSky() {
        WorldTables empty = WorldTables.of(COMPOSITION).environment(new Environment(
                SkyStyleLayout.use("sky", SkyStyle.even(Color.rgb(0.2f, 0.5f, 1))), List.of(), List.of())).build();
        Pictures.Picture picture = Pictures.draw(8, 8,
                new WorldTechnique(SHADER, empty, i -> 0));
        for (int k = 0; k < 64; k++) {
            assertEquals(0.2, picture.linear(k % 8, k / 8, 0), 0.004);
            assertEquals(0.5, picture.linear(k % 8, k / 8, 1), 0.004);
            assertEquals(1.0, picture.linear(k % 8, k / 8, 2), 0.004);
        }
    }

    /** Blue over the whole target at one view depth. */
    private record Wall(double viewZ, Parts parts) implements RenderTechnique {

        private static final class Parts {
            GraphicsPipeline pipeline;
            DrawCommands commands;
        }

        Wall(double viewZ) {
            this(viewZ, new Parts());
        }

        @Override
        public void realize(TechniqueContext ctx) {
            var device = ((VulkanTechniqueContext) ctx).device();
            InterfaceVar colour = InterfaceVar.output("fragColor", 0, Ir.V4);
            Region body = Region.of(
                    new Statement.BuiltinWrite(Builtin.FRAG_DEPTH, LENS.clipDepth().ofViewZ(Ir.f(viewZ))),
                    new Statement.InterfaceWrite(colour, Ir.v4(0, 0, 1, 1)), new Statement.ReturnVoid());
            Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), body);
            byte[] fragment = ComposedShader.lower(ShaderStage.FRAGMENT,
                    new CoreModule().addEntryPoint(EntryPoint.of(main, ShaderStage.FRAGMENT)), "main").spirv();
            byte[] vertex = ComposedShader.lower(ShaderStage.VERTEX, new WorldShader.Vertex().module(), "main").spirv();
            parts.pipeline = new GraphicsPipeline(device, ctx.renderPass(), ctx.width(), ctx.height(), vertex, "main",
                    fragment, "main", new GraphicsPipeline.Config(0, List.of(), new long[0], false,
                    Vk.SHADER_STAGE_FRAGMENT_BIT, 0, true).withDepth(GraphicsPipeline.Config.Depth.TEST_AND_WRITE));
            parts.commands = new DrawCommands(device);
        }

        @Override
        public void record(FrameContext frame) {
            parts.commands.bindPipeline(frame.commandBuffer(), parts.pipeline);
            parts.commands.draw(frame.commandBuffer(), 3);
        }

        @Override
        public void close() {
            parts.pipeline.close();
            parts.commands.close();
        }
    }

    /** Compiled SPIR-V is found by its name, so whatever changes the code has to change that, and nothing else does. */
    @Test
    void aShaderIsNamedByItsCode() {
        assertEquals(SHADER.name(), new WorldShader(COMPOSITION, LENS, March.DEFAULT) {
        }.name());
        List<String> names = List.of(SHADER.name(),
                new WorldShader(COMPOSITION, new Lens(1.2, new ClipDepth(0.05, FAR)), March.DEFAULT) {
                }.name(),
                new WorldShader(COMPOSITION, LENS, new March(77, March.DEFAULT.closest(), March.DEFAULT.trust())) {
                }.name(),
                new WorldShader(CoreWorld.composition().with(Fractals.ALL), LENS, March.DEFAULT) {
                }.name(),
                new WorldShader(WorldComposition.of(CoreWorld.ALL.reversed()), LENS, March.DEFAULT) {
                }.name());
        assertEquals(names.size(), Set.copyOf(names).size(), names::toString);
    }
}
