package dev.vexelray.game.math;

/**
 * A turn: the even part of the geometric algebra of space, {@code s + yz e2e3 + zx e3e1 + xy e1e2}, of length 1, which
 * turns a vector as {@code R v R~}. Turning by {@code a} in the unit plane {@code B} is {@code cos(a/2) - sin(a/2) B}.
 *
 * <p>These are a unit quaternion's four numbers, the last three with their signs changed. {@code R} and {@code -R} are
 * the same turn.
 *
 * <p>The numbers are what is stored; they are checked to be of length 1 and never corrected, so that one read back is
 * the one written. A product is made of length 1 again, so a long chain of them does not drift from being a turn.
 */
public record Rotor(float s, float yz, float zx, float xy) {

    /** No turn. */
    public static final Rotor NONE = new Rotor(1, 0, 0, 0);

    /** How far from 1 the length may be: well past a float's rounding, well short of a turn that is seen to stretch. */
    private static final double OFF = 1e-3;

    public Rotor {
        double l = (double) s * s + (double) yz * yz + (double) zx * zx + (double) xy * xy;
        if (!(Math.abs(l - 1) < 2 * OFF)) {
            throw new IllegalArgumentException("a rotor has a length of 1, not " + Math.sqrt(l) + ": " + s + ", " + yz + ", "
                    + zx + ", " + xy);
        }
    }

    private static Rotor unit(double s, double yz, double zx, double xy) {
        double l = Math.sqrt(s * s + yz * yz + zx * zx + xy * xy);
        return new Rotor((float) (s / l), (float) (yz / l), (float) (zx / l), (float) (xy / l));
    }

    /** The turn in {@code by}'s plane, the way round it goes, by its size in radians. {@link #log} undoes it. */
    public static Rotor exp(Bivec by) {
        double half = by.size() / 2;
        // sin(half) / size, without the 0 / 0
        double k = half < 1e-4 ? 0.5 - half * half / 12 : Math.sin(half) / (2 * half);
        return unit(Math.cos(half), -k * by.yz(), -k * by.zx(), -k * by.xy());
    }

    /**
     * The turn by {@code angle} radians in the plane of two directions, from the first towards the second:
     * {@code turn(Vec.Z, Vec.X, a)} looks right, {@code turn(Vec.Z, Vec.Y, a)} up.
     */
    public static Rotor turn(Vec from, Vec towards, double angle) {
        Bivec plane = from.unit().wedge(towards.unit());
        double size = plane.size();
        if (!(size > 1e-6)) {
            throw new IllegalArgumentException(from + " and " + towards + " are in line, and in no one plane");
        }
        double k = -Math.sin(angle / 2) / size;
        return unit(Math.cos(angle / 2), k * plane.yz(), k * plane.zx(), k * plane.xy());
    }

    /** The least turn that takes one direction to another. For opposite ones there are many, and it is one of them. */
    public static Rotor between(Vec from, Vec to) {
        Vec a = from.unit();
        Vec b = to.unit();
        // Half way between the two, so that nearly opposite ones lose nothing until there is no half way.
        Vec half = a.plus(b);
        if (half.length() < 1e-3) {
            Vec aside = Math.abs(a.x()) < 0.6 ? Vec.X : Vec.Y;
            Rotor over = turn(a, aside, Math.PI);
            return between(over.apply(a), b).times(over);
        }
        half = half.unit();
        Bivec plane = a.wedge(half);
        return unit(a.dot(half), -plane.yz(), -plane.zx(), -plane.xy());
    }

    /**
     * The turn that takes z to {@code forward}, and y as near to {@code up} as that leaves it: how a camera looks.
     *
     * @param up not in line with {@code forward}
     */
    public static Rotor looking(Vec forward, Vec up) {
        Vec f = forward.unit();
        Bivec side = up.unit().wedge(f);
        if (!(side.size() > 1e-6)) {
            throw new IllegalArgumentException("up is " + up + ", in line with looking along " + forward);
        }
        // The direction whose plane is up to forward, as x's is y to z.
        Vec right = new Vec(side.yz(), side.zx(), side.xy()).unit();
        Rotor first = between(Vec.Z, f);
        Vec x = first.apply(Vec.X);
        Vec y = first.apply(Vec.Y);
        // What is left is a turn about forward, from x towards y.
        double angle = Math.atan2(right.dot(y), right.dot(x));
        return turn(x, y, angle).times(first);
    }

    /** {@code o} first, and then this. */
    public Rotor times(Rotor o) {
        return unit((double) s * o.s - (double) yz * o.yz - (double) zx * o.zx - (double) xy * o.xy,
                (double) s * o.yz + (double) yz * o.s - (double) zx * o.xy + (double) xy * o.zx,
                (double) s * o.zx + (double) zx * o.s - (double) xy * o.yz + (double) yz * o.xy,
                (double) s * o.xy + (double) xy * o.s - (double) yz * o.zx + (double) zx * o.yz);
    }

    /** The same turn, back. */
    public Rotor reverse() {
        return new Rotor(s, -yz, -zx, -xy);
    }

    public Vec apply(Vec v) {
        // v + 2 s (B v) + 2 B (B v), B v being how the bivector part moves it.
        double a = -yz;
        double b = -zx;
        double c = -xy;
        double tx = 2 * (b * v.z() - c * v.y());
        double ty = 2 * (c * v.x() - a * v.z());
        double tz = 2 * (a * v.y() - b * v.x());
        return Vec.of(v.x() + s * tx + b * tz - c * ty, v.y() + s * ty + c * tx - a * tz,
                v.z() + s * tz + a * ty - b * tx);
    }

    /** The plane it turns in and by how much, half a turn at the most: the shorter way of the two. */
    public Bivec log() {
        double sine = Math.sqrt((double) yz * yz + (double) zx * zx + (double) xy * xy);
        double sign = s < 0 ? 1 : -1;
        double k = sign * (sine < 1e-6 ? 2 : 2 * Math.atan2(sine, Math.abs(s)) / sine);
        return Bivec.of(k * yz, k * zx, k * xy);
    }

    /** Part of the way from this to {@code to}, turning evenly and the shorter way: 0 is this, 1 is {@code to}. */
    public Rotor blend(Rotor to, double t) {
        return t == 0 ? this : t == 1 ? to : times(exp(reverse().times(to).log().times((float) t)));
    }
}
