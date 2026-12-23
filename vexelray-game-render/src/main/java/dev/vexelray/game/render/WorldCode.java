package dev.vexelray.game.render;

import dev.supirvast.vastir.core.BinaryOp;
import dev.supirvast.vastir.core.Buffer;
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
import dev.supirvast.vastir.core.Texture;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.game.shadelets.Seen;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.shader.Lens;

import java.util.ArrayList;
import java.util.List;

import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.V2;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.V4;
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
import static dev.vexelray.ir.Ir.neg;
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
 * The fragment stages of the standard passes that cover the whole picture, and what every stage here shares: where the world's
 * tables and the pictures are, the numbers of a frame, and the ray of a pixel. The shell's stage is {@link ShellCode}.
 */
final class WorldCode {

    /** The world's tables, in set 0. */
    static final Buffer TABLES = new Buffer("worldTables", 0, 0, F32);

    /** The pictures a pass reads, in set 1. */
    private static final int PICTURES = 1;

    // The push constants, one float each: the same of every pass that covers the picture.
    static final int CAMERA = 0;
    static final int ASPECT = Camera.FLOATS;
    static final int PIXEL = ASPECT + 1;
    static final int ENVIRONMENT = PIXEL + 1;
    static final int OBJECTS_AT = ENVIRONMENT + 1;
    static final int OBJECTS = OBJECTS_AT + 1;
    static final int PUSH_FLOATS = OBJECTS + 1;

    private static final List<String> MEMBERS = List.of("s", "yz", "zx", "xy", "eyeX", "eyeY", "eyeZ", "aspect", "pixel",
            "environment", "objectsAt", "objects");

    /** The most a 16-bit float holds. Past it is infinity, which no tone brings back. */
    private static final double BRIGHTEST = 65504;

    private WorldCode() {
    }

    static PushConstants block() {
        return new PushConstants(MEMBERS.stream().map(m -> new PushConstants.Member(m, F32)).toList());
    }

    /**
     * What a pixel looks along, from {@code eye}.
     *
     * @param along      of length 1
     * @param cosForward how much of it is straight ahead, which depth is measured by
     * @param at         where in the picture it is, 0 to 1 from the top left
     */
    record Ray(Expr eye, Expr along, Expr cosForward, Expr at) {
    }

    static Ray ray(List<Statement> body, PushConstants pc, Lens lens) {
        Expr at = new Expr.InterfaceRead(InterfaceVar.input("vUv", 0, V2));
        Expr through = let(body, "through", v3(mul(sub(mul(x(at), f(2.0)), f(1.0)), pc.read(ASPECT)),
                sub(f(1.0), mul(y(at), f(2.0))), f(lens.focalLength())));
        Expr cosForward = let(body, "cosForward", div(f(lens.focalLength()), length(through)));
        Expr rotor = let(body, "rotor", v4(pc.read(CAMERA), pc.read(CAMERA + 1), pc.read(CAMERA + 2),
                pc.read(CAMERA + 3)));
        Expr ahead = let(body, "ahead", new Expr.Binary(BinaryOp.DIV, through, broadcast(length(through), V3)));
        Expr along = let(body, "along", Camera.turn(rotor, ahead));
        Expr eye = let(body, "eye", v3(pc.read(CAMERA + 4), pc.read(CAMERA + 5), pc.read(CAMERA + 6)));
        return new Ray(eye, along, cosForward, at);
    }

    /** A picture's texel under a pixel. */
    private static Expr picture(String name, int binding, Ray ray) {
        return new Expr.SampleTexture(new Texture(name, PICTURES, binding), ray.at());
    }

