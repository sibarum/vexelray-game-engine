package dev.vexelray.game.render;

import dev.supirvast.vastir.core.BinaryOp;
import dev.supirvast.vastir.core.Buffer;
import dev.supirvast.vastir.core.Builtin;
import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.core.EntryPoint;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.InterfaceVar;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.PushConstants;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.ShaderStage;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.shader.ShaderSource;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.shader.Lens;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.V2;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.V4;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.clamp;
import static dev.vexelray.ir.Ir.div;
import static dev.vexelray.ir.Ir.eq;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.length;
import static dev.vexelray.ir.Ir.lt;
import static dev.vexelray.ir.Ir.max;
import static dev.vexelray.ir.Ir.mix;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.neg;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.step;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v2;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/**
 * The fragment stage that marches a composition: every object in the world's list, in one march. A game subclasses it
 * with a public no-argument constructor saying what its world is composed of, and its build (the supirvast plugin's
 * {@code compile-shaders}) lowers it to SPIR-V ahead of time.
 *
 * <p>It is the picture's side of {@code Twin.cast}: at every point of a ray it takes the nearest surface, moves as far as
 * that proves clear, and stops when it is within {@link March} of one. It writes depth in the
 * lens's convention on every path, and the colour as every target of the stack takes it, encoded as sRGB.
 */
public abstract class WorldShader implements ShaderSource {

    /** Moved when the code here changes what it reads or draws, so an old compiled shader is not found. */
    private static final String REVISION = "march-1";

    /** The world's tables, in the technique's own set 0. */
    static final Buffer TABLES = new Buffer("worldTables", 0, 0, F32);

    // The push constants, one float each.
    static final int CAMERA = 0;
    static final int ASPECT = Camera.FLOATS;
    static final int PIXEL = ASPECT + 1;
    static final int ENVIRONMENT = PIXEL + 1;
    static final int OBJECTS_AT = ENVIRONMENT + 1;
    static final int OBJECTS = OBJECTS_AT + 1;
    static final int SKY = OBJECTS + 1;
    static final int PUSH_FLOATS = SKY + 3;

    private static final List<String> MEMBERS = List.of("s", "yz", "zx", "xy", "eyeX", "eyeY", "eyeZ", "aspect", "pixel",
            "environment", "objectsAt", "objects", "skyR", "skyG", "skyB");

    private final WorldComposition composition;
    private final Lens lens;
    private final March march;

    protected WorldShader(WorldComposition composition, Lens lens, March march) {
        this.composition = Objects.requireNonNull(composition, "composition");
        this.lens = Objects.requireNonNull(lens, "lens");
        this.march = Objects.requireNonNull(march, "march");
    }

    public final WorldComposition composition() {
        return composition;
    }

    /** What it projects through: a {@link Camera} of this picture has this lens, and so has every other technique in it. */
    public final Lens lens() {
        return lens;
    }

    public final March march() {
        return march;
    }

    /** Names everything the code was made from, so SPIR-V compiled for another world is never loaded for this one. */
    @Override
    public final String name() {
        long hash = composition.manifest().hash();
        for (char c : (REVISION + lens + march).toCharArray()) {
            hash = (hash ^ c) * 0x100000001b3L;
        }
        return "world.frag." + Long.toHexString(hash);
    }

