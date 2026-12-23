package dev.vexelray.game.render;

import dev.supirvast.vastir.core.Builtin;
import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.core.EntryPoint;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.InterfaceVar;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.ShaderStage;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.shader.ShaderSource;
import dev.supirvast.vastir.type.Type;

import java.util.ArrayList;
import java.util.List;

import static dev.vexelray.game.render.WorldCode.read;
import static dev.vexelray.game.render.WorldCode.set;
import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.V2;
import static dev.vexelray.ir.Ir.eq;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.v2;
import static dev.vexelray.ir.Ir.v4;

/**
 * The vertex stage of a pass that covers the whole picture: one triangle over it, drawn as three vertices of nothing. Its
 * output 0, {@code vUv}, is where in the picture a pixel is, its top left (0, 0).
 */
public final class ScreenVertex implements ShaderSource {

    @Override
    public String name() {
        return "screen.vert";
    }

    @Override
    public CoreModule module() {
        Expr index = new Expr.BuiltinRead(Builtin.VERTEX_INDEX);
        InterfaceVar uv = InterfaceVar.output("vUv", 0, V2);
        List<Statement> body = new ArrayList<>();
        LocalVar u = new LocalVar("u", F32);
        LocalVar v = new LocalVar("v", F32);
        body.add(new Statement.DeclareVar(u, f(0.0)));
        body.add(new Statement.DeclareVar(v, f(0.0)));
        body.add(new Statement.If(eq(index, i(1)), Region.of(set(u, f(2.0))), Region.of()));
        body.add(new Statement.If(eq(index, i(2)), Region.of(set(v, f(2.0))), Region.of()));
        body.add(new Statement.BuiltinWrite(Builtin.POSITION, v4(sub(mul(read(u), f(2.0)), f(1.0)),
                sub(mul(read(v), f(2.0)), f(1.0)), f(0.0), f(1.0))));
        body.add(new Statement.InterfaceWrite(uv, v2(read(u), read(v))));
        body.add(new Statement.ReturnVoid());
        Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), new Region(body));
        return new CoreModule().addEntryPoint(EntryPoint.of(main, ShaderStage.VERTEX));
    }
}
