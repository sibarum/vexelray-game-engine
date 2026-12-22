package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/** A box about the origin, by half its size on each axis. */
@Style
public record BoxStyle(float halfX, float halfY, float halfZ) {
}
