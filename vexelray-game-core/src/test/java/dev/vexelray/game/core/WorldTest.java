package dev.vexelray.game.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import sibarum.kronometer.Dur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sibarum.kronometer.Dur.ms;

/** A world stepped by hand: entities made and ended as it runs, their events heard inside the step, snapshots read. */
class WorldTest {

    private static final Dur DT = ms(20);

    /** A state that is a list of what happened to an entity, in order. */
    record Log(List<String> lines) {
        Log {
            lines = List.copyOf(lines);
        }

        static Log empty() {
            return new Log(List.of());
        }

        Log and(String line) {
            return new Log(Stream.concat(lines.stream(), Stream.of(line)).toList());
        }
    }

    /** Counts its steps. */
    static final class Counter implements Behaviour<Integer> {
        @Override
        public Integer step(Integer count, Act act) {
            return count + 1;
        }
    }

    /** Writes down every step and every event, with the step it came in. */
    static final class Recorder implements Behaviour<Log> {
        @Override
        public Log step(Log log, Act act) {
            return log.and("step " + act.step());
        }

        @Override
        public Log hear(Log log, Object event, Act act) {
            return log.and("hear " + event + " in " + act.step());
        }
    }

    @Test
    @DisplayName("every entity steps once a step, and the step's snapshot is published")
    void aStepIsPublished() {
        World world = World.create();
        EntityId a = world.spawn(new Counter(), 0);
        EntityId b = world.spawn(new Counter(), 10);

        Snapshot first = world.step(DT);
        assertEquals(1, first.step());
        assertEquals(DT, first.time());
        assertEquals(List.of(a, b), first.entities().stream().map(Snapshot.Entity::id).toList(), "in id order");
        assertEquals(1, first.state(a, Integer.class).orElseThrow());
        assertEquals(11, first.state(b, Integer.class).orElseThrow());

        world.step(DT);
        assertEquals(2, world.snapshots().version(), "one version a step");
        assertSame(world.snapshot(), world.snapshots().value());
        assertEquals(12, world.snapshot().state(b, Integer.class).orElseThrow());
        assertEquals(ms(40), world.time());
        assertEquals(Snapshot.EMPTY, World.create().snapshot(), "before a step, the empty snapshot");
    }

    @Test
    @DisplayName("an entity made in a step hears events at once and first steps in the next")
    void spawnedInAStepStepsInTheNext() {
        World world = World.create();
        AtomicReference<EntityId> child = new AtomicReference<>();
        world.spawn(new Behaviour<Integer>() {
            @Override
            public Integer step(Integer made, Act act) {
                if (made == 0) {
                    EntityId id = act.spawn(new Recorder(), Log.empty());
                    act.send(id, "welcome");
                    child.set(id);
                }
                return made + 1;
            }
        }, 0);

        world.step(DT);
        assertEquals(List.of("hear welcome in 1"),
                world.snapshot().state(child.get(), Log.class).orElseThrow().lines());

        world.step(DT);
        assertEquals(List.of("hear welcome in 1", "step 2"),
                world.snapshot().state(child.get(), Log.class).orElseThrow().lines());
    }

    @Test
    @DisplayName("events are heard after every step, in the order sent, and the events they send in the same step")
    void eventsAreHeardInOrderInsideTheStep() {
        World world = World.create();
        EntityId log = world.spawn(new Recorder(), Log.empty());
        // Each relay passes a number on to the log, then sends itself the next one, three times.
        Behaviour<Integer> relay = new Behaviour<>() {
            @Override
            public Integer step(Integer n, Act act) {
                return n;
            }

            @Override
            public Integer hear(Integer n, Object event, Act act) {
                act.send(log, event);
                if ((Integer) event < 3) {
                    act.send(act.self(), (Integer) event + 1);
                }
                return n + 1;
            }
        };
        EntityId r = world.spawn(relay, 0);
        world.post(log, "posted");
        world.post(r, 1);

        Snapshot s = world.step(DT);
        assertEquals(List.of("step 1", "hear posted in 1", "hear 1 in 1", "hear 2 in 1", "hear 3 in 1"),
                s.state(log, Log.class).orElseThrow().lines());
        assertEquals(7, s.delivered(), "one posted to the log, then three to the relay and three to the log");
        assertEquals(0, world.pendingEvents());
    }

    @Test
    @DisplayName("an ended entity neither steps nor hears, its events are dropped, and its slot comes back newer")
    void anEndedEntityIsGone() {
        World world = World.create();
        EntityId victim = world.spawn(new Recorder(), Log.empty());
        world.spawn(new Behaviour<Integer>() {
            @Override
            public Integer step(Integer n, Act act) {
                if (n == 0) {
                    act.send(victim, "too late");
                    act.destroy(victim);
                    act.destroy(victim);        // twice does nothing
                }
                return n + 1;
            }
        }, 0);

        Snapshot s = world.step(DT);
        assertTrue(s.state(victim).isEmpty(), "gone from the step that ended it");
        assertEquals(1, s.dropped());
        assertFalse(world.alive(victim));

        EntityId next = world.spawn(new Counter(), 0);
        assertEquals(victim.slot(), next.slot(), "the slot is reused");
        assertEquals(victim.generation() + 1, next.generation(), "by a newer entity");
        world.post(victim, "stale");
        assertEquals(1, world.step(DT).dropped(), "an old id names nothing");
    }

