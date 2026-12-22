package dev.vexelray.game.core;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import sibarum.kronometer.Dur;
import sibarum.kronometer.Kron;
import sibarum.kronometer.Ratio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sibarum.kronometer.Dur.ms;

/** A world stepped by a fixed kronometer rate, the timeline driven by hand as a frame would drive it. */
class WorldStepsTest {

    /** Writes down the dt of each step it takes. */
    record Dts(List<Dur> all) { }

    static final class TakeDts implements Behaviour<Dts> {
        @Override
        public Dts step(Dts dts, Act act) {
            List<Dur> next = new ArrayList<>(dts.all());
            next.add(act.dt());
            return new Dts(next);
        }
    }

    @Test
    @DisplayName("the steps due by a tick run on the world's thread, each with the rate's exact dt")
    void aFixedStep() {
        try (Kron kron = Kron.driven()) {
            World world = World.create(Rules.builder().part("dts", Dts.class).behaviour(Dts.class, new TakeDts()).build());
            EntityId id = world.spawn(new Dts(List.of()));
            try (WorldSteps steps = new WorldSteps(world, kron.fixed("world", ms(20)))) {
                kron.tick(ms(50).nanos());
                assertEquals(2, steps.pending(), "20 ms and 40 ms are due by 50 ms");
                assertEquals(0, world.steps(), "due is not run: the world's thread runs it");

                assertEquals(2, steps.run());
                kron.tick(ms(65).nanos());
                assertEquals(1, steps.run());
                assertEquals(3, world.steps());
                assertEquals(ms(60), world.time());
                assertEquals(List.of(ms(20), ms(20), ms(20)), world.snapshot().get(id, Dts.class).orElseThrow().all());
            }
        }
    }

    @Test
    @DisplayName("frames at any rate step the world on its own grid")
    void framesDoNotSetTheStep() {
        try (Kron kron = Kron.driven()) {
            World world = World.create(Rules.EMPTY);
            try (WorldSteps steps = new WorldSteps(world, kron.fixed("world", ms(20)))) {
                for (long frame = 1; frame <= 30; frame++) {    // a 7 ms display for 210 ms
                    kron.tick(ms(7 * frame).nanos());
                    steps.run();
                }
                assertEquals(10, world.steps(), "every 20 ms up to 200, none twice");
                assertEquals(ms(200), world.time());
            }
        }
    }

    @Test
    @DisplayName("a driven tick past a second is forgiven past the second, and the second is run step by step")
    void aLongTickIsBoundedByTheClock() {
        try (Kron kron = Kron.driven()) {
            World world = World.create(Rules.EMPTY);
            try (WorldSteps steps = new WorldSteps(world, kron.fixed("world", ms(20)).maxCatchUp(2))) {
                kron.tick(ms(5000).nanos());
                int ran = steps.run();
                assertEquals(50, ran, "a driven tick carries at most a second, and maxCatchUp never applies to it");
                assertEquals(ms(1000), world.time(), "four seconds forgiven, not replayed");
            }
        }
    }

    @Test
    @DisplayName("a slowed tempo slows the world, and its dt stays the declared one")
    void slowMotion() {
        try (Kron kron = Kron.driven()) {
            World world = World.create(Rules.EMPTY);
            var quarter = kron.tempo().child(Ratio.of(1, 4)).fixed("world", ms(20));
            try (WorldSteps steps = new WorldSteps(world, quarter)) {
                kron.tick(ms(170).nanos());
                steps.run();
                assertEquals(2, world.steps(), "a 20 ms step every 80 ms of the wall");
                assertEquals(ms(40), world.time());
            }
        }
    }

    @Test
    @DisplayName("held, the world rests and the phase settles; released, the pause is not replayed")
    void holding() {
        try (Kron kron = Kron.driven()) {
            World world = World.create(Rules.EMPTY);
            try (WorldSteps steps = new WorldSteps(world, kron.fixed("world", ms(20)))) {
                kron.tick(ms(20).nanos());
                steps.run();
                assertEquals(0f, steps.phase(kron.now()), 1e-6f, "on the step that just ran");
                kron.tick(ms(30).nanos());
                assertEquals(0.5f, steps.phase(kron.now()), 1e-6f, "halfway to the next");

                steps.hold(true);
                kron.tick(ms(200).nanos());
                assertEquals(0, steps.run());
                assertEquals(1f, steps.phase(kron.now()), 1e-6f);

                steps.hold(false);
                kron.tick(ms(230).nanos());
                assertEquals(1, steps.run(), "only the step due after the release");
                assertEquals(2, world.steps());
            }
        }
    }
}
