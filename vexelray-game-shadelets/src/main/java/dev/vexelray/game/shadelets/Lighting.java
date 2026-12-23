package dev.vexelray.game.shadelets;

import dev.supirvast.lang.Lang;
import dev.supirvast.lang.Unit;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.supirvast.vastir.type.Type;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** {@code light.svl} for the Java that composes a world: how a surface sends light on, and the sky. */
final class Lighting {

    static final Unit CODE = Lang.load(Lighting.class, "light.svl");

    /** The struct a surface is to that code. */
    static final Type.Struct SURFACE = CODE.program().struct("Surface");

    private Lighting() {
    }

    /** What any world's {@code shade} calls. */
    static List<Function> functions() {
        Set<Function> all = new LinkedHashSet<>();
        for (String name : List.of("lit", "litAround", "straightOn", "mostlyAlong")) {
            all.addAll(CODE.with(name));
        }
        return List.copyOf(all);
    }

    static Expr call(String function, Expr... arguments) {
        return new Expr.Call(CODE.function(function), List.of(arguments));
    }

    /** One member of a struct, by its name. */
    static Expr part(Expr of, String member) {
        var members = ((Type.Struct) of.type()).members();
        for (int k = 0; k < members.size(); k++) {
            if (members.get(k).name().equals(member)) {
                return new Expr.Extract(of, k);
            }
        }
        throw new IllegalArgumentException(of.type() + " has no " + member);
    }
}
