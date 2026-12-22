package dev.vexelray.game.fractal;

import dev.vexelray.canvas.shadelet.Style;

/**
 * A Menger sponge that fills the cube from -1 to 1.
 *
 * @param levels how many times it is carved, 0 (a cube) to {@link #MOST}; a fraction counts for nothing. Each level's
 *               smallest tunnel is a third as wide as the one before's, {@code 2 * 3^-levels}
 */
@Style
public record MengerStyle(float levels) {

    /** Past this a tunnel is narrower than single precision places it. */
    public static final int MOST = 12;

    public MengerStyle {
        if (!(levels >= 0 && levels <= MOST)) {
            throw new IllegalArgumentException("a sponge is carved 0 to " + MOST + " times, not " + levels);
        }
    }
}
