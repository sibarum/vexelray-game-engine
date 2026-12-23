package dev.vexelray.game.shadelets;

/**
 * How shadows are found: from every lit surface a ray is marched to each light that casts them ({@link WorldShadelet.Light#cast}).
 * It is in the world's tables, so it is changed without another shader.
 *
 * @param steps the most steps a ray takes; 0 is no shadows. One that runs out of them is taken to have got through
 * @param reach how far a thing may be from a shadow it throws, in the world's units
 * @param trust the least share of an estimated distance a ray moves by, 0 to 1, as {@link Mirrors#trust}
 */
public record Shadows(int steps, float reach, float trust) {

    /** A light goes through everything. */
    public static final Shadows NONE = new Shadows(0, 0, 0);

    public Shadows {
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
