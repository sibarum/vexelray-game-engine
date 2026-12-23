package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.BinaryOp;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.Region;
import dev.supirvast.vastir.core.Statement;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.shader.Bindings;

import java.util.List;
import java.util.function.BiFunction;

import static dev.vexelray.ir.Ir.V3;
import static dev.vexelray.ir.Ir.abs;
import static dev.vexelray.ir.Ir.add;
import static dev.vexelray.ir.Ir.broadcast;
import static dev.vexelray.ir.Ir.div;
import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.length;
import static dev.vexelray.ir.Ir.max;
import static dev.vexelray.ir.Ir.min;
import static dev.vexelray.ir.Ir.mix;
import static dev.vexelray.ir.Ir.mul;
import static dev.vexelray.ir.Ir.neg;
import static dev.vexelray.ir.Ir.scale;
import static dev.vexelray.ir.Ir.sqrt;
import static dev.vexelray.ir.Ir.sub;
import static dev.vexelray.ir.Ir.v2;
import static dev.vexelray.ir.Ir.toInt;
import static dev.vexelray.ir.Ir.v3;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.w;
import static dev.vexelray.ir.Ir.x;
import static dev.vexelray.ir.Ir.xyz;
import static dev.vexelray.ir.Ir.xz;
import static dev.vexelray.ir.Ir.y;
import static dev.vexelray.ir.Ir.z;

/** The shadelets every world starts from: two solids, what can be done to a shape, materials, a sky, light, what keeps it off, and air. */
public final class CoreWorld {

    private CoreWorld() {
    }

    // --- sources ---

    /** {@link SphereStyle}: a true distance. */
    public static final WorldShadelet.Source SPHERE = source("sphere", SphereStyleLayout.LAYOUT, (p, style) ->
            exact(sub(length(p), style.scalar("radius"))));

    /** {@link BoxStyle}: a true distance, inside and out. */
    public static final WorldShadelet.Source BOX = source("box", BoxStyleLayout.LAYOUT, (p, style) -> {
        Expr q = sub(abs(p), v3(style.scalar("halfX"), style.scalar("halfY"), style.scalar("halfZ")));
        Expr outside = length(max(q, v3(0, 0, 0)));
        Expr inside = min(max(x(q), max(y(q), z(q))), f(0.0));
        return exact(add(outside, inside));
    });

    /** {@link FullStyle}: solid everywhere, so an object of it is its {@link Shell}. */
    public static final WorldShadelet.Source FULL = source("full", FullStyleLayout.LAYOUT, (p, style) ->
            exact(f(-1e6)));

    // --- modifiers ---

    /** {@link MoveStyle}. */
    public static final WorldShadelet.Domain MOVE = domain("move", MoveStyleLayout.LAYOUT, (p, style) ->
            isometry(sub(p, v3(style.scalar("x"), style.scalar("y"), style.scalar("z")))));

    /**
     * {@link FoldStyle}. Mirroring stretches nothing, so the step is kept whole; where what is folded crosses the
     * mirror, the distance is short of the truth on the way to the part cut off, never past it.
     */
    public static final WorldShadelet.Domain FOLD = domain("fold", FoldStyleLayout.LAYOUT, (p, style) ->
            isometry(mix(p, abs(p), v3(style.scalar("x"), style.scalar("y"), style.scalar("z")))));

    /**
     * {@link TwistStyle}. A twist shears: at {@code r} from the axis it stretches a length by at most
     * {@code (a + sqrt(a^2 + 4)) / 2}, for {@code a = |turn| * r}. The way from a point to the surface stays within the
     * farther of the two from the axis, so the bound taken there holds all along it.
     */
    public static final WorldShadelet.Domain TWIST = domain("twist", TwistStyleLayout.LAYOUT, (p, style) -> {
        Expr angle = mul(style.scalar("turn"), y(p));
        Expr c = Expr.MathCall.cos(angle);
        Expr s = Expr.MathCall.sin(angle);
        Expr a = mul(abs(style.scalar("turn")), max(length(xz(p)), style.scalar("extent")));
        Expr stretch = mul(f(0.5), add(a, sqrt(add(mul(a, a), f(4.0)))));
        return v4(sub(mul(c, x(p)), mul(s, z(p))), y(p), add(mul(s, x(p)), mul(c, z(p))), div(f(1.0), stretch));
    });

