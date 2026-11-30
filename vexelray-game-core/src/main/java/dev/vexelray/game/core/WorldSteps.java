package dev.vexelray.game.core;

import java.util.Objects;

import sibarum.kronometer.Handoff;
import sibarum.kronometer.Moment;
import sibarum.kronometer.Rate;

/**
 * A world stepped by a fixed kronometer rate, on the world's own thread.
 *
 * <p>The rate decides when a step is due (its grid, its tempo, its catch-up clamp); the world's thread runs it. That
 * is kronometer's {@link Handoff}: the timeline only records the steps that came due, and {@link #run()} runs them,
 * in order, each with the rate's exact {@code dt}. So a world keeps a fixed step at any display rate, and a slowed
 * tempo slows it.
 *
 * <p>What bounds a burst depends on the clock. A {@link sibarum.kronometer.Kron#driven() driven} timeline walks a long
 * tick one grid line at a time, so every step in it comes due, and the bound is how far one tick may carry time
 * ({@code Driven.maxAdvance}, a second by default; the rest is forgiven). The rate's {@code maxCatchUp} bounds the
 * replay when the timeline itself falls behind, as a realtime one can. Either way a world whose steps cost more than
 * its grid allows still runs a burst to catch up; one that should slow down instead is kronometer's {@code Dilated}
 * (docs/TODO.md).
 *
 * <pre>{@code
 * Rate rate = kron.fixed("world", hz(60)).maxCatchUp(4);
 * try (WorldSteps steps = new WorldSteps(world, rate)) {
 *     // on the world's thread, whenever the timeline has ticked:
 *     steps.run();
 *     float blend = steps.phase(kron.now());    // for a view between the last two snapshots
 * }
 * }</pre>
 *
 * Confined to the world's thread, as the world is.
 */
public final class WorldSteps implements AutoCloseable {

    private final World world;
    private final Handoff due;

    /** Steps {@code world} on {@code rate}, which must be a fixed rate. */
    public WorldSteps(World world, Rate rate) {
        this.world = Objects.requireNonNull(world, "world");
        this.due = Objects.requireNonNull(rate, "rate").handoff();
    }

    /**
     * Runs every step that has come due since the last run, in order.
     *
     * @return how many ran
     */
    public int run() {
        return due.drain(step -> world.step(step.dt()));
    }

    /** Steps due and not yet run. */
    public int pending() {
        return due.pending();
    }

    /**
     * Where {@code at} sits between the last two steps that ran, from 0 to 1: the blend a view gives the two newest
     * snapshots. See {@link Handoff#phase}.
     */
    public float phase(Moment at) {
        return due.phase(at);
    }

    /** Pauses the world, or resumes it. A pause is not replayed on release. See {@link Handoff#hold}. */
    public void hold(boolean hold) {
        due.hold(hold);
    }

    /** Steps that came due and were dropped: while held, or from before a release. */
    public long dropped() {
        return due.dropped();
    }

    /** The world it steps. */
    public World world() {
        return world;
    }

    /** Stops taking steps from the rate. */
    @Override
    public void close() {
        due.close();
    }
}
