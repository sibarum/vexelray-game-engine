package dev.vexelray.game.render;

import dev.vexelray.game.render.pipeline.Picture;
import dev.vexelray.game.render.pipeline.Pipeline;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.target.AttachmentFormat;

import java.util.List;

/**
 * How the engine draws a world, for a game to use as it is or to change ({@link Pipeline#after}, {@link Pipeline#replace}):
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

    /** What is seen, lit: linear light, without a bound. */
    public static final Picture LIGHT = new Picture("light", AttachmentFormat.RGBA16F);

    /** The same as it reaches the eye. */
    public static final Picture AIR = new Picture("air", AttachmentFormat.RGBA16F);

    private WorldPipeline() {
    }

    /**
     * @param tables put together for {@code shaders}' composition; uploaded once
     * @param camera the placement, as {@link Camera#write} writes it, read in every frame. Numbers that are all 0, as a pane's
     *               are before they are first set, are no turn at the origin
     */
    public static Pipeline standard(WorldShaders shaders, WorldTables tables, Camera.Numbers camera) {
        WorldShared world = new WorldShared(tables, camera, shaders.lens());
        ClassLoader loader = shaders.getClass().getClassLoader();
        List<Write> surface = List.of(Write.over(SEEN), Write.over(SEEN_DEPTH));
        return Pipeline.of(
                new ScreenPass("march", List.of(), surface, shaders.march(), loader, world),
                new ShellPass("shells", surface, shaders.shells(), loader, world),
                new ScreenPass("light", List.of(Read.of(SEEN)), List.of(Write.of(LIGHT)), shaders.light(), loader, world),
                new ScreenPass("air", List.of(Read.of(SEEN), Read.of(LIGHT)), List.of(Write.of(AIR)), shaders.air(), loader,
                        world),
                // The second it finds is what it shows: the air's picture, or with no air, the light's.
                new ScreenPass("display", List.of(Read.of(SEEN), Read.ifThere(AIR), Read.of(LIGHT)), List.of(),
                        shaders.display(), loader, world));
    }
}
