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
import dev.supirvast.vastir.shader.ContentHash;
import dev.supirvast.vastir.shader.ShaderSource;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.shader.Lens;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static dev.vexelray.game.render.WorldShader.declare;
import static dev.vexelray.game.render.WorldShader.encoded;
import static dev.vexelray.game.render.WorldShader.let;
import static dev.vexelray.game.render.WorldShader.read;
import static dev.vexelray.game.render.WorldShader.set;
import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.V4;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.div;
import static dev.vexelray.ir.Ir.dot;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.length;
import static dev.vexelray.ir.Ir.lt;
import static dev.vexelray.ir.Ir.max;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.neg;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.w;
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.xyz;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/**
 * The fragment stage that draws an object through its {@link dev.vexelray.game.shadelets.Shell}. A game subclasses it as
 * it does {@link WorldShader}, of the same composition, lens and march.
 *
 * <p>The faces drawn are the shell's far ones, so each pixel is drawn once and an eye inside the shell still sees out of
 * it. The planes say where the ray went in and where it leaves. What is solid where it goes in is a cut face, with the
 * plane's own normal and the look's cut materials; otherwise the ray marches on, through the one object, no farther than
 * the way out. A ray that meets nothing leaves the pixel to whatever else is drawn there, by losing the depth test.
 */
public abstract class ShellShader implements ShaderSource {

    static final Buffer TABLES = WorldShader.TABLES;

    // The push constants of both stages, one float each.
    static final int CAMERA = 0;
    static final int ASPECT = Camera.FLOATS;
    static final int PIXEL = ASPECT + 1;
    static final int ENVIRONMENT = PIXEL + 1;
    static final int OBJECT = ENVIRONMENT + 1;
    static final int PLACE = OBJECT + 1;
    static final int SIZE = PLACE + 3;
    static final int FOCAL = SIZE + 1;
    static final int DEPTH = FOCAL + 1;
    static final int PUSH_FLOATS = DEPTH + 2;

    private static final List<String> MEMBERS = List.of("s", "yz", "zx", "xy", "eyeX", "eyeY", "eyeZ", "aspect", "pixel",
            "environment", "object", "placeX", "placeY", "placeZ", "size", "focal", "depthA", "depthB");

    /** Floats of a vertex: where it is in the object's space, and 0; then its face's plane. */
    static final int VERTEX_FLOATS = 8;

    private final WorldComposition composition;
    private final Lens lens;
    private final March march;
    private CoreModule module;
    private String name;

    protected ShellShader(WorldComposition composition, Lens lens, March march) {
        this.composition = Objects.requireNonNull(composition, "composition");
        this.lens = Objects.requireNonNull(lens, "lens");
        this.march = Objects.requireNonNull(march, "march");
    }

    public final Lens lens() {
        return lens;
    }

    private static PushConstants block() {
        return new PushConstants(MEMBERS.stream().map(m -> new PushConstants.Member(m, F32)).toList());
    }

    private static Expr vec(PushConstants pc, int from) {
        return v3(pc.read(from), pc.read(from + 1), pc.read(from + 2));
    }

    private static Expr over(Expr v, Expr by) {
        return new Expr.Binary(BinaryOp.DIV, v, broadcast(by, V3));
    }

    /** By the code itself, so SPIR-V compiled from any other is never loaded for it: nobody has a revision to move. */
    @Override
    public final synchronized String name() {
        if (name == null) {
            name = "shell.frag." + ContentHash.of(module(), target());
        }
        return name;
    }

    @Override
    public final synchronized CoreModule module() {
        if (module == null) {
            module = build();
        }
        return module;
    }

