package dev.vexelray.game.render;

import dev.vexelray.game.render.pipeline.Pass;
import dev.vexelray.game.render.pipeline.PassContext;
import dev.vexelray.game.render.pipeline.Picture;
import dev.vexelray.game.render.pipeline.Pipeline;
import dev.vexelray.game.render.pipeline.Plan;
import dev.vexelray.game.render.pipeline.Read;
import dev.vexelray.game.render.pipeline.Scale;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.target.AttachmentFormat;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a pipeline makes of its passes, and what it refuses and says of them. No device. */
class PipelineTest {

    private static final Picture SEEN = new Picture("seen", AttachmentFormat.RGBA32F);
    private static final Picture DEPTH = new Picture("depth", AttachmentFormat.DEPTH32F);
    private static final Picture LIGHT = new Picture("light", AttachmentFormat.RGBA16F);
    private static final Picture SKY = new Picture("sky", AttachmentFormat.R8_UNORM, Scale.HALF);

    private record Said(String name, List<Read> reads, List<Write> writes) implements Pass {
        @Override
        public Drawing make(PassContext context) {
            throw new AssertionError("nothing is drawn here");
        }
    }

    private static final Pass MARCH = new Said("march", List.of(), List.of(Write.over(DEPTH), Write.over(SEEN)));
    private static final Pass SHELLS = new Said("shells", List.of(), List.of(Write.over(SEEN), Write.over(DEPTH)));
    private static final Pass LIT = new Said("light", List.of(Read.of(SEEN), Read.ifThere(SKY)), List.of(Write.of(LIGHT)));
    private static final Pass SHOWN = new Said("display", List.of(Read.of(LIGHT)), List.of());
    private static final Pass LOOKS_UP = new Said("sky", List.of(Read.of(SEEN)), List.of(Write.of(SKY)));
    private static final Pipeline STANDARD = Pipeline.of(MARCH, SHELLS, LIT, SHOWN);

    private static List<String> names(Pipeline pipeline) {
        return pipeline.passes().stream().map(Pass::name).toList();
    }

    private static List<String> drawn(Pipeline pipeline) {
        return pipeline.plan().steps().stream().map(s -> s.pass().name()).toList();
    }

