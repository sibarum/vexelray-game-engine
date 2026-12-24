package dev.vexelray.game.demo;

import dev.vexelray.game.render.WorldPipeline;
import dev.vexelray.game.render.WorldStage;
import dev.vexelray.game.render.pipeline.Pipeline;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Scale;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.game.shadelets.Question;

import java.util.List;

import static dev.vexelray.ir.Ir.f;
import static dev.vexelray.ir.Ir.lt;
import static dev.vexelray.ir.Ir.v4;
import static dev.vexelray.ir.Ir.xyz;

/**
 * Three changes to how the demo is drawn, each a stage of its own beside the engine's. {@code -Dlook} names the ones to have, with
 * commas between: {@code half-sky}, {@code outline}, {@code night}. With none it is the engine's picture.
 */
final class Looks {

    /** What is left of the sky, looked for at a quarter of the pixels. */
    static final WorldStage HALF_SKY = new WorldStage("half-sky", List.of(Read.of(WorldPipeline.SEEN)),
            List.of(Write.of(WorldPipeline.answer(Question.SKY).at(Scale.HALF))), pixel -> pixel.answer(Question.SKY));

    /** A dark line where a thing ends before what is behind it, over the light, so there is air before it. */
    static final WorldStage OUTLINE = new WorldStage("outline", List.of(Read.of(WorldPipeline.SEEN)),
            List.of(Write.over(WorldPipeline.LIGHT)), pixel -> {
        pixel.leave(lt(pixel.call(Looks.class, "looks.svl", "outline", pixel.seen(),
                pixel.picture(WorldPipeline.SEEN, pixel.beside(-1, 0)), pixel.picture(WorldPipeline.SEEN, pixel.beside(1, 0)),
                pixel.picture(WorldPipeline.SEEN, pixel.beside(0, -1)), pixel.picture(WorldPipeline.SEEN, pixel.beside(0, 1))),
                f(0.5)));
        return v4(0.004, 0.004, 0.008, 1);
    });

    /** In place of the display. */
    static final WorldStage NIGHT = new WorldStage("night", List.of(Read.of(WorldPipeline.SEEN), Read.of(WorldPipeline.AIR)),
            List.of(), pixel -> pixel.call(Looks.class, "looks.svl", "night", xyz(pixel.picture(WorldPipeline.AIR)), pixel.at(), f(720)));

    static final WorldStage[] ALL = {HALF_SKY, OUTLINE, NIGHT};

    private Looks() {
    }

    /** The engine's pipeline with these looks, their names as {@code -Dlook} has them. */
    static Pipeline of(WorldPipeline world, String names) {
        Pipeline pipeline = world.standard();
        for (String name : names.split(",")) {
            pipeline = switch (name.strip()) {
                case "" -> pipeline;
                case "half-sky" -> pipeline.before("light", world.pass(HALF_SKY));
                case "outline" -> pipeline.after("light", world.pass(OUTLINE));
                case "night" -> pipeline.replace("display", world.pass(NIGHT));
                default -> throw new IllegalArgumentException("no look is named '" + name.strip() + "': there are half-sky, "
                        + "outline and night");
            };
        }
        return pipeline;
    }
}
