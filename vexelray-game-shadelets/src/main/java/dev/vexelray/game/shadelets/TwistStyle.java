package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * A turn about the y axis that grows with height.
 *
 * @param turn   radians a unit of height
 * @param extent the farthest what is twisted reaches from the y axis: how much a step must be cut depends on it, and one
 *               given too small lets a march step through the surface
 */
@Style
public record TwistStyle(float turn, float extent) {
}
