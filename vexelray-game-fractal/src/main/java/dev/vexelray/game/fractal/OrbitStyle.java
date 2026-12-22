package dev.vexelray.game.fractal;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Style;

/**
 * Colour from what a fractal leaves in its traps, both read from 0 to 1.
 *
 * @param near  linear, where the first trap is 0; its alpha is not read
 * @param far   linear, where the first trap is 1 or more
 * @param shade how much darker it gets as the second trap nears 0: 0 not at all, 1 to black
 */
@Style
public record OrbitStyle(Color near, Color far, float shade, float roughness, float metallic) {
}
