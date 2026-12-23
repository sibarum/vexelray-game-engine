package dev.vexelray.game.shadelets;

import dev.supirvast.lang.Lang;
import dev.supirvast.lang.Unit;
import dev.supirvast.vastir.core.BinaryOp;
import dev.supirvast.vastir.core.Buffer;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.supirvast.vastir.type.Type;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.ir.Ir;
import dev.vexelray.shader.Bindings;
import dev.vexelray.shader.ShadingPoint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;

import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.I32;
import static dev.vexelray.ir.Ir.V2;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.V4;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.div;
import static dev.vexelray.ir.Ir.dot;
import static dev.vexelray.ir.Ir.eq;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.length;
import static dev.vexelray.ir.Ir.lt;
import static dev.vexelray.ir.Ir.max;
import static dev.vexelray.ir.Ir.min;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v2;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.w;
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.xyz;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/**
 * The shadelets one world shader is built from, and the functions that run them for an object: the canvas's
 * {@link dev.vexelray.canvas.shadelet.Composition}, in three dimensions.
 *
 * <h2>The tables</h2>
 *
 * Everything a look, an environment and an object say is in one float buffer. Indices in it are whole numbers held as
 * floats, exact to 2^24.
 *
 * <pre>
 * object record at O:  [ look L | position x, y, z | scale | shell S, or -1 | per-instance floats ... ]
 * look at L:           [ source id, shared offset, instance offset,
 *                        modifier count, (id, shared offset, instance offset) per modifier,
 *                        material count, (id, shared offset, instance offset) per material,
 *                        cut count,      (id, shared offset, instance offset) per material of a cut face ]
 * shell at S:          [ plane count, radius of the ball around it, (normal x, y, z, distance) per plane ]
 * environment at E:    [ sky id, or -1 | shared offset,
 *                        mirrors: steps | reach | trust | where the list of objects is | how many,
 *                        shadows: steps | reach | trust,
 *                        openness: cones | reach | rest,
 *                        light count,     (id, shared offset) per light,
 *                        composite count, (id, shared offset) per composite ]
 * </pre>
 *
 * A shared offset is absolute in the buffer; an instance offset is relative to the object's record. {@link WorldTable}
 * writes them.
 *
 * <h2>The code</h2>
 *
 * {@link #functions} yields pure functions, which a marcher, a mesh's fragment stage and a compute kernel call
 * alike. Each finds a shadelet by an if-chain on its id, so a shadelet's code is in the shader once however many looks
 * use it, and a new object, look or parameter is a table write.
 */
public final class WorldComposition {

    /** Where the tables are for a drawing host: the set and binding the canvas has them at. */
    public static final Buffer TABLES = new Buffer("worldTables", 2, 0, F32);

    /** A distance to a shell that is not there: below any other. */
    public static final double UNCUT = -1e30;

    /** Floats of an object's record before its per-instance values: its look, position, scale and shell. */
    public static final int RECORD_HEADER = 6;

    /** Floats of a shell before its planes. */
    public static final int SHELL_HEADER = 2;

    /** In a record, the shell of an object that has none. */
    public static final int NO_SHELL = -1;

    /** In an environment, the sky of one that has none. */
    public static final int NO_SKY = -1;

    /** Where in an environment its lights are. */
    static final int LIGHTS = 13;

    /** Where in an environment its {@link Mirrors} are, and in them the list of what they see: where it is, and how many. */
    private static final int MIRRORS = 2;
    static final int SEEN_AT = MIRRORS + 3;

    /** Where in an environment its {@link Shadows} are, and its {@link Openness}. */
    private static final int SHADOWS = 7;
    private static final int OPENNESS = 10;

    private final List<WorldShadelet.Source> sources = new ArrayList<>();
    private final List<WorldShadelet.Modifier> modifiers = new ArrayList<>();
    private final List<WorldShadelet.Material> materials = new ArrayList<>();
    private final List<WorldShadelet.Sky> skies = new ArrayList<>();
    private final List<WorldShadelet.Light> lights = new ArrayList<>();
    private final List<WorldShadelet.Composite> composites = new ArrayList<>();
    private final List<WorldShadelet> all;
    private final List<Function> helpers;

