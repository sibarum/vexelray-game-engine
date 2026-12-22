package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.PerInstance;
import dev.vexelray.canvas.shadelet.Style;

/** A test's source: a sphere whose radius is each object's own, leaving a trap times the look's {@code gain}. */
@Style
public record BallStyle(float gain, @PerInstance float radius) {
}