    @Override
    public final CoreModule module() {
        WorldComposition.Functions world = composition.functions(TABLES);
        PushConstants pc = new PushConstants(MEMBERS.stream().map(m -> new PushConstants.Member(m, F32)).toList());
        InterfaceVar uv = InterfaceVar.input("vUv", 0, V2);
        InterfaceVar fragColor = InterfaceVar.output("fragColor", 0, V4);
        double far = lens.clipDepth().far();

        List<Statement> body = new ArrayList<>();
        Expr at = new Expr.InterfaceRead(uv);
        Expr through = let(body, "through", v3(mul(sub(mul(x(at), f(2.0)), f(1.0)), pc.read(ASPECT)),
                sub(f(1.0), mul(y(at), f(2.0))), f(lens.focalLength())));
        Expr cosForward = let(body, "cosForward", div(f(lens.focalLength()), length(through)));
        Expr rotor = let(body, "rotor", v4(pc.read(CAMERA), pc.read(CAMERA + 1), pc.read(CAMERA + 2),
                pc.read(CAMERA + 3)));
        Expr ahead = let(body, "ahead", new Expr.Binary(BinaryOp.DIV, through, broadcast(length(through), V3)));
        Expr along = let(body, "along", Camera.turn(rotor, ahead));
        Expr eye = let(body, "eye", v3(pc.read(CAMERA + 4), pc.read(CAMERA + 5), pc.read(CAMERA + 6)));
        Expr environment = let(body, "environment", toInt(pc.read(ENVIRONMENT)));
        Expr objectsAt = let(body, "objectsAt", toInt(pc.read(OBJECTS_AT)));
        Expr objects = let(body, "objects", toInt(pc.read(OBJECTS)));

        LocalVar t = declare(body, "t", f(0.0));
        LocalVar left = declare(body, "left", i(march.steps()));
        LocalVar p = declare(body, "p", eye);
        LocalVar within = declare(body, "within", f(march.closest()));
        LocalVar nearest = declare(body, "nearest", i(0));
        LocalVar clear = declare(body, "clear", f(0.0));
        LocalVar sample = declare(body, "sample", v4(0, 0, 0, 0));
        LocalVar k = declare(body, "k", i(0));
        LocalVar object = declare(body, "object", i(0));
        LocalVar there = declare(body, "there", v4(0, 0, 0, 0));
        LocalVar proved = declare(body, "proved", f(0.0));

        List<Statement> one = new ArrayList<>();
        one.add(set(object, toInt(new Expr.BufferLoad(TABLES, add(objectsAt, read(k))))));
        one.add(set(there, new Expr.Call(world.distanceAt(), List.of(read(object), read(p)))));
        one.add(set(proved, mul(x(read(there)), y(read(there)))));
        one.add(new Statement.If(lt(read(proved), read(clear)),
                Region.of(set(clear, read(proved)), set(nearest, read(object)), set(sample, read(there))), Region.of()));
        one.add(set(k, add(read(k), i(1))));

        List<Statement> onward = List.of(
                set(t, add(read(t), read(clear))),
                new Statement.If(lt(read(t), f(far)), Region.of(), Region.of(set(left, i(0)))));
        List<Statement> each = new ArrayList<>();
        each.add(set(left, sub(read(left), i(1))));
        each.add(set(p, add(eye, scale(along, read(t)))));
        each.add(set(within, max(mul(read(t), pc.read(PIXEL)), f(march.closest()))));
        // As if something were past the far plane, which is all there is to meet in an empty world.
        each.add(set(clear, f(1e30)));
        each.add(set(sample, v4(1e30, 1, 0, 0)));
        each.add(set(k, i(0)));
        each.add(new Statement.While(lt(read(k), objects), new Region(one)));
        each.add(new Statement.If(lt(read(within), x(read(sample))), new Region(onward), Region.of(set(left, i(0)))));
        body.add(new Statement.While(lt(i(0), read(left)), new Region(each)));

        LocalVar colour = declare(body, "colour", v3(0, 0, 0));
        LocalVar normal = new LocalVar("normal", V3);
        body.add(new Statement.If(lt(read(t), f(far)),
                Region.of(
                        new Statement.DeclareVar(normal,
                                new Expr.Call(world.normalAt(), List.of(read(nearest), read(p), read(within)))),
                        set(colour, new Expr.Call(world.shade(), List.of(read(nearest), read(p), read(normal),
                                neg(along), read(sample), environment))),
                        set(colour, new Expr.Call(world.composite(), List.of(read(colour), along, read(t), environment))),
                        lens.clipDepth().write(read(t), cosForward)),
                Region.of(
                        set(colour, new Expr.Call(world.composite(), List.of(
                                v3(pc.read(SKY), pc.read(SKY + 1), pc.read(SKY + 2)), along, f(far), environment))),
                        lens.clipDepth().missed())));
        body.add(new Statement.InterfaceWrite(fragColor, v4(encoded(x(read(colour))), encoded(y(read(colour))),
                encoded(z(read(colour))), f(1.0))));
        body.add(new Statement.ReturnVoid());

        CoreModule module = new CoreModule();
        world.all().forEach(module::addFunction);
        Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), new Region(body));
        return module.addEntryPoint(EntryPoint.of(main, ShaderStage.FRAGMENT));
    }

    /** Linear light as sRGB holds it. */
    private static Expr encoded(Expr linear) {
        Expr c = clamp(linear, f(0.0), f(1.0));
        Expr curved = sub(mul(f(1.055), Expr.MathCall.pow(max(c, f(1e-6)), f(1 / 2.4))), f(0.055));
        return mix(mul(c, f(12.92)), curved, step(f(0.0031308), c));
    }

    private static LocalVar declare(List<Statement> body, String name, Expr value) {
        LocalVar v = new LocalVar(name, value.type());
        body.add(new Statement.DeclareVar(v, value));
        return v;
    }

    private static Expr let(List<Statement> body, String name, Expr value) {
        return read(declare(body, name, value));
    }

    private static Expr read(LocalVar v) {
        return new Expr.Read(v);
    }

    private static Statement set(LocalVar v, Expr value) {
        return new Statement.Assign(v, value);
    }

    /** The vertex stage under every {@link WorldShader}: one triangle over the whole target, its top left (0, 0). */
    public static final class Vertex implements ShaderSource {

        @Override
        public String name() {
            return "world.vert";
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
}
