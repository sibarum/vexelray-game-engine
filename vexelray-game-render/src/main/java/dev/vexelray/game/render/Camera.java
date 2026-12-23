package dev.vexelray.game.render;

import dev.supirvast.vastir.core.Expr;
import dev.vexelray.game.math.Motor;
import dev.vexelray.game.math.Rotor;
import dev.vexelray.game.math.Vec;
import dev.vexelray.shader.Lens;

import java.util.Objects;

import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.neg;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.w;
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/**
 * Where a picture is taken from, and through what: <b>the one value every pass and technique of a frame is given</b>, so that a
 * marched fractal, a mesh and a screen in the world are all in one picture. Its placement moves every frame; its lens is
 * fixed when the shaders are built.
 *
 * <p>It looks along z, with x to the right and y up.
 *
 * @param placement where the eye is and how it is turned
 * @param lens      the focal length, and the convention depth is written in
 */
public record Camera(Motor placement, Lens lens) {

    /** How many numbers a placement is, as {@link #write} writes them: a rotor's four and a move's three. */
    public static final int FLOATS = 7;

    public Camera {
        Objects.requireNonNull(placement, "placement");
        Objects.requireNonNull(lens, "lens");
    }

    /** Numbers by their place: what a technique reads a placement from in every frame. */
    @FunctionalInterface
    public interface Numbers {
        float get(int i);
    }

    /** Takes numbers by their place. */
    @FunctionalInterface
    public interface Sink {
        void set(int i, float value);
    }

    /** A line of sight, its direction of length 1. */
    public record Ray(Vec from, Vec along) {

        public Vec at(double distance) {
            return from.plus(along.times((float) distance));
        }
    }

    /** Writes a placement as a technique reads it: the rotor's {@code s, yz, zx, xy}, then the move. */
    public static void write(Motor placement, Sink to) {
        Rotor r = placement.turn();
        to.set(0, r.s());
        to.set(1, r.yz());
        to.set(2, r.zx());
        to.set(3, r.xy());
        Vec m = placement.move();
        to.set(4, m.x());
        to.set(5, m.y());
        to.set(6, m.z());
    }

    /** The placement into the front of {@code push}, where every shader here has it, its rotor of length 1. */
    static void read(Numbers camera, float[] push) {
        for (int k = 0; k < FLOATS; k++) {
            push[k] = camera.get(k);
        }
        float s = push[0];
        float yz = push[1];
        float zx = push[2];
        float xy = push[3];
        float size = (float) Math.sqrt(s * s + yz * yz + zx * zx + xy * xy);
        // One blended between two steps is a little short of a turn; one never set is none.
        push[0] = size > 0 ? s / size : 1;
        push[1] = size > 0 ? yz / size : 0;
        push[2] = size > 0 ? zx / size : 0;
        push[3] = size > 0 ? xy / size : 0;
    }

    /**
     * What is seen at a point of a picture: the ray the shader marches there, worked out from the same numbers, so what
     * the game picks is what is under the pointer.
     *
     * @param px     from the picture's left edge, in pixels; a pixel's middle is at a half
     * @param py     from its top
     */
    public Ray ray(double px, double py, double width, double height) {
        double sx = (2 * px / width - 1) * width / height;
        double sy = 1 - 2 * py / height;
        Vec through = new Vec((float) sx, (float) sy, (float) lens.focalLength()).unit();
        return new Ray(placement.move(), placement.turn().apply(through));
    }

    /** {@link Rotor#apply} in a shader: {@code v} turned by a rotor {@code (s, yz, zx, xy)} of length 1. */
    static Expr turn(Expr rotor, Expr v) {
        Expr s = x(rotor);
        Expr a = neg(y(rotor));
        Expr b = neg(z(rotor));
        Expr c = neg(w(rotor));
        Expr t = scale(cross(a, b, c, v), f(2.0));
        return add(add(v, scale(t, s)), cross(a, b, c, t));
    }

    private static Expr cross(Expr a, Expr b, Expr c, Expr v) {
        return v3(sub(mul(b, z(v)), mul(c, y(v))), sub(mul(c, x(v)), mul(a, z(v))), sub(mul(a, y(v)), mul(b, x(v))));
    }
}