    private CoreModule build() {
        WorldComposition.Functions world = composition.functions(TABLES);
        PushConstants pc = block();
        InterfaceVar inWorld = InterfaceVar.input("vWorld", 0, V3);
        InterfaceVar fragColor = InterfaceVar.output("fragColor", 0, V4);

        List<Statement> body = new ArrayList<>();
        Expr eye = let(body, "eye", vec(pc, CAMERA + 4));
        Expr through = let(body, "through", sub(new Expr.InterfaceRead(inWorld), eye));
        Expr along = let(body, "along", over(through, max(length(through), f(1e-20))));
        Expr rotor = let(body, "rotor", v4(pc.read(CAMERA), pc.read(CAMERA + 1), pc.read(CAMERA + 2),
                pc.read(CAMERA + 3)));
        Expr cosForward = let(body, "cosForward", dot(along, Camera.turn(rotor, v3(0, 0, 1))));
        Expr object = let(body, "object", toInt(pc.read(OBJECT)));
        Expr size = let(body, "size", pc.read(SIZE));

        // The way through the shell, by its planes, in the object's units.
        Expr from = let(body, "from", over(sub(eye, vec(pc, PLACE)), size));
        Expr shell = let(body, "shell", toInt(new Expr.BufferLoad(TABLES, add(object, i(5)))));
        LocalVar in = declare(body, "in", f(0.0));
        LocalVar out = declare(body, "out", f(1e30));
        LocalVar face = declare(body, "face", v3(0, 0, 0));
        LocalVar planes = declare(body, "planes", toInt(new Expr.BufferLoad(TABLES, shell)));
        LocalVar at = declare(body, "at", add(shell, i(WorldComposition.SHELL_HEADER)));
        LocalVar n = new LocalVar("n", V3);
        LocalVar toward = new LocalVar("toward", F32);
        LocalVar meets = new LocalVar("meets", F32);
        body.add(new Statement.While(lt(i(0), read(planes)), Region.of(
                new Statement.DeclareVar(n, v3(table(read(at), 0), table(read(at), 1), table(read(at), 2))),
                new Statement.DeclareVar(toward, dot(read(n), along)),
                new Statement.DeclareVar(meets, sub(table(read(at), 3), dot(read(n), from))),
                // One the ray runs along is never met: were it outside, no face behind it would have been drawn.
                new Statement.If(lt(read(toward), f(-1e-9)),
                        Region.of(set(meets, div(read(meets), read(toward))),
                                new Statement.If(lt(read(in), read(meets)),
                                        Region.of(set(in, read(meets)), set(face, read(n))), Region.of())),
                        Region.of(new Statement.If(lt(f(1e-9), read(toward)),
                                Region.of(set(out, Expr.MathCall.min(read(out), div(read(meets), read(toward))))),
                                Region.of()))),
                set(at, add(read(at), i(4))),
                set(planes, sub(read(planes), i(1))))));
        Expr entered = let(body, "entered", mul(read(in), size));
        Expr leaves = let(body, "leaves", mul(read(out), size));

        LocalVar t = declare(body, "t", entered);
        LocalVar left = declare(body, "left", i(march.steps()));
        LocalVar p = declare(body, "p", eye);
        LocalVar within = declare(body, "within", f(march.closest()));
        LocalVar sample = declare(body, "sample", v4(0, 0, 0, 0));
        body.add(new Statement.While(lt(i(0), read(left)), Region.of(
                set(left, sub(read(left), i(1))),
                set(p, add(eye, scale(along, read(t)))),
                set(within, max(mul(read(t), pc.read(PIXEL)), f(march.closest()))),
                set(sample, new Expr.Call(world.fieldAt(), List.of(object, read(p)))),
                new Statement.If(lt(read(within), x(read(sample))),
                        Region.of(set(t, add(read(t), mul(x(read(sample)), march.taken(y(read(sample)))))),
                                new Statement.If(lt(read(t), leaves), Region.of(), Region.of(set(left, i(0))))),
                        Region.of(set(left, i(0)))))));

        LocalVar colour = declare(body, "colour", v3(0, 0, 0));
        LocalVar normal = declare(body, "normal", read(face));
        body.add(new Statement.If(lt(read(t), leaves),
                Region.of(
                        // Solid at the way in is a cut, unless the eye itself is in the shell and there was no way in.
                        new Statement.If(lt(f(0.0), x(read(sample))),
                                Region.of(set(normal, slope(world, object, p, within))),
                                Region.of(new Statement.If(lt(f(0.0), read(in)), Region.of(),
                                        Region.of(set(normal, slope(world, object, p, within)))))),
                        set(colour, new Expr.Call(world.shade(), List.of(object, read(p), read(normal), neg(along),
                                read(sample), toInt(pc.read(ENVIRONMENT)), read(within)))),
                        set(colour, new Expr.Call(world.composite(), List.of(read(colour), along, read(t),
                                toInt(pc.read(ENVIRONMENT))))),
                        lens.clipDepth().write(read(t), cosForward)),
                Region.of(lens.clipDepth().missedUnseen())));
        body.add(new Statement.InterfaceWrite(fragColor, v4(encoded(x(read(colour))), encoded(y(read(colour))),
                encoded(z(read(colour))), f(1.0))));
        body.add(new Statement.ReturnVoid());

        CoreModule module = new CoreModule();
        world.all().forEach(module::addFunction);
        Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), new Region(body));
        return module.addEntryPoint(EntryPoint.of(main, ShaderStage.FRAGMENT));
    }

    private static Expr table(Expr at, int k) {
        return new Expr.BufferLoad(TABLES, add(at, i(k)));
    }

    private static Expr slope(WorldComposition.Functions world, Expr object, LocalVar p, LocalVar within) {
        return new Expr.Call(world.fieldNormalAt(), List.of(object, read(p), read(within)));
    }

    /**
     * The vertex stage under every {@link ShellShader}: a shell's corners, placed and seen through the camera, with depth in
     * the lens's convention. A face turned to the eye is folded to nothing. Which way a face is turned is asked of its
     * plane, the same for all its corners, so no order of corners matters.
     */
    public static final class Vertex implements ShaderSource {

        @Override
        public String name() {
            return "shell.vert";
        }

        @Override
        public CoreModule module() {
            PushConstants pc = block();
            InterfaceVar corner = InterfaceVar.input("corner", 0, V4);
            InterfaceVar plane = InterfaceVar.input("plane", 1, V4);
            InterfaceVar outWorld = InterfaceVar.output("vWorld", 0, V3);
            List<Statement> body = new ArrayList<>();
            Expr size = pc.read(SIZE);
            Expr eye = let(body, "eye", vec(pc, CAMERA + 4));
            Expr world = let(body, "world", add(scale(xyz(new Expr.InterfaceRead(corner)), size), vec(pc, PLACE)));
            Expr back = v4(pc.read(CAMERA), neg(pc.read(CAMERA + 1)), neg(pc.read(CAMERA + 2)), neg(pc.read(CAMERA + 3)));
            Expr seen = let(body, "seen", Camera.turn(let(body, "back", back), sub(world, eye)));
            Expr face = let(body, "face", new Expr.InterfaceRead(plane));
            Expr side = sub(dot(xyz(face), over(sub(eye, vec(pc, PLACE)), size)), w(face));
            LocalVar position = declare(body, "position", v4(
                    div(mul(pc.read(FOCAL), x(seen)), pc.read(ASPECT)), neg(mul(pc.read(FOCAL), y(seen))),
                    sub(mul(pc.read(DEPTH), z(seen)), pc.read(DEPTH + 1)), z(seen)));
            body.add(new Statement.If(lt(f(0.0), side), Region.of(set(position, v4(0, 0, 2, 1))), Region.of()));
            body.add(new Statement.BuiltinWrite(Builtin.POSITION, read(position)));
            body.add(new Statement.InterfaceWrite(outWorld, world));
            body.add(new Statement.ReturnVoid());
            Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), new Region(body));
            return new CoreModule().addEntryPoint(EntryPoint.of(main, ShaderStage.VERTEX));
        }
    }
}
