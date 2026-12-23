package dev.vexelray.game.fractal;

import dev.supirvast.lang.Lang;
import dev.supirvast.lang.Unit;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.game.shadelets.WorldShadelet;

import java.util.List;

import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.clamp;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.mix;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.xyz;

/**
 * Fractals as a world's shadelets. Each is a solid with an exact definition at the detail its style asks for, so that
 * what is solid is a question with an answer, and each keeps a source's promise about its step
 * ({@link WorldShadelet.Source#sample}) by proof, not by a factor that looked right.
 */
public final class Fractals {

    /** The distances themselves, in the shader language: {@code fractals.svl}. */
    static final Unit CODE = Lang.load(Fractals.class, "fractals.svl");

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
            return CODE.with("mengerAt");
        }

        @Override
        public Expr sample(Expr point, StyleView style) {
            return new Expr.Call(CODE.function("mengerAt"), List.of(point, style.scalar("levels")));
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
            return CODE.with("mandelbulbAt");
        }

        @Override
        public Expr sample(Expr point, StyleView style) {
            return new Expr.Call(CODE.function("mandelbulbAt"),
                    List.of(point, style.scalar("power"), style.scalar("iterations")));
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
}
