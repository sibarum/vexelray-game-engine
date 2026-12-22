package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Style;

/**
 * A light from one direction.
 *
 * @param x      the direction toward it, of any length but 0
 * @param colour linear; its alpha is not read
 */
@Style
public record SunStyle(float x, float y, float z, Color colour, float intensity) {
}
