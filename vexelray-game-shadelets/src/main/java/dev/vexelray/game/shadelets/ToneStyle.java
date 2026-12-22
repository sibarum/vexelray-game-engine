package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/** The exposure a colour is multiplied by before it is brought into range. */
@Style
public record ToneStyle(float exposure) {
}