    /** {@link RoundStyle}. */
    public static final WorldShadelet.Reshape ROUND = new WorldShadelet.Reshape() {
        @Override
        public String name() {
            return "round";
        }

        @Override
        public StyleLayout style() {
            return RoundStyleLayout.LAYOUT;
        }

        @Override
        public Expr reshape(Expr s, Expr point, StyleView style) {
            return v4(sub(x(s), style.scalar("radius")), y(s), z(s), w(s));
        }
    };

    // --- material ---

    /** {@link SolidStyle}. */
    public static final WorldShadelet.Material SOLID = new WorldShadelet.Material() {
        @Override
        public String name() {
            return "solid";
        }

        @Override
        public StyleLayout style() {
            return SolidStyleLayout.LAYOUT;
        }

        @Override
        public Region apply(WorldShadelet.MaterialPoint at, StyleView style, WorldShadelet.SurfaceVars surface) {
            return Region.of(
                    new Statement.Assign(surface.albedo(), xyz(style.vector("albedo"))),
                    new Statement.Assign(surface.roughness(), style.scalar("roughness")),
                    new Statement.Assign(surface.metallic(), style.scalar("metallic")),
                    new Statement.Assign(surface.emission(),
                            scale(new Expr.Read(surface.albedo()), style.scalar("emission"))));
        }
    };

    /** {@link ReliefStyle}. It goes with another material, which says the colour. */
    public static final WorldShadelet.Material RELIEF = new WorldShadelet.Material() {
        @Override
        public String name() {
            return "relief";
        }

        @Override
        public StyleLayout style() {
            return ReliefStyleLayout.LAYOUT;
        }

        @Override
        public Region apply(WorldShadelet.MaterialPoint at, StyleView style, WorldShadelet.SurfaceVars surface) {
            return Region.of(new Statement.Assign(surface.relief(), v4(style.scalar("trapA"), style.scalar("trapB"),
                    style.scalar("most"), style.scalar("grain"))));
        }
    };

    /** {@link FinishStyle}. */
    public static final WorldShadelet.Material FINISH = material("finish", FinishStyleLayout.LAYOUT, (surface, style) ->
            Region.of(new Statement.Assign(surface.roughness(), style.scalar("roughness")),
                    new Statement.Assign(surface.metallic(), style.scalar("metallic")),
                    new Statement.Assign(surface.ior(), style.scalar("ior"))));

    /** {@link CoatStyle}. */
    public static final WorldShadelet.Material COAT = material("coat", CoatStyleLayout.LAYOUT, (surface, style) ->
            Region.of(new Statement.Assign(surface.coat(), v2(style.scalar("amount"), style.scalar("roughness")))));

    /** {@link FilmStyle}. */
    public static final WorldShadelet.Material FILM = material("film", FilmStyleLayout.LAYOUT, (surface, style) ->
            Region.of(new Statement.Assign(surface.film(), v2(style.scalar("thickness"), style.scalar("ior")))));

    // --- sky ---

    /** {@link SkyStyle}. */
    public static final WorldShadelet.Sky SKY = new WorldShadelet.Sky() {
        @Override
        public String name() {
            return "sky";
        }

        @Override
        public StyleLayout style() {
            return SkyStyleLayout.LAYOUT;
        }

        @Override
        public List<Function> helpers() {
            return Lighting.CODE.with("skyAlong");
        }

        @Override
        public Expr along(Expr direction, Expr roughness, StyleView style) {
            return Lighting.call("skyAlong", direction, roughness, xyz(style.vector("zenith")),
                    xyz(style.vector("horizon")), xyz(style.vector("ground")));
        }

        @Override
        public Expr over(Expr normal, StyleView style) {
            return Lighting.call("skyOver", normal, xyz(style.vector("zenith")), xyz(style.vector("horizon")),
                    xyz(style.vector("ground")));
        }
    };

