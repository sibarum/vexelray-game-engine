package dev.vexelray.game.render;

import dev.supirvast.vastir.shader.ShaderSource;
import dev.supirvast.vastir.shader.Shaders;
import dev.supirvast.vulkan.Vk;
import dev.vexelray.diag.Diagnostics;
import dev.vexelray.game.render.pipeline.Pass;
import dev.vexelray.game.render.pipeline.PassContext;
import dev.vexelray.game.render.pipeline.PassFrame;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.vulkan.present.GraphicsPipeline;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.function.Function;

/**
 * A pass over the world that covers the whole picture: one fragment stage, of the tables, the frame's numbers and the pictures it
 * reads.
 *
 * @param code   what it runs, once it is known which of its pictures are there
 * @param loader where the game's compiled shaders are found
 */
record ScreenPass(String name, List<Read> reads, List<Write> writes, Function<PassContext, ShaderSource> code,
                  ClassLoader loader, WorldShared world) implements Pass {

    /** One whose code is the same in any pipeline. */
    ScreenPass(String name, List<Read> reads, List<Write> writes, ShaderSource code, ClassLoader loader, WorldShared world) {
        this(name, reads, writes, context -> code, loader, world);
    }

    @Override
    public Drawing make(PassContext context) {
        WorldShared.Live shared = context.shared(world);
        long[] sets = context.pictures() == 0 ? new long[] {shared.layout()}
                : new long[] {shared.layout(), context.pictures()};
        GraphicsPipeline pipeline = new GraphicsPipeline(context.device(), context.renderPass(), 1, 1,
                Shaders.loadOrLower(new ScreenVertex()), "main", compiled(code.apply(context), loader), "main",
                new GraphicsPipeline.Config(0, List.of(), sets, false, Vk.SHADER_STAGE_FRAGMENT_BIT, WorldShared.PUSH_BYTES,
                        true).withColours(context.colours()).withDepth(depth(context)));
        return new Drawing() {
            @Override
            public void record(PassFrame frame) {
                MemorySegment cmd = frame.commandBuffer();
                shared.commands.bindPipeline(cmd, pipeline);
                shared.bindTables(cmd, pipeline);
                if (frame.pictures() != 0) {
                    shared.commands.bindDescriptorSet(cmd, pipeline, 1, frame.pictures());
                }
                shared.push(cmd, pipeline);
                shared.commands.draw(cmd, 3);
            }

            @Override
            public void close() {
                pipeline.close();
            }
        };
    }

    static GraphicsPipeline.Config.Depth depth(PassContext context) {
        return context.hasDepth() ? GraphicsPipeline.Config.Depth.TEST_AND_WRITE : GraphicsPipeline.Config.Depth.NONE;
    }

    /** What the game's build compiled, or if it did not, what is compiled now, which is said. */
    static byte[] compiled(ShaderSource code, ClassLoader loader) {
        if (Shaders.isPrecompiled(code.name(), loader)) {
            return Shaders.load(code.name(), loader);
        }
        Diagnostics.dropped("world-shader:" + code.name(), "the pre-compiled world shader " + code.name(),
                "the jar has none compiled for this composition, lens and march, so it was lowered now instead; build "
                        + "the game with the supirvast plugin's compile-shaders to take this off its startup");
        return Shaders.loadOrLower(code);
    }
}
