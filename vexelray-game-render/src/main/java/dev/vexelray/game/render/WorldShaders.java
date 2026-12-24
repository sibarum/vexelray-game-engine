package dev.vexelray.game.render;

import dev.supirvast.vastir.core.CoreModule;
import dev.supirvast.vastir.shader.ContentHash;
import dev.supirvast.vastir.shader.ShaderBundle;
import dev.supirvast.vastir.shader.ShaderSource;
import dev.vexelray.game.render.pipeline.Picture;
import dev.vexelray.game.render.pipeline.Write;
import dev.vexelray.game.shadelets.Question;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.shader.Lens;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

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
 *
 * Passes of its own go after those ({@link WorldStage}). One that draws an answer ({@link WorldPipeline#answer}) has the light
 * compiled as well for a pipeline that has it.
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
    private final List<WorldStage> stages;
    private final SortedMap<Question, Picture> answers = new TreeMap<>();
    private final Map<Set<Question>, Code> lights = new LinkedHashMap<>();
    private final Map<String, Code> own = new LinkedHashMap<>();
    private Code air;
    private Code display;

    /**
     * @param march  how hard the march over the whole picture tries
     * @param shells how hard the marches within shells do. Both look for detail as small, since what is met is lit alike
     * @param stages passes of the game's own, each of another name
     */
    protected WorldShaders(WorldComposition composition, Lens lens, March march, March shells, WorldStage... stages) {
        this.composition = Objects.requireNonNull(composition, "composition");
        this.lens = Objects.requireNonNull(lens, "lens");
        this.march = Objects.requireNonNull(march, "march");
        this.shells = Objects.requireNonNull(shells, "shells");
        if (march.closest() != shells.closest()) {
            throw new IllegalArgumentException("what both marches meet is lit by one pass, so they look for detail as small, not "
                    + march.closest() + " and " + shells.closest());
        }
        this.stages = List.of(stages);
        Set<String> names = new HashSet<>();
        for (WorldStage stage : stages) {
            if (!names.add(stage.name())) {
                throw new IllegalArgumentException("two stages are named '" + stage.name() + "'");
            }
            for (Question question : Question.values()) {
                Picture answer = WorldPipeline.answer(question);
                for (Write write : stage.writes()) {
                    if (!write.picture().name().equals(answer.name())) {
                        continue;
                    }
                    if (!write.picture().at(answer.scale()).equals(answer)) {
                        throw new IllegalArgumentException("the stage '" + stage.name() + "' draws " + write.picture()
                                + ", but the answer of that name is " + answer.format());
                    }
                    Picture other = answers.putIfAbsent(question, write.picture());
                    if (other != null && !other.equals(write.picture())) {
                        throw new IllegalArgumentException("two stages draw the answer '" + answer.name() + "', at " + other.scale()
                                + " and at " + write.picture().scale());
                    }
                }
            }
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
            own.clear();
            for (WorldStage stage : stages) {
                own.put(stage.name(), named(stage.name(), Pixel.module(stage, world, lens, march)));
            }
            // For every pipeline there may be: with each answer that is drawn, and without.
            List<Question> drawn = List.copyOf(answers.keySet());
            for (int some = 0; some < 1 << drawn.size(); some++) {
                SortedMap<Question, Picture> given = new TreeMap<>();
                for (int k = 0; k < drawn.size(); k++) {
                    if ((some >> k & 1) == 1) {
                        given.put(drawn.get(k), answers.get(drawn.get(k)));
                    }
                }
                Set<Question> asked = Set.copyOf(given.keySet());
                lights.put(asked, named("light", WorldCode.light(asked.isEmpty() ? world
                        : composition.functions(WorldCode.TABLES, asked), lens, march, given)));
            }
            air = named("air", WorldCode.air(world, lens));
            display = named("display", WorldCode.display(world, lens));
        }
        List<ShaderSource> all = new ArrayList<>(List.of(marching, shelled, air, display));
        all.addAll(lights.values());
        all.addAll(own.values());
        return all;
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

    /** The light handed the answers to {@code given}, which are among {@link #answers}. */
    final ShaderSource light(Set<Question> given) {
        shaders();
        return lights.get(given);
    }

    /** The answers some stage draws, and what into. */
    final SortedMap<Question, Picture> answers() {
        return answers;
    }

    final ShaderSource stage(WorldStage stage) {
        if (!stages.contains(stage)) {
            throw new IllegalArgumentException("the stage '" + stage.name() + "' is not among those " + getClass().getName()
                    + " was given, " + stages.stream().map(WorldStage::name).toList() + ", so it was not compiled with them");
        }
        shaders();
        return own.get(stage.name());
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
