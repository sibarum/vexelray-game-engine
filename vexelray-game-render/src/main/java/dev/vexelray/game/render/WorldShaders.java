package dev.vexelray.game.render;

import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.shader.ContentHash;
import dev.supirvast.vastir.shader.ShaderBundle;
import dev.supirvast.vastir.shader.ShaderSource;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.shader.Lens;

import java.util.List;
import java.util.Objects;

/**
 * The fragment stages of the standard passes over one composition. A game subclasses it, with a public no-argument constructor
 * saying what its world is composed of, and its build (the supirvast plugin's {@code compile-shaders}) lowers them all to SPIR-V
 * ahead of time.
 *
 * <pre>{@code
 * public static final class Shaders extends WorldShaders {
 *     public Shaders() {
 *         super(COMPOSITION, LENS, March.DEFAULT, March.DEFAULT);
 *     }
 * }
 * }</pre>
 */
public abstract class WorldShaders implements ShaderBundle {

    /** Named by its code, so SPIR-V compiled from any other is never loaded for it: nobody has a revision to move. */
    private record Code(String name, CoreModule module) implements ShaderSource {
    }

    private final WorldComposition composition;
    private final Lens lens;
    private final March march;
    private final March shells;
    private Code marching;
    private Code shelled;
    private Code light;
    private Code air;
    private Code display;

    /**
     * @param march  how hard the march over the whole picture tries
     * @param shells how hard the marches within shells do. Both look for detail as small, since what is met is lit alike
     */
    protected WorldShaders(WorldComposition composition, Lens lens, March march, March shells) {
        this.composition = Objects.requireNonNull(composition, "composition");
        this.lens = Objects.requireNonNull(lens, "lens");
        this.march = Objects.requireNonNull(march, "march");
        this.shells = Objects.requireNonNull(shells, "shells");
        if (march.closest() != shells.closest()) {
            throw new IllegalArgumentException("what both marches meet is lit by one pass, so they look for detail as small, not "
                    + march.closest() + " and " + shells.closest());
        }
    }

    public final WorldComposition composition() {
        return composition;
    }

    /** What it projects through: a {@link Camera} of this picture has this lens, and so has every other technique in it. */
    public final Lens lens() {
        return lens;
    }

    @Override
    public final synchronized List<ShaderSource> shaders() {
        if (marching == null) {
            WorldComposition.Functions world = composition.functions(WorldCode.TABLES);
            marching = named("march", WorldCode.march(world, lens, march));
            shelled = named("shells", ShellCode.fragment(world, lens, shells));
            light = named("light", WorldCode.light(world, lens, march));
            air = named("air", WorldCode.air(world, lens));
            display = named("display", WorldCode.display(world, lens));
        }
        return List.of(marching, shelled, light, air, display);
    }

    private static Code named(String pass, CoreModule module) {
        return new Code("world-" + pass + ".frag." + ContentHash.of(module), module);
    }

    final ShaderSource march() {
        shaders();
        return marching;
    }

    final ShaderSource shells() {
        shaders();
        return shelled;
    }

    final ShaderSource light() {
        shaders();
        return light;
    }

    final ShaderSource air() {
        shaders();
        return air;
    }

    final ShaderSource display() {
        shaders();
        return display;
    }
}