    @Test
    void aPassGoesWhereItIsPut() {
        assertEquals(List.of("march", "shells", "sky", "light", "display"), names(STANDARD.before("light", LOOKS_UP)));
        assertEquals(List.of("march", "shells", "sky", "light", "display"), names(STANDARD.after("shells", LOOKS_UP)));
        assertEquals(List.of("march", "sky", "light", "display"), names(STANDARD.replace("shells", LOOKS_UP)));
        assertEquals(List.of("shells", "light", "display"), names(STANDARD.without("march")));
        assertEquals(List.of("march", "shells", "light", "display"), names(STANDARD), "it is a value, and none of that changed it");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> STANDARD.after("lights", LOOKS_UP)).getMessage()
                .contains("[march, shells, light, display]"));
    }

    @Test
    void theFirstToDrawAPictureFindsItClearedAndTheNextFindsWhatIsThere() {
        Plan plan = STANDARD.plan();
        assertEquals(List.of(SEEN, DEPTH), plan.steps().getFirst().writes(), "the colours, then the depth");
        assertEquals(1, plan.steps().getFirst().colours());
        assertTrue(plan.steps().getFirst().hasDepth());
        assertEquals(0, plan.steps().getFirst().kept());
        assertEquals(0b11, plan.steps().get(1).kept());
        assertTrue(plan.steps().getLast().last());
        assertEquals(0, STANDARD.without("march").plan().steps().getFirst().kept(), "with the first gone, the second begins");
        Pass depthOnly = new Said("before", List.of(), List.of(Write.of(DEPTH)));
        assertEquals(0b10, STANDARD.before("march", depthOnly).plan().steps().get(1).kept(), "the depth, and not the colour");
    }

    @Test
    void whatIsReadIfItIsThereIsThereOnlyWhenDrawn() {
        assertEquals(List.of(Read.of(SEEN)), STANDARD.plan().steps().get(2).reads());
        assertEquals(List.of(Read.of(SEEN), Read.ifThere(SKY)),
                STANDARD.before("light", LOOKS_UP).plan().steps().get(3).reads());
    }

    @Test
    void whatNobodyReadsIsNotDrawn() {
        Pass alone = new Said("alone", List.of(Read.of(SKY)), List.of(Write.of(new Picture("x", AttachmentFormat.R8_UNORM))));
        Pipeline pipeline = STANDARD.after("light", alone).after("light", LOOKS_UP)
                .replace("light", new Said("light", List.of(Read.of(SEEN)), List.of(Write.of(LIGHT))));
        assertEquals(List.of("march", "shells", "light", "display"), drawn(pipeline));
        assertEquals(List.of("sky", "alone"), pipeline.plan().leftOut(), "nor what only that reads");
    }

    private static void refused(Pipeline pipeline, String... said) {
        String message = assertThrows(IllegalArgumentException.class, pipeline::plan).getMessage();
        for (String part : said) {
            assertTrue(message.contains(part), part + " is not in: " + message);
        }
    }

    @Test
    void whatIsWrongIsSaidByName() {
        refused(STANDARD.without("light"), "'display' reads 'light', which nothing draws");
        refused(STANDARD.after("light", LOOKS_UP), "'light' reads 'sky', which is not drawn until 'sky'");
        refused(STANDARD.after("shells", new Said("mesh", List.of(), List.of(Write.of(SEEN)))),
                "'mesh' begins 'seen', which 'march' has drawn", "Write.over");
        refused(STANDARD.replace("light", new Said("light", List.of(Read.of(new Picture("seen", AttachmentFormat.RGBA16F))),
                List.of(Write.of(LIGHT)))), "'light' has 'seen' (RGBA16F", "RGBA32F", "to 'march'");
        Picture late = new Picture("late", AttachmentFormat.R8_UNORM);
        refused(STANDARD.after("display", new Said("after", List.of(), List.of(Write.of(late))))
                        .after("after", new Said("again", List.of(Read.of(late)), List.of())),
                "'after' draws 'late'", "after 'display'", "the host's target");
        refused(STANDARD.without("display"), "no pass draws into the host's target");
        refused(STANDARD.after("shells", MARCH), "two passes are named 'march'");
        refused(STANDARD.after("light", new Said("blur", List.of(Read.of(LIGHT)), List.of(Write.over(LIGHT)))),
                "'blur' reads 'light' while it draws it");
        refused(STANDARD.after("shells", new Said("both", List.of(), List.of(Write.over(SEEN), Write.of(SKY)))),
                "'both' draws 'seen'", "not of one size");
    }

    @Test
    void aSizeIsASharedOneOrItsOwn() {
        assertThrows(IllegalArgumentException.class, () -> Scale.of(0));
        assertThrows(IllegalArgumentException.class, () -> Scale.fixed(0, 4));
        assertThrows(IllegalArgumentException.class, () -> new Picture("x", AttachmentFormat.SWAPCHAIN));
    }

    /** The runner is to be another repository's some day: it knows the stack, and nothing of the engine. */
    @Test
    void theRunnerKnowsNothingOfWorlds() throws IOException {
        Pattern engine = Pattern.compile("dev/vexelray/game/(?!render/pipeline/)");
        Path classes = Path.of("target/classes/dev/vexelray/game/render/pipeline");
        try (var files = Files.list(classes)) {
            List<Path> all = files.filter(f -> f.toString().endsWith(".class")).toList();
            assertTrue(all.size() > 8, "they are here: " + all);
            for (Path file : all) {
                assertFalse(engine.matcher(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1)).find(),
                        file + " uses something of the engine's");
            }
        }
    }
}
