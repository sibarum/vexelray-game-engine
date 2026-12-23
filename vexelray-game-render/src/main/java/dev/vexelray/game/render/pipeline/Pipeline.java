package dev.vexelray.game.render.pipeline;

import dev.vexelray.engine.RenderTechnique;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A frame's passes, in the order they are drawn. A value: another order, or another pass in place of one, is another pipeline.
 *
 * <pre>{@code
 * pipeline.replace("display", new NightVision()).after("light", new Outline()).technique()
 * }</pre>
 *
 * The order is the list's and nothing is moved. Whether it makes sense is asked of the whole, once it is all there: by
 * {@link #plan} and so by {@link #technique}.
 */
public final class Pipeline {

    private final List<Pass> passes;

    private Pipeline(List<Pass> passes) {
        this.passes = List.copyOf(passes);
    }

    public static Pipeline of(Pass... passes) {
        return new Pipeline(List.of(passes));
    }

    public List<Pass> passes() {
        return passes;
    }

    /** This one with {@code pass} just before the one named. */
    public Pipeline before(String name, Pass pass) {
        return with(place(name), 0, pass);
    }

    /** This one with {@code pass} just after the one named. */
    public Pipeline after(String name, Pass pass) {
        return with(place(name) + 1, 0, pass);
    }

    /** This one with {@code pass} in place of the one named. */
    public Pipeline replace(String name, Pass pass) {
        return with(place(name), 1, pass);
    }

    /** This one with the pass named taken out. */
    public Pipeline without(String name) {
        List<Pass> list = new ArrayList<>(passes);
        list.remove(place(name));
        return new Pipeline(list);
    }

    private Pipeline with(int at, int instead, Pass pass) {
        Objects.requireNonNull(pass, "pass");
        List<Pass> list = new ArrayList<>(passes);
        list.subList(at, at + instead).clear();
        list.add(at, pass);
        return new Pipeline(list);
    }

    private int place(String name) {
        for (int k = 0; k < passes.size(); k++) {
            if (passes.get(k).name().equals(name)) {
                return k;
            }
        }
        throw new IllegalArgumentException("no pass is named '" + name + "'; there are "
                + passes.stream().map(Pass::name).toList());
    }

    /**
     * What is drawn, and into what.
     *
     * @throws IllegalArgumentException saying which passes disagree and about what, if it cannot be drawn as it is written
     */
    public Plan plan() {
        return Plan.of(passes);
    }

    /** What draws it, for any host of techniques: one for each place it is drawn in. */
    public RenderTechnique technique() {
        return new PipelineTechnique(plan());
    }
}
