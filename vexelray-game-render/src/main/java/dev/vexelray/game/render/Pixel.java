package dev.vexelray.game.render;

import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.PushConstants;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.vexelray.game.render.pipeline.Picture;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.shadelets.Question;
import dev.vexelray.game.shadelets.Seen;
import dev.vexelray.game.shadelets.Space;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.shader.Lens;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static dev.vexelray.ir.Ir.V4;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.div;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.lt;
import static dev.vexelray.ir.Ir.max;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.neg;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v2;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/**
 * One pixel of a {@link WorldStage}, as its code is made: where it is, what is in the pictures there, and the world, all as shader
 * expressions. What it works out goes in a function in the shader language ({@link #call}); only what a function cannot do, reading a
 * picture, is done here.
 *
 * <p>A stage at another size than the frame's looks through one of the frame's pixels, its middle, so what it finds in
 * {@link WorldPipeline#SEEN} is on the ray it has.
 */
public final class Pixel {

    private final WorldStage stage;
    private final WorldComposition.Functions world;
    private final Lens lens;
    private final March march;
    private final PushConstants pc = WorldCode.block();
    private final List<Statement> body = new ArrayList<>();
    private final Set<Function> more = new LinkedHashSet<>();
    private final Space space;
    private final Expr frame;
    private final WorldCode.Ray ray;

    private Pixel(WorldStage stage, WorldComposition.Functions world, Lens lens, March march) {
        this.stage = stage;
        this.world = world;
        this.lens = lens;
        this.march = march;
        this.space = world.space(Seen.functions().stream().filter(f -> f.name().equals("objectOf") || f.name().equals("normalOf"))
                .toList());
        this.frame = WorldCode.let(body, "frame", Nearby.call("frameOf", pc.read(WorldCode.PIXEL), f(lens.focalLength()),
                pc.read(WorldCode.ASPECT)));
        this.ray = WorldCode.ray(body, pc, lens, WorldCode.let(body, "at", Nearby.call("throughOf", WorldCode.uv(), frame)));
    }

    /** The whole stage. */
    static CoreModule module(WorldStage stage, WorldComposition.Functions world, Lens lens, March march) {
        Pixel pixel = new Pixel(stage, world, lens, march);
        Expr colour = pixel.let("colour", stage.code().colour(pixel));
        if (!colour.type().equals(V4)) {
            throw new IllegalArgumentException("the stage '" + stage.name() + "' writes a vec4, not " + colour.type());
        }
        if (stage.writes().isEmpty()) {
            pixel.body.add(pixel.stage.reads().stream().anyMatch(r -> r.picture().equals(WorldPipeline.SEEN))
                    ? new Statement.If(lt(i(0), Seen.object(pixel.seen())),
                            Region.of(lens.clipDepth().write(Seen.along(pixel.seen()), pixel.ray.cosForward())),
                            Region.of(lens.clipDepth().missed()))
                    : lens.clipDepth().missed());
            colour = v4(WorldCode.encoded(x(colour)), WorldCode.encoded(y(colour)), WorldCode.encoded(z(colour)), f(1.0));
        }
        Set<Function> more = new LinkedHashSet<>(Nearby.functions());
        more.addAll(pixel.more);
        more.addAll(pixel.space.functions());
        return WorldCode.module(world, more, pixel.body, colour);
    }

    /** Where in the picture it is, 0 to 1 from the top left ({@code vec2}). */
    public Expr at() {
        return ray.at();
    }

    /** Some of the frame's pixels to the right of it and down. */
    public Expr beside(double right, double down) {
        return v2(add(x(ray.at()), div(f(right), x(frame))), add(y(ray.at()), div(f(down), y(frame))));
    }

    /** What a picture has there. */
    public Expr picture(Picture picture) {
        return picture(picture, ray.at());
    }

    /** What a picture has elsewhere: at {@code at}, 0 to 1 from the top left. Past its edge is its edge. */
    public Expr picture(Picture picture, Expr at) {
        List<Read> reads = stage.reads();
        for (int k = 0; k < reads.size(); k++) {
            if (reads.get(k).picture().equals(picture)) {
                return WorldCode.texel(picture.name(), k, at);
            }
        }
        throw new IllegalArgumentException("the stage '" + stage.name() + "' does not say it reads " + picture);
    }

    /** What is seen there, as {@link Seen} takes it apart. */
    public Expr seen() {
        return picture(WorldPipeline.SEEN);
    }

    /** Where the eye is ({@code vec3}). */
    public Expr eye() {
        return ray.eye();
    }

    /** The unit direction the pixel looks in ({@code vec3}). */
    public Expr along() {
        return ray.along();
    }

    /** What a function of the world calls it by (an int). */
    public Expr environment() {
        return toInt(pc.read(WorldCode.ENVIRONMENT));
    }

    /** The world's own functions, for {@link #call(Function, Expr...)}. */
    public WorldComposition.Functions world() {
        return world;
    }

    /**
     * The answer to what the surface seen there asks of the world, by whoever the environment names: what
     * {@link WorldPipeline#answer} of it holds. Where nothing is seen it is 0.
     */
    public Expr answer(Question question) {
        Expr seen = let("seen", seen());
        Expr object = let("object", Seen.object(seen));
        Expr p = let("p", add(ray.eye(), scale(ray.along(), Seen.along(seen))));
        var answer = WorldCode.declare(body, "answer", v4(0, 0, 0, 0));
        body.add(new Statement.If(lt(i(0), object), Region.of(WorldCode.set(answer, call(world.asked().get(question), object, p,
                Seen.normal(seen), neg(ray.along()), call(world.fieldAt(), object, p), environment(), within(seen)))), Region.of()));
        return WorldCode.read(answer);
    }

    /** How wide the pixel is where that is seen. */
    public Expr within(Expr seen) {
        return max(mul(Seen.along(seen), pc.read(WorldCode.PIXEL)), f(march.closest()));
    }

    /**
     * {@code function} of the resource {@code file} beside {@code owner}, of {@code arguments}. It may declare {@code extern}
     * whatever {@link Space} lists, and {@code objectOf(seen: vec4) -> i32} and {@code normalOf(seen: vec4) -> vec3}.
     */
    public Expr call(Class<?> owner, String file, String function, Expr... arguments) {
        return space.call(owner, file, function, arguments);
    }

    /** A function built elsewhere, such as one of the {@link #world}'s. Whatever it calls is the world's too. */
    public Expr call(Function function, Expr... arguments) {
        more.add(function);
        return new Expr.Call(function, List.of(arguments));
    }

    /** A value worked out once, however often it is used. */
    public Expr let(String name, Expr value) {
        return WorldCode.let(body, name, value);
    }

    /** Leaves the pixel as it was where {@code when} is so: for a stage that draws over a picture in places. */
    public void leave(Expr when) {
        body.add(new Statement.If(when, Region.of(new Statement.Discard()), Region.of()));
    }
}
