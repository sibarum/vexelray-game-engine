package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * A clear coat, as varnish, wet or polish: a second, colourless highlight over whatever the materials before it say. It
 * lies on the surface itself, so relief under it leans what it covers and not the coat.
 *
 * @param amount    how much of the surface is under it: 0 none, 1 all
 * @param roughness its own: 0 is polished
 */
@Style
public record CoatStyle(float amount, float roughness) {
}
