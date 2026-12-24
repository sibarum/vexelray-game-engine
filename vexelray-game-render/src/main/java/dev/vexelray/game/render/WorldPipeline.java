package dev.vexelray.game.render;

import dev.supirvast.vastir.shader.ShaderSource;
import dev.vexelray.game.render.pipeline.Pass;
import dev.vexelray.game.render.pipeline.PassContext;
import dev.vexelray.game.render.pipeline.Picture;
import dev.vexelray.game.render.pipeline.Pipeline;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.game.shadelets.Question;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.target.AttachmentFormat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * How a world is drawn. {@link #standard} is the engine's way, for a game to use as it is or to change ({@link Pipeline#after},
 * {@link Pipeline#replace}) with {@link #pass passes} of its own:
 *
 * <pre>
 * march, shells  what is at each pixel     into {@link #SEEN} and {@link #SEEN_DEPTH}
 * light          it lit, and the sky       into {@link #LIGHT}
 * air            the fog before it         into {@link #AIR}
 * display        tone and sRGB             into the host's target, with its depth
 * </pre>
 *
 * The names of these passes and pictures are what a game's own say to go among them, so they stay.
 */
public final class WorldPipeline {

    /** What is seen at each pixel, as {@link dev.vexelray.game.shadelets.Seen} has it: 0 for nothing. */
    public static final Picture SEEN = new Picture("seen", AttachmentFormat.RGBA32F);

    /** How deep that is, in the lens's convention: what ways of drawing hide each other by. */
    public static final Picture SEEN_DEPTH = new Picture("seen depth", AttachmentFormat.DEPTH32F);

    private static final Picture SHADOW = new Picture("shadow", AttachmentFormat.RGBA16F);
    private static final Picture SKY = new Picture("sky", AttachmentFormat.RGBA16F);
    private static final Picture MIRROR = new Picture("mirror", AttachmentFormat.RGBA16F);

    /** What is seen, lit: linear light, without a bound. */
    public static final Picture LIGHT = new Picture("light", AttachmentFormat.RGBA16F);

    /** The same as it reaches the eye. */
    public static final Picture AIR = new Picture("air", AttachmentFormat.RGBA16F);

    private final WorldShaders shaders;
    private final WorldShared world;
    private final ClassLoader loader;

    /**
     * @param shaders what draws it, the game's own stages among them
     * @param tables  put together for {@code shaders}' composition; uploaded once
     * @param camera  the placement, as {@link Camera#write} writes it, read in every frame. Numbers that are all 0, as a pane's
     *                are before they are first set, are no turn at the origin
     */
    public WorldPipeline(WorldShaders shaders, WorldTables tables, Camera.Numbers camera) {
        this.shaders = shaders;
        this.world = new WorldShared(tables, camera, shaders.lens());
        this.loader = shaders.getClass().getClassLoader();
    }

    /**
     * Where an answer to a question of every surface seen is kept, a {@code vec4} as {@link Question} says. A stage that draws one,
     * at this size or another, answers it for the light, which then does not ask.
     */
    public static Picture answer(Question question) {
        return switch (question) {
            case SHADOW -> SHADOW;
            case SKY -> SKY;
            case MIRROR -> MIRROR;
        };
    }

    /** A stage of the game's own, which {@code shaders} was given, over this world: to go where its name says in a pipeline. */
    public Pass pass(WorldStage stage) {
        return new ScreenPass(stage.name(), stage.reads(), stage.writes(), shaders.stage(stage), loader, world);
    }

    /** The engine's own passes, in their order. */
    public Pipeline standard() {
        List<Write> surface = List.of(Write.over(SEEN), Write.over(SEEN_DEPTH));
        List<Read> lit = new ArrayList<>(List.of(Read.of(SEEN)));
        shaders.answers().values().forEach(answer -> lit.add(Read.ifThere(answer)));
        return Pipeline.of(
                new ScreenPass("march", List.of(), surface, shaders.march(), loader, world),
                new ShellPass("shells", surface, shaders.shells(), loader, world),
                new ScreenPass("light", List.copyOf(lit), List.of(Write.of(LIGHT)), this::light, loader, world),
                new ScreenPass("air", List.of(Read.of(SEEN), Read.of(LIGHT)), List.of(Write.of(AIR)), shaders.air(), loader,
                        world),
                // The second it finds is what it shows: the air's picture, or with no air, the light's.
                new ScreenPass("display", List.of(Read.of(SEEN), Read.ifThere(AIR), Read.of(LIGHT)), List.of(),
                        shaders.display(), loader, world));
    }

    /** The light for a pipeline that has these pictures. */
    private ShaderSource light(PassContext context) {
        return shaders.light(shaders.answers().entrySet().stream().filter(a -> context.has(a.getValue())).map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet()));
    }
}