    /**
     * Marches every object in the world's list at once, and writes what each pixel sees. It is the picture's side of
     * {@code Twin.cast}: at every point of a ray it takes the nearest surface, moves as far as that proves clear, and stops when it is
     * within {@link March} of one. A ray that meets nothing leaves its pixel as it is, by losing the depth test.
     */
    static CoreModule march(WorldComposition.Functions world, Lens lens, March march) {
        PushConstants pc = block();
        double far = lens.clipDepth().far();
        List<Statement> body = new ArrayList<>();
        Ray ray = ray(body, pc, lens);
        Expr objectsAt = let(body, "objectsAt", toInt(pc.read(OBJECTS_AT)));
        Expr objects = let(body, "objects", toInt(pc.read(OBJECTS)));

        LocalVar t = declare(body, "t", f(0.0));
        LocalVar left = declare(body, "left", i(march.steps()));
        LocalVar p = declare(body, "p", ray.eye());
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
        one.add(set(proved, mul(x(read(there)), march.taken(y(read(there))))));
        one.add(new Statement.If(lt(read(proved), read(clear)),
                Region.of(set(clear, read(proved)), set(nearest, read(object)), set(sample, read(there))), Region.of()));
        one.add(set(k, add(read(k), i(1))));

        List<Statement> onward = List.of(
                set(t, add(read(t), read(clear))),
                new Statement.If(lt(read(t), f(far)), Region.of(), Region.of(set(left, i(0)))));
        List<Statement> each = new ArrayList<>();
        each.add(set(left, sub(read(left), i(1))));
        each.add(set(p, add(ray.eye(), scale(ray.along(), read(t)))));
        each.add(set(within, max(mul(read(t), pc.read(PIXEL)), f(march.closest()))));
        // As if something were past the far plane, which is all there is to meet in an empty world.
        each.add(set(clear, f(1e30)));
        each.add(set(sample, v4(1e30, 1, 0, 0)));
        each.add(set(k, i(0)));
        each.add(new Statement.While(lt(read(k), objects), new Region(one)));
        each.add(new Statement.If(lt(read(within), x(read(sample))), new Region(onward), Region.of(set(left, i(0)))));
        body.add(new Statement.While(lt(i(0), read(left)), new Region(each)));

        LocalVar seen = declare(body, "seen", v4(0, 0, 0, 0));
        body.add(new Statement.If(lt(read(t), f(far)),
                Region.of(
                        set(seen, Seen.of(read(nearest), read(t),
                                new Expr.Call(world.normalAt(), List.of(read(nearest), read(p), read(within))))),
                        lens.clipDepth().write(read(t), ray.cosForward())),
                Region.of(lens.clipDepth().missedUnseen())));
        return module(world, body, read(seen));
    }

    /** Lights what is seen, and shows the sky where nothing is: linear, and as bright as it is. Reads what is seen. */
    static CoreModule light(WorldComposition.Functions world, Lens lens, March march) {
        PushConstants pc = block();
        List<Statement> body = new ArrayList<>();
        Ray ray = ray(body, pc, lens);
        Expr environment = let(body, "environment", toInt(pc.read(ENVIRONMENT)));
        Expr seen = let(body, "seen", picture("seen", 0, ray));
        Expr object = let(body, "object", Seen.object(seen));
        LocalVar colour = declare(body, "colour", v3(0, 0, 0));
        LocalVar p = new LocalVar("p", V3);
        LocalVar within = new LocalVar("within", F32);
        LocalVar sample = new LocalVar("sample", V4);
        body.add(new Statement.If(lt(i(0), object),
                Region.of(
                        new Statement.DeclareVar(p, add(ray.eye(), scale(ray.along(), Seen.along(seen)))),
                        new Statement.DeclareVar(within, max(mul(Seen.along(seen), pc.read(PIXEL)), f(march.closest()))),
                        // Asked again, once: what it is beneath its shell, for its materials.
                        new Statement.DeclareVar(sample, new Expr.Call(world.fieldAt(), List.of(object, read(p)))),
                        set(colour, new Expr.Call(world.shade(), List.of(object, read(p), Seen.normal(seen),
                                neg(ray.along()), read(sample), environment, read(within))))),
                Region.of(set(colour, new Expr.Call(world.skyAt(), List.of(environment, ray.along(), f(0.0)))))));
        Expr lit = min(read(colour), v3(BRIGHTEST, BRIGHTEST, BRIGHTEST));
        return module(world, body, v4(x(lit), y(lit), z(lit), f(1.0)));
    }

