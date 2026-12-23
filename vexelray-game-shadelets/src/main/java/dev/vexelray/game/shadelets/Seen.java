package dev.vexelray.game.shadelets;

import dev.supirvast.lang.Lang;
import dev.supirvast.lang.Unit;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What is seen at a pixel, as every way of drawing a thing writes it and everything after reads it ({@code seen.svl}): a
 * {@code vec4} of the object's name, its distance along the ray, and its normal in two. Whatever writes this is lit, and is in
 * the air, as anything else is.
 *
 * <p>A pixel of nothing is all 0. An object's name is a whole number, exact to 2^24, so it is kept in 32-bit floats and never
 * blended.
 */
public final class Seen {

    private static final Unit CODE = Lang.load(Seen.class, "seen.svl");

    private Seen() {
    }

    /** What the expressions here call, for a shader's module. */
    public static List<Function> functions() {
        Set<Function> all = new LinkedHashSet<>();
        for (String name : List.of("seen", "objectOf", "normalOf")) {
            all.addAll(CODE.with(name));
        }
        return List.copyOf(all);
    }

    /** What to write of {@code object} (an int), met {@code along} a ray, its unit normal {@code normal}. */
    public static Expr of(Expr object, Expr along, Expr normal) {
        return new Expr.Call(CODE.function("seen"), List.of(object, along, normal));
    }

    /** The object, an int; 0 for nothing. */
    public static Expr object(Expr seen) {
        return new Expr.Call(CODE.function("objectOf"), List.of(seen));
    }

    /** How far along the ray it is; 0 for nothing. */
    public static Expr along(Expr seen) {
        return new Expr.VectorExtract(seen, 1);
    }

    /** Its unit normal. */
    public static Expr normal(Expr seen) {
        return new Expr.Call(CODE.function("normalOf"), List.of(seen));
    }
}
