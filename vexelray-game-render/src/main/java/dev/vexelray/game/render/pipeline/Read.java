package dev.vexelray.game.render.pipeline;

import java.util.Objects;

/**
 * A picture a pass samples, as the passes before it left it.
 *
 * @param needed whether the pipeline is wrong without it. Of one that is not, a pass asks if it is there
 *               ({@link PassContext#has})
 * @param smooth blended between texels, for one of another size; otherwise the nearest, as it is. A 32-bit picture and a depth
 *               are never blended
 */
public record Read(Picture picture, boolean needed, boolean smooth) {

    public Read {
        Objects.requireNonNull(picture, "picture");
    }

    /** One the pass cannot do without, its texels as they are. */
    public static Read of(Picture picture) {
        return new Read(picture, true, false);
    }

    /** One the pass uses if some pass before it draws it. */
    public static Read ifThere(Picture picture) {
        return new Read(picture, false, false);
    }

    public Read blended() {
        return new Read(picture, needed, true);
    }
}
