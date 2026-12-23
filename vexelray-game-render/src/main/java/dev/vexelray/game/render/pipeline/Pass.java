package dev.vexelray.game.render.pipeline;

import dev.supirvast.vulkan.VulkanDevice;

import java.util.List;

/**
 * One drawing of a frame: what it reads, what it draws, and how. It is a description, and holds nothing of a device's: what
 * does is the {@link Drawing} it makes, one for each place its pipeline is drawn in.
 */
public interface Pass {

    /** What the others, an error and a profile call it: one of its own in a pipeline. */
    String name();

    /** What it samples, in the order {@link PassContext#binding} numbers what is there of it. */
    default List<Read> reads() {
        return List.of();
    }

    /**
     * What it draws: the colours in the order of its shader's outputs, and a depth, wherever it is in the list. All of one
     * size. None is a pass into the host's own target, over what is there, with the host's depth if it has one.
     */
    default List<Write> writes() {
        return List.of();
    }

    /** Makes what draws it. On the render thread, before the first frame. */
    Drawing make(PassContext context);

    /** A pass on a device. */
    interface Drawing extends AutoCloseable {

        /** Draws, in a pass already begun, the viewport and scissor all of what it draws into. Makes nothing, blocks on nothing. */
        void record(PassFrame frame);

        /** After the last frame that used it. */
        @Override
        void close();
    }

    /**
     * What several passes use and none owns, such as a world's tables: made once for all of them, by whichever asks first
     * ({@link PassContext#shared}), told of each frame before any pass is, and closed after them.
     */
    interface Shared<L extends Shared.Live> {

        L make(VulkanDevice device);

        /** It, on a device. */
        interface Live extends AutoCloseable {

            void frame(dev.vexelray.engine.FrameContext frame);

            @Override
            void close();
        }
    }
}
