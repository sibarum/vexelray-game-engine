package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Style;

/**
 * A light from one direction.
 *
 * @param x      the direction toward it, of any length but 0
 * @param colour linear; its alpha is not read
 * @param size   how wide it is to its shadows, as the tangent of half the angle it fills: they are the softer for it. The
 *               real one's is {@link #REAL}
 */
@Style
public record SunStyle(float x, float y, float z, Color colour, float intensity, float size) {

    /** The real sun's size, seen from here. */
    public static final float REAL = 0.00465f;

    /** One of the real sun's size. */
    public SunStyle(float x, float y, float z, Color colour, float intensity) {
        this(x, y, z, colour, intensity, REAL);
    }
}
