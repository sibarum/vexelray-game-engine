package dev.vexelray.game.render;

import dev.supirvast.vastir.core.Expr;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Write;

import java.util.List;
import java.util.Objects;

/**
 * A pass of a game's own over the whole picture, for its code to be compiled with the engine's: a game gives it to its
 * {@link WorldShaders}, and puts {@link WorldPipeline#pass} of it where it goes.
 *
 * <pre>{@code
 * static final WorldStage DUSK = new WorldStage("dusk", List.of(Read.of(WorldPipeline.AIR)), List.of(Write.of(DIM)), pixel ->
 *         pixel.call(Looks.class, "looks.svl", "dusk", pixel.picture(WorldPipeline.AIR)));
 * }</pre>
 *
 * @param reads  what it samples, all of it needed: its code is made before any pipeline it is in, so it cannot do without
 * @param writes the one colour it draws; none is the host's target, which it shows its colour in
 */
public record WorldStage(String name, List<Read> reads, List<Write> writes, Code code) {

    /** What a stage is at one pixel. */
    @FunctionalInterface
    public interface Code {
        /**
         * The {@code vec4} to write. Into the host's target it is a linear colour, whose alpha is not read: the stage encodes it,
         * and gives the pixel the depth of what is seen there if it reads {@link WorldPipeline#SEEN}.
         */
        Expr colour(Pixel pixel);
    }

    public WorldStage {
        Objects.requireNonNull(code, "code");
        if (name == null || name.isEmpty() || !name.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '-')) {
            throw new IllegalArgumentException("a stage is named in letters, digits and hyphens, not '" + name + "'");
        }
        reads = List.copyOf(reads);
        writes = List.copyOf(writes);
        for (Read read : reads) {
            if (!read.needed()) {
                throw new IllegalArgumentException("the stage '" + name + "' reads '" + read.picture().name() + "' if it is there, but its "
                        + "code is made before that is known: it reads it, or it does not");
            }
        }
        if (writes.size() > 1 || writes.stream().anyMatch(w -> w.picture().format().isDepth())) {
            throw new IllegalArgumentException("the stage '" + name + "' draws one colour, or into the host's target, not "
                    + writes.stream().map(Write::picture).toList());
        }
    }
}
