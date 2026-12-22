package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/** How far a shape is moved within its object: what a fold then mirrors, or a twist then swings. */
@Style
public record MoveStyle(float x, float y, float z) {
}
