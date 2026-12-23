package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * How much of the sky a surface finds past what stands around it, by cones: a corner is darker than the open, and a cave darker
 * than a corner.
 *
 * @param cones how many directions a surface looks in, each a cone 60 degrees across: 6, the most, cover the half it faces, 4 leave
 *              gaps, and 1 looks straight up from it and no way else. What is seen in a mirror looks in one
 * @param reach how far a thing may be and still shut the sky out, in the world's units
 * @param rest  how much light comes from where the sky is shut out, as a share of what the sky there would have given, times
 *              the surface's own colour: what bounces about in there, which nothing works out. 0 to 1
 */
@Style
public record SkyConesStyle(float cones, float reach, float rest) {

    public SkyConesStyle {
        if (!(cones >= 1 && cones <= 6) || cones != Math.rint(cones)) {
            throw new IllegalArgumentException("a surface looks in 1 to 6 directions, not " + cones);
        }
        if (!(reach > 0) || Float.isInfinite(reach)) {
            throw new IllegalArgumentException("a surface looks some distance around it, not " + reach);
        }
        if (!(rest >= 0 && rest <= 1)) {
            throw new IllegalArgumentException("0 to 1 of the light is left, not " + rest);
        }
    }
}