    // --- lights ---

    /**
     * {@link SunStyle}, on all a surface is: its highlight, its coat and what is matt of it. Its direction is in the table, so
     * a day passes without a recompile.
     */
    public static final WorldShadelet.Light SUN = new WorldShadelet.Light() {
        @Override
        public String name() {
            return "sun";
        }

        @Override
        public StyleLayout style() {
            return SunStyleLayout.LAYOUT;
        }

        @Override
        public Expr radiance(WorldShadelet.LitPoint at, StyleView style, Bindings bindings) {
            return scale(mul(at.lit(toward(style)), xyz(style.vector("colour"))), style.scalar("intensity"));
        }

        @Override
        public WorldShadelet.Cast cast(WorldShadelet.LitPoint at, StyleView style) {
            return new WorldShadelet.Cast(toward(style), f(1e30), style.scalar("size"));
        }

        private static Expr toward(StyleView style) {
            return Expr.MathCall.normalize(v3(style.scalar("x"), style.scalar("y"), style.scalar("z")));
        }
    };

    /** {@link AmbientStyle}. For a world with no sky, or over one that is too dark: it gets everywhere, however shut in. */
    public static final WorldShadelet.Light AMBIENT = light("ambient", AmbientStyleLayout.LAYOUT, (at, style) ->
            at.litEvenly(xyz(style.vector("colour"))));

    // --- what a surface asks ---

    /** {@link ShadowRayStyle}: a marched ray, softer the wider the light and the farther what is in its way. */
    public static final WorldShadelet.Shadow SHADOW_RAY = new WorldShadelet.Shadow() {
        @Override
        public String name() {
            return "shadow-ray";
        }

        @Override
        public StyleLayout style() {
            return ShadowRayStyleLayout.LAYOUT;
        }

        @Override
        public Expr reaching(WorldShadelet.Asker at, WorldShadelet.Cast to, StyleView style, Space space) {
            return space.call(CoreWorld.class, "shadow.svl", "reaching", toInt(style.scalar("steps")), style.scalar("reach"),
                    style.scalar("trust"), at.seen(), at.but(), at.position(), at.smooth(), to.toward(), to.distance(), to.size(),
                    at.eps());
        }
    };

    /** {@link SkyConesStyle}: a few cones, each finding the sky it points at. */
    public static final WorldShadelet.Openness SKY_CONES = new WorldShadelet.Openness() {
        @Override
        public String name() {
            return "sky-cones";
        }

        @Override
        public StyleLayout style() {
            return SkyConesStyleLayout.LAYOUT;
        }

        @Override
        public Expr left(WorldShadelet.Asker at, StyleView style, Space space) {
            Expr cones = style.scalar("cones");
            return space.call(CoreWorld.class, "openness.svl", "left", toInt(at.mirrored() ? min(cones, f(1.0)) : cones), style.scalar("reach"),
                    at.environment(), at.seen(), at.but(), at.position(), at.smooth(), at.eps());
        }

        @Override
        public Expr shown(Expr left, Expr whole, Expr albedo, StyleView style, Space space) {
            return space.call(CoreWorld.class, "openness.svl", "bounced", left, whole, albedo, style.scalar("rest"));
        }
    };

    /** {@link MirrorRayStyle}: a marched ray, and what it meets, lit. */
    public static final WorldShadelet.Mirror MIRROR_RAY = new WorldShadelet.Mirror() {
        @Override
        public String name() {
            return "mirror-ray";
        }

        @Override
        public StyleLayout style() {
            return MirrorRayStyleLayout.LAYOUT;
        }

        @Override
        public Expr found(WorldShadelet.Asker at, WorldShadelet.Look look, StyleView style, Space space) {
            return space.call(CoreWorld.class, "mirror.svl", "found", toInt(style.scalar("steps")), style.scalar("reach"),
                    style.scalar("trust"), at.environment(), at.seen(), at.but(), at.position(), at.smooth(), at.eps(),
                    look.along(), look.roughness(), look.sky(), look.open());
        }
    };

