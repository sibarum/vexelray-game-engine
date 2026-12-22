package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/** Which axes space is mirrored across: 1 to mirror, 0 not to. What is on the positive side is what is kept. */
@Style
public record FoldStyle(float x, float y, float z) {
}
