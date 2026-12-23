package dev.vexelray.game.shadelets;

/**
 * How far a mirror sees into the world: from every surface smooth enough to show it, a ray is marched to what is there.
 * It is in the world's tables, so it is changed without another shader. What it meets is lit by the world's lights and sky,
 * and mirrors only the sky in its turn.
 *
 * @param steps the most steps a ray takes; 0 is not to look, and to mirror the sky alone
 * @param reach how far it goes, in the world's units; the sky is beyond
 * @param trust the least share of an estimated distance it moves by, 0 to 1, as a march's: above 0 it may miss a thin part
 *              of a shape whose distance is an estimate, a Mandelbulb's, for a picture several times cheaper
 */
public record Mirrors(int steps, float reach, float trust) {

    /** A mirror sees the sky and nothing else. */
    public static final Mirrors NONE = new Mirrors(0, 0, 0);

    public Mirrors {
        if (steps < 0) {
            throw new IllegalArgumentException("a ray takes 0 steps or more, not " + steps);
        }
        if (!(reach >= 0) || Float.isInfinite(reach)) {
            throw new IllegalArgumentException("a ray goes some distance, not " + reach);
        }
        if (!(trust >= 0 && trust <= 1)) {
            throw new IllegalArgumentException("a ray trusts 0 to 1 of a distance, not " + trust);
        }
    }
}