    // --- composites ---

    /** {@link FogStyle}. */
    public static final WorldShadelet.Composite FOG = new WorldShadelet.Composite() {
        @Override
        public String name() {
            return "fog";
        }

        @Override
        public StyleLayout style() {
            return FogStyleLayout.LAYOUT;
        }

        @Override
        public Expr composite(Expr colour, WorldShadelet.Ray ray, StyleView style) {
            Expr left = Expr.MathCall.exp(neg(mul(style.scalar("density"), ray.distance())));
            return mix(xyz(style.vector("colour")), colour, broadcast(left, V3));
        }
    };

    /** {@link ToneStyle}: Reinhard's curve, {@code c / (1 + c)}, which brings any light into {@code [0, 1)}. */
    public static final WorldShadelet.Composite TONE = new WorldShadelet.Composite() {
        @Override
        public String name() {
            return "tone";
        }

        @Override
        public StyleLayout style() {
            return ToneStyleLayout.LAYOUT;
        }

        @Override
        public WorldShadelet.Where where() {
            return WorldShadelet.Where.DISPLAY;
        }

        @Override
        public Expr composite(Expr colour, WorldShadelet.Ray ray, StyleView style) {
            Expr exposed = scale(colour, style.scalar("exposure"));
            return new Expr.Binary(BinaryOp.DIV, exposed, add(exposed, v3(1, 1, 1)));
        }
    };

    /** All of them. */
    public static final List<WorldShadelet> ALL =
            List.of(SPHERE, BOX, FULL, MOVE, FOLD, TWIST, ROUND, SOLID, FINISH, COAT, FILM, RELIEF, SKY,
                    SUN, AMBIENT, SHADOW_RAY, SKY_CONES, MIRROR_RAY, FOG, TONE);

    /** A composition of {@link #ALL}, for a game to add its own to. */
    public static WorldComposition composition() {
        return WorldComposition.of(ALL);
    }

    // --- shorthand ---

    /** A true distance, with nothing for the materials. */
    private static Expr exact(Expr distance) {
        return v4(distance, f(1.0), f(0.0), f(0.0));
    }

    /** A map that stretches nothing. */
    private static Expr isometry(Expr point) {
        return v4(x(point), y(point), z(point), f(1.0));
    }

    private static WorldShadelet.Source source(String name, StyleLayout layout,
                                               BiFunction<Expr, StyleView, Expr> code) {
        return new WorldShadelet.Source() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public StyleLayout style() {
                return layout;
            }

            @Override
            public Expr sample(Expr point, StyleView style) {
                return code.apply(point, style);
            }
        };
    }

    private static WorldShadelet.Domain domain(String name, StyleLayout layout,
                                               BiFunction<Expr, StyleView, Expr> code) {
        return new WorldShadelet.Domain() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public StyleLayout style() {
                return layout;
            }

            @Override
            public Expr map(Expr point, StyleView style) {
                return code.apply(point, style);
            }
        };
    }

    private static WorldShadelet.Material material(String name, StyleLayout layout,
                                                   BiFunction<WorldShadelet.SurfaceVars, StyleView, Region> code) {
        return new WorldShadelet.Material() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public StyleLayout style() {
                return layout;
            }

            @Override
            public Region apply(WorldShadelet.MaterialPoint at, StyleView style, WorldShadelet.SurfaceVars surface) {
                return code.apply(surface, style);
            }
        };
    }

    private static WorldShadelet.Light light(String name, StyleLayout layout,
                                             BiFunction<WorldShadelet.LitPoint, StyleView, Expr> code) {
        return new WorldShadelet.Light() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public StyleLayout style() {
                return layout;
            }

            @Override
            public Expr radiance(WorldShadelet.LitPoint at, StyleView style, Bindings bindings) {
                return code.apply(at, style);
            }
        };
    }
}
