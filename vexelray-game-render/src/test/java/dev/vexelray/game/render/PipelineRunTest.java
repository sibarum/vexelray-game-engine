package dev.vexelray.game.render;

import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.core.EntryPoint;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.InterfaceVar;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.ShaderStage;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.core.Texture;
import dev.supirvast.vastir.lower.CoreToSpirv;
import dev.supirvast.vastir.type.Type;
import dev.supirvast.vulkan.Vk;
import dev.supirvast.vulkan.VulkanDevice;
import dev.vexelray.engine.FrameContext;
import dev.vexelray.engine.embedded.SampledTechniqueHost;
import dev.vexelray.game.render.pipeline.Pass;
import dev.vexelray.game.render.pipeline.PassContext;
import dev.vexelray.game.render.pipeline.PassFrame;
import dev.vexelray.game.render.pipeline.Picture;
import dev.vexelray.game.render.pipeline.Pipeline;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Scale;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.ir.Ir;
import dev.vexelray.target.AttachmentFormat;
import dev.vexelray.vulkan.present.DrawCommands;
import dev.vexelray.vulkan.present.GraphicsPipeline;
import dev.vexelray.vulkan.present.ImageReadback;
import dev.vexelray.vulkan.present.SampledColorTarget;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Passes that know nothing of worlds, run on a device: what each finds in the pictures the others left. */
class PipelineRunTest {

    private static final Picture SUM = new Picture("sum", AttachmentFormat.RGBA16F);
    private static final Picture SMALL = new Picture("small", AttachmentFormat.RGBA8_UNORM, Scale.HALF);
    private static final Picture DEPTH = new Picture("depth", AttachmentFormat.DEPTH32F);
    private static final Picture ABSENT = new Picture("absent", AttachmentFormat.R8_UNORM);

    /** What several passes use: how often it was made, told of a frame, and closed. */
    private static final class Counted implements Pass.Shared<Counted.Live> {
        int made;
        int told;
        int closed;

        @Override
        public Live make(VulkanDevice device) {
            made++;
            return new Live(device);
        }

        final class Live implements Pass.Shared.Live {
            final DrawCommands commands;

            Live(VulkanDevice device) {
                commands = new DrawCommands(device);
            }

            @Override
            public void frame(FrameContext frame) {
                told++;
            }

            @Override
            public void close() {
                closed++;
                commands.close();
            }
        }
    }

    /** Adds a colour to what is there, or with something to read, writes the sum of it. */
    private record Flat(String name, List<Read> reads, List<Write> writes, double[] rgb, Counted counted, List<String> sizes)
            implements Pass {

        @Override
        public Drawing make(PassContext context) {
            Counted.Live shared = context.shared(counted);
            InterfaceVar uv = InterfaceVar.input("vUv", 0, Ir.V2);
            Expr colour = Ir.v4(rgb[0], rgb[1], rgb[2], 1);
            for (Read read : reads) {
                if (context.has(read.picture())) {
                    colour = Ir.add(colour, new Expr.SampleTexture(
                            new Texture(read.picture().name(), 0, context.binding(read.picture())), new Expr.InterfaceRead(uv)));
                }
            }
            Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), Region.of(
                    new Statement.InterfaceWrite(InterfaceVar.output("fragColor", 0, Ir.V4), colour), new Statement.ReturnVoid()));
            byte[] fragment = new CoreToSpirv().lower(
                    new CoreModule().addEntryPoint(EntryPoint.of(main, ShaderStage.FRAGMENT))).toByteArray();
            long[] sets = context.pictures() == 0 ? new long[0] : new long[] {context.pictures()};
            GraphicsPipeline.Config config = new GraphicsPipeline.Config(0, List.of(), sets, false,
                    Vk.SHADER_STAGE_FRAGMENT_BIT, 0, true).withColours(context.colours()).withDepth(ScreenPass.depth(context));
            GraphicsPipeline pipeline = new GraphicsPipeline(context.device(), context.renderPass(), 1, 1,
                    new CoreToSpirv().lower(new ScreenVertex().module()).toByteArray(), "main", fragment, "main",
                    reads.isEmpty() ? config.toAdd() : config);
            return new Drawing() {
                @Override
                public void record(PassFrame frame) {
                    sizes.add(name + " " + frame.width() + "x" + frame.height());
                    shared.commands.bindPipeline(frame.commandBuffer(), pipeline);
                    if (frame.pictures() != 0) {
                        shared.commands.bindDescriptorSet(frame.commandBuffer(), pipeline, 0, frame.pictures());
                    }
                    shared.commands.draw(frame.commandBuffer(), 3);
                }

                @Override
                public void close() {
                    pipeline.close();
                }
            };
        }
    }

    @Test
    void eachPassFindsWhatTheOnesBeforeItLeft() {
        Counted counted = new Counted();
        List<String> sizes = new ArrayList<>();
        Pipeline pipeline = Pipeline.of(
                new Flat("first", List.of(), List.of(Write.over(SUM)), new double[] {0.2, 0, 0}, counted, sizes),
                // It keeps one of its pictures and begins the other.
                new Flat("second", List.of(), List.of(Write.over(SUM), Write.of(DEPTH)), new double[] {0.2, 0.2, 0}, counted, sizes),
                new Flat("small", List.of(), List.of(Write.of(SMALL)), new double[] {0, 0, 0.6}, counted, sizes),
                new Flat("unread", List.of(), List.of(Write.of(ABSENT.at(Scale.FULL))), new double[3], counted, sizes),
                new Flat("last", List.of(Read.of(SUM), Read.of(SMALL).blended()), List.of(), new double[] {0, 0, 0.2}, counted,
                        sizes));
        Pictures.onADevice(device -> {
            try (SampledColorTarget wide = new SampledColorTarget(device, 9, 6, true);
                 SampledColorTarget tall = new SampledColorTarget(device, 5, 12, true);
                 SampledTechniqueHost host = new SampledTechniqueHost(wide, List.of(pipeline.technique()))) {
                host.render(0, 0, 0, 1);
                assertColour(wide);
                assertEquals(List.of("first 9x6", "second 9x6", "small 5x3", "last 9x6"), sizes, "and none that is unread");
                sizes.clear();
                for (SampledColorTarget into : List.of(tall, wide, tall, tall, tall, tall)) {
                    ImageReadback.oneShot(device, cmd -> host.record(cmd, into, 0, 0, 0, 1));
                    assertColour(into);
                }
                assertEquals(List.of("first 5x12", "second 5x12", "small 3x6", "last 5x12"), sizes.subList(0, 4));
                assertEquals(0, counted.closed);
            }
        });
        assertEquals(1, counted.made, "once for all of them");
        assertEquals(7, counted.told, "once a frame");
        assertEquals(1, counted.closed);
    }

    private static void assertColour(SampledColorTarget target) {
        byte[] rgba = target.read();
        for (int k = 0; k < rgba.length; k += 4) {
            assertEquals(0.4 * 255, rgba[k] & 0xFF, 1, "both that add to one picture, once each a frame");
            assertEquals(0.2 * 255, rgba[k + 1] & 0xFF, 1);
            assertEquals(0.8 * 255, rgba[k + 2] & 0xFF, 1, "and the small one, and its own");
        }
    }
}
