package dev.vexelray.game.render;

import dev.supirvast.vastir.shader.Shaders;
import dev.supirvast.vulkan.Vk;
import dev.supirvast.vulkan.VulkanDevice;
import dev.vexelray.canvas.Color;
import dev.vexelray.diag.Diagnostics;
import dev.vexelray.engine.FrameContext;
import dev.vexelray.engine.RenderTechnique;
import dev.vexelray.engine.TechniqueContext;
import dev.vexelray.engine.vulkan.VulkanTechniqueContext;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.vulkan.present.DrawCommands;
import dev.vexelray.vulkan.present.GraphicsPipeline;
import dev.vexelray.vulkan.present.StorageBuffer;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Objects;

import static java.lang.foreign.ValueLayout.JAVA_FLOAT;

/**
 * Draws a world by marching it: a {@link WorldShader} over {@link WorldTables}, from wherever the camera's numbers say in
 * that frame. It covers the whole target, sky included, and with a depth buffer it hides and is hidden by whatever else is
 * drawn there through the same {@link WorldShader#lens lens}.
 *
 * <p>It knows nothing of what hosts it: the numbers are a pane's params, or anything else that has them by place.
 */
public final class WorldTechnique implements RenderTechnique {

    private static final int PUSH_BYTES = WorldShader.PUSH_FLOATS * Float.BYTES;

    private final WorldShader shader;
    private final WorldTables tables;
    private final Camera.Numbers camera;
    private final float[] push = new float[WorldShader.PUSH_FLOATS];

    private GraphicsPipeline pipeline;
    private StorageBuffer buffer;
    private DrawCommands commands;
    private MemorySegment pushed;

    /**
     * @param tables put together for {@code shader}'s composition; uploaded once
     * @param sky    linear, what a ray that meets nothing sees, before the composites; its alpha is not read
     * @param camera the placement, as {@link Camera#write} writes it, read in every frame. Numbers that are all 0, as a
     *               pane's are before they are first set, are no turn at the origin
     */
    public WorldTechnique(WorldShader shader, WorldTables tables, Color sky, Camera.Numbers camera) {
        this.shader = Objects.requireNonNull(shader, "shader");
        this.tables = Objects.requireNonNull(tables, "tables");
        this.camera = Objects.requireNonNull(camera, "camera");
        push[WorldShader.ENVIRONMENT] = tables.environment();
        push[WorldShader.OBJECTS_AT] = tables.objectsAt();
        push[WorldShader.OBJECTS] = tables.objects();
        push[WorldShader.SKY] = sky.r();
        push[WorldShader.SKY + 1] = sky.g();
        push[WorldShader.SKY + 2] = sky.b();
    }

    @Override
    public void realize(TechniqueContext ctx) {
        VulkanDevice device = ((VulkanTechniqueContext) ctx).device();
        if (!Shaders.isPrecompiled(shader.name(), shader.getClass().getClassLoader())) {
            Diagnostics.dropped("world-shader:" + shader.name(), "the pre-compiled world shader " + shader.name(),
                    "the jar has none compiled for this composition, lens and march, so it was lowered now instead; build "
                            + "the game with the supirvast plugin's compile-shaders to take this off its startup");
        }
        float[] floats = tables.floats();
        buffer = new StorageBuffer(device, floats.length, WorldShader.TABLES.binding());
        buffer.update(floats, floats.length);
        pipeline = new GraphicsPipeline(device, ctx.renderPass(), ctx.width(), ctx.height(),
                Shaders.loadOrLower(new WorldShader.Vertex()), "main", Shaders.loadOrLower(shader), "main",
                new GraphicsPipeline.Config(0, List.of(), new long[] {buffer.descriptorSetLayout()}, false,
                        Vk.SHADER_STAGE_FRAGMENT_BIT, PUSH_BYTES, true)
                        .withDepth(ctx.hasDepth() ? GraphicsPipeline.Config.Depth.TEST_AND_WRITE
                                : GraphicsPipeline.Config.Depth.NONE));
        commands = new DrawCommands(device);
        pushed = commands.allocatePushConstants(PUSH_BYTES);
    }

    @Override
    public void record(FrameContext frame) {
        MemorySegment cmd = frame.commandBuffer();
        camera(camera, push);
        push[WorldShader.ASPECT] = frame.width() / (float) Math.max(1, frame.height());
        push[WorldShader.PIXEL] = (float) (1 / (Math.max(1, frame.height()) * shader.lens().focalLength()));
        MemorySegment.copy(push, 0, pushed, JAVA_FLOAT, 0, push.length);
        commands.bindPipeline(cmd, pipeline);
        commands.bindDescriptorSet(cmd, pipeline, 0, buffer.descriptorSet());
        commands.pushFragment(cmd, pipeline, pushed, PUSH_BYTES);
        commands.draw(cmd, 3);
    }

    /** The placement into the front of {@code push}, where every shader here has it, its rotor of length 1. */
    static void camera(Camera.Numbers camera, float[] push) {
        for (int k = 0; k < Camera.FLOATS; k++) {
            push[k] = camera.get(k);
        }
        float s = push[0];
        float yz = push[1];
        float zx = push[2];
        float xy = push[3];
        float size = (float) Math.sqrt(s * s + yz * yz + zx * zx + xy * xy);
        // One blended between two steps is a little short of a turn; one never set is none.
        push[0] = size > 0 ? s / size : 1;
        push[1] = size > 0 ? yz / size : 0;
        push[2] = size > 0 ? zx / size : 0;
        push[3] = size > 0 ? xy / size : 0;
    }

    @Override
    public void close() {
        if (pipeline != null) {
            pipeline.close();
            pipeline = null;
        }
        if (buffer != null) {
            buffer.close();
            buffer = null;
        }
        if (commands != null) {
            commands.close();
            commands = null;
        }
    }
}
