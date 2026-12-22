package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.PerInstance;
import dev.vexelray.canvas.shadelet.Style;

/** A test's material: multiplies the albedo under it by the source's trap and each object's {@code amount}. */
@Style
public record TintStyle(@PerInstance float amount) {
}
