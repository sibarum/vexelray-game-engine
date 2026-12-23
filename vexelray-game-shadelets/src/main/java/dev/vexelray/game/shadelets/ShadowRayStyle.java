package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * Shadows by rays: from every lit surface one is marched to each light that casts them ({@link WorldShadelet.Light#cast}).
 *
 * @param steps the most steps a ray takes past one thing, a whole number. One that runs out of them is taken to have got through
 * @param reach how far a thing may be from a shadow it throws, in the world's units
 * @param trust the least share of an estimated distance a ray moves by, 0 to 1, as a march's: above 0 it may miss a thin part
 *              of a shape whose distance is an estimate, a Mandelbulb's, for a picture several times cheaper
 */
@Style
public record ShadowRayStyle(float steps, float reach, float trust) {

    public ShadowRayStyle {
        checked(steps, reach, trust);
    }

    static void checked(float steps, float reach, float trust) {
        if (!(steps >= 1) || steps != Math.rint(steps)) {
            throw new IllegalArgumentException("a ray takes a step or more, not " + steps);
        }
        if (!(reach > 0) || Float.isInfinite(reach)) {
            throw new IllegalArgumentException("a ray goes some distance, not " + reach);
        }
        if (!(trust >= 0 && trust <= 1)) {
            throw new IllegalArgumentException("a ray trusts 0 to 1 of a distance, not " + trust);
        }
    }
}
