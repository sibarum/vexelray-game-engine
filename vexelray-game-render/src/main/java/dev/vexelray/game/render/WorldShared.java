package dev.vexelray.game.render;

import dev.supirvast.vulkan.VulkanDevice;
import dev.vexelray.engine.FrameContext;
import dev.vexelray.game.render.pipeline.Pass;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.shader.Lens;
import dev.vexelray.vulkan.present.DrawCommands;
import dev.vexelray.vulkan.present.GraphicsPipeline;
import dev.vexelray.vulkan.present.StorageBuffer;

import java.lang.foreign.MemorySegment;
import java.util.Objects;

import static java.lang.foreign.ValueLayout.JAVA_FLOAT;

/**
 * What every pass over a world has in common: its tables, uploaded once, and where it is seen from, read once a frame.
 *
 * @param camera the placement, as {@link Camera#write} writes it, read in every frame. Numbers that are all 0, as a pane's are
 *               before they are first set, are no turn at the origin
 */
record WorldShared(WorldTables tables, Camera.Numbers camera, Lens lens) implements Pass.Shared<WorldShared.Live> {

    /** Bytes of the push constants of a pass that covers the picture. */
    static final int PUSH_BYTES = WorldCode.PUSH_FLOATS * Float.BYTES;

    WorldShared {
        Objects.requireNonNull(tables, "tables");
        Objects.requireNonNull(camera, "camera");
        Objects.requireNonNull(lens, "lens");
    }

    @Override
    public Live make(VulkanDevice device) {
        return new Live(device);
    }

    final class Live implements Pass.Shared.Live {
        private final StorageBuffer buffer;
        final DrawCommands commands;
        private final MemorySegment pushed;
        private final float[] push = new float[WorldCode.PUSH_FLOATS];

        private Live(VulkanDevice device) {
            float[] floats = tables.floats();
            buffer = new StorageBuffer(device, floats.length, WorldCode.TABLES.binding());
            buffer.update(floats, floats.length);
            commands = new DrawCommands(device);
            pushed = commands.allocatePushConstants(PUSH_BYTES);
            push[WorldCode.ENVIRONMENT] = tables.environment();
            push[WorldCode.OBJECTS_AT] = tables.objectsAt();
            push[WorldCode.OBJECTS] = tables.objects();
        }

        @Override
        public void frame(FrameContext frame) {
            Camera.read(camera, push);
            push[WorldCode.ASPECT] = frame.width() / (float) Math.max(1, frame.height());
            push[WorldCode.PIXEL] = (float) (1 / (Math.max(1, frame.height()) * lens.focalLength()));
            MemorySegment.copy(push, 0, pushed, JAVA_FLOAT, 0, push.length);
        }

        /** The layout of the set the tables are in, the first of every pipeline's. */
        long layout() {
            return buffer.descriptorSetLayout();
        }

        void bindTables(MemorySegment cmd, GraphicsPipeline pipeline) {
            commands.bindDescriptorSet(cmd, pipeline, 0, buffer.descriptorSet());
        }

        /** This frame's numbers, to the fragment stage of a pass that covers the picture. */
        void push(MemorySegment cmd, GraphicsPipeline pipeline) {
            commands.pushFragment(cmd, pipeline, pushed, PUSH_BYTES);
        }

        /** The numbers {@code from} one to another, for a pass with push constants of its own that start alike. */
        void copy(float[] to, int count) {
            System.arraycopy(push, 0, to, 0, count);
        }

        @Override
        public void close() {
            buffer.close();
            commands.close();
        }
    }
}
