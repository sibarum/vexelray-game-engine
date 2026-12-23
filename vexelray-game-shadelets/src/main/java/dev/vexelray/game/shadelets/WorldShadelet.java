package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.Region;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.ir.Ir;
import dev.vexelray.shader.Bindings;
import dev.vexelray.shader.Shading;
import dev.vexelray.shader.ShadingPoint;

import java.util.List;

/**
 * One piece of the world's uber shader. A game composes the shadelets it draws with ({@link WorldComposition}); an
 * object names the ones that make it in its {@link WorldLook}, and a world names its lights and composites in its
 * {@link Environment}.
 *
 * <p>Every role is <b>pure</b>: what it reads arrives as a parameter or through its {@link StyleView}, and it reads no
 * stage variable. That is what lets one shadelet draw a marched field and a mesh, and run on the CPU.
 *
 * <p>Distances are signed and <b>negative inside</b>, as vexelray-surface's are (the canvas's are positive inside).
 */
public sealed interface WorldShadelet {

    /** Unique in a composition and stable across builds, with no space in it: looks and the manifest use it. */
    String name();

    /** Its parameters. */
    default StyleLayout style() {
        return StyleLayout.NONE;
    }

    /**
     * Functions its code calls, added to the module once. Each is one object, the same at every call: a backend finds
     * a callee by identity, so two of one name are refused when the shader is composed.
     */
    default List<Function> helpers() {
        return List.of();
    }

    /** Makes a shape: a distance to its surface. */
    non-sealed interface Source extends WorldShadelet {
        /**
         * {@code vec4(distance, step, trapA, trapB)} at {@code point}, a {@code vec3} in the shape's own space.
         *
         * <ul>
         *   <li><b>step</b>, in {@code (0, 1]}, is how far a march may trust the distance: {@code distance * step} is
         *       never more than the true distance to the surface. A true distance field's is 1. An estimator that
         *       overestimates by at most {@code k} says {@code 1/k}.</li>
         *   <li><b>traps</b> are what the source leaves for materials: for a fractal, how near its orbit came to
         *       something. A source with nothing to say leaves 0.</li>
         * </ul>
         */
        Expr sample(Expr point, StyleView style);
    }

    /** Changes a shape: the space it is in, or its distance. */
    sealed interface Modifier extends WorldShadelet {
    }

    /** A modifier of space: it moves the point a shape is asked at. Fold, twist, repeat. */
    non-sealed interface Domain extends Modifier {
        /**
         * {@code vec4(point', keep)}: where {@code point} is in the space of what this modifies, and what is left of
         * the step for it. {@code keep} is 1 over the most this map stretches a length, anywhere on the way from
         * {@code point} to the surface; a map that only moves, turns or mirrors keeps 1.
         */
        Expr map(Expr point, StyleView style);
    }

    /** A modifier of distance: round, shell, displace. */
    non-sealed interface Reshape extends Modifier {
        /**
         * The new {@code vec4(distance, step, trapA, trapB)}. One that makes the distance change faster lowers
         * {@code step} to match.
         *
         * @param sample what the source and the reshapes before this left
         * @param point  the point in the object's space, before any {@link Domain} moved it
         */
        Expr reshape(Expr sample, Expr point, StyleView style);
    }

    /** Says what a surface is made of. */
    non-sealed interface Material extends WorldShadelet {
        /**
         * Statements that change {@code surface}. An object's materials run in order, each over what the one before it
         * left, so a later one may tint, wet or cover an earlier.
         */
        Region apply(MaterialPoint at, StyleView style, SurfaceVars surface);
    }

    /** Lights a surface. A world's lights add up. */
    non-sealed interface Light extends WorldShadelet {
        /**
         * The linear radiance this light sends to the eye from {@code at}, a {@code vec3}: as a rule
         * {@link LitPoint#lit} of where the light is, times what it is.
         */
        Expr radiance(LitPoint at, StyleView style, Bindings bindings);

        /** Where it comes from, for its shadows; null for one that throws none, since it comes from nowhere. */
        default Cast cast(LitPoint at, StyleView style) {
            return null;
        }

        /**
         * One of vexelray-shader's lighting models as a light. Its numbers are in its code, so changing them is a new
         * composition; a light with a style changes with a table write.
         */
        static Light of(Shading shading) {
            String name = "shading:" + shading.id();
            return new Light() {
                @Override
                public String name() {
                    return name;
                }

                @Override
                public Expr radiance(LitPoint at, StyleView style, Bindings bindings) {
                    return shading.shade(at.point(), bindings);
                }
            };
        }
    }

    /** What is all around a world: what a ray that meets nothing sees, and what surfaces mirror. A world has one, or none. */
    non-sealed interface Sky extends WorldShadelet {
        /**
         * The linear light from along {@code direction}, unit, as a mirror of {@code roughness} finds it: at 0 the sky as it
         * is, above that averaged as widely as such a mirror looks.
         */
        Expr along(Expr direction, Expr roughness, StyleView style);

        /** What a white matt surface shows of it, whose unit normal is {@code normal}: its average by the cosine. */
        Expr over(Expr normal, StyleView style);
    }

    /**
     * Answers how much of a light gets to a surface. A world names one ({@link Environment#shaded}); with none, all of it does.
     */
    non-sealed interface Shadow extends WorldShadelet {
        /** 0, none of it, to 1. {@code to} is where the light is from {@code at}, as the light says ({@link Light#cast}). */
        Expr reaching(Asker at, Cast to, StyleView style, Space space);
    }

