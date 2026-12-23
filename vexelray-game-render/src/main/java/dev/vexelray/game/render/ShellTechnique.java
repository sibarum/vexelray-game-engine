package dev.vexelray.game.render;

import dev.supirvast.vastir.shader.Shaders;
import dev.supirvast.vulkan.Vk;
import dev.supirvast.vulkan.VulkanDevice;
import dev.vexelray.diag.Diagnostics;
import dev.vexelray.engine.FrameContext;
import dev.vexelray.engine.RenderTechnique;
import dev.vexelray.engine.TechniqueContext;
import dev.vexelray.engine.vulkan.VulkanTechniqueContext;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.shadelets.Shell;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.shader.ClipDepth;
import dev.vexelray.vulkan.present.DrawCommands;
import dev.vexelray.vulkan.present.GraphicsPipeline;
import dev.vexelray.vulkan.present.StorageBuffer;
import dev.vexelray.vulkan.present.VertexBuffer;

import java.lang.foreign.MemorySegment;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static java.lang.foreign.ValueLayout.JAVA_FLOAT;

/**
 * Draws the {@link WorldTables#shells shelled} objects of a world: each one's shell is rasterised, and marched only
 * inside. It shares light, air and depth with a {@link WorldTechnique} over the same tables, camera and lens, before it
 * or after it. It needs a depth buffer: that is how a ray that misses leaves the picture alone.
 */
public final class ShellTechnique implements RenderTechnique {

    private static final int PUSH_BYTES = ShellShader.PUSH_FLOATS * Float.BYTES;
    private static final int STAGES = Vk.SHADER_STAGE_VERTEX_BIT | Vk.SHADER_STAGE_FRAGMENT_BIT;

    private record Corners(int first, int count) {
    }

    private final ShellShader shader;
    private final WorldTables tables;
    private final Camera.Numbers camera;
    private final Map<Shell, Corners> corners = new IdentityHashMap<>();
    private final float[] vertices;
    private final float[] push = new float[ShellShader.PUSH_FLOATS];

    private GraphicsPipeline pipeline;
    private StorageBuffer buffer;
    private VertexBuffer drawn;
    private DrawCommands commands;
    private MemorySegment pushed;

    /**
     * @param tables put together for {@code shader}'s composition; uploaded once
     * @param camera as {@link WorldTechnique} takes it
     */
    public ShellTechnique(ShellShader shader, WorldTables tables, Camera.Numbers camera) {
        this.shader = Objects.requireNonNull(shader, "shader");
        this.tables = Objects.requireNonNull(tables, "tables");
        this.camera = Objects.requireNonNull(camera, "camera");
        int count = 0;
        for (WorldTables.Shelled s : tables.shells()) {
            if (!corners.containsKey(s.shell())) {
                int own = s.shell().faces().stream().mapToInt(f -> 3 * (f.corners().size() - 2)).sum();
                corners.put(s.shell(), new Corners(count, own));
                count += own;
            }
        }
        vertices = new float[count * ShellShader.VERTEX_FLOATS];
        corners.forEach((shell, where) -> {
            int at = where.first() * ShellShader.VERTEX_FLOATS;
            for (Shell.Face face : shell.faces()) {
                List<Vec> c = face.corners();
                for (int k = 2; k < c.size(); k++) {
                    at = put(at, c.getFirst(), face.plane());
                    at = put(at, c.get(k - 1), face.plane());
                    at = put(at, c.get(k), face.plane());
                }
            }
        });
        ClipDepth depth = shader.lens().clipDepth();
        push[ShellShader.ENVIRONMENT] = tables.environment();
        push[ShellShader.FOCAL] = (float) shader.lens().focalLength();
        push[ShellShader.DEPTH] = (float) (depth.far() / (depth.far() - depth.near()));
        push[ShellShader.DEPTH + 1] = (float) (depth.far() * depth.near() / (depth.far() - depth.near()));
    }

    private int put(int at, Vec corner, Shell.Plane plane) {
        vertices[at++] = corner.x();
        vertices[at++] = corner.y();
        vertices[at++] = corner.z();
        vertices[at++] = 0;
        vertices[at++] = plane.normal().x();
        vertices[at++] = plane.normal().y();
        vertices[at++] = plane.normal().z();
        vertices[at++] = plane.distance();
        return at;
    }

    @Override
    public void realize(TechniqueContext ctx) {
        if (!ctx.hasDepth()) {
            throw new IllegalStateException("shells need a target with depth: what a ray misses is left to it");
        }
        if (vertices.length == 0) {
            return;
        }
        VulkanDevice device = ((VulkanTechniqueContext) ctx).device();
        if (!Shaders.isPrecompiled(shader.name(), shader.getClass().getClassLoader())) {
            Diagnostics.dropped("shell-shader:" + shader.name(), "the pre-compiled shell shader " + shader.name(),
                    "the jar has none compiled for this composition, lens and march, so it was lowered now instead; build "
                            + "the game with the supirvast plugin's compile-shaders to take this off its startup");
        }
        float[] floats = tables.floats();
        buffer = new StorageBuffer(device, floats.length, ShellShader.TABLES.binding());
        buffer.update(floats, floats.length);
        drawn = new VertexBuffer(device, vertices);
        pipeline = new GraphicsPipeline(device, ctx.renderPass(), ctx.width(), ctx.height(),
                Shaders.loadOrLower(new ShellShader.Vertex()), "main", Shaders.loadOrLower(shader), "main",
                new GraphicsPipeline.Config(ShellShader.VERTEX_FLOATS * Float.BYTES,
                        List.of(GraphicsPipeline.VertexAttribute.floats(0, 4, 0),
                                GraphicsPipeline.VertexAttribute.floats(1, 4, 4 * Float.BYTES)),
                        new long[] {buffer.descriptorSetLayout()}, false, STAGES, PUSH_BYTES, true)
                        .withDepth(GraphicsPipeline.Config.Depth.TEST_AND_WRITE));
        commands = new DrawCommands(device);
        pushed = commands.allocatePushConstants(PUSH_BYTES);
    }

    @Override
    public void record(FrameContext frame) {
        if (pipeline == null) {
            return;
        }
        MemorySegment cmd = frame.commandBuffer();
        WorldTechnique.camera(camera, push);
        push[ShellShader.ASPECT] = frame.width() / (float) Math.max(1, frame.height());
        push[ShellShader.PIXEL] = (float) (1 / (Math.max(1, frame.height()) * shader.lens().focalLength()));
        commands.bindPipeline(cmd, pipeline);
        commands.bindDescriptorSet(cmd, pipeline, 0, buffer.descriptorSet());
        commands.bindVertexBuffer(cmd, drawn.handle());
        for (WorldTables.Shelled s : tables.shells()) {
            push[ShellShader.OBJECT] = s.object();
            push[ShellShader.PLACE] = s.x();
            push[ShellShader.PLACE + 1] = s.y();
            push[ShellShader.PLACE + 2] = s.z();
            push[ShellShader.SIZE] = s.scale();
            MemorySegment.copy(push, 0, pushed, JAVA_FLOAT, 0, push.length);
            commands.push(cmd, pipeline, STAGES, pushed, PUSH_BYTES);
            Corners c = corners.get(s.shell());
            commands.draw(cmd, c.count(), c.first());
        }
    }

    @Override
    public void close() {
        if (pipeline != null) {
            pipeline.close();
            pipeline = null;
        }
        if (drawn != null) {
            drawn.close();
            drawn = null;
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
