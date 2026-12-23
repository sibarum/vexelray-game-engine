package dev.vexelray.game.render.pipeline;

import java.util.Objects;

/**
 * A picture a pass draws.
 *
 * @param over whether it draws over what is there, as the second of two passes into one picture must say. The first to draw a
 *             picture in a frame finds it cleared, to 0 or to the far depth, whichever it says
 */
public record Write(Picture picture, boolean over) {

    public Write {
        Objects.requireNonNull(picture, "picture");
    }

    /** One that is this pass's to begin. */
    public static Write of(Picture picture) {
        return new Write(picture, false);
    }

    /** One it adds to, or begins if it is the first. */
    public static Write over(Picture picture) {
        return new Write(picture, true);
    }
}
