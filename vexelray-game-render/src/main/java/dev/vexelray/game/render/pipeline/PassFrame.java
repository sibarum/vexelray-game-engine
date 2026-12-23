package dev.vexelray.game.render.pipeline;

import dev.vexelray.engine.FrameContext;

import java.lang.foreign.MemorySegment;

/** What a pass draws one frame with. The same object every frame, so nothing is kept of it. */
public final class PassFrame {

    FrameContext frame;
    int width;
    int height;
    long pictures;

    PassFrame() {
    }

    public MemorySegment commandBuffer() {
        return frame.commandBuffer();
    }

    /** The frame the host asked for, whose size is not a scaled picture's. */
    public FrameContext frame() {
        return frame;
    }

    /** Of what this pass draws into. */
    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** The descriptor set of the pictures it reads, or 0. */
    public long pictures() {
        return pictures;
    }
}
