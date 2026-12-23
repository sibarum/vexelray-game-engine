package dev.vexelray.game.shadelets;

import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.core.LocalVar;
import dev.supirvast.vastir.core.Region;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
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
        /** The linear radiance this light sends to the eye from {@code point}, a {@code vec3}. */
        Expr radiance(ShadingPoint point, StyleView style, Bindings bindings);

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
                public Expr radiance(ShadingPoint point, StyleView style, Bindings bindings) {
                    return shading.shade(point, bindings);
                }
            };
        }
    }

    /** Changes the colour that reaches the eye: fog, glow, tone. A world's composites run in order. */
    non-sealed interface Composite extends WorldShadelet {
        /** The new linear colour, a {@code vec3}. */
        Expr composite(Expr colour, Ray ray, StyleView style);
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
     * @param relief    how the lit normal leans with the traps, as {@link ReliefStyle}'s four ({@code vec4}); 0, not at all,
     *                  before the first material
     */
    record SurfaceVars(LocalVar albedo, LocalVar roughness, LocalVar metallic, LocalVar emission, LocalVar relief) {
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
