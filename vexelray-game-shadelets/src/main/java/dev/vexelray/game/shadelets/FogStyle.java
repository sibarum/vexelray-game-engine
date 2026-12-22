package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Style;

/**
 * Fog of one density everywhere.
 *
 * @param colour  linear; its alpha is not read
 * @param density how fast it hides things: at {@code 1/density} away, 37% of a colour is left
 */
@Style
public record FogStyle(Color colour, float density) {
}
