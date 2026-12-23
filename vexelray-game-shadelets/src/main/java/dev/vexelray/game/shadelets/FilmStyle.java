package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * A film thin enough for light to be in and out of step with itself, as on a soap bubble, oil or tempered steel: the colour
 * a surface reflects goes by the angle it is seen at. It shows most on what reflects much, and is seen in a sharp highlight or a sky.
 *
 * @param thickness in nanometres: colours are strongest from about 200 to 700, and 0 is no film
 * @param ior       its index of refraction, above 1: water is 1.33, oil 1.5
 */
@Style
public record FilmStyle(float thickness, float ior) {

    public FilmStyle {
        if (!(thickness >= 0) || !(ior > 1)) {
            throw new IllegalArgumentException("a film has a thickness, 0 or more, and an index above 1, not " + thickness
                    + " and " + ior);
        }
    }
}
