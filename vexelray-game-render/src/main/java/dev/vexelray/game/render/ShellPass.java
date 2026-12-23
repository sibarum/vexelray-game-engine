package dev.vexelray.game.render;

import dev.supirvast.vastir.shader.ShaderSource;
import dev.supirvast.vastir.shader.Shaders;
import dev.supirvast.vulkan.Vk;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.render.pipeline.Pass;
import dev.vexelray.game.render.pipeline.PassContext;
import dev.vexelray.game.render.pipeline.PassFrame;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.game.shadelets.Shell;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.shader.ClipDepth;
import dev.vexelray.vulkan.present.GraphicsPipeline;
import dev.vexelray.vulkan.present.VertexBuffer;

import java.lang.foreign.MemorySegment;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.ValueLayout.JAVA_FLOAT;

/**
 * Draws the {@link WorldTables#shells shelled} objects of a world: each one's shell is rasterised, and marched only inside.
 *
 * @param loader where the game's compiled shaders are found
 */
record ShellPass(String name, List<Write> writes, ShaderSource code, ClassLoader loader, WorldShared world) implements Pass {

    private static final int PUSH_BYTES = ShellCode.PUSH_FLOATS * Float.BYTES;
    private static final int STAGES = Vk.SHADER_STAGE_VERTEX_BIT | Vk.SHADER_STAGE_FRAGMENT_BIT;

    private record Corners(int first, int count) {
    }

    @Override
    public Drawing make(PassContext context) {
        return world.tables().shells().isEmpty() ? new Nothing() : new Shells(context);
    }

    /** What a world with no shells in it draws. */
    private static final class Nothing implements Drawing {
        @Override
        public void record(PassFrame frame) {
        }

        @Override
        public void close() {
        }
    }

    private final class Shells implements Drawing {
        private final Map<Shell, Corners> corners = new IdentityHashMap<>();
        private final float[] push = new float[ShellCode.PUSH_FLOATS];
        private final WorldShared.Live shared;
        private final VertexBuffer drawn;
        private final GraphicsPipeline pipeline;
        private final MemorySegment pushed;

        Shells(PassContext context) {
            shared = context.shared(world);
            ClipDepth depth = world.lens().clipDepth();
            push[ShellCode.FOCAL] = (float) world.lens().focalLength();
            push[ShellCode.DEPTH] = (float) (depth.far() / (depth.far() - depth.near()));
            push[ShellCode.DEPTH + 1] = (float) (depth.far() * depth.near() / (depth.far() - depth.near()));
            drawn = new VertexBuffer(context.device(), vertices());
            pipeline = new GraphicsPipeline(context.device(), context.renderPass(), 1, 1,
                    Shaders.loadOrLower(new ShellCode.Vertex()), "main", ScreenPass.compiled(code, loader), "main",
                    new GraphicsPipeline.Config(ShellCode.VERTEX_FLOATS * Float.BYTES,
                            List.of(GraphicsPipeline.VertexAttribute.floats(0, 4, 0),
                                    GraphicsPipeline.VertexAttribute.floats(1, 4, 4 * Float.BYTES)),
                            new long[] {shared.layout()}, false, STAGES, PUSH_BYTES, true)
                            .withColours(context.colours()).withDepth(ScreenPass.depth(context)));
            pushed = shared.commands.allocatePushConstants(PUSH_BYTES);
        }

        /** Every shell's faces as triangles, each shell's once however many objects are in it. */
        private float[] vertices() {
            int count = 0;
            for (WorldTables.Shelled s : world.tables().shells()) {
                if (!corners.containsKey(s.shell())) {
                    int own = s.shell().faces().stream().mapToInt(f -> 3 * (f.corners().size() - 2)).sum();
                    corners.put(s.shell(), new Corners(count, own));
                    count += own;
                }
            }
            float[] vertices = new float[count * ShellCode.VERTEX_FLOATS];
            corners.forEach((shell, where) -> {
                int at = where.first() * ShellCode.VERTEX_FLOATS;
                for (Shell.Face face : shell.faces()) {
                    List<Vec> c = face.corners();
                    for (int k = 2; k < c.size(); k++) {
                        at = put(vertices, at, c.getFirst(), face.plane());
                        at = put(vertices, at, c.get(k - 1), face.plane());
                        at = put(vertices, at, c.get(k), face.plane());
                    }
                }
            });
            return vertices;
        }

        private static int put(float[] vertices, int at, Vec corner, Shell.Plane plane) {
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
        public void record(PassFrame frame) {
            MemorySegment cmd = frame.commandBuffer();
            // The camera, the aspect and a pixel's width are first in both.
            shared.copy(push, ShellCode.OBJECT);
            shared.commands.bindPipeline(cmd, pipeline);
            shared.bindTables(cmd, pipeline);
            shared.commands.bindVertexBuffer(cmd, drawn.handle());
            for (WorldTables.Shelled s : world.tables().shells()) {
                push[ShellCode.OBJECT] = s.object();
                push[ShellCode.PLACE] = s.x();
                push[ShellCode.PLACE + 1] = s.y();
                push[ShellCode.PLACE + 2] = s.z();
                push[ShellCode.SIZE] = s.scale();
                MemorySegment.copy(push, 0, pushed, JAVA_FLOAT, 0, push.length);
                shared.commands.push(cmd, pipeline, STAGES, pushed, PUSH_BYTES);
                Corners c = corners.get(s.shell());
                shared.commands.draw(cmd, c.count(), c.first());
            }
        }

        @Override
        public void close() {
            pipeline.close();
            drawn.close();
        }
    }
}
