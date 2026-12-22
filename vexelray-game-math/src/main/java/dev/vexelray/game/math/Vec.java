package dev.vexelray.game.math;

/** A direction with a length, or a point. */
public record Vec(float x, float y, float z) {

    public static final Vec ZERO = new Vec(0, 0, 0);
    public static final Vec X = new Vec(1, 0, 0);
    public static final Vec Y = new Vec(0, 1, 0);
    public static final Vec Z = new Vec(0, 0, 1);

    static Vec of(double x, double y, double z) {
        return new Vec((float) x, (float) y, (float) z);
    }

    public Vec plus(Vec o) {
        return new Vec(x + o.x, y + o.y, z + o.z);
    }

    public Vec minus(Vec o) {
        return new Vec(x - o.x, y - o.y, z - o.z);
    }

    public Vec times(float by) {
        return new Vec(x * by, y * by, z * by);
    }

    public double dot(Vec o) {
        return (double) x * o.x + (double) y * o.y + (double) z * o.z;
    }

    /** The plane from this towards {@code o}, with the area the two span. 0 if they are in line. */
    public Bivec wedge(Vec o) {
        return Bivec.of((double) y * o.z - (double) z * o.y, (double) z * o.x - (double) x * o.z,
                (double) x * o.y - (double) y * o.x);
    }

    public double length() {
        return Math.sqrt(dot(this));
    }

    /** This direction with a length of 1. */
    public Vec unit() {
        double l = length();
        if (!(l > 0) || Double.isInfinite(l)) {
            throw new IllegalArgumentException(this + " has no direction");
        }
        return of(x / l, y / l, z / l);
    }
}
