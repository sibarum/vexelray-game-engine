package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/** How far a surface is moved outward, rounding its edges by as much. */
@Style
public record RoundStyle(float radius) {
}
