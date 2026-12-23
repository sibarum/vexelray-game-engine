package dev.vexelray.game.render;

import dev.supirvast.vastir.core.BinaryOp;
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
import dev.supirvast.vastir.lower.CoreToSpirv;
import dev.supirvast.vastir.type.Type;
import dev.supirvast.vulkan.Vk;
import dev.supirvast.vulkan.VulkanDevice;
import dev.vexelray.engine.FrameContext;
import dev.vexelray.engine.RenderTechnique;
import dev.vexelray.engine.TechniqueContext;
import dev.vexelray.engine.vulkan.VulkanTechniqueContext;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.shader.Lens;
import dev.vexelray.vulkan.present.DrawCommands;
import dev.vexelray.vulkan.present.GraphicsPipeline;
import dev.vexelray.vulkan.present.StorageBuffer;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static dev.vexelray.game.render.WorldCode.ASPECT;
import static dev.vexelray.game.render.WorldCode.CAMERA;
import static dev.vexelray.game.render.WorldCode.ENVIRONMENT;
import static dev.vexelray.game.render.WorldCode.OBJECTS;
import static dev.vexelray.game.render.WorldCode.OBJECTS_AT;
import static dev.vexelray.game.render.WorldCode.PIXEL;
import static dev.vexelray.game.render.WorldCode.TABLES;
import static dev.vexelray.game.render.WorldCode.declare;
import static dev.vexelray.game.render.WorldCode.encoded;
import static dev.vexelray.game.render.WorldCode.let;
import static dev.vexelray.game.render.WorldCode.read;
import static dev.vexelray.game.render.WorldCode.set;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static dev.vexelray.ir.Ir.V2;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.V4;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.div;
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
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/**
 * A world drawn by one shader that marches it, lights it and shows it, as the engine did before it had passes: what the
 * standard pipeline's picture is held to.
 */
final class InOneShader implements RenderTechnique {

    private static final int PUSH_BYTES = WorldCode.PUSH_FLOATS * Float.BYTES;

    private final CoreModule code;
    private final Lens lens;
    private final WorldTables tables;
    private final Camera.Numbers camera;
    private final float[] push = new float[WorldCode.PUSH_FLOATS];
    private GraphicsPipeline pipeline;
    private StorageBuffer buffer;
    private DrawCommands commands;
    private MemorySegment pushed;

    InOneShader(WorldComposition composition, Lens lens, March march, WorldTables tables, Camera.Numbers camera) {
        this.code = code(composition, lens, march);
        this.lens = lens;
        this.tables = tables;
        this.camera = camera;
        push[ENVIRONMENT] = tables.environment();
        push[OBJECTS_AT] = tables.objectsAt();
        push[OBJECTS] = tables.objects();
    }

    @Override
    public void realize(TechniqueContext ctx) {
        VulkanDevice device = ((VulkanTechniqueContext) ctx).device();
        float[] floats = tables.floats();
        buffer = new StorageBuffer(device, floats.length, TABLES.binding());
        buffer.update(floats, floats.length);
        pipeline = new GraphicsPipeline(device, ctx.renderPass(), ctx.width(), ctx.height(),
                new CoreToSpirv().lower(new ScreenVertex().module()).toByteArray(), "main",
                new CoreToSpirv().lower(code).toByteArray(), "main",
                new GraphicsPipeline.Config(0, List.of(), new long[] {buffer.descriptorSetLayout()}, false,
                        Vk.SHADER_STAGE_FRAGMENT_BIT, PUSH_BYTES, true)
                        .withDepth(GraphicsPipeline.Config.Depth.TEST_AND_WRITE));
        commands = new DrawCommands(device);
        pushed = commands.allocatePushConstants(PUSH_BYTES);
    }

    @Override
    public void record(FrameContext frame) {
        MemorySegment cmd = frame.commandBuffer();
        Camera.read(camera, push);
        push[ASPECT] = frame.width() / (float) frame.height();
        push[PIXEL] = (float) (1 / (frame.height() * lens.focalLength()));
        commands.bindPipeline(cmd, pipeline);
        commands.bindDescriptorSet(cmd, pipeline, 0, buffer.descriptorSet());
        MemorySegment.copy(push, 0, pushed, JAVA_FLOAT, 0, push.length);
        commands.pushFragment(cmd, pipeline, pushed, PUSH_BYTES);
        commands.draw(cmd, 3);
    }

    @Override
    public void close() {
        pipeline.close();
        buffer.close();
        commands.close();
    }

    static CoreModule code(WorldComposition composition, Lens lens, March march) {
        WorldComposition.Functions world = composition.functions(TABLES);
        PushConstants pc = WorldCode.block();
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
        one.add(set(proved, mul(x(read(there)), march.taken(y(read(there))))));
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
                                neg(along), read(sample), environment, read(within)))),
                        set(colour, new Expr.Call(world.air(), List.of(read(colour), along, read(t), environment))),
                        set(colour, new Expr.Call(world.display(), List.of(read(colour), along, read(t), environment))),
                        lens.clipDepth().write(read(t), cosForward)),
                Region.of(
                        set(colour, new Expr.Call(world.air(), List.of(
                                new Expr.Call(world.skyAt(), List.of(environment, along, f(0.0))), along, f(far), environment))),
                        set(colour, new Expr.Call(world.display(), List.of(read(colour), along, f(far), environment))),
                        lens.clipDepth().missed())));
        body.add(new Statement.InterfaceWrite(fragColor, v4(encoded(x(read(colour))), encoded(y(read(colour))),
                encoded(z(read(colour))), f(1.0))));
        body.add(new Statement.ReturnVoid());

        CoreModule module = new CoreModule();
        world.all().forEach(module::addFunction);
        Function main = new Function("main", new Type.FunctionType(Type.VOID, List.of()), new Region(body));
        return module.addEntryPoint(EntryPoint.of(main, ShaderStage.FRAGMENT));
    }
}
