package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.ir.Ir;

import java.util.List;

import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.length;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.y;

/** What a game might add: a source with a helper, a trap and a per-instance field, and a material that reads them. */
final class TestShadelets {

    private TestShadelets() {
    }

    /** {@code float twice(float v)}. */
    static final Function TWICE = new Function("twice", new Type.FunctionType(Ir.F32, List.of(Ir.F32)),
            Region.of(new Statement.Return(mul(new Expr.Param(0, Ir.F32), f(2.0)))));

    /** Leaves {@code trapA = 2 * gain * height} and {@code trapB = gain}. */
    static final WorldShadelet.Source BALL = new WorldShadelet.Source() {
        @Override
        public String name() {
            return "ball";
        }

        @Override
        public StyleLayout style() {
            return BallStyleLayout.LAYOUT;
        }

        @Override
        public List<Function> helpers() {
            return List.of(TWICE);
        }

        @Override
        public Expr sample(Expr point, StyleView style) {
            Expr trap = new Expr.Call(TWICE, List.of(mul(style.scalar("gain"), y(point))));
            return v4(sub(length(point), style.scalar("radius")), f(1.0), trap, style.scalar("gain"));
        }
    };

    static final WorldShadelet.Material TINT = new WorldShadelet.Material() {
        @Override
        public String name() {
            return "tint";
        }

        @Override
        public StyleLayout style() {
            return TintStyleLayout.LAYOUT;
        }

        @Override
        public Region apply(WorldShadelet.MaterialPoint at, StyleView style, WorldShadelet.SurfaceVars surface) {
            return Region.of(new Statement.Assign(surface.albedo(),
                    scale(new Expr.Read(surface.albedo()), mul(at.trapA(), style.scalar("amount")))));
        }
    };

    static final List<WorldShadelet> ALL = List.of(BALL, TINT);
}
