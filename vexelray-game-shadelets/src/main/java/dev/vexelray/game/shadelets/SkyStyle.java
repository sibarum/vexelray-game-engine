package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Style;

/**
 * A sky in three colours, linear and as bright as wanted; their alphas are not read. It has no sun in it: that is a
 * light's.
 *
 * @param zenith  straight up
 * @param horizon just above the horizon
 * @param ground  everything below it
 */
@Style
public record SkyStyle(Color zenith, Color horizon, Color ground) {

    /** The same all around. */
    public static SkyStyle even(Color colour) {
        return new SkyStyle(colour, colour, colour);
    }
}
