package dev.vexelray.game.math;

/**
 * An area in a plane, with a way round: as a turn, its plane is what turns and its size the angle in radians.
 *
 * @param yz how much of it goes from y towards z
 * @param zx from z towards x
 * @param xy from x towards y
 */
public record Bivec(float yz, float zx, float xy) {

    public static final Bivec ZERO = new Bivec(0, 0, 0);

    static Bivec of(double yz, double zx, double xy) {
        return new Bivec((float) yz, (float) zx, (float) xy);
    }

    public Bivec plus(Bivec o) {
        return new Bivec(yz + o.yz, zx + o.zx, xy + o.xy);
    }

    /** The same plane, by this much more; the other way round if it is negative. */
    public Bivec times(float by) {
        return new Bivec(yz * by, zx * by, xy * by);
    }

    public double size() {
        return Math.sqrt((double) yz * yz + (double) zx * zx + (double) xy * xy);
    }
}
