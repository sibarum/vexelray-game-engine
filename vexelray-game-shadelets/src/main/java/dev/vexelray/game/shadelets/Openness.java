package dev.vexelray.game.shadelets;

/**
 * How much of the sky a surface finds past what stands around it: a corner is darker than the open, and a cave darker than a
 * corner. It is in the world's tables, so it is changed without another shader.
 *
 * @param cones how many directions a surface looks in, each a cone 60 degrees across: 6 cover the half it faces, 4 leave gaps,
 *              and 1 looks straight up from it and no way else; 0 is not to look, and to find all of the sky. What is seen in a mirror
 *              looks in one
 * @param reach how far a thing may be and still shut the sky out, in the world's units; above 0 if it looks
 * @param rest  how much light comes from where the sky is shut out, as a share of what the sky there would have given, times
 *              the surface's own colour: what bounces about in there, which nothing works out. 0 to 1
 */
public record Openness(int cones, float reach, float rest) {

    /** Every surface finds the whole sky. */
    public static final Openness NONE = new Openness(0, 0, 0);

    public Openness {
        if (cones < 0) {
            throw new IllegalArgumentException("a surface looks in 0 directions or more, not " + cones);
        }
        if (!(reach >= 0) || cones > 0 && reach == 0 || Float.isInfinite(reach)) {
            throw new IllegalArgumentException("a surface looks some distance around it, not " + reach);
        }
        if (!(rest >= 0 && rest <= 1)) {
            throw new IllegalArgumentException("0 to 1 of the light is left, not " + rest);
        }
    }
}
