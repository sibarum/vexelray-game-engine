package dev.vexelray.game.fractal;

import dev.supirvast.vastir.build.Body;
import dev.supirvast.vastir.core.BinaryOp;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.game.shadelets.WorldShadelet;

import java.util.ArrayList;
import java.util.List;

import static dev.supirvast.vastir.build.Body.and;
import static dev.supirvast.vastir.build.Body.element;
import static dev.supirvast.vastir.build.Body.eq;
import static dev.supirvast.vastir.build.Body.not;
import static dev.supirvast.vastir.build.Body.toFloat;
import static dev.supirvast.vastir.build.Body.v;
import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.V4;
import static dev.vexelray.ir.Ir.abs;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.clamp;
import static dev.vexelray.ir.Ir.div;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.length;
import static dev.vexelray.ir.Ir.lt;
import static dev.vexelray.ir.Ir.max;
import static dev.vexelray.ir.Ir.min;
import static dev.vexelray.ir.Ir.mix;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.step;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.xyz;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/**
 * Fractals as a world's shadelets. Each is a solid with an exact definition at the detail its style asks for, so that
 * what is solid is a question with an answer, and each keeps a source's promise about its step
 * ({@link WorldShadelet.Source#sample}) by proof, not by a factor that looked right.
 */
public final class Fractals {

    /** Outside this an orbit only grows, whatever {@code c} and the power (2 or more) are. */
    private static final double ESCAPED = 2;

    /** Where an orbit that has escaped stops being followed: far enough out for the estimate, short of overflow. */
    private static final double FAR = 8;

    /** Halvings tried for a proved radius; what is left after them is below the last bit of the point's own place. */
    private static final int HALVINGS = 24;

    private static final Function MENGER_AT = mengerAt();
    private static final Function MANDELBULB_AT = mandelbulbAt();

    private Fractals() {
    }

    /**
     * {@link MengerStyle}. Its distance is never more than the true one, so its step is 1; inside a corner of a tunnel
     * it is less.
     *
     * <p>{@code trapA} is which level's carving is nearest, from 0 for the cube's own faces to 1 for the last.
     * {@code trapB} is how near the point came to the middle of a cell at any level, in half-cells: 0 to {@code sqrt(3)}
     * in the cube.
     */
    public static final WorldShadelet.Source MENGER = new WorldShadelet.Source() {
        @Override
        public String name() {
            return "menger";
        }

        @Override
        public StyleLayout style() {
            return MengerStyleLayout.LAYOUT;
        }

        @Override
        public List<Function> helpers() {
            return List.of(MENGER_AT);
        }

        @Override
        public Expr sample(Expr point, StyleView style) {
            return new Expr.Call(MENGER_AT, List.of(point, style.scalar("levels")));
        }
    };

    /**
     * {@link MandelbulbStyle}. Its distance is the usual estimate, half the potential over its slope, which is smooth
     * and about right in most places and overshoots without limit in some: by 500 times, at the usual power and 6
     * iterations. So its step is worked out at every point: the radius about it that is proved to hold no surface.
     *
     * <p>{@code trapA} is the orbit's nearest approach to the origin after its start, {@code trapB} its nearest to the
     * plane through the equator.
     */
    public static final WorldShadelet.Source MANDELBULB = new WorldShadelet.Source() {
        @Override
        public String name() {
            return "mandelbulb";
        }

        @Override
        public StyleLayout style() {
            return MandelbulbStyleLayout.LAYOUT;
        }

        @Override
        public List<Function> helpers() {
            return List.of(MANDELBULB_AT);
        }

        @Override
        public Expr sample(Expr point, StyleView style) {
            return new Expr.Call(MANDELBULB_AT, List.of(point, style.scalar("power"), style.scalar("iterations")));
        }
    };

    /** {@link OrbitStyle}: the fractal's own structure as colour. */
    public static final WorldShadelet.Material ORBIT = new WorldShadelet.Material() {
        @Override
        public String name() {
            return "orbit";
        }

        @Override
        public StyleLayout style() {
            return OrbitStyleLayout.LAYOUT;
        }

        @Override
        public Region apply(WorldShadelet.MaterialPoint at, StyleView style, WorldShadelet.SurfaceVars surface) {
            Expr along = clamp(at.trapA(), f(0), f(1));
            Expr shade = sub(f(1), mul(style.scalar("shade"), sub(f(1), clamp(at.trapB(), f(0), f(1)))));
            return Region.of(
                    new Statement.Assign(surface.albedo(), scale(mix(xyz(style.vector("near")),
                            xyz(style.vector("far")), broadcast(along, V3)), shade)),
                    new Statement.Assign(surface.roughness(), style.scalar("roughness")),
                    new Statement.Assign(surface.metallic(), style.scalar("metallic")));
        }
    };

    /** All of them, for a game to add to its composition: {@code CoreWorld.composition().with(Fractals.ALL)}. */
    public static final List<WorldShadelet> ALL = List.of(MENGER, MANDELBULB, ORBIT);

