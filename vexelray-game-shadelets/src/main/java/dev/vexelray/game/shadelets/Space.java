package dev.vexelray.game.shadelets;

import dev.supirvast.lang.Lang;
import dev.supirvast.lang.Unit;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The world as an answer to a surface's question asks about it ({@link WorldShadelet.Shadow}, {@link WorldShadelet.Openness},
 * {@link WorldShadelet.Mirror}): code in the shader language that declares, as {@code extern}, whichever of these it wants.
 *
 * <pre>
 * table(at: i32) -> f32                                         the world's tables
 * distanceAt(object: i32, p: vec3) -> vec4                      an object's distance, its step and its traps
 * shellAt(object: i32, p: vec3) -> f32                          how far outside its shell a point is
 * beyondAt(object: i32, p: vec3) -> f32                         no more than that, for far less
 * ballAround(object: i32) -> vec4                               the ball its shell is in: its middle, and how far it reaches
 * skyAt(environment: i32, along: vec3, roughness: f32) -> vec3  the light of the sky
 * litAt(object: i32, p: vec3, view: vec3, sample: vec4, environment: i32, eps: f32) -> vec3
 *                                                               what an object sends along view: for a mirror's answer alone
 * </pre>
 */
public final class Space {

    /** The names of what there is to ask, but for {@code litAt}. */
    static final Set<String> NAMES = Set.of("table", "distanceAt", "shellAt", "beyondAt", "ballAround", "skyAt");

    private record File(Class<?> owner, String name) {
    }

    private final Space wider;
    private final List<Function> given;
    private final Map<File, Unit> loaded = new LinkedHashMap<>();

    /** One that gives {@code given}, by their names. */
    Space(List<Function> given) {
        this(null, given);
    }

    /** One where there is more to ask; a file {@code within} has called into already is not loaded again. */
    Space(Space within, List<Function> given) {
        this.wider = within;
        this.given = List.copyOf(given);
    }

    /** {@code function} of the resource {@code file} beside {@code owner}, of {@code arguments}. */
    public Expr call(Class<?> owner, String file, String function, Expr... arguments) {
        File at = new File(owner, file);
        Unit unit = wider == null ? null : wider.loaded.get(at);
        if (unit == null) {
            unit = loaded.computeIfAbsent(at, f -> Lang.load(owner, file, given.toArray(Function[]::new)));
        }
        return new Expr.Call(unit.function(function), List.of(arguments));
    }

    /** Every function of the files called into, and what they were given, for a module that has the world's as well. */
    public List<Function> functions() {
        Set<Function> all = new LinkedHashSet<>();
        loaded.values().forEach(u -> all.addAll(u.functions()));
        return new ArrayList<>(all);
    }
}
