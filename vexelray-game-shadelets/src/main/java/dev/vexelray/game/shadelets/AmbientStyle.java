package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Style;

/** Light from everywhere, evenly; its alpha is not read. */
@Style
public record AmbientStyle(Color colour) {
}
