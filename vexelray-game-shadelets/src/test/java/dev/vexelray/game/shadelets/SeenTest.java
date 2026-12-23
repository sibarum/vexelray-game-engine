package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.ir.Ir;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What is written of a pixel is what is read of it, on both backends. */
class SeenTest {

    @Test
    void whatIsWrittenIsRead() {
        Expr seen = Seen.of(new Expr.Param(0, Ir.I32), new Expr.Param(1, Ir.F32), new Expr.Param(2, Ir.V3));
        List<Type> parameters = List.of(Ir.I32, Ir.F32, Ir.V3);
        Function there = new Function("there", new Type.FunctionType(Ir.V4, parameters), Region.of(new Statement.Return(
                Ir.v4(new Expr.Convert(Seen.object(seen), Ir.F32), Seen.along(seen), Ir.f(0), Ir.f(0)))));
        Function facing = new Function("facing", new Type.FunctionType(Ir.V3, parameters),
                Region.of(new Statement.Return(Seen.normal(seen))));
        List<float[]> rows = new ArrayList<>();
        for (int k = 0; k < 27; k++) {
            // Along every axis, edge and corner, where the folds are.
            add(rows, k % 3 - 1, k / 3 % 3 - 1, k / 9 - 1);
        }
        Random random = new Random(5);
        for (int k = 0; k < 500; k++) {
            add(rows, random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
        }
        List<Function> module = new ArrayList<>(Seen.functions());
        module.addAll(List.of(there, facing));
        float[][] placed = Backends.call("seen", there, module, new float[1], 0, rows.toArray(float[][]::new));
        float[][] normals = Backends.call("its normal", facing, module, new float[1], 3e-7, rows.toArray(float[][]::new));
        for (int k = 0; k < rows.size(); k++) {
            float[] row = rows.get(k);
            assertEquals(row[0], placed[k][0]);
            assertEquals(row[1], placed[k][1]);
            for (int c = 0; c < 3; c++) {
                assertEquals(row[2 + c], normals[k][c], 4e-7, "row " + k + ", component " + c);
            }
        }
    }

    private static void add(List<float[]> rows, double x, double y, double z) {
        double size = Math.sqrt(x * x + y * y + z * z);
        if (size > 0) {
            rows.add(new float[] {(1 << 24) - rows.size(), 0.1f + rows.size() * 0.37f, (float) (x / size), (float) (y / size),
                    (float) (z / size)});
        }
    }
}
