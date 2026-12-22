package dev.vexelray.game.render;

/**
 * How hard a march tries. A ray stops at a surface when it is within half a pixel of it, as wide as a pixel is that far
 * away, so no detail smaller than a pixel is looked for.
 *
 * @param steps   the most steps a ray takes. One that has taken them all is beside a surface it has not reached, and is
 *                drawn as if it had
 * @param closest the smallest detail looked for however near the eye is, in the world's units: above what single
 *                precision can tell apart at the world's edge
 */
public record March(int steps, double closest) {

    public static final March DEFAULT = new March(192, 5e-4);

    public March {
        if (steps < 1) {
            throw new IllegalArgumentException("a march takes a step at least, not " + steps);
        }
        if (!(closest > 0) || Double.isInfinite(closest)) {
            throw new IllegalArgumentException("a march stops at some distance above 0, not " + closest);
        }
    }
}