    @Test
    @DisplayName("an entity ended earlier in the step it would have stepped in does not step")
    void endedBeforeItsTurn() {
        World world = World.create();
        AtomicReference<EntityId> later = new AtomicReference<>();
        world.spawn(new Behaviour<Integer>() {
            @Override
            public Integer step(Integer n, Act act) {
                act.destroy(later.get());
                return n;
            }
        }, 0);
        later.set(world.spawn(new Recorder(), Log.empty()));
        world.post(later.get(), "never heard");

        Snapshot s = world.step(DT);
        assertEquals(1, s.size());
        assertEquals(1, s.dropped());
    }

    @Test
    @DisplayName("an entity can end itself, and the state it returns is its last")
    void destroySelf() {
        World world = World.create();
        EntityId id = world.spawn(new Behaviour<Integer>() {
            @Override
            public Integer step(Integer n, Act act) {
                act.destroySelf();
                return n + 1;
            }
        }, 0);
        assertEquals(0, world.step(DT).size());
        assertFalse(world.alive(id));
    }

    @Test
    @DisplayName("two entities answering each other for ever are cut at the step's limit and carried to the next")
    void aLoopIsCutAtTheLimit() {
        World world = World.create(10);
        AtomicReference<EntityId> other = new AtomicReference<>();
        Behaviour<Integer> echo = new Behaviour<>() {
            @Override
            public Integer step(Integer n, Act act) {
                return n;
            }

            @Override
            public Integer hear(Integer n, Object event, Act act) {
                EntityId to = act.self().equals(other.get()) ? (EntityId) event : other.get();
                act.send(to, act.self());
                return n + 1;
            }
        };
        EntityId a = world.spawn(echo, 0);
        other.set(world.spawn(echo, 0));
        world.post(a, a);

        Snapshot first = world.step(DT);
        assertEquals(10, first.delivered());
        assertEquals(1, first.deferred());
        Snapshot second = world.step(DT);
        assertEquals(10, second.delivered(), "the step goes on, a limit a step");
        assertEquals(20, second.state(a, Integer.class).orElseThrow() + second.state(other.get(), Integer.class).orElseThrow());
    }

    @Test
    @DisplayName("the same spawns, posts and steps give the same snapshots")
    void stepsAreReproducible() {
        assertEquals(script(), script());
    }

    private static List<Snapshot> script() {
        World world = World.create();
        Behaviour<Integer> breeder = new Behaviour<>() {
            @Override
            public Integer step(Integer age, Act act) {
                if (age % 2 == 0) {
                    EntityId kid = act.spawn(this, 1);
                    act.send(kid, "born at " + act.step());
                }
                if (age > 3) {
                    act.destroySelf();
                }
                return age + 1;
            }

            @Override
            public Integer hear(Integer age, Object event, Act act) {
                return age + 10;
            }
        };
        world.spawn(breeder, 0);
        List<Snapshot> out = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            out.add(world.step(DT));
        }
        return out;
    }

    @Test
    @DisplayName("a behaviour that throws stops the world, and it says where")
    void aThrowStopsTheWorld() {
        World world = World.create();
        world.spawn(new Behaviour<Integer>() {
            @Override
            public Integer step(Integer n, Act act) {
                throw new IllegalArgumentException("boom");
            }
        }, 0);
        assertThrows(IllegalArgumentException.class, () -> world.step(DT));
        IllegalStateException after = assertThrows(IllegalStateException.class, () -> world.step(DT));
        assertTrue(after.getMessage().contains("step 1"), after.getMessage());
        assertEquals(Snapshot.EMPTY, world.snapshot(), "nothing half-made is published");
    }

    @Test
    @DisplayName("an Act kept past its call, a null state and a step inside a step are refused")
    void misuseIsRefused() {
        World world = World.create();
        AtomicReference<Act> kept = new AtomicReference<>();
        world.spawn(new Behaviour<Integer>() {
            @Override
            public Integer step(Integer n, Act act) {
                kept.set(act);
                assertThrows(IllegalStateException.class, () -> world.step(DT));
                assertThrows(IllegalStateException.class, () -> world.spawn(new Counter(), 0));
                return n;
            }
        }, 0);
        world.step(DT);
        assertThrows(IllegalStateException.class, () -> kept.get().self());
        assertThrows(NullPointerException.class, () -> world.spawn(new Counter(), null));
    }

    @Test
    @DisplayName("a behaviour returning null stops the world, naming the entity")
    void aNullStateStopsTheWorld() {
        World world = World.create();
        EntityId id = world.spawn(new Behaviour<Integer>() {
            @Override
            public Integer step(Integer n, Act act) {
                return null;
            }
        }, 0);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> world.step(DT));
        assertTrue(e.getMessage().contains(id.toString()), e.getMessage());
    }
}
