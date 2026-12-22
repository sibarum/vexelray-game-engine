package dev.vexelray.game.shadelets;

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
import dev.vexelray.shader.Bindings;
import dev.vexelray.shader.ShadingPoint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static dev.vexelray.ir.Ir.F32;
import static dev.vexelray.ir.Ir.I32;
import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.V4;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.eq;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.i;
import static dev.vexelray.ir.Ir.length;
import static dev.vexelray.ir.Ir.lt;
import static dev.vexelray.ir.Ir.max;
import static dev.vexelray.ir.Ir.mul;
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
 * The shadelets one world shader is built from, and the functions that run them for an object: the canvas's
 * {@link dev.vexelray.canvas.shadelet.Composition}, in three dimensions.
 *
 * <h2>The tables</h2>
 *
 * Everything a look, an environment and an object say is in one float buffer. Indices in it are whole numbers held as
 * floats, exact to 2^24.
 *
 * <pre>
 * object record at O:  [ look L | position x, y, z | scale | per-instance floats ... ]
 * look at L:           [ source id, shared offset, instance offset,
 *                        modifier count, (id, shared offset, instance offset) per modifier,
 *                        material count, (id, shared offset, instance offset) per material ]
 * environment at E:    [ light count,     (id, shared offset) per light,
 *                        composite count, (id, shared offset) per composite ]
 * </pre>
 *
 * A shared offset is absolute in the buffer; an instance offset is relative to the object's record. {@link WorldTable}
 * writes them.
 *
 * <h2>The code</h2>
 *
 * {@link #functions} yields four pure functions, which a marcher, a mesh's fragment stage and a compute kernel call
 * alike. Each finds a shadelet by an if-chain on its id, so a shadelet's code is in the shader once however many looks
 * use it, and a new object, look or parameter is a table write.
 */
public final class WorldComposition {

    /**
     * The revision of the code this class puts around the shadelets, part of {@link WorldManifest#hash}: moved when
     * that code reads the tables differently.
     */
    public static final String CODE_REVISION = "world-1";

    /** Where the tables are for a drawing host: the set and binding the canvas has them at. */
    public static final Buffer TABLES = new Buffer("worldTables", 2, 0, F32);

    /** Floats of an object's record before its per-instance values: its look, position and scale. */
    public static final int RECORD_HEADER = 5;

    private final List<WorldShadelet.Source> sources = new ArrayList<>();
    private final List<WorldShadelet.Modifier> modifiers = new ArrayList<>();
    private final List<WorldShadelet.Material> materials = new ArrayList<>();
    private final List<WorldShadelet.Light> lights = new ArrayList<>();
    private final List<WorldShadelet.Composite> composites = new ArrayList<>();
    private final List<WorldShadelet> all;
    private final List<Function> helpers;

    private WorldComposition(List<? extends WorldShadelet> shadelets) {
        all = List.copyOf(shadelets);
        Map<String, WorldShadelet> names = new LinkedHashMap<>();
        Map<String, Function> functions = new LinkedHashMap<>();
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
        return new IllegalArgumentException("'" + shadelet.name() + "' has per-instance fields, but a light or a "
                + "composite is the world's, not an object's");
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
        entries(entries, lights, WorldManifest.Role.LIGHT);
        entries(entries, composites, WorldManifest.Role.COMPOSITE);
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
     *                   object at a point in the world. A march advances by {@code distance * step}
     * @param normalAt   {@code vec3 normalAt(int object, vec3 p, float eps)}: the unit normal there, from the distance
     *                   at four points {@code eps} away on each axis; 0 where the distance has no slope
     * @param shade      {@code vec3 shade(int object, vec3 p, vec3 normal, vec3 view, vec4 sample, int environment)}:
     *                   the linear light an object's surface sends along {@code view}, the unit direction to the eye.
     *                   A mesh calls it with the normal its rasteriser found and a sample of 0
     * @param composite  {@code vec3 composite(vec3 colour, vec3 direction, float distance, int environment)}: the
     *                   colour as it reaches the eye along a ray
     * @param all        every function to add to a module, helpers first
     */
    public record Functions(Function distanceAt, Function normalAt, Function shade, Function composite,
                            List<Function> all) {
    }

    /** The functions reading {@link #TABLES}. */
    public Functions functions() {
        return functions(TABLES);
    }

    /** The functions reading {@code tables}: a kernel's own buffer, whose set is 0. */
    public Functions functions(Buffer tables) {
        Function distanceAt = distanceAt(tables);
        Function normalAt = normalAt(distanceAt);
        Function shade = shade(tables);
        Function composite = composite(tables);
        List<Function> list = new ArrayList<>(helpers);
        list.addAll(List.of(distanceAt, normalAt, shade, composite));
        return new Functions(distanceAt, normalAt, shade, composite, List.copyOf(list));
    }

    private Function distanceAt(Buffer tables) {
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
        return new Function("distanceAt", new Type.FunctionType(V4, List.of(I32, V3)), new Region(body));
    }

    /** The slope over a tetrahedron: four distances where central differences take six. */
    private static Function normalAt(Function distanceAt) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        Expr eps = new Expr.Param(2, F32);
        double[][] corners = {{1, -1, -1}, {-1, -1, 1}, {-1, 1, -1}, {1, 1, 1}};
        LocalVar sum = new LocalVar("slope", V3);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(sum, v3(0, 0, 0)));
        for (double[] c : corners) {
            Expr corner = v3(c[0], c[1], c[2]);
            Expr there = new Expr.Call(distanceAt, List.of(object, add(p, scale(corner, eps))));
            body.add(new Statement.Assign(sum, add(new Expr.Read(sum), scale(corner, x(there)))));
        }
        Expr n = new Expr.Read(sum);
        body.add(new Statement.Return(new Expr.Binary(BinaryOp.DIV, n,
                broadcast(max(length(n), f(1e-20)), V3))));
        return new Function("normalAt", new Type.FunctionType(V3, List.of(I32, V3, F32)), new Region(body));
    }

    private Function shade(Buffer tables) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        Expr normal = new Expr.Param(2, V3);
        Expr view = new Expr.Param(3, V3);
        Expr sample = new Expr.Param(4, V4);
        Expr environment = new Expr.Param(5, I32);

        LocalVar look = new LocalVar("look", I32);
        LocalVar local = new LocalVar("local", V3);
        LocalVar materialsAt = new LocalVar("materialsAt", I32);
        var surface = new WorldShadelet.SurfaceVars(new LocalVar("albedo", V3), new LocalVar("roughness", F32),
                new LocalVar("metallic", F32), new LocalVar("emission", V3));
        var at = new WorldShadelet.MaterialPoint(p, new Expr.Read(local), normal, view, sample);

        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(look, index(tables, object)));
        body.add(new Statement.DeclareVar(local, toLocal(tables, object, p, load(tables, add(object, i(4))))));
        body.add(new Statement.DeclareVar(surface.albedo(), v3(1, 1, 1)));
        body.add(new Statement.DeclareVar(surface.roughness(), f(1.0)));
        body.add(new Statement.DeclareVar(surface.metallic(), f(0.0)));
        body.add(new Statement.DeclareVar(surface.emission(), v3(0, 0, 0)));
        Expr readLook = new Expr.Read(look);
        body.add(new Statement.DeclareVar(materialsAt,
                add(add(readLook, i(4)), mul(index(tables, add(readLook, i(3))), i(3)))));
        walk(body, "material", tables, new Expr.Read(materialsAt), add(new Expr.Read(materialsAt), i(1)), 3, false,
                entry -> {
                    Map<Integer, Region> branches = new TreeMap<>();
                    for (int k = 0; k < materials.size(); k++) {
                        WorldShadelet.Material m = materials.get(k);
                        branches.put(k, m.apply(at, view(m.style(), tables, entry, object), surface));
                    }
                    return branches;
                });

        LocalVar lit = new LocalVar("lit", V3);
        body.add(new Statement.DeclareVar(lit, new Expr.Read(surface.emission())));
        ShadingPoint point = new ShadingPoint(p, normal, view, new Expr.Read(surface.albedo()),
                new Expr.Read(surface.roughness()), new Expr.Read(surface.metallic()), ShadingPoint.NO_PAYLOAD);
        walk(body, "light", tables, environment, add(environment, i(1)), 2, false, entry -> {
            Map<Integer, Region> branches = new TreeMap<>();
            for (int k = 0; k < lights.size(); k++) {
                WorldShadelet.Light light = lights.get(k);
                List<Statement> code = new ArrayList<>();
                Bindings bindings = (name, value) -> {
                    LocalVar bound = new LocalVar(name, value.type());
                    code.add(new Statement.DeclareVar(bound, value));
                    return new Expr.Read(bound);
                };
                Expr radiance = light.radiance(point, worldView(light.style(), tables, entry), bindings);
                code.add(new Statement.Assign(lit, add(new Expr.Read(lit), radiance)));
                branches.put(k, new Region(code));
            }
            return branches;
        });
        body.add(new Statement.Return(new Expr.Read(lit)));
        return new Function("shade", new Type.FunctionType(V3, List.of(I32, V3, V3, V3, V4, I32)), new Region(body));
    }

    private Function composite(Buffer tables) {
        Expr environment = new Expr.Param(3, I32);
        var ray = new WorldShadelet.Ray(new Expr.Param(1, V3), new Expr.Param(2, F32));
        LocalVar colour = new LocalVar("colour", V3);
        LocalVar compositesAt = new LocalVar("compositesAt", I32);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(colour, new Expr.Param(0, V3)));
        body.add(new Statement.DeclareVar(compositesAt,
                add(add(environment, i(1)), mul(index(tables, environment), i(2)))));
        walk(body, "composite", tables, new Expr.Read(compositesAt), add(new Expr.Read(compositesAt), i(1)), 2, false,
                entry -> {
                    Map<Integer, Region> branches = new TreeMap<>();
                    for (int k = 0; k < composites.size(); k++) {
                        WorldShadelet.Composite c = composites.get(k);
                        branches.put(k, Region.of(new Statement.Assign(colour,
                                c.composite(new Expr.Read(colour), ray, worldView(c.style(), tables, entry)))));
                    }
                    return branches;
                });
        body.add(new Statement.Return(new Expr.Read(colour)));
        return new Function("composite", new Type.FunctionType(V3, List.of(V3, V3, F32, I32)), new Region(body));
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
