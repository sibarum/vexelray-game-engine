package dev.vexelray.game.render;

import dev.supirvast.vastir.core.Expr;

import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.max;

/**
 * How hard a march tries. A ray stops at a surface when it is within half a pixel of it, as wide as a pixel is that far
 * away, so no detail smaller than a pixel is looked for.
 *
 * @param steps   the most steps a ray takes. One that has taken them all is beside a surface it has not reached, and is
 *                drawn as if it had
 * @param closest the smallest detail looked for however near the eye is, in the world's units: above what single
 *                precision can tell apart at the world's edge
 * @param trust   the least share of an estimated distance a ray moves by, 0 to 1, however little of it is proved. At 0
 *                a ray never passes a surface; above it, one may jump a thin part of a shape whose estimate overshoots,
 *                a Mandelbulb's, for a picture several times cheaper. A shape with a true distance is drawn the same.
 *                It is the picture's alone: what a body stands on is never loosened
 */
public record March(int steps, double closest, double trust) {

    public static final March DEFAULT = new March(192, 5e-4);

    /** One that moves only as far as is proved. */
    public March(int steps, double closest) {
        this(steps, closest, 0);
    }

    public March {
        if (steps < 1) {
            throw new IllegalArgumentException("a march takes a step at least, not " + steps);
        }
        if (!(closest > 0) || Double.isInfinite(closest)) {
            throw new IllegalArgumentException("a march stops at some distance above 0, not " + closest);
        }
        if (!(trust >= 0 && trust <= 1)) {
            throw new IllegalArgumentException("a march trusts 0 to 1 of a distance, not " + trust);
        }
    }

    /** The share of a distance a ray moves by, where {@code proved} of it is. */
    Expr taken(Expr proved) {
        return trust == 0 ? proved : max(proved, f(trust));
    }
}
