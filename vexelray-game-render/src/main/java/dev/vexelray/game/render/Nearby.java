package dev.vexelray.game.render;

import dev.supirvast.lang.Lang;
import dev.supirvast.lang.Unit;
import dev.supirvast.vastir.core.Expr;
import dev.supirvast.vastir.core.Function;
import dev.vexelray.game.shadelets.Seen;

import java.util.List;

/** {@code nearby.svl}: pictures of one size read at the pixels of another. */
final class Nearby {

    private static final Unit CODE = Lang.load(Nearby.class, "nearby.svl", Seen.functions().toArray(Function[]::new));

    private Nearby() {
    }

    static List<Function> functions() {
        return CODE.functions();
    }

    static Expr call(String function, Expr... arguments) {
        return new Expr.Call(CODE.function(function), List.of(arguments));
    }
}