    /** Answers how much of the sky over a surface is there for it. With none in a world, all of it is. */
    non-sealed interface Openness extends WorldShadelet {
        /** What is left, 0 to 1: a {@code vec4} of the red, the green and the blue of it, and then of it all. */
        Expr left(Asker at, StyleView style, Space space);

        /**
         * What a matt surface of colour {@code albedo} shows of it ({@code vec3}): {@code whole}, which is all of the sky over it, as
         * far as it is {@code left}. An answer may add what the things in the way send on themselves.
         */
        default Expr shown(Expr left, Expr whole, Expr albedo, StyleView style, Space space) {
            return Ir.mul(whole, Ir.xyz(left));
        }
    }

    /** Answers what a mirror finds. With none in a world, the sky, as much as there is over it. */
    non-sealed interface Mirror extends WorldShadelet {
        /** The linear light that comes to {@code at} from along {@code look} ({@code vec3}). */
        Expr found(Asker at, Look look, StyleView style, Space space);
    }

    /**
     * The surface a question is asked from, all as shader expressions.
     *
     * @param environment the world's (an int)
     * @param seen        where the tables have the list of what there is to see (an int): where it starts, and how many are in it
     * @param but         the object whose own convex shell the point is on, so that nothing that leaves it meets it again (an int),
     *                    or -1
     * @param position    the point in the world ({@code vec3})
     * @param smooth      the unit normal of the surface as it lies, whatever its relief ({@code vec3})
     * @param eps         how wide a pixel is there
     * @param mirrored    whether it is a surface seen in a mirror. This is known as the code is made, so what an answer does not
     *                    do there is not in the shader, where a number in the tables only skips it
     */
    record Asker(Expr environment, Expr seen, Expr but, Expr position, Expr smooth, Expr eps, boolean mirrored) {
    }

    /**
     * Where a mirror looks.
     *
     * @param along     unit; for a rough one, about where most of what it shows comes from ({@code vec3})
     * @param roughness 0 to 1
     * @param sky       what it finds if there is only the sky ({@code vec3})
     * @param open      how much of the sky over it is left, 0 to 1
     */
    record Look(Expr along, Expr roughness, Expr sky, Expr open) {
    }

    /** Changes the colour that reaches the eye: fog, glow, tone. A world's composites run in order, those of the air first. */
    non-sealed interface Composite extends WorldShadelet {
        /** The new linear colour, a {@code vec3}. */
        Expr composite(Expr colour, Ray ray, StyleView style);

        /** Whether it is of the light on its way, or of how that is shown. */
        default Where where() {
            return Where.AIR;
        }
    }

    /** Where in a frame a composite is. */
    enum Where {
        /** Between a surface and the eye, in light without a bound: fog. Other passes may come after it. */
        AIR,
        /** What the eye, or a film, makes of what reached it: tone. */
        DISPLAY
    }

    /**
     * Where a material is asked, all as shader expressions.
     *
     * @param position the point in the world ({@code vec3})
     * @param local    the point in the object's space, which a pattern that moves with it is made in ({@code vec3})
     * @param normal   the unit normal ({@code vec3})
     * @param view     the unit direction to the eye ({@code vec3})
     * @param sample   what the object's source and modifiers left there, traps included ({@code vec4}); all 0 on a mesh
     */
    record MaterialPoint(Expr position, Expr local, Expr normal, Expr view, Expr sample) {

        /** The source's first trap. */
        public Expr trapA() {
            return new Expr.VectorExtract(sample, 2);
        }

        /** The source's second trap. */
        public Expr trapB() {
            return new Expr.VectorExtract(sample, 3);
        }
    }

    /**
     * What a surface is made of, as the locals a material reads and assigns.
     *
     * @param albedo    linear base colour ({@code vec3}); white before the first material
     * @param roughness 0 to 1; 1 before the first material
     * @param metallic  0 to 1; 0 before the first material
     * @param emission  linear light it gives off, whatever the lights do ({@code vec3}); 0 before the first material
     * @param ior       what a surface without metal bends light by; 1.5 before the first material ({@link FinishStyle})
     * @param coat      {@link CoatStyle}'s two ({@code vec2}); 0, none, before the first material
     * @param film      {@link FilmStyle}'s two ({@code vec2}); 0, none, before the first material
     * @param relief    how the lit normal leans with the traps, as {@link ReliefStyle}'s four ({@code vec4}); 0, not at all,
     *                  before the first material
     */
    record SurfaceVars(LocalVar albedo, LocalVar roughness, LocalVar metallic, LocalVar emission, LocalVar ior,
                       LocalVar coat, LocalVar film, LocalVar relief) {
    }

    /**
     * Where a light is asked, when the materials are done.
     *
     * @param point   for a light with a model of its own
     * @param surface the {@code Surface} of {@code light.svl}, which has the rest: coat, film and all
     */
    record LitPoint(ShadingPoint point, Expr surface) {

        /**
         * What a light of strength 1 sends to the eye from here ({@code vec3}): the engine's surface, whole. Strength 1 is what
         * a white matt surface facing the light shows as 1.
         *
         * @param toward the unit direction to the light ({@code vec3})
         */
        public Expr lit(Expr toward) {
            return Lighting.call("lit", surface, toward);
        }

        /** The same of a light as strong from everywhere, {@code vec3}. */
        public Expr litEvenly(Expr light) {
            return Lighting.call("litAround", surface, light, light, light);
        }
    }

    /**
     * Where a light is, from a point it lights, as what stands in its way is looked for.
     *
     * @param toward   the unit direction to it ({@code vec3})
     * @param distance how far it is; past any reach for one that is nowhere, as a sun
     * @param size     how wide it is from there: the tangent of half the angle it fills
     */
    record Cast(Expr toward, Expr distance, Expr size) {
    }

    /**
     * The ray a colour came along.
     *
     * @param direction unit, from the eye ({@code vec3})
     * @param distance  how far to what it met; the far plane where it met nothing
     */
    record Ray(Expr direction, Expr distance) {
    }
}
