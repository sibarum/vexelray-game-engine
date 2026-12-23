package dev.vexelray.game.fractal;

import com.oracle.truffle.api.CallTarget;
import dev.supirvast.vast.CoreToTruffle;
import dev.supirvast.vastir.core.Buffer;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.game.shadelets.WorldComposition;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v3;

/**
 * The CPU twin: a composition's own functions, run on the CPU over the same tables the GPU is given, so what the game
 * stands on, picks and sees past is what is drawn. It answers for any object of the composition, a fractal or not.
 *
 * <p>An object is named by where its record is in the tables, as it is in the shader. A twin reads the tables as they
 * were when it was last given them ({@link #tables}).
 *
 * <p>Confined to one thread: it answers into arrays it keeps. Two threads have a twin each.
 */
public final class Twin {

    private static final Buffer OUT = new Buffer("out", 0, F32);
    private static final Buffer TABLES = new Buffer("tables", 1, F32);
    private static final Buffer ASKED = new Buffer("asked", 2, F32);

    /**
     * An object at a point: its {@link dev.vexelray.game.shadelets.WorldShadelet.Source sample} there.
     *
     * @param distance to its surface, negative inside; an estimate where {@code step} is below 1
     * @param step     how much of the distance may be trusted
     */
    public record Sample(float distance, float step, float trapA, float trapB) {

        /** How far away the surface is at the least, whichever side the point is on: nothing nearer can touch it. */
        public float clear() {
            return Math.abs(distance) * step;
        }

        /** Whether the point is in the solid or on its surface. */
        public boolean solid() {
            return distance <= 0;
        }
    }

    /**
     * Where a ray stopped.
     *
     * @param along how far along it, in the world's units
     * @param at    the object there
     */
    public record Hit(float along, float x, float y, float z, Sample at) {
    }

    private final CallTarget distance;
    private final CallTarget normal;
    private final int[] out = new int[4];
    private final int[] asked = new int[5];
    private final int[][] buffers = {out, new int[0], asked};

    public Twin(WorldComposition composition) {
        WorldComposition.Functions functions = composition.functions(TABLES);
        List<Buffer> kernel = List.of(OUT, TABLES, ASKED);
        Expr object = toInt(asked(0));
        Expr point = v3(asked(1), asked(2), asked(3));
        this.distance = new CoreToTruffle().lowerKernel(
                store("askDistance", new Expr.Call(functions.distanceAt(), List.of(object, point)), 4),
                functions.all(), kernel);
        this.normal = new CoreToTruffle().lowerKernel(
                store("askNormal", new Expr.Call(functions.normalAt(), List.of(object, point, asked(4))), 3),
                functions.all(), kernel);
    }

    /** Takes the tables, looks and records alike, exactly as they are uploaded. Copied. */
    public void tables(float[] tables) {
        int[] bits = new int[tables.length];
        for (int k = 0; k < bits.length; k++) {
            bits[k] = Float.floatToRawIntBits(tables[k]);
        }
        buffers[1] = bits;
    }

/**
 * How far off {@code object} is at the least, by its shell alone: 0 or less where the shell does not say, or it has
 * none. Far cheaper than {@link #at}, so it is asked first of what is probably elsewhere.
 */
public float off(int object, float x, float y, float z) {
    int[] t = buffers[1];
    int shell = (int) Float.intBitsToFloat(t[object + 5]);
    if (shell < 0) {
        return 0;
    }
    float size = Float.intBitsToFloat(t[object + 4]);
    float px = (x - Float.intBitsToFloat(t[object + 1])) / size;
    float py = (y - Float.intBitsToFloat(t[object + 2])) / size;
    float pz = (z - Float.intBitsToFloat(t[object + 3])) / size;
    float most = 0;
    int planes = (int) Float.intBitsToFloat(t[shell]);
    for (int k = 0, at = shell + WorldComposition.SHELL_HEADER; k < planes; k++, at += 4) {
        most = Math.max(most, Float.intBitsToFloat(t[at]) * px + Float.intBitsToFloat(t[at + 1]) * py
                + Float.intBitsToFloat(t[at + 2]) * pz - Float.intBitsToFloat(t[at + 3]));
    }
    return most * size;
}

/** {@code object} at a point in the world. */
    public Sample at(int object, float x, float y, float z) {
        ask(object, x, y, z);
        distance.call(0, buffers);
        return new Sample(answer(0), answer(1), answer(2), answer(3));
    }

    /**
     * The unit normal at a point, as {@code (x, y, z)}: the slope of the distance over {@code eps}, which on a fractal is
     * how small a detail it follows. All 0 where the distance has no slope.
     */
    public float[] normal(int object, float x, float y, float z, float eps) {
        ask(object, x, y, z);
        asked[4] = Float.floatToRawIntBits(eps);
        normal.call(0, buffers);
        return new float[] {answer(0), answer(1), answer(2)};
    }

    /**
     * The first point along a ray where {@code object}'s distance is {@code within} or less, or nothing by {@code far}.
     * It advances by what each {@link Sample#clear} proves
     * and no more, so it never passes through the surface; one that starts inside stops at once.
     *
     * @param dx     with {@code dy} and {@code dz} the direction, of any length but 0
     * @param within above 0. The smaller it is, the longer a ray that grazes a fractal takes
     */
    public Optional<Hit> cast(int object, float x, float y, float z, float dx, float dy, float dz, float far,
                              float within) {
        double length = Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz);
        if (!(length > 0) || !(within > 0)) {
            throw new IllegalArgumentException("a ray has a direction and a width: (" + dx + ", " + dy + ", " + dz
                    + ") within " + within);
        }
        double along = 0;
        while (along <= far) {
            float px = (float) (x + dx / length * along);
            float py = (float) (y + dy / length * along);
            float pz = (float) (z + dz / length * along);
            Sample at = at(object, px, py, pz);
            if (at.distance() <= within) {
                return Optional.of(new Hit((float) along, px, py, pz, at));
            }
            double next = along + at.clear();
            if (!(next > along)) {
                throw new IllegalStateException("object " + object + " gives a ray no step at (" + px + ", " + py + ", "
                        + pz + "): " + at);
            }
            along = next;
        }
        return Optional.empty();
    }

    private void ask(int object, float x, float y, float z) {
        asked[0] = Float.floatToRawIntBits(object);
        asked[1] = Float.floatToRawIntBits(x);
        asked[2] = Float.floatToRawIntBits(y);
        asked[3] = Float.floatToRawIntBits(z);
    }

    private float answer(int k) {
        return Float.intBitsToFloat(out[k]);
    }

    private static Expr asked(int k) {
        return new Expr.BufferLoad(ASKED, i(k));
    }

    private static Function store(String name, Expr value, int components) {
        LocalVar result = new LocalVar("result", components == 3 ? V3 : value.type());
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(result, value));
        for (int k = 0; k < components; k++) {
            body.add(new Statement.BufferStore(OUT, i(k), new Expr.VectorExtract(new Expr.Read(result), k)));
        }
        body.add(new Statement.ReturnVoid());
        return new Function(name, new Type.FunctionType(Type.VOID, List.of()), new Region(body));
    }
}