    /**
     * {@code vec4 mengerAt(vec3 p, float levels)}. The sponge is the cube with a cross of three endless square bars taken
     * out of every cell of every level. The distance to what is left when things are taken from a thing is at least the
     * greatest of the distances each leaves, and each of these is exact or short: the cube's is exact, and a bar's is
     * measured along one axis. A point is nearer its own cell's bars than any neighbour's, so one cell a level is enough.
     */
    private static Function mengerAt() {
        Expr p = new Expr.Param(0, V3);
        Body b = new Body();
        LocalVar levels = b.let("levels", toInt(new Expr.Param(1, F32)));
        LocalVar q = b.let("q", sub(abs(p), v3(1, 1, 1)));
        LocalVar d = b.let("d", add(length(max(v(q), v3(0, 0, 0))),
                min(max(x(v(q)), max(y(v(q)), z(v(q)))), f(0))));
        LocalVar carvedBy = b.let("carvedBy", f(0));
        LocalVar middle = b.let("middle", length(p));
        LocalVar half = b.let("cell", f(1));
        LocalVar level = b.let("level", i(0));
        b.loop(lt(v(level), v(levels)), each -> {
            // From the middle of the cell the point is in; cells are 2 * half wide, one of them about the origin.
            Expr size = broadcast(mul(f(2), v(half)), V3);
            LocalVar c = each.let("c", abs(sub(p, new Expr.Binary(BinaryOp.MUL, size,
                    Expr.MathCall.floor(add(new Expr.Binary(BinaryOp.DIV, p, size),
                            v3(0.5, 0.5, 0.5)))))));
            Expr cx = x(v(c));
            Expr cy = y(v(c));
            Expr cz = z(v(c));
            each.set(middle, min(v(middle), div(length(v(c)), v(half))));
            // How deep in the deepest of the three bars, each a third of the cell across.
            LocalVar carved = each.let("carved", sub(div(v(half), f(3)),
                    min(max(cx, cy), min(max(cy, cz), max(cz, cx)))));
            each.set(level, add(v(level), i(1)));
            each.when(lt(v(d), v(carved)), t -> {
                t.set(d, v(carved));
                t.set(carvedBy, div(toFloat(v(level)), toFloat(v(levels))));
            });
            each.set(half, div(v(half), f(3)));
        });
        Expr result = v4(v(d), f(1), v(carvedBy), v(middle));
        return function("mengerAt", b, result, V3, F32);
    }