    /** How far there is air along a pixel's ray: to what is seen there, or all the way. */
    private static Expr air(List<Statement> body, Expr seen, Lens lens) {
        LocalVar far = declare(body, "far", f(lens.clipDepth().far()));
        body.add(new Statement.If(lt(i(0), Seen.object(seen)), Region.of(set(far, Seen.along(seen))), Region.of()));
        return read(far);
    }

    /** Puts the air between the eye and what is lit. Reads what is seen, then the light. */
    static CoreModule air(WorldComposition.Functions world, Lens lens) {
        PushConstants pc = block();
        List<Statement> body = new ArrayList<>();
        Ray ray = ray(body, pc, lens);
        Expr seen = let(body, "seen", picture("seen", 0, ray));
        Expr colour = let(body, "colour", new Expr.Call(world.air(), List.of(xyz(picture("light", 1, ray)), ray.along(),
                air(body, seen, lens), toInt(pc.read(ENVIRONMENT)))));
        return module(world, body, v4(x(colour), y(colour), z(colour), f(1.0)));
    }

    /**
     * Shows it: the world's composites of the display, then sRGB, as every target of the stack takes colour, and the depth of
     * what is seen in the lens's convention, for whatever else is drawn there. Reads what is seen, then the light.
     */
    static CoreModule display(WorldComposition.Functions world, Lens lens) {
        PushConstants pc = block();
        List<Statement> body = new ArrayList<>();
        Ray ray = ray(body, pc, lens);
        Expr seen = let(body, "seen", picture("seen", 0, ray));
        Expr colour = let(body, "colour", new Expr.Call(world.display(), List.of(xyz(picture("light", 1, ray)), ray.along(),
                air(body, seen, lens), toInt(pc.read(ENVIRONMENT)))));
        body.add(new Statement.If(lt(i(0), Seen.object(seen)),
                Region.of(lens.clipDepth().write(Seen.along(seen), ray.cosForward())),
                Region.of(lens.clipDepth().missed())));
        return module(world, body, v4(encoded(x(colour)), encoded(y(colour)), encoded(z(colour)), f(1.0)));
    }

    /** A fragment stage that does {@code body} and writes {@code out}, a {@code vec4}, to its one colour. */
    static CoreModule module(WorldComposition.Functions world, List<Statement> body, Expr out) {
        body.add(new Statement.InterfaceWrite(InterfaceVar.output("fragColor", 0, V4), out));
        body.add(new Statement.ReturnVoid());
        CoreModule module = new CoreModule();
        world.all().forEach(module::addFunction);
        Seen.functions().forEach(module::addFunction);
        Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), new Region(body));
        return module.addEntryPoint(EntryPoint.of(main, ShaderStage.FRAGMENT));
    }

    /** Linear light as sRGB holds it. */
    static Expr encoded(Expr linear) {
        Expr c = clamp(linear, f(0.0), f(1.0));
        Expr curved = sub(mul(f(1.055), Expr.MathCall.pow(max(c, f(1e-6)), f(1 / 2.4))), f(0.055));
        return mix(mul(c, f(12.92)), curved, step(f(0.0031308), c));
    }

    static LocalVar declare(List<Statement> body, String name, Expr value) {
        LocalVar v = new LocalVar(name, value.type());
        body.add(new Statement.DeclareVar(v, value));
        return v;
    }

    static Expr let(List<Statement> body, String name, Expr value) {
        return read(declare(body, name, value));
    }

    static Expr read(LocalVar v) {
        return new Expr.Read(v);
    }

    static Statement set(LocalVar v, Expr value) {
        return new Statement.Assign(v, value);
    }
}
