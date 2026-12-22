package dev.vexelray.game.math;

/**
 * A placement: where something is and which way it is turned, with no stretch. It takes a point given in the thing's
 * own coordinates to where that is outside it: turned, and then moved.
 *
 * <p>It is a motor of projective geometric algebra, {@code (1 - e0 move / 2) turn}, kept as its two factors. The eight
 * numbers of their product say the same and nothing more, but in these a save can be read, and a prefab can override
 * {@code move.x} and leave the rest.
 */
public record Motor(Rotor turn, Vec move) {

    /** At the origin, not turned. */
    public static final Motor NONE = new Motor(Rotor.NONE, Vec.ZERO);

    /** Moved, and not turned. */
    public static Motor at(Vec move) {
        return new Motor(Rotor.NONE, move);
    }

    /** At {@code eye}, its z towards {@code target} and its y as near to {@code up} as that leaves it. */
    public static Motor looking(Vec eye, Vec target, Vec up) {
        return new Motor(Rotor.looking(target.minus(eye), up), eye);
    }

    /**
     * {@code o} first, and then this. With this the placement of a parent and {@code o} of a thing in it, where the
     * thing is outside.
     */
    public Motor times(Motor o) {
        return new Motor(turn.times(o.turn), apply(o.move));
    }

    /** The way back: from outside coordinates to the thing's own. */
    public Motor reverse() {
        Rotor back = turn.reverse();
        return new Motor(back, back.apply(move).times(-1));
    }

    /** Where a point is. For a direction, which moving does not change, {@code turn().apply}. */
    public Vec apply(Vec point) {
        return turn.apply(point).plus(move);
    }

    /** Where {@code by} brings a thing in one unit of time. {@link #log} undoes it. */
    public static Motor exp(Screw by) {
        Bivec w = by.turn();
        Vec v = by.move();
        double a = w.size();
        double half = a / 2;
        // (1 - cos a) / a^2 and (a - sin a) / a^3
        double sinc = half < 1e-4 ? 1 : Math.sin(half) / half;
        double once = sinc * sinc / 2;
        double twice = a < 1e-2 ? 1.0 / 6 - a * a / 120 : (a - Math.sin(a)) / (a * a * a);
        return new Motor(Rotor.exp(w), along(w, v, once, twice));
    }

    /** The one steady screw that brings a thing from {@link #NONE} to here, turning by half a turn at the most. */
    public Screw log() {
        Bivec w = turn.log();
        double a = w.size();
        double half = a / 2;
        double twice = a < 1e-2 ? 1.0 / 12 + a * a / 720 : (1 - half / Math.tan(half)) / (a * a);
        return new Screw(w, along(w, move, -0.5, twice));
    }

    /** {@code v + once W v + twice W W v}, W being how a turn at {@code w} moves a point. */
    private static Vec along(Bivec w, Vec v, double once, double twice) {
        double a = w.yz();
        double b = w.zx();
        double c = w.xy();
        double x = b * v.z() - c * v.y();
        double y = c * v.x() - a * v.z();
        double z = a * v.y() - b * v.x();
        return Vec.of(v.x() + once * x + twice * (b * z - c * y), v.y() + once * y + twice * (c * x - a * z),
                v.z() + once * z + twice * (a * y - b * x));
    }

    /** Part of the way from this to {@code to}, by one steady screw: 0 is this, 1 is {@code to}. */
    public Motor blend(Motor to, double t) {
        return t == 0 ? this : t == 1 ? to : times(exp(reverse().times(to).log().times((float) t)));
    }
}