    private WorldComposition(List<? extends WorldShadelet> shadelets) {
        all = List.copyOf(shadelets);
        Map<String, WorldShadelet> names = new LinkedHashMap<>();
        Map<String, Function> functions = new LinkedHashMap<>();
        for (Function f : Lighting.functions()) {
            functions.put(f.name(), f);
        }
        for (WorldShadelet shadelet : all) {
            String name = shadelet.name();
            if (name == null || name.isEmpty() || name.chars().anyMatch(Character::isWhitespace)) {
                throw new IllegalArgumentException("a shadelet's name is one word, not '" + name + "'");
            }
            if (names.putIfAbsent(name, shadelet) != null) {
                throw new IllegalArgumentException("two shadelets are named '" + name + "'");
            }
            for (Function helper : shadelet.helpers()) {
                Function known = functions.putIfAbsent(helper.name(), helper);
                if (known != null && known != helper) {
                    throw new IllegalArgumentException("two helper functions are named '" + helper.name()
                            + "', the second from '" + name + "': a shared helper is one object");
                }
            }
            switch (shadelet) {
                case WorldShadelet.Source s -> sources.add(s);
                case WorldShadelet.Modifier m -> modifiers.add(m);
                case WorldShadelet.Material m -> materials.add(m);
                case WorldShadelet.Sky s -> {
                    if (s.style().instanceFloats() > 0) {
                        throw perInstance(s);
                    }
                    skies.add(s);
                }
                case WorldShadelet.Light l -> {
                    if (l.style().instanceFloats() > 0) {
                        throw perInstance(l);
                    }
                    lights.add(l);
                }
                case WorldShadelet.Composite c -> {
                    if (c.style().instanceFloats() > 0) {
                        throw perInstance(c);
                    }
                    composites.add(c);
                }
            }
        }
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("a world with no source has no shapes");
        }
        helpers = List.copyOf(functions.values());
    }

    private static IllegalArgumentException perInstance(WorldShadelet shadelet) {
        return new IllegalArgumentException("'" + shadelet.name() + "' has per-instance fields, but a sky, a "
                + "light or a composite is the world's, not an object's");
    }

    /** The shadelets, each in its role, in the order given; names unique across all of them. */
    public static WorldComposition of(List<? extends WorldShadelet> shadelets) {
        return new WorldComposition(shadelets);
    }

    /** This composition's shadelets, then {@code more}: how a game adds its own to {@link CoreWorld#ALL}. */
    public WorldComposition with(List<? extends WorldShadelet> more) {
        List<WorldShadelet> both = new ArrayList<>(all);
        both.addAll(more);
        return new WorldComposition(both);
    }

    /** What was composed: each shadelet's name, role, id and layout. */
    public WorldManifest manifest() {
        List<WorldManifest.Entry> entries = new ArrayList<>();
        entries(entries, sources, WorldManifest.Role.SOURCE);
        entries(entries, modifiers, WorldManifest.Role.MODIFIER);
        entries(entries, materials, WorldManifest.Role.MATERIAL);
        entries(entries, skies, WorldManifest.Role.SKY);
        entries(entries, lights, WorldManifest.Role.LIGHT);
        for (int k = 0; k < composites.size(); k++) {
            WorldShadelet.Composite c = composites.get(k);
            entries.add(new WorldManifest.Entry(c.name(), c.where() == WorldShadelet.Where.AIR ? WorldManifest.Role.AIR
                    : WorldManifest.Role.DISPLAY, k, c.style()));
        }
        return new WorldManifest(entries);
    }

    private static void entries(List<WorldManifest.Entry> out, List<? extends WorldShadelet> role,
                                WorldManifest.Role as) {
        for (int k = 0; k < role.size(); k++) {
            out.add(new WorldManifest.Entry(role.get(k).name(), as, k, role.get(k).style()));
        }
    }

    /**
     * The world's functions, over one buffer of tables.
     *
     * @param distanceAt {@code vec4 distanceAt(int object, vec3 p)}: {@code (distance, step, trapA, trapB)} of one
     *                   object at a point in the world, cut to its shell. A march advances by {@code distance * step}
     * @param fieldAt    the same, of the object as it is before its shell cuts it
     * @param shellAt    {@code float shellAt(int object, vec3 p)}: how far outside the object's shell a point is, by the
     *                   plane it is farthest over, below 0 inside; {@link #UNCUT} where it has no shell
     * @param normalAt   {@code vec3 normalAt(int object, vec3 p, float eps)}: the unit normal there, from the distance
     *                   at four points {@code eps} away on each axis; 0 where the distance has no slope
     * @param fieldNormalAt the same, before the shell
     * @param shade      {@code vec3 shade(int object, vec3 p, vec3 normal, vec3 view, vec4 sample, int environment, float eps)}:
     *                   the linear light an object's surface sends along {@code view}, the unit direction to the eye.
     *                   {@code eps} is how wide a pixel is there, which relief is as fine as
     *                   The sample may be {@code distanceAt}'s or {@code fieldAt}'s there. Where the shell is as near the
     *                   surface as what it cuts, or nearer, the look's {@link WorldLook#cut} materials are used. What a smooth surface
     *                  mirrors is marched to from here, as the environment's {@link Mirrors} say, and so is what
     *                   keeps its lights and its sky away, as its {@link Shadows} and {@link Openness} do
     * @param skyAt      {@code vec3 skyAt(int environment, vec3 direction, float roughness)}: the linear light of the sky along
     *                   a unit direction, as a mirror of that roughness finds it; 0 is the sky itself. Black without one
     * @param air        {@code vec3 airOver(vec3 colour, vec3 direction, float distance, int environment)}: the light that is
     *                   left of a colour once it has come along a ray to the eye
     * @param display    {@code vec3 displayed(vec3 colour, vec3 direction, float distance, int environment)}: what is shown of
     *                   the light that reached the eye, linear
     * @param all        every function to add to a module, helpers first
     */
    public record Functions(Function distanceAt, Function fieldAt, Function shellAt, Function normalAt,
                            Function fieldNormalAt, Function shade, Function skyAt, Function air, Function display,
                            List<Function> all) {
    }

    /** The functions reading {@link #TABLES}. */
    public Functions functions() {
        return functions(TABLES);
    }

    /** The functions reading {@code tables}: a kernel's own buffer, whose set is 0. */
    public Functions functions(Buffer tables) {
        Function fieldAt = fieldAt(tables);
        Function shellAt = shellAt(tables);
        Function distanceAt = distanceAt(fieldAt, shellAt);
        Function normalAt = normalAt("normalAt", distanceAt);
        Function fieldNormalAt = normalAt("fieldNormalAt", fieldAt);
        Function leaningAt = leaningAt(tables, fieldAt);
        Function skyAt = sky(tables, "skyAt", List.of(I32, V3, F32),
                (sky, style) -> sky.along(new Expr.Param(1, V3), new Expr.Param(2, F32), style));
        Function skyOver = sky(tables, "skyOverIt", List.of(I32, V3), (sky, style) -> sky.over(new Expr.Param(1, V3), style));
        Function surfaceAt = surfaceAt(tables, shellAt, leaningAt);
        Function table = tableAt(tables);
        Function beyondAt = beyondAt(tables);
        Unit mirror = Lang.load(WorldComposition.class, "mirror.svl", table, shellAt, beyondAt, distanceAt);
        Unit shadow = Lang.load(WorldComposition.class, "shadow.svl", table, shellAt, distanceAt, skyAt);
        Function lightOn = lightOn(tables, shadow);
        Function aroundAt = aroundAt(shadow, skyOver);
        Function mirroredAt = mirroredAt(mirror, shadow, normalAt, surfaceAt, aroundAt, lightOn, skyAt);
        Function shade = shade(mirror, surfaceAt, aroundAt, lightOn, mirroredAt);
        Function air = composite(tables, "airOver", WorldShadelet.Where.AIR);
        Function display = composite(tables, "displayed", WorldShadelet.Where.DISPLAY);
        Set<Function> list = new LinkedHashSet<>(helpers);
        list.addAll(List.of(fieldAt, shellAt, distanceAt, normalAt, fieldNormalAt, leaningAt, skyAt, skyOver));
        list.addAll(mirror.functions());
        list.addAll(shadow.functions());
        list.addAll(List.of(surfaceAt, aroundAt, lightOn, mirroredAt, shade, air, display));
        return new Functions(distanceAt, fieldAt, shellAt, normalAt, fieldNormalAt, shade, skyAt, air, display,
                List.copyOf(list));
    }

    /**
     * The object in its shell: what is in both. Outside, the larger of two distances neither of which passes its own
     * solid passes neither's; inside, no more is proved than the nearer surface allows.
     */
    private static Function distanceAt(Function fieldAt, Function shellAt) {
        List<Expr> asked = List.of(new Expr.Param(0, I32), new Expr.Param(1, V3));
        LocalVar field = new LocalVar("field", V4);
        LocalVar shell = new LocalVar("shell", F32);
        Expr d = new Expr.Read(field);
        Expr s = new Expr.Read(shell);
        Expr inside = min(f(1.0), div(mul(x(d), y(d)), min(s, f(-1e-20))));
        return new Function("distanceAt", new Type.FunctionType(V4, List.of(I32, V3)), Region.of(
                new Statement.DeclareVar(field, new Expr.Call(fieldAt, asked)),
                new Statement.DeclareVar(shell, new Expr.Call(shellAt, asked)),
                new Statement.If(lt(x(d), s), Region.of(
                        new Statement.If(lt(s, f(0.0)),
                                Region.of(new Statement.Assign(field, v4(s, inside, z(d), w(d)))),
                                Region.of(new Statement.Assign(field, v4(s, f(1.0), z(d), w(d)))))), Region.of()),
                new Statement.Return(d)));
    }

    private static Function shellAt(Buffer tables) {
        Expr object = new Expr.Param(0, I32);
        LocalVar shell = new LocalVar("shell", I32);
        LocalVar size = new LocalVar("size", F32);
        LocalVar local = new LocalVar("local", V3);
        LocalVar left = new LocalVar("left", I32);
        LocalVar plane = new LocalVar("plane", I32);
        LocalVar most = new LocalVar("most", F32);
        Expr at = new Expr.Read(plane);
        Expr over = sub(dot(v3(load(tables, at), load(tables, add(at, i(1))), load(tables, add(at, i(2)))),
                new Expr.Read(local)), load(tables, add(at, i(3))));
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(shell, index(tables, add(object, i(5)))));
        body.add(new Statement.If(lt(new Expr.Read(shell), i(0)), Region.of(new Statement.Return(f(UNCUT))), Region.of()));
        body.add(new Statement.DeclareVar(size, load(tables, add(object, i(4)))));
        body.add(new Statement.DeclareVar(local, toLocal(tables, object, new Expr.Param(1, V3), new Expr.Read(size))));
        body.add(new Statement.DeclareVar(left, index(tables, new Expr.Read(shell))));
        body.add(new Statement.DeclareVar(plane, add(new Expr.Read(shell), i(SHELL_HEADER))));
        body.add(new Statement.DeclareVar(most, f(UNCUT)));
        body.add(new Statement.While(lt(i(0), new Expr.Read(left)), Region.of(
                new Statement.Assign(most, max(new Expr.Read(most), over)),
                new Statement.Assign(plane, add(at, i(4))),
                new Statement.Assign(left, sub(new Expr.Read(left), i(1))))));
        body.add(new Statement.Return(mul(new Expr.Read(most), new Expr.Read(size))));
        return new Function("shellAt", new Type.FunctionType(F32, List.of(I32, V3)), new Region(body));
    }

    /** {@code float beyondAt(int object, vec3 p)}: no more than {@code shellAt} where that is above 0, for far less. */
    private static Function beyondAt(Buffer tables) {
        Expr object = new Expr.Param(0, I32);
        LocalVar shell = new LocalVar("shell", I32);
        Expr size = load(tables, add(object, i(4)));
        Expr position = v3(load(tables, add(object, i(1))), load(tables, add(object, i(2))), load(tables, add(object, i(3))));
        return new Function("beyondAt", new Type.FunctionType(F32, List.of(I32, V3)), Region.of(
                new Statement.DeclareVar(shell, index(tables, add(object, i(5)))),
                new Statement.If(lt(new Expr.Read(shell), i(0)), Region.of(new Statement.Return(f(UNCUT))), Region.of()),
                new Statement.Return(sub(length(sub(new Expr.Param(1, V3), position)),
                        mul(load(tables, add(new Expr.Read(shell), i(1))), size)))));
    }

    private Function fieldAt(Buffer tables) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        LocalVar look = new LocalVar("look", I32);
        LocalVar size = new LocalVar("size", F32);
        LocalVar local = new LocalVar("local", V3);
        LocalVar at = new LocalVar("at", V3);
        LocalVar keep = new LocalVar("keep", F32);
        LocalVar mapped = new LocalVar("mapped", V4);
        LocalVar sample = new LocalVar("sample", V4);
        Expr readLook = new Expr.Read(look);
        Expr readLocal = new Expr.Read(local);
        Expr s = new Expr.Read(sample);

        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(look, index(tables, object)));
        body.add(new Statement.DeclareVar(size, load(tables, add(object, i(4)))));
        body.add(new Statement.DeclareVar(local, toLocal(tables, object, p, new Expr.Read(size))));
        body.add(new Statement.DeclareVar(at, readLocal));
        body.add(new Statement.DeclareVar(keep, f(1.0)));
        body.add(new Statement.DeclareVar(mapped, v4(0, 0, 0, 0)));
        Expr count = add(readLook, i(3));
        Expr entries = add(readLook, i(4));

        // Space from the outside in: the last modifier in the list is the first a point meets.
        walk(body, "domain", tables, count, entries, 3, true, entry -> {
            Map<Integer, Region> branches = new TreeMap<>();
            for (int k = 0; k < modifiers.size(); k++) {
                if (modifiers.get(k) instanceof WorldShadelet.Domain d) {
                    Expr m = new Expr.Read(mapped);
                    branches.put(k, Region.of(
                            new Statement.Assign(mapped,
                                    d.map(new Expr.Read(at), view(d.style(), tables, entry, object))),
                            new Statement.Assign(at, xyz(m)),
                            new Statement.Assign(keep, mul(new Expr.Read(keep), w(m)))));
                }
            }
            return branches;
        });

        body.add(new Statement.DeclareVar(sample, v4(0, 0, 0, 0)));
        Map<Integer, Region> shapes = new TreeMap<>();
        for (int k = 0; k < sources.size(); k++) {
            WorldShadelet.Source source = sources.get(k);
            shapes.put(k, Region.of(new Statement.Assign(sample,
                    source.sample(new Expr.Read(at), view(source.style(), tables, readLook, object)))));
        }
        LocalVar sourceId = new LocalVar("sourceId", I32);
        body.add(new Statement.DeclareVar(sourceId, index(tables, readLook)));
        body.addAll(dispatch(new Expr.Read(sourceId), shapes));
        body.add(new Statement.Assign(sample, v4(x(s), mul(y(s), new Expr.Read(keep)), z(s), w(s))));

        // Then its distance, from the inside out.
        walk(body, "reshape", tables, count, entries, 3, false, entry -> {
            Map<Integer, Region> branches = new TreeMap<>();
            for (int k = 0; k < modifiers.size(); k++) {
                if (modifiers.get(k) instanceof WorldShadelet.Reshape r) {
                    branches.put(k, Region.of(new Statement.Assign(sample,
                            r.reshape(s, readLocal, view(r.style(), tables, entry, object)))));
                }
            }
            return branches;
        });
        body.add(new Statement.Return(v4(mul(x(s), new Expr.Read(size)), y(s), z(s), w(s))));
        return new Function("fieldAt", new Type.FunctionType(V4, List.of(I32, V3)), new Region(body));
    }

    private static final double[][] CORNERS = {{1, -1, -1}, {-1, -1, 1}, {-1, 1, -1}, {1, 1, 1}};

    /** The slope over a tetrahedron: four distances where central differences take six. */
    private static Function normalAt(String name, Function distanceAt) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        Expr eps = new Expr.Param(2, F32);
        LocalVar sum = new LocalVar("slope", V3);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(sum, v3(0, 0, 0)));
        for (double[] c : CORNERS) {
            Expr corner = v3(c[0], c[1], c[2]);
            Expr there = new Expr.Call(distanceAt, List.of(object, add(p, scale(corner, eps))));
            body.add(new Statement.Assign(sum, add(new Expr.Read(sum), scale(corner, x(there)))));
        }
        Expr n = new Expr.Read(sum);
        body.add(new Statement.Return(new Expr.Binary(BinaryOp.DIV, n,
                broadcast(max(length(n), f(1e-20)), V3))));
        return new Function(name, new Type.FunctionType(V3, List.of(I32, V3, F32)), new Region(body));
    }

    /**
     * {@code vec3 leaningAt(int object, vec3 p, vec3 normal, float eps, vec4 relief)}: the normal of a surface that stands
     * as high as the traps say. Their slope is taken over a pixel, and only the part of it along the surface leans it.
     */
    private static Function leaningAt(Buffer tables, Function fieldAt) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        Expr normal = new Expr.Param(2, V3);
        Expr eps = new Expr.Param(3, F32);
        Expr relief = new Expr.Param(4, V4);
        LocalVar slope = new LocalVar("slope", V3);
        LocalVar there = new LocalVar("there", V4);
        LocalVar width = new LocalVar("width", F32);
        LocalVar steep = new LocalVar("steep", F32);
        Expr g = new Expr.Read(slope);
        Expr t = new Expr.Read(there);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(slope, v3(0, 0, 0)));
        body.add(new Statement.DeclareVar(there, v4(0, 0, 0, 0)));
        for (double[] c : CORNERS) {
            Expr corner = v3(c[0], c[1], c[2]);
            body.add(new Statement.Assign(there, new Expr.Call(fieldAt, List.of(object, add(p, scale(corner, eps))))));
            body.add(new Statement.Assign(slope, add(g,
                    scale(corner, add(mul(x(relief), z(t)), mul(y(relief), w(t)))))));
        }
        // In the object's units, height and width alike.
        body.add(new Statement.DeclareVar(width, div(eps, load(tables, add(object, i(4))))));
        Expr wide = div(new Expr.Read(width), w(relief));
        body.add(new Statement.Assign(slope, scale(sub(g, scale(normal, dot(g, normal))),
                div(f(0.25), mul(new Expr.Read(width), add(f(1.0), mul(wide, wide)))))));
        body.add(new Statement.DeclareVar(steep, add(f(1.0), div(length(g), z(relief)))));
        body.add(new Statement.Return(Expr.MathCall.normalize(sub(normal, scale(g, div(f(1.0), new Expr.Read(steep)))))));
        return new Function("leaningAt", new Type.FunctionType(V3, List.of(I32, V3, V3, F32, V4)), new Region(body));
    }

    private static Function tableAt(Buffer tables) {
        return new Function("table", new Type.FunctionType(F32, List.of(I32)),
                Region.of(new Statement.Return(load(tables, new Expr.Param(0, I32)))));
    }

    /**
     * {@code Surface surfaceAt(int object, vec3 p, vec3 normal, vec3 view, vec4 sample, float eps)}: what an object's materials
     * make of it there, as {@code light.svl} has a surface.
     */
    private Function surfaceAt(Buffer tables, Function shellAt, Function leaningAt) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        Expr normal = new Expr.Param(2, V3);
        Expr view = new Expr.Param(3, V3);
        Expr sample = new Expr.Param(4, V4);
        Expr eps = new Expr.Param(5, F32);

        LocalVar look = new LocalVar("look", I32);
        LocalVar local = new LocalVar("local", V3);
        LocalVar materialsAt = new LocalVar("materialsAt", I32);
        var surface = new WorldShadelet.SurfaceVars(new LocalVar("albedo", V3), new LocalVar("roughness", F32),
                new LocalVar("metallic", F32), new LocalVar("emission", V3),
                new LocalVar("ior", F32), new LocalVar("coat", V2), new LocalVar("film", V2), new LocalVar("relief", V4));
        var at = new WorldShadelet.MaterialPoint(p, new Expr.Read(local), normal, view, sample);

        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(look, index(tables, object)));
        body.add(new Statement.DeclareVar(local, toLocal(tables, object, p, load(tables, add(object, i(4))))));
        body.add(new Statement.DeclareVar(surface.albedo(), v3(1, 1, 1)));
        body.add(new Statement.DeclareVar(surface.roughness(), f(1.0)));
        body.add(new Statement.DeclareVar(surface.metallic(), f(0.0)));
        body.add(new Statement.DeclareVar(surface.emission(), v3(0, 0, 0)));
        body.add(new Statement.DeclareVar(surface.ior(), f(1.5)));
        body.add(new Statement.DeclareVar(surface.coat(), v2(f(0.0), f(0.0))));
        body.add(new Statement.DeclareVar(surface.film(), v2(f(0.0), f(0.0))));
        body.add(new Statement.DeclareVar(surface.relief(), v4(0, 0, 0, 0)));
        Expr readLook = new Expr.Read(look);
        body.add(new Statement.DeclareVar(materialsAt,
                add(add(readLook, i(4)), mul(index(tables, add(readLook, i(3))), i(3)))));
        Expr readMaterials = new Expr.Read(materialsAt);
        body.add(new Statement.If(lt(new Expr.Call(shellAt, List.of(object, p)), x(sample)), Region.of(),
                Region.of(new Statement.Assign(materialsAt,
                        add(add(readMaterials, i(1)), mul(index(tables, readMaterials), i(3)))))));
        walk(body, "material", tables, readMaterials, add(readMaterials, i(1)), 3, false,
                entry -> {
                    Map<Integer, Region> branches = new TreeMap<>();
                    for (int k = 0; k < materials.size(); k++) {
                        WorldShadelet.Material m = materials.get(k);
                        branches.put(k, m.apply(at, view(m.style(), tables, entry, object), surface));
                    }
                    return branches;
                });

        LocalVar leaning = new LocalVar("leaning", V3);
        body.add(new Statement.DeclareVar(leaning, normal));
        // What has no relief, nearly everything, pays nothing for it.
        body.add(new Statement.If(lt(f(0.0), z(new Expr.Read(surface.relief()))),
                Region.of(new Statement.Assign(leaning, new Expr.Call(leaningAt,
                        List.of(object, p, normal, eps, new Expr.Read(surface.relief()))))),
                Region.of()));

        LocalVar straight = new LocalVar("straight", V3);
        Expr lean = new Expr.Read(leaning);
        Expr rough = new Expr.Read(surface.roughness());
        Expr coat = new Expr.Read(surface.coat());
        body.add(new Statement.DeclareVar(straight, Lighting.call("straightOn", new Expr.Read(surface.albedo()),
                new Expr.Read(surface.metallic()), new Expr.Read(surface.ior()), new Expr.Read(surface.film()),
                max(dot(lean, view), f(0.0)))));
        body.add(new Statement.Return(new Expr.Composite(Lighting.SURFACE, List.of(lean, normal, view,
                new Expr.Read(surface.albedo()), new Expr.Read(straight), rough, new Expr.Read(surface.metallic()), coat,
                new Expr.Read(surface.emission())))));
        return new Function("surfaceAt", new Type.FunctionType(Lighting.SURFACE, List.of(I32, V3, V3, V3, V4, F32)),
                new Region(body));
    }

    /**
     * {@code Around aroundAt(Surface s, vec3 p, int environment, int but, float eps, int most)}: what gets to a surface of the
     * sky, by {@code most} looks at it or fewer.
     * {@code but} is the object whose own shell it is on, or -1.
     */
    private static Function aroundAt(Unit shadow, Function skyOver) {
        Expr whole = new Expr.Param(0, Lighting.SURFACE);
        Expr environment = new Expr.Param(2, I32);
        return new Function("aroundAt", new Type.FunctionType(shadow.program().struct("Around"),
                List.of(Lighting.SURFACE, V3, I32, I32, F32, I32)), Region.of(new Statement.Return(
                new Expr.Call(shadow.function("around"), List.of(environment, add(environment, i(OPENNESS)), new Expr.Param(5, I32),
                        add(environment, i(SEEN_AT)), new Expr.Param(3, I32), new Expr.Param(1, V3),
                        Lighting.part(whole, "smooth"),
                        new Expr.Call(skyOver, List.of(environment, Lighting.part(whole, "normal"))),
                        Lighting.part(whole, "albedo"), new Expr.Param(4, F32))))));
    }

    /**
     * {@code vec3 lightOn(Surface s, vec3 p, int environment, vec3 matt, vec3 mirror, vec3 glaze, int but, float eps)}: what a
     * surface sends to the eye of all the light there is, given what it finds of the sky, what its own mirror finds and what its
     * coat does.
     */
    private Function lightOn(Buffer tables, Unit shadow) {
        Expr whole = new Expr.Param(0, Lighting.SURFACE);
        Expr environment = new Expr.Param(2, I32);
        LocalVar lit = new LocalVar("lit", V3);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(lit, add(Lighting.part(whole, "glow"), Lighting.call("litAround", whole,
                new Expr.Param(3, V3), new Expr.Param(4, V3), new Expr.Param(5, V3)))));
        ShadingPoint point = new ShadingPoint(new Expr.Param(1, V3), Lighting.part(whole, "normal"),
                Lighting.part(whole, "view"), Lighting.part(whole, "albedo"), Lighting.part(whole, "roughness"),
                Lighting.part(whole, "metallic"), ShadingPoint.NO_PAYLOAD);
        var litPoint = new WorldShadelet.LitPoint(point, whole);
        walk(body, "light", tables, add(environment, i(LIGHTS)), add(environment, i(LIGHTS + 1)), 2, false, entry -> {
            Map<Integer, Region> branches = new TreeMap<>();
            for (int k = 0; k < lights.size(); k++) {
                WorldShadelet.Light light = lights.get(k);
                List<Statement> code = new ArrayList<>();
                Bindings bindings = (name, value) -> {
                    LocalVar bound = new LocalVar(name, value.type());
                    code.add(new Statement.DeclareVar(bound, value));
                    return new Expr.Read(bound);
                };
                StyleView style = worldView(light.style(), tables, entry);
                Expr radiance = light.radiance(litPoint, style, bindings);
                WorldShadelet.Cast cast = light.cast(litPoint, style);
                if (cast == null) {
                    code.add(new Statement.Assign(lit, add(new Expr.Read(lit), radiance)));
                    branches.put(k, new Region(code));
                    continue;
                }
                LocalVar reaching = new LocalVar("reaching", F32);
                code.add(new Statement.Assign(lit, add(new Expr.Read(lit), scale(radiance, new Expr.Read(reaching)))));
                branches.put(k, Region.of(
                        new Statement.DeclareVar(reaching, new Expr.Call(shadow.function("reaching"), List.of(
                                add(environment, i(SHADOWS)), add(environment, i(SEEN_AT)), new Expr.Param(6, I32),
                                new Expr.Param(1, V3), Lighting.part(whole, "smooth"), cast.toward(), cast.distance(),
                                cast.size(), new Expr.Param(7, F32)))),
                        new Statement.If(lt(f(0.0), new Expr.Read(reaching)), new Region(code), Region.of())));
            }
            return branches;
        });
        body.add(new Statement.Return(new Expr.Read(lit)));
        return new Function("lightOn", new Type.FunctionType(V3, List.of(Lighting.SURFACE, V3, I32, V3, V3, V3, I32, F32)),
                new Region(body));
    }

    /**
     * {@code vec3 mirroredAt(int environment, vec3 p, vec3 smooth, vec3 direction, float roughness, float eps, int but, float open)}:
     * what a mirror at {@code p} finds along {@code direction}. {@code smooth} is the normal of the surface as it lies, which the
     * ray leaves, and {@code open} how much of the sky is over it, for a mirror too rough for a ray.
     * What the ray meets mirrors the sky alone: a shader cannot call itself.
     */
    private static Function mirroredAt(Unit code, Unit shadow, Function normalAt, Function surfaceAt, Function aroundAt,
                                       Function lightOn, Function skyAt) {
        Expr environment = new Expr.Param(0, I32);
        Expr smooth = new Expr.Param(2, V3);
        Expr roughness = new Expr.Param(4, F32);
        Expr eps = new Expr.Param(5, F32);
        Expr mirrors = add(environment, i(MIRRORS));
        Type.Struct hit = code.program().struct("Met");
        LocalVar light = new LocalVar("light", V3);
        LocalVar along = new LocalVar("along", V3);
        LocalVar met = new LocalVar("met", hit);
        LocalVar view = new LocalVar("view", V3);
        LocalVar there = new LocalVar("there", Lighting.SURFACE);
        LocalVar lit = new LocalVar("lit", V3);
        LocalVar but = new LocalVar("but", I32);
        LocalVar about = new LocalVar("about", shadow.program().struct("Around"));
        Expr object = Lighting.part(new Expr.Read(met), "object");
        Expr at = Lighting.part(new Expr.Read(met), "at");
        Expr within = Lighting.part(new Expr.Read(met), "within");
        Expr surface = new Expr.Read(there);
        Expr open = Lighting.part(new Expr.Read(about), "open");
        Expr veil = new Expr.Call(shadow.function("veiled"), List.of(new Expr.Read(light), new Expr.Param(7, F32)));
        Region seen = Region.of(
                new Statement.DeclareVar(view, Ir.neg(new Expr.Read(along))),
                new Statement.DeclareVar(there, new Expr.Call(surfaceAt, List.of(object, at,
                        new Expr.Call(normalAt, List.of(object, at, within)), new Expr.Read(view),
                        Lighting.part(new Expr.Read(met), "sample"), within))),
                new Statement.DeclareVar(but, new Expr.Call(code.function("leaving"), List.of(object, at, within))),
                new Statement.DeclareVar(about, new Expr.Call(aroundAt,
                        List.of(surface, at, environment, new Expr.Read(but), within, i(1)))),
                new Statement.DeclareVar(lit, new Expr.Call(lightOn, List.of(surface, at, environment,
                        Lighting.part(new Expr.Read(about), "matt"),
                        veiled(shadow, skyAt, environment, surface, "normal", roughnessOf(surface), open),
                        veiled(shadow, skyAt, environment, surface, "smooth", glazeOf(surface), open),
                        new Expr.Read(but), within))),
                new Statement.Assign(light, new Expr.Call(code.function("blurred"),
                        List.of(new Expr.Read(lit), veil, roughness))));
        Region look = Region.of(
                new Statement.DeclareVar(along, new Expr.Call(code.function("outward"), List.of(new Expr.Param(3, V3), smooth))),
                new Statement.DeclareVar(met, new Expr.Call(code.function("met"), List.of(mirrors, new Expr.Param(6, I32),
                        add(new Expr.Param(1, V3), scale(smooth, mul(eps, f(3)))), new Expr.Read(along), eps,
                        new Expr.Call(code.function("widening"), List.of(new Expr.Read(along), smooth, roughness))))),
                new Statement.If(lt(object, i(0)), Region.of(new Statement.Assign(light, new Expr.Call(
                        code.function("blurred"), List.of(new Expr.Read(light), veil, roughness)))), seen));
        return new Function("mirroredAt", new Type.FunctionType(V3, List.of(I32, V3, V3, V3, F32, F32, I32, F32)), Region.of(
                new Statement.DeclareVar(light, new Expr.Call(skyAt, List.of(environment, new Expr.Param(3, V3), roughness))),
                new Statement.If(new Expr.Call(code.function("looks"), List.of(mirrors, roughness)), look,
                        Region.of(new Statement.Assign(light, veil))),
                new Statement.Return(new Expr.Read(light))));
    }

    /** What a surface that sends no ray of its own mirrors about one of its normals. */
    private static Expr veiled(Unit shadow, Function skyAt, Expr environment, Expr surface, String normal, Expr roughness,
                               Expr open) {
        return new Expr.Call(shadow.function("veiled"), List.of(
                new Expr.Call(skyAt, List.of(environment, mostly(surface, normal, roughness), roughness)), open));
    }

    private static Expr roughnessOf(Expr surface) {
        return Lighting.part(surface, "roughness");
    }

    private static Expr glazeOf(Expr surface) {
        return y(Lighting.part(surface, "coat"));
    }

    /** Where the mirror about one of a surface's two normals looks. */
    private static Expr mostly(Expr surface, String normal, Expr roughness) {
        return Lighting.call("mostlyAlong", Lighting.part(surface, normal), Lighting.part(surface, "view"), roughness);
    }

    private static Function shade(Unit code, Function surfaceAt, Function aroundAt, Function lightOn,
                                  Function mirroredAt) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        Expr normal = new Expr.Param(2, V3);
        Expr environment = new Expr.Param(5, I32);
        Expr eps = new Expr.Param(6, F32);
        LocalVar made = new LocalVar("made", Lighting.SURFACE);
        LocalVar but = new LocalVar("but", I32);
        LocalVar about = new LocalVar("about", aroundAt.signature().returnType());
        Expr open = Lighting.part(new Expr.Read(about), "open");
        LocalVar mirror = new LocalVar("mirror", V3);
        LocalVar glaze = new LocalVar("glaze", V3);
        Expr surface = new Expr.Read(made);
        return new Function("shade", new Type.FunctionType(V3, List.of(I32, V3, V3, V3, V4, I32, F32)), Region.of(
                new Statement.DeclareVar(made, new Expr.Call(surfaceAt, List.of(object, p, normal,
                        new Expr.Param(3, V3), new Expr.Param(4, V4), eps))),
                new Statement.DeclareVar(but, new Expr.Call(code.function("leaving"), List.of(object, p, eps))),
                new Statement.DeclareVar(about, new Expr.Call(aroundAt,
                        List.of(surface, p, environment, new Expr.Read(but), eps, i(1 << 10)))),
                new Statement.DeclareVar(mirror, new Expr.Call(mirroredAt, List.of(environment, p, normal,
                        mostly(surface, "normal", roughnessOf(surface)), roughnessOf(surface), eps,
                        new Expr.Read(but), open))),
                new Statement.DeclareVar(glaze, v3(0, 0, 0)),
                new Statement.If(lt(f(0.0), x(Lighting.part(surface, "coat"))), Region.of(new Statement.Assign(glaze,
                        new Expr.Call(mirroredAt, List.of(environment, p, normal,
                                mostly(surface, "smooth", glazeOf(surface)), glazeOf(surface), eps,
                                new Expr.Read(but), open)))),
                        Region.of()),
                new Statement.Return(new Expr.Call(lightOn, List.of(surface, p, environment,
                        Lighting.part(new Expr.Read(about), "matt"), new Expr.Read(mirror), new Expr.Read(glaze),
                        new Expr.Read(but), eps)))));
    }

    /** A question for whatever sky the environment names; black where it names none. Its parameters start with it. */
    private Function sky(Buffer tables, String name, List<Type> parameters,
                         BiFunction<WorldShadelet.Sky, StyleView, Expr> asked) {
        Expr environment = new Expr.Param(0, I32);
        LocalVar id = new LocalVar("id", I32);
        LocalVar light = new LocalVar("light", V3);
        Map<Integer, Region> branches = new TreeMap<>();
        for (int k = 0; k < skies.size(); k++) {
            WorldShadelet.Sky sky = skies.get(k);
            branches.put(k, Region.of(
                    new Statement.Assign(light, asked.apply(sky, worldView(sky.style(), tables, environment)))));
        }
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(id, index(tables, environment)));
        body.add(new Statement.DeclareVar(light, v3(0, 0, 0)));
        body.addAll(dispatch(new Expr.Read(id), branches));
        body.add(new Statement.Return(new Expr.Read(light)));
        return new Function(name, new Type.FunctionType(V3, parameters), new Region(body));
    }

    private Function composite(Buffer tables, String name, WorldShadelet.Where where) {
        Expr environment = new Expr.Param(3, I32);
        var ray = new WorldShadelet.Ray(new Expr.Param(1, V3), new Expr.Param(2, F32));
        LocalVar colour = new LocalVar("colour", V3);
        LocalVar compositesAt = new LocalVar("compositesAt", I32);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(colour, new Expr.Param(0, V3)));
        body.add(new Statement.DeclareVar(compositesAt,
                add(add(environment, i(LIGHTS + 1)), mul(index(tables, add(environment, i(LIGHTS))), i(2)))));
        walk(body, "composite", tables, new Expr.Read(compositesAt), add(new Expr.Read(compositesAt), i(1)), 2, false,
                entry -> {
                    Map<Integer, Region> branches = new TreeMap<>();
                    for (int k = 0; k < composites.size(); k++) {
                        WorldShadelet.Composite c = composites.get(k);
                        if (c.where() == where) {
                            branches.put(k, Region.of(new Statement.Assign(colour,
                                    c.composite(new Expr.Read(colour), ray, worldView(c.style(), tables, entry)))));
                        }
                    }
                    return branches;
                });
        body.add(new Statement.Return(new Expr.Read(colour)));
        return new Function(name, new Type.FunctionType(V3, List.of(V3, V3, F32, I32)), new Region(body));
    }

    // --- the pieces ---

    /** {@code p} in the object's space: from its position, in units of its scale. */
    private static Expr toLocal(Buffer tables, Expr object, Expr p, Expr size) {
        Expr position = v3(load(tables, add(object, i(1))), load(tables, add(object, i(2))),
                load(tables, add(object, i(3))));
        return new Expr.Binary(BinaryOp.DIV, sub(p, position),
                broadcast(size, V3));
    }

    /**
     * Adds a loop over the {@code stride}-float entries at {@code entries}, as many as the table says at {@code count},
     * that runs the branch for each entry's id; nothing at all where no shadelet has a branch.
     */
    private static void walk(List<Statement> body, String role, Buffer tables, Expr count, Expr entries, int stride,
                             boolean backwards, java.util.function.Function<Expr, Map<Integer, Region>> branches) {
        LocalVar entry = new LocalVar(role + "Entry", I32);
        Map<Integer, Region> byId = branches.apply(new Expr.Read(entry));
        if (byId.isEmpty()) {
            return;
        }
        LocalVar total = new LocalVar(role + "Count", I32);
        LocalVar left = new LocalVar(role + "Left", I32);
        LocalVar id = new LocalVar(role + "Id", I32);
        Expr readLeft = new Expr.Read(left);
        Expr place = backwards ? readLeft : sub(sub(new Expr.Read(total), i(1)), readLeft);
        body.add(new Statement.DeclareVar(total, index(tables, count)));
        body.add(new Statement.DeclareVar(left, new Expr.Read(total)));
        body.add(new Statement.DeclareVar(entry, i(0)));
        body.add(new Statement.DeclareVar(id, i(0)));
        List<Statement> each = new ArrayList<>();
        each.add(new Statement.Assign(left, sub(readLeft, i(1))));
        each.add(new Statement.Assign(entry, add(entries, mul(place, i(stride)))));
        each.add(new Statement.Assign(id, index(tables, new Expr.Read(entry))));
        each.addAll(dispatch(new Expr.Read(id), byId));
        body.add(new Statement.While(lt(i(0), readLeft), new Region(each)));
    }

    /** {@code if (id == a) {...} else if (id == b) {...} ...}. */
    private static List<Statement> dispatch(Expr id, Map<Integer, Region> branches) {
        Region rest = Region.of();
        for (var branch : new TreeMap<>(branches).descendingMap().entrySet()) {
            rest = Region.of(new Statement.If(eq(id, i(branch.getKey())), branch.getValue(), rest));
        }
        return rest.statements();
    }

    /** An object's shadelet's style: {@code entry} is its {@code (id, shared offset, instance offset)}. */
    private static StyleView view(StyleLayout layout, Buffer tables, Expr entry, Expr object) {
        return new StyleView(layout, tables, index(tables, add(entry, i(1))),
                add(object, index(tables, add(entry, i(2)))));
    }

    /** A world's shadelet's style: {@code entry} is its {@code (id, shared offset)}. */
    private static StyleView worldView(StyleLayout layout, Buffer tables, Expr entry) {
        return new StyleView(layout, tables, index(tables, add(entry, i(1))), i(0));
    }

    private static Expr load(Buffer tables, Expr at) {
        return new Expr.BufferLoad(tables, at);
    }

    private static Expr index(Buffer tables, Expr at) {
        return toInt(load(tables, at));
    }
}
