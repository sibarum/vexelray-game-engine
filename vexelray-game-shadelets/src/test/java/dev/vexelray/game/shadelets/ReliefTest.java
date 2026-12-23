package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.Expr;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.ir.Ir;
import dev.vexelray.shader.Bindings;
import dev.vexelray.shader.ShadingPoint;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** The normal relief lights by, against the slope of traps whose slope is known. On the CPU and, where there is one, the GPU. */
class ReliefTest {

    /** Solid everywhere, its traps {@code x^2} and {@code y + 2z}: slopes (2x, 0, 0) and (0, 1, 2). */
    private static final WorldShadelet.Source HILLS = new WorldShadelet.Source() {
        @Override
        public String name() {
            return "hills";
        }

        @Override
        public StyleLayout style() {
            return FullStyleLayout.LAYOUT;
        }

        @Override
        public Expr sample(Expr p, StyleView style) {
            return Ir.v4(Ir.f(-1), Ir.f(1), Ir.mul(Ir.x(p), Ir.x(p)), Ir.add(Ir.y(p), Ir.mul(Ir.f(2), Ir.z(p))));
        }
    };

    /** Shows the normal it is given as a colour. */
    private static final WorldShadelet.Light NORMAL = new WorldShadelet.Light() {
        @Override
        public String name() {
            return "normal";
        }

        @Override
        public Expr radiance(ShadingPoint point, StyleView style, Bindings bindings) {
            return point.normal();
        }
    };

    private static final World WORLD = new World(CoreWorld.composition().with(List.of(HILLS, NORMAL)));
    private static final int SHOWN = WORLD.table.environment(new Environment(List.of(Look.Use.of("normal")), List.of()));
    private static final float SCALE = 2;

    /** The normal lit by at (1, 0.4, 0.3) in the world, half that in the object, facing up. */
    private static float[] lit(ReliefStyle relief, float eps) {
        WorldLook plain = WorldLook.of(Look.Use.of("hills"));
        WorldLook look = relief == null ? plain
                : WorldLook.of(Look.Use.of("hills"), ReliefStyleLayout.use("relief", relief));
        int object = WORLD.add(look, 0, 0, 0, SCALE);
        return WORLD.shade("relief", 1e-3, new float[] {object, 1, 0.4f, 0.3f, 0, 1, 0, 0, 1, 0, -1, 1, 0, 0, SHOWN, eps})[0];
    }

    /** What a height with these slopes along x and z does to a normal facing up. */
    private static float[] leaning(double x, double z, double most, double fade) {
        double size = Math.hypot(x, z) * fade;
        double k = fade / (1 + size / most);
        double l = Math.sqrt(1 + (x * x + z * z) * k * k);
        return new float[] {(float) (-x * k / l), (float) (1 / l), (float) (-z * k / l)};
    }

    @Test
    void theLitNormalLeansWithTheTrapsSlope() {
        float eps = 0.01f;
        double fade = 1 / (1 + 0.005 * 0.005);
        assertArrayEquals(new float[] {0, 1, 0}, lit(null, eps), 0, "without relief it is the surface's own");
        // At x = 0.5 the first trap rises 1 a unit along x; the second 2 along z, and its rise along y is off the surface.
        assertArrayEquals(leaning(0.1, 0, 1, fade), lit(new ReliefStyle(0.1f, 0, 1, 1), eps), 1e-3f);
        assertArrayEquals(leaning(0, 0.4, 1, fade), lit(new ReliefStyle(0, 0.2f, 1, 1), eps), 1e-3f);
        assertArrayEquals(leaning(-0.1, 0.4, 1, fade), lit(new ReliefStyle(-0.1f, 0.2f, 1, 1), eps), 1e-3f);
    }

    @Test
    void itIsNeverSteeperThanAskedAndFadesWhereAPixelIsWide() {
        assertArrayEquals(leaning(1000, 0, 0.5, 1), lit(new ReliefStyle(1000, 0, 0.5f, 10), 0.01f), 1e-3f);
        // A pixel ten grains wide.
        assertArrayEquals(leaning(1, 0, 1, 1 / 101.0), lit(new ReliefStyle(1, 0, 1, 0.01f), 0.2f), 1e-3f);
    }
}
