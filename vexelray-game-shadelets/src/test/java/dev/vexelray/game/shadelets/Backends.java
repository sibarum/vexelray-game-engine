package dev.vexelray.game.shadelets;

import com.oracle.truffle.api.CallTarget;
import dev.supirvast.vast.CoreToTruffle;
import dev.supirvast.vastir.core.Buffer;
import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.core.EntryPoint;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.lower.CoreToSpirv;
import dev.supirvast.vastir.tools.NativeTools;
import dev.supirvast.vastir.tools.VulkanCompute;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.ir.Ir;

import java.util.ArrayList;
import java.util.List;

import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v2;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.v4;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Calls one of a world's functions many times, once per row of inputs, on the CPU through vast and, where there is a
 * device, on the GPU as SPIR-V; the two must agree. A caller judges what comes back, the CPU's, against arithmetic of
 * its own.
 */
public final class Backends {

    public static final Buffer OUT = new Buffer("out", 0, F32);
    public static final Buffer TABLES = new Buffer("tables", 1, F32);
    public static final Buffer ROWS = new Buffer("rows", 2, F32);

    public static final boolean GPU = new VulkanCompute().isAvailable();

    private Backends() {
    }

    /**
     * {@code function} of each row. A row holds the function's arguments one after another as floats, a vector as its
     * components and an int as a whole number.
     *
     * @param module    every function the call may reach, {@code function} included
     * @param tolerance the most the GPU may differ from the CPU, absolutely
     */
    public static float[][] call(String name, Function function, List<Function> module, float[] tables, double tolerance,
                          float[]... rows) {
        int stride = rows[0].length;
        List<Expr> arguments = new ArrayList<>();
        int at = 0;
        for (Type type : function.signature().parameterTypes()) {
            if (type.equals(Ir.V2)) {
                arguments.add(v2(row(stride, at), row(stride, at + 1)));
                at += 2;
            } else if (type.equals(Ir.V3)) {
                arguments.add(v3(row(stride, at), row(stride, at + 1), row(stride, at + 2)));
                at += 3;
            } else if (type.equals(Ir.V4)) {
                arguments.add(v4(row(stride, at), row(stride, at + 1), row(stride, at + 2), row(stride, at + 3)));
                at += 4;
            } else {
                arguments.add(type.equals(Ir.I32) ? toInt(row(stride, at)) : row(stride, at));
                at++;
            }
        }
        assertEquals(at, stride, name + ": a row is the function's arguments");

        Type returned = function.signature().returnType();
        int outs = returned instanceof Type.Vector v ? v.count() : 1;
        LocalVar result = new LocalVar("result", returned);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(result, new Expr.Call(function, arguments)));
        for (int c = 0; c < outs; c++) {
            Expr read = new Expr.Read(result);
            body.add(new Statement.BufferStore(OUT, add(mul(new Expr.InvocationId(), i(outs)), i(c)),
                    outs == 1 ? read : new Expr.VectorExtract(read, c)));
        }
        body.add(new Statement.ReturnVoid());
        Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), new Region(body));

        float[] flat = new float[rows.length * stride];
        for (int k = 0; k < rows.length; k++) {
            System.arraycopy(rows[k], 0, flat, k * stride, stride);
        }

        CallTarget cpu = new CoreToTruffle().lowerKernel(main, module, List.of(OUT, TABLES, ROWS));
        int[][] buffers = {new int[rows.length * outs], bits(tables), bits(flat)};
        for (int k = 0; k < rows.length; k++) {
            cpu.call(k, buffers);
        }
        int[] onCpu = buffers[0];

        CoreModule spirvModule = new CoreModule();
        module.forEach(spirvModule::addFunction);
        byte[] spirv = new CoreToSpirv().lower(spirvModule.addEntryPoint(EntryPoint.compute(main, 1, 1, 1)))
                .toByteArray();
        NativeTools tools = new NativeTools();
        if (tools.isAvailable()) {
            NativeTools.ValidationResult valid = tools.validate(spirv);
            assertTrue(valid.valid(), () -> name + ": spirv-val says\n" + valid.output());
        }
        if (GPU) {
            int[][] fresh = {new int[rows.length * outs], bits(tables), bits(flat)};
            int[] onGpu = new VulkanCompute().executeKernel(spirv, "main", fresh, rows.length)[0];
            double worst = 0;
            for (int k = 0; k < onCpu.length; k++) {
                float a = Float.intBitsToFloat(onCpu[k]);
                float b = Float.intBitsToFloat(onGpu[k]);
                assertEquals(a, b, tolerance, name + ": CPU and GPU at row " + k / outs + ", component " + k % outs);
                worst = Math.max(worst, Math.abs((double) a - b));
            }
            System.out.printf("[agreement] %-16s GPU vs CPU max |diff| %.3g over %d%n", name, worst, rows.length);
        }

        float[][] out = new float[rows.length][outs];
        for (int k = 0; k < onCpu.length; k++) {
            out[k / outs][k % outs] = Float.intBitsToFloat(onCpu[k]);
        }
        return out;
    }

    private static Expr row(int stride, int k) {
        return new Expr.BufferLoad(ROWS, add(mul(new Expr.InvocationId(), i(stride)), i(k)));
    }

    private static int[] bits(float[] values) {
        int[] bits = new int[values.length];
        for (int k = 0; k < values.length; k++) {
            bits[k] = Float.floatToRawIntBits(values[k]);
        }
        return bits;
    }
}
