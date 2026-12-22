package dev.vexelray.game.fractal;

import dev.vexelray.canvas.shadelet.Style;

/**
 * A Mandelbulb about the origin, its poles on the z axis: every point {@code c} whose orbit {@code z -> z^power + c},
 * from {@code z = c}, is still within 2 of the origin after so many iterations. It reaches at most
 * {@code 4^(1/power)} from the origin, 1.19 at the usual power of 8.
 *
 * <p>Both numbers count by their whole part. A power between two whole ones would tear the shape open along a half
 * plane, where no distance could be promised.
 *
 * @param power      2 or more; 8 is the one usually drawn
 * @param iterations 1 to {@link #MOST}. More is a smaller solid with finer detail, inside the one with fewer
 */
@Style
public record MandelbulbStyle(float power, float iterations) {

    /** The most iterations: the shader keeps an orbit this long. */
    public static final int MOST = 12;

    public MandelbulbStyle {
        if (!(power >= 2 && power <= 32)) {
            throw new IllegalArgumentException("a Mandelbulb's power is 2 to 32, not " + power);
        }
        if (!(iterations >= 1 && iterations <= MOST)) {
            throw new IllegalArgumentException("a Mandelbulb is iterated 1 to " + MOST + " times, not " + iterations);
        }
    }
}
