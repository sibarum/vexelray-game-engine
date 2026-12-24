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
 * environment at E:    [ (id, or -1, shared offset) of its sky, its shadow, its openness and its mirror,
 *                        and of the shadow and the openness of what is in that mirror,
 *                        where the list of objects is | how many,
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

    /** In an environment, the sky of one that has none, and whoever answers what nobody does. */
    public static final int NOBODY = -1;

    /** Where in an environment its shadow is, its openness and its mirror, each an id and where its style is. */
    private static final int SHADOW = 2;
    private static final int OPENNESS = 4;
    private static final int MIRROR = 6;

    /** The same of those that what is in its mirror asks. */
    private static final int MIRRORED_SHADOW = 8;
    private static final int MIRRORED_OPENNESS = 10;

    /** Where in an environment the list of what there is to see is said: where it is, and how many. */
    static final int SEEN_AT = 12;

    /** Where in an environment its lights are. */
    static final int LIGHTS = 14;

    /** Lights whose shadows are given: as many as a picture has numbers. */
    private static final int GIVEN_LIGHTS = 4;

    private final List<WorldShadelet.Source> sources = new ArrayList<>();
    private final List<WorldShadelet.Modifier> modifiers = new ArrayList<>();
    private final List<WorldShadelet.Material> materials = new ArrayList<>();
    private final List<WorldShadelet.Sky> skies = new ArrayList<>();
    private final List<WorldShadelet.Light> lights = new ArrayList<>();
    private final List<WorldShadelet.Shadow> shadows = new ArrayList<>();
    private final List<WorldShadelet.Openness> opennesses = new ArrayList<>();
    private final List<WorldShadelet.Mirror> mirrors = new ArrayList<>();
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
            boolean ofAnObject = shadelet instanceof WorldShadelet.Source || shadelet instanceof WorldShadelet.Modifier
                    || shadelet instanceof WorldShadelet.Material;
            if (!ofAnObject && shadelet.style().instanceFloats() > 0) {
                throw new IllegalArgumentException("'" + name + "' has per-instance fields, but only what is in a look is an "
                        + "object's: the rest is the world's");
            }
            switch (shadelet) {
                case WorldShadelet.Source s -> sources.add(s);
                case WorldShadelet.Modifier m -> modifiers.add(m);
                case WorldShadelet.Material m -> materials.add(m);
                case WorldShadelet.Sky s -> skies.add(s);
                case WorldShadelet.Light l -> lights.add(l);
                case WorldShadelet.Shadow s -> shadows.add(s);
                case WorldShadelet.Openness o -> opennesses.add(o);
                case WorldShadelet.Mirror m -> mirrors.add(m);
                case WorldShadelet.Composite c -> composites.add(c);
            }
        }
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("a world with no source has no shapes");
        }
        helpers = List.copyOf(functions.values());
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
        entries(entries, shadows, WorldManifest.Role.SHADOW);
        entries(entries, opennesses, WorldManifest.Role.OPENNESS);
        entries(entries, mirrors, WorldManifest.Role.MIRROR);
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
     *                   surface as what it cuts, or nearer, the look's {@link WorldLook#cut} materials are used. What it
     *                   asks of the world the environment's answers say. After {@code eps} it takes a {@code vec4} for each
     *                   {@link Question} whose answer is given, in the enum's order
     * @param skyAt      {@code vec3 skyAt(int environment, vec3 direction, float roughness)}: the linear light of the sky along
     *                   a unit direction, as a mirror of that roughness finds it; 0 is the sky itself. Black without one
     * @param air        {@code vec3 airOver(vec3 colour, vec3 direction, float distance, int environment)}: the light that is
     *                   left of a colour once it has come along a ray to the eye
     * @param display    {@code vec3 displayed(vec3 colour, vec3 direction, float distance, int environment)}: what is shown of
     *                   the light that reached the eye, linear
     * @param asked      a function for each {@link Question}, for a pass that answers it ahead: {@code vec4} of what {@code shade}
     *                   takes up to {@code eps}. It is not in {@code all}, and calls nothing that is not. A mirror's asks for
     *                   itself how open its point is
     * @param all        every function to add to a module, helpers first
     */
    public record Functions(Function distanceAt, Function fieldAt, Function shellAt, Function normalAt,
                            Function fieldNormalAt, Function shade, Function skyAt, Function air, Function display,
                            Map<Question, Function> asked, List<Function> all) {

        /** The world for code that is no answer of its own but asks it things, which may also declare {@code more}, by its name. */
        public Space space(List<Function> more) {
            List<Function> given = new ArrayList<>(all.stream().filter(f -> Space.NAMES.contains(f.name()) || f.name().equals("litAt"))
                    .toList());
            given.addAll(more);
            return new Space(given);
        }
    }

    /** The functions reading {@link #TABLES}. */
    public Functions functions() {
        return functions(TABLES);
    }

    /** The functions reading {@code tables}: a kernel's own buffer, whose set is 0. */
    public Functions functions(Buffer tables) {
        return functions(tables, Set.of());
    }

    /** Those whose {@code shade} is handed the answers to {@code given}. What is seen in a mirror asks in line all the same. */
    public Functions functions(Buffer tables, Set<Question> given) {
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
        Unit asked = Lang.load(WorldComposition.class, "asked.svl", table, shellAt);
        List<Function> known = List.of(table, shellAt, beyondAt, distanceAt, skyAt, asked.function("ballAround"));
        Space space = new Space(known);
        Function shadowAt = shadowAt(tables, space, false);
        Function leftAt = leftAt(tables, space, false);
        Function shownAt = shownAt(tables, space);
        // What is in a mirror asks by functions of its own, so that an answer may be less there.
        Function shadowInMirror = shadowAt(tables, space, true);
        Function leftInMirror = leftAt(tables, space, true);
        Function lightInMirror = lightOn("lightInMirror", tables, asked, shadowInMirror, false);
        Function litAt = litAt(asked, normalAt, surfaceAt, leftInMirror, shownAt, lightInMirror, skyAt, skyOver);
        List<Function> more = new ArrayList<>(known);
        more.add(litAt);
        Space inMirrors = new Space(space, more);
        Function foundAt = foundAt(tables, asked, inMirrors, skyAt);
        Function lightOn = lightOn("lightOn", tables, asked, shadowAt, given.contains(Question.SHADOW));
        Function shade = shade(given, asked, surfaceAt, leftAt, shownAt, foundAt, lightOn, skyOver);
        Function air = composite(tables, "airOver", WorldShadelet.Where.AIR);
        Function display = composite(tables, "displayed", WorldShadelet.Where.DISPLAY);
        Set<Function> list = new LinkedHashSet<>(helpers);
        list.addAll(List.of(fieldAt, shellAt, distanceAt, normalAt, fieldNormalAt, leaningAt, skyAt, skyOver, table, beyondAt));
        list.addAll(asked.functions());
        list.addAll(space.functions());
        list.addAll(List.of(shadowAt, leftAt, shownAt, surfaceAt, shadowInMirror, leftInMirror, lightInMirror, litAt));
        list.addAll(inMirrors.functions());
        list.addAll(List.of(foundAt, lightOn, shade, air, display));
        Map<String, Function> names = new LinkedHashMap<>();
        for (Function f : list) {
            if (names.putIfAbsent(f.name(), f) != null) {
                throw new IllegalArgumentException("two functions of this world are named '" + f.name()
                        + "': a file an answer calls into shares its names with the engine's and with every other's");
            }
        }
        Map<Question, Function> asking = Map.of(
                Question.SHADOW, shadowsOf(tables, asked, surfaceAt, shadowAt),
                Question.SKY, skyLeft(asked, leftAt),
                Question.MIRROR, mirrorOf(asked, surfaceAt, leftAt, foundAt));
        return new Functions(distanceAt, fieldAt, shellAt, normalAt, fieldNormalAt, shade, skyAt, air, display, asking,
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

    // --- what a surface asks ---

    /** Whoever the environment names in one role, asked: {@code none} where nobody is, and where the composition has not got them. */
    private static <S extends WorldShadelet> Function answer(String name, Buffer tables, List<S> role, Expr who, Expr none,
                                                             List<Type> parameters, BiFunction<S, StyleView, Expr> asked,
                                                             Statement... first) {
        LocalVar id = new LocalVar("id", I32);
        LocalVar found = new LocalVar("found", none.type());
        Map<Integer, Region> branches = new TreeMap<>();
        for (int k = 0; k < role.size(); k++) {
            branches.put(k, Region.of(new Statement.Assign(found,
                    asked.apply(role.get(k), worldView(role.get(k).style(), tables, who)))));
        }
        List<Statement> body = new ArrayList<>(List.of(first));
        body.add(new Statement.DeclareVar(id, index(tables, who)));
        body.add(new Statement.DeclareVar(found, none));
        body.addAll(dispatch(new Expr.Read(id), branches));
        body.add(new Statement.Return(new Expr.Read(found)));
        return new Function(name, new Type.FunctionType(none.type(), parameters), new Region(body));
    }

    /** Whoever asks, as an answer's first five parameters: environment, but, p, smooth, eps. */
    private static WorldShadelet.Asker asker(boolean mirrored) {
        Expr environment = new Expr.Param(0, I32);
        return new WorldShadelet.Asker(environment, add(environment, i(SEEN_AT)), new Expr.Param(1, I32),
                new Expr.Param(2, V3), new Expr.Param(3, V3), new Expr.Param(4, F32), mirrored);
    }

    /**
     * {@code float shadowAt(int environment, int but, vec3 p, vec3 smooth, float eps, vec3 toward, float far, float size)}: how much of a
     * lamp gets there.
     */
    private Function shadowAt(Buffer tables, Space space, boolean mirrored) {
        var to = new WorldShadelet.Cast(new Expr.Param(5, V3), new Expr.Param(6, F32), new Expr.Param(7, F32));
        return answer(mirrored ? "shadowInMirror" : "shadowAt", tables, shadows,
                add(new Expr.Param(0, I32), i(mirrored ? MIRRORED_SHADOW : SHADOW)), f(1.0),
                List.of(I32, I32, V3, V3, F32, V3, F32, F32), (s, style) -> s.reaching(asker(mirrored), to, style, space));
    }

    /** {@code vec4 leftAt(int environment, int but, vec3 p, vec3 smooth, float eps)}: what is left of the sky there. */
    private Function leftAt(Buffer tables, Space space, boolean mirrored) {
        return answer(mirrored ? "leftInMirror" : "leftAt", tables, opennesses,
                add(new Expr.Param(0, I32), i(mirrored ? MIRRORED_OPENNESS : OPENNESS)), v4(1, 1, 1, 1),
                List.of(I32, I32, V3, V3, F32), (o, style) -> o.left(asker(mirrored), style, space));
    }

    /**
     * {@code vec3 shownAt(int who, vec4 left, vec3 whole, vec3 albedo)}: what a matt surface shows of what is
     * left. {@code who} is where the tables name the answer.
     */
    private Function shownAt(Buffer tables, Space space) {
        Expr left = new Expr.Param(1, V4);
        Expr whole = new Expr.Param(2, V3);
        return answer("shownAt", tables, opennesses, new Expr.Param(0, I32), mul(whole, xyz(left)), List.of(I32, V4, V3, V3),
                (o, style) -> o.shown(left, whole, new Expr.Param(3, V3), style, space));
    }

    /**
     * {@code vec3 foundAt(int environment, int but, vec3 p, vec3 smooth, float eps, vec3 along, float roughness, float open)}: what a
     * mirror at {@code p} finds.
     */
    private Function foundAt(Buffer tables, Unit asked, Space space, Function skyAt) {
        Expr environment = new Expr.Param(0, I32);
        Expr along = new Expr.Param(5, V3);
        Expr roughness = new Expr.Param(6, F32);
        Expr open = new Expr.Param(7, F32);
        // It is wanted by nobody and by whoever answers, and is worked out once.
        LocalVar over = new LocalVar("over", V3);
        Expr sky = new Expr.Read(over);
        var look = new WorldShadelet.Look(along, roughness, sky, open);
        return answer("foundAt", tables, mirrors, add(environment, i(MIRROR)),
                new Expr.Call(asked.function("veiled"), List.of(sky, open)), List.of(I32, I32, V3, V3, F32, V3, F32, F32),
                (m, style) -> m.found(asker(false), look, style, space),
                new Statement.DeclareVar(over, new Expr.Call(skyAt, List.of(environment, along, roughness))));
    }

    /** What a matt surface shows of the sky, {@code left} of it being there. */
    private static Expr matt(Function shownAt, Function skyOver, Expr environment, int openness, Expr left, Expr surface) {
        return new Expr.Call(shownAt, List.of(add(environment, i(openness)), left,
                new Expr.Call(skyOver, List.of(environment, Lighting.part(surface, "normal"))), Lighting.part(surface, "albedo")));
    }

    /**
     * {@code vec3 lightOn(Surface s, vec3 p, int environment, vec3 matt, vec3 mirror, vec3 glaze, int but, float eps)}: what a
     * surface sends to the eye of all the light there is, given what it finds of the sky, what its own mirror finds and what its
     * coat does. {@code given}, one more parameter has the first four
     * lights' ({@link Question#SHADOW}).
     */
    private Function lightOn(String name, Buffer tables, Unit asked, Function shadowAt, boolean given) {
        Expr whole = new Expr.Param(0, Lighting.SURFACE);
        Expr environment = new Expr.Param(2, I32);
        LocalVar lit = new LocalVar("lit", V3);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(lit, add(Lighting.part(whole, "glow"), Lighting.call("litAround", whole,
                new Expr.Param(3, V3), new Expr.Param(4, V3), new Expr.Param(5, V3)))));
        var litPoint = litPoint(whole);
        walk(body, "light", tables, add(environment, i(LIGHTS)), add(environment, i(LIGHTS + 1)), 2, false, entry -> {
            Map<Integer, Region> branches = new TreeMap<>();
            for (int k = 0; k < lights.size(); k++) {
                WorldShadelet.Light light = lights.get(k);
                List<Statement> code = new ArrayList<>();
                Bindings bindings = (binding, value) -> {
                    LocalVar bound = new LocalVar(binding, value.type());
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
                Expr ask = new Expr.Call(shadowAt, List.of(environment, new Expr.Param(6, I32),
                        new Expr.Param(1, V3), Lighting.part(whole, "smooth"), new Expr.Param(7, F32), cast.toward(),
                        cast.distance(), cast.size()));
                List<Statement> branch = new ArrayList<>();
                if (given) {
                    Expr nth = nthLight(environment, entry);
                    branch.add(new Statement.DeclareVar(reaching, f(1.0)));
                    branch.add(new Statement.If(lt(nth, i(GIVEN_LIGHTS)),
                            Region.of(new Statement.Assign(reaching, new Expr.Call(asked.function("nth"),
                                    List.of(new Expr.Param(8, V4), nth)))),
                            Region.of(new Statement.Assign(reaching, ask))));
                } else {
                    branch.add(new Statement.DeclareVar(reaching, ask));
                }
                branch.add(new Statement.If(lt(f(0.0), new Expr.Read(reaching)), new Region(code), Region.of()));
                branches.put(k, new Region(branch));
            }
            return branches;
        });
        body.add(new Statement.Return(new Expr.Read(lit)));
        List<Type> parameters = new ArrayList<>(List.of(Lighting.SURFACE, V3, I32, V3, V3, V3, I32, F32));
        if (given) {
            parameters.add(V4);
        }
        return new Function(name, new Type.FunctionType(V3, parameters), new Region(body));
    }

    /** Where a light is asked: the surface that is a function's first parameter, at the point that is its second. */
    private static WorldShadelet.LitPoint litPoint(Expr surface) {
        return new WorldShadelet.LitPoint(new ShadingPoint(new Expr.Param(1, V3), Lighting.part(surface, "normal"),
                Lighting.part(surface, "view"), Lighting.part(surface, "albedo"), Lighting.part(surface, "roughness"),
                Lighting.part(surface, "metallic"), ShadingPoint.NO_PAYLOAD), surface);
    }

    /** Which of an environment's lights an entry is. */
    private static Expr nthLight(Expr environment, Expr entry) {
        return div(sub(entry, add(environment, i(LIGHTS + 1))), i(2));
    }

    /**
     * {@code vec3 litAt(int object, vec3 p, vec3 view, vec4 sample, int environment, float eps)}: what an object sends along
     * {@code view} to a mirror. It mirrors the sky alone in its turn, since a shader cannot call itself, and asks the
     * environment's answers for what is in mirrors.
     */
    private static Function litAt(Unit asked, Function normalAt, Function surfaceAt, Function leftAt, Function shownAt,
                                  Function lightOn, Function skyAt, Function skyOver) {
        Expr object = new Expr.Param(0, I32);
        Expr p = new Expr.Param(1, V3);
        Expr environment = new Expr.Param(4, I32);
        Expr eps = new Expr.Param(5, F32);
        LocalVar there = new LocalVar("there", Lighting.SURFACE);
        LocalVar but = new LocalVar("but", I32);
        LocalVar left = new LocalVar("left", V4);
        Expr surface = new Expr.Read(there);
        Expr open = w(new Expr.Read(left));
        return new Function("litAt", new Type.FunctionType(V3, List.of(I32, V3, V3, V4, I32, F32)), Region.of(
                new Statement.DeclareVar(there, new Expr.Call(surfaceAt, List.of(object, p,
                        new Expr.Call(normalAt, List.of(object, p, eps)), new Expr.Param(2, V3), new Expr.Param(3, V4), eps))),
                new Statement.DeclareVar(but, new Expr.Call(asked.function("leaving"), List.of(object, p, eps))),
                new Statement.DeclareVar(left, new Expr.Call(leftAt, List.of(environment,
                        new Expr.Read(but), p, Lighting.part(surface, "smooth"), eps))),
                new Statement.Return(new Expr.Call(lightOn, List.of(surface, p, environment,
                        matt(shownAt, skyOver, environment, MIRRORED_OPENNESS, new Expr.Read(left), surface),
                        veiled(asked, skyAt, environment, surface, "normal", roughnessOf(surface), open),
                        veiled(asked, skyAt, environment, surface, "smooth", glazeOf(surface), open),
                        new Expr.Read(but), eps)))));
    }

    /** What a surface that sends no ray of its own mirrors about one of its normals. */
    private static Expr veiled(Unit asked, Function skyAt, Expr environment, Expr surface, String normal, Expr roughness,
                               Expr open) {
        return new Expr.Call(asked.function("veiled"), List.of(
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

    /** What {@code shade} takes whatever is given, and every question's own function too. */
    private static final List<Type> SHADED = List.of(I32, V3, V3, V3, V4, I32, F32);

    /** What an object's materials make of the point those parameters are. */
    private static Expr made(Function surfaceAt) {
        return new Expr.Call(surfaceAt, List.of(new Expr.Param(0, I32), new Expr.Param(1, V3), new Expr.Param(2, V3),
                new Expr.Param(3, V3), new Expr.Param(4, V4), new Expr.Param(6, F32)));
    }

    private static Expr leavingIt(Unit asked) {
        return new Expr.Call(asked.function("leaving"), List.of(new Expr.Param(0, I32), new Expr.Param(1, V3), new Expr.Param(6, F32)));
    }

    /** What is left of the sky at the point those parameters are. */
    private static Expr leftThere(Function leftAt, Expr but) {
        Expr environment = new Expr.Param(5, I32);
        return new Expr.Call(leftAt, List.of(environment, but, new Expr.Param(1, V3),
                new Expr.Param(2, V3), new Expr.Param(6, F32)));
    }

    /** What one of the two mirrors of a surface finds there. */
    private static Expr foundThere(Function foundAt, Expr but, Expr surface, String normal, Expr roughness, Expr open) {
        return new Expr.Call(foundAt, List.of(new Expr.Param(5, I32), but, new Expr.Param(1, V3), new Expr.Param(2, V3),
                new Expr.Param(6, F32), mostly(surface, normal, roughness), roughness, open));
    }

    private static Function shade(Set<Question> given, Unit asked, Function surfaceAt, Function leftAt, Function shownAt,
                                  Function foundAt, Function lightOn, Function skyOver) {
        List<Type> parameters = new ArrayList<>(SHADED);
        Map<Question, Expr> answers = new LinkedHashMap<>();
        for (Question question : Question.values()) {
            if (given.contains(question)) {
                answers.put(question, new Expr.Param(parameters.size(), V4));
                parameters.add(V4);
            }
        }
        Expr environment = new Expr.Param(5, I32);
        LocalVar made = new LocalVar("made", Lighting.SURFACE);
        LocalVar but = new LocalVar("but", I32);
        LocalVar left = new LocalVar("left", V4);
        LocalVar mirror = new LocalVar("mirror", V3);
        LocalVar glaze = new LocalVar("glaze", V3);
        Expr surface = new Expr.Read(made);
        Expr open = w(new Expr.Read(left));
        Expr itself = new Expr.Read(but);
        List<Expr> lit = new ArrayList<>(List.of(surface, new Expr.Param(1, V3), environment,
                matt(shownAt, skyOver, environment, OPENNESS, new Expr.Read(left), surface), new Expr.Read(mirror),
                new Expr.Read(glaze), itself, new Expr.Param(6, F32)));
        if (answers.containsKey(Question.SHADOW)) {
            lit.add(answers.get(Question.SHADOW));
        }
        return new Function("shade", new Type.FunctionType(V3, parameters), Region.of(
                new Statement.DeclareVar(made, made(surfaceAt)),
                new Statement.DeclareVar(but, leavingIt(asked)),
                new Statement.DeclareVar(left, answers.getOrDefault(Question.SKY, leftThere(leftAt, itself))),
                new Statement.DeclareVar(mirror, answers.containsKey(Question.MIRROR) ? xyz(answers.get(Question.MIRROR))
                        : foundThere(foundAt, itself, surface, "normal", roughnessOf(surface), open)),
                new Statement.DeclareVar(glaze, v3(0, 0, 0)),
                new Statement.If(lt(f(0.0), x(Lighting.part(surface, "coat"))), Region.of(new Statement.Assign(glaze,
                        foundThere(foundAt, itself, surface, "smooth", glazeOf(surface), open))), Region.of()),
                new Statement.Return(new Expr.Call(lightOn, lit))));
    }

    // --- each question by itself, for a pass that answers it ahead ---

    /** {@link Question#SHADOW}. */
    private Function shadowsOf(Buffer tables, Unit asked, Function surfaceAt, Function shadowAt) {
        Expr environment = new Expr.Param(5, I32);
        LocalVar made = new LocalVar("made", Lighting.SURFACE);
        LocalVar but = new LocalVar("but", I32);
        LocalVar found = new LocalVar("found", V4);
        List<Statement> body = new ArrayList<>();
        body.add(new Statement.DeclareVar(made, made(surfaceAt)));
        body.add(new Statement.DeclareVar(but, leavingIt(asked)));
        body.add(new Statement.DeclareVar(found, v4(1, 1, 1, 1)));
        walk(body, "light", tables, add(environment, i(LIGHTS)), add(environment, i(LIGHTS + 1)), 2, false, entry -> {
            Map<Integer, Region> branches = new TreeMap<>();
            for (int k = 0; k < lights.size(); k++) {
                WorldShadelet.Light light = lights.get(k);
                WorldShadelet.Cast cast = light.cast(litPoint(new Expr.Read(made)), worldView(light.style(), tables, entry));
                if (cast == null) {
                    continue;
                }
                Expr nth = nthLight(environment, entry);
                Expr reaching = new Expr.Call(shadowAt, List.of(environment, new Expr.Read(but),
                        new Expr.Param(1, V3), new Expr.Param(2, V3), new Expr.Param(6, F32), cast.toward(), cast.distance(),
                        cast.size()));
                branches.put(k, Region.of(new Statement.If(lt(nth, i(GIVEN_LIGHTS)), Region.of(new Statement.Assign(found,
                        new Expr.Call(asked.function("withNth"), List.of(new Expr.Read(found), nth, reaching)))), Region.of())));
            }
            return branches;
        });
        body.add(new Statement.Return(new Expr.Read(found)));
        return new Function("shadowsOf", new Type.FunctionType(V4, SHADED), new Region(body));
    }

    /** {@link Question#SKY}. */
    private static Function skyLeft(Unit asked, Function leftAt) {
        return new Function("skyLeft", new Type.FunctionType(V4, SHADED),
                Region.of(new Statement.Return(leftThere(leftAt, leavingIt(asked)))));
    }

    /** {@link Question#MIRROR}. */
    private static Function mirrorOf(Unit asked, Function surfaceAt, Function leftAt, Function foundAt) {
        LocalVar made = new LocalVar("made", Lighting.SURFACE);
        LocalVar but = new LocalVar("but", I32);
        LocalVar found = new LocalVar("found", V3);
        Expr surface = new Expr.Read(made);
        Expr itself = new Expr.Read(but);
        Expr there = new Expr.Read(found);
        return new Function("mirrorOf", new Type.FunctionType(V4, SHADED), Region.of(
                new Statement.DeclareVar(made, made(surfaceAt)),
                new Statement.DeclareVar(but, leavingIt(asked)),
                new Statement.DeclareVar(found, foundThere(foundAt, itself, surface, "normal", roughnessOf(surface),
                        w(leftThere(leftAt, itself)))),
                new Statement.Return(v4(x(there), y(there), z(there), f(1.0)))));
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