    /**
     * {@code vec4 mandelbulbAt(vec3 c, float power, float iterations)}.
     *
     * <h4>The solid</h4>
     *
     * A point is solid when {@code |z| <= 2} after the last iteration. An orbit past 2 only grows, so it need not be
     * followed further to be known outside, and a solid with more iterations is inside one with fewer.
     *
     * <h4>The step</h4>
     *
     * Take every point within {@code t} of {@code c}, and let {@code e} be the farthest any of their orbits is from
     * {@code c}'s after some iteration; it starts at {@code t}. All of them are then within {@code q = |z| + e} of the
     * origin, where raising to the power {@code n} stretches a length by at most {@code n q^(n-1)}, times
     * {@code |sin(n a) / sin a|} for a turn about the poles, {@code a} being the angle from one. That last factor is at most
     * {@code n}, and at most {@code q} over the distance from the axis. So the next {@code e} is at most the stretch
     * times this one, plus {@code t}. If {@code |z| - e} passes 2 at any iteration, everything within {@code t} is
     * outside; if {@code |z| + e} is within 2 at the last, everything is solid. Either way no surface is nearer than
     * {@code t}. The estimate is tried first, then halved until it is proved.
     */
    private static Function mandelbulbAt() {
        Expr c = new Expr.Param(0, V3);
        Type orbit = new Type.Array(F32, MandelbulbStyle.MOST + 1);
        Body b = new Body();
        LocalVar n = b.let("n", toFloat(toInt(new Expr.Param(1, F32))));
        LocalVar last = b.let("last", toInt(new Expr.Param(2, F32)));
        LocalVar r = b.let("r", length(c));
        // No orbit from past here comes back: |c^n + c| <= 2 needs |c|^n <= 2 + |c| <= 4.
        LocalVar beyond = b.let("beyond", sub(v(r), Expr.MathCall.pow(f(4), div(f(1), v(n)))));
        LocalVar result = b.let("result", v4(v(beyond), f(1), f(0), f(0)));
        b.when(not(lt(f(ESCAPED), v(r))), near -> {
            LocalVar at = near.let("at", c);
            LocalVar slope = near.let("slope", f(1));
            LocalVar j = near.let("j", i(0));
            LocalVar radius = near.let("radius", new Expr.Zero(orbit));
            LocalVar axis = near.let("axis", new Expr.Zero(orbit));
            LocalVar trapA = near.let("trapA", f(FAR));
            LocalVar trapB = near.let("trapB", f(FAR));
            near.setElement(radius, List.of(i(0)), v(r));
            near.setElement(axis, List.of(i(0)), fromAxis(v(at)));
            near.loop(and(lt(v(j), v(last)), lt(v(r), f(FAR))), each -> {
                // An angle of nothing is undefined on a GPU; where there is none, any will do.
                LocalVar out = each.let("out", element(axis, v(j)));
                LocalVar down = each.let("down", mul(v(n),
                        Expr.MathCall.atan2(v(out), add(z(v(at)), step(v(r), f(0))))));
                LocalVar round = each.let("round", mul(v(n),
                        Expr.MathCall.atan2(y(v(at)), add(x(v(at)), step(v(out), f(0))))));
                LocalVar grown = each.let("grown", Expr.MathCall.pow(max(v(r), f(1e-30)), sub(v(n), f(1))));
                LocalVar far = each.let("far", mul(v(grown), v(r)));
                each.set(slope, add(mul(mul(v(n), v(grown)), v(slope)), f(1)));
                Expr s = mul(v(far), Expr.MathCall.sin(v(down)));
                each.set(at, add(c, v3(mul(s, Expr.MathCall.cos(v(round))), mul(s, Expr.MathCall.sin(v(round))),
                        mul(v(far), Expr.MathCall.cos(v(down))))));
                each.set(r, length(v(at)));
                each.set(j, add(v(j), i(1)));
                each.setElement(radius, List.of(v(j)), v(r));
                each.setElement(axis, List.of(v(j)), fromAxis(v(at)));
                each.set(trapA, min(v(trapA), v(r)));
                each.set(trapB, min(v(trapB), abs(z(v(at)))));
            });

            // Half the potential over its slope, measured from the potential of the surface itself: 0 at |z| = 2 after
            // the last iteration. Inside, the same slope followed in a straight line, which does not fade to 0.
            LocalVar solid = near.let("solid", i(0));
            LocalVar d = near.let("d", div(mul(mul(f(0.5), v(r)),
                    sub(Expr.MathCall.log(max(v(r), f(1e-30))), mul(f(Math.log(ESCAPED)),
                            Expr.MathCall.pow(v(n), toFloat(sub(v(j), v(last))))))), v(slope)));
            near.when(not(lt(f(ESCAPED), v(r))), t -> {
                t.set(solid, i(1));
                t.set(d, div(mul(f(0.5), sub(v(r), f(ESCAPED))), v(slope)));
            });

            LocalVar t = near.let("t", abs(v(d)));
            LocalVar proved = near.let("proved", i(0));
            LocalVar tries = near.let("tries", i(0));
            near.loop(and(eq(v(proved), i(0)), lt(v(tries), i(HALVINGS))), attempt -> {
                LocalVar e = attempt.let("e", v(t));
                LocalVar k = attempt.let("k", i(0));
                LocalVar going = attempt.let("going", i(1));
                attempt.loop(eq(v(going), i(1)), each -> {
                    LocalVar rk = each.let("rk", element(radius, v(k)));
                    each.when(and(eq(v(solid), i(0)), lt(f(ESCAPED), sub(v(rk), v(e)))), yes -> {
                        yes.set(proved, i(1));
                        yes.set(going, i(0));
                    });
                    each.when(and(eq(v(going), i(1)), eq(v(k), v(j))), end -> {
                        end.when(and(eq(v(solid), i(1)), not(lt(f(ESCAPED), add(v(rk), v(e))))),
                                yes -> yes.set(proved, i(1)));
                        end.set(going, i(0));
                    });
                    each.when(eq(v(going), i(1)), on -> {
                        LocalVar q = on.let("reach", add(v(rk), v(e)));
                        Expr about = max(f(1), div(v(q),
                                max(sub(element(axis, v(k)), v(e)), div(v(q), v(n)))));
                        on.set(e, add(mul(mul(mul(v(n), Expr.MathCall.pow(v(q), sub(v(n), f(1)))), about), v(e)),
                                v(t)));
                        on.set(k, add(v(k), i(1)));
                        // It has spread past anything it could prove, and would soon pass what a float holds.
                        on.when(lt(f(FAR * FAR), v(e)), lost -> lost.set(going, i(0)));
                    });
                });
                attempt.when(eq(v(proved), i(0)), half -> half.set(t, mul(v(t), f(0.5))));
                attempt.set(tries, add(v(tries), i(1)));
            });
            near.when(and(lt(f(0), v(beyond)), lt(v(d), v(beyond))), outside -> {
                outside.set(d, v(beyond));
                outside.set(t, v(beyond));
            });
            Expr trust = min(f(1), div(max(v(t), f(1e-30)), max(abs(v(d)), f(1e-30))));
            near.set(result, v4(v(d), trust, v(trapA), v(trapB)));
        });
        return function("mandelbulbAt", b, v(result), V3, F32, F32);
    }

    private static Expr fromAxis(Expr p) {
        return length(v3(x(p), y(p), f(0)));
    }

    private static Function function(String name, Body body, Expr result, Type... parameters) {
        List<Statement> statements = new ArrayList<>(body.region().statements());
        statements.add(new Statement.Return(result));
        return new Function(name, new Type.FunctionType(V4, List.of(parameters)), new Region(statements));
    }
}
