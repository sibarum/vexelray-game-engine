package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Style;

/**
 * One colour all over.
 *
 * @param albedo    linear; its alpha is not read
 * @param emission  how much of the albedo it gives off as light of its own
 */
@Style
public record SolidStyle(Color albedo, float roughness, float metallic, float emission) {
}
