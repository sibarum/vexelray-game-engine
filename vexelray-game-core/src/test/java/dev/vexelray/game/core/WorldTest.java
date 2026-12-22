package dev.vexelray.game.core;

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

    record Count(int n) { }

    /** What the one entity with something special to do does, and how often it has. */
    record Actor(int n) { }

    /** What happened to an entity, in order. */
    record Log(List<String> lines) {
        static Log empty() {
            return new Log(List.of());
        }

        Log and(String line) {
            return new Log(Stream.concat(lines.stream(), Stream.of(line)).toList());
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

    private static Rules.Builder rules() {
        return Rules.builder().part("count", Count.class).part("log", Log.class).part("actor", Actor.class);
    }

    /** Counts count, logs record, and an actor does {@code acting}. Actors run first. */
    private static World world(Behaviour<Actor> acting) {
        return World.create(rules()
                .behaviour(Actor.class, acting)
                .behaviour(Count.class, (count, act) -> new Count(count.n() + 1))
                .behaviour(Log.class, new Recorder())
                .build());
    }

    private static World world() {
        return world((actor, act) -> actor);
    }

    private static List<String> lines(World world, EntityId id) {
        return world.snapshot().get(id, Log.class).orElseThrow().lines();
    }

    @Test
    @DisplayName("every entity steps once a step, and the step's snapshot is published")
    void aStepIsPublished() {
        World world = world();
        EntityId a = world.spawn(new Count(0));
        EntityId b = world.spawn(new Count(10), Log.empty());
        assertEquals(Snapshot.EMPTY, world.snapshot(), "before a step, the empty snapshot");

        Snapshot first = world.step(DT);
        assertEquals(1, first.step());
        assertEquals(DT, first.time());
        assertEquals(List.of(a, b), first.ids(), "in id order");
        assertEquals(new Count(1), first.get(a, Count.class).orElseThrow());
        assertEquals(new Count(11), first.get(b, Count.class).orElseThrow());
        assertTrue(first.get(a, Log.class).isEmpty(), "a has no log");

        world.step(DT);
        assertEquals(2, world.snapshots().version(), "one version a step");
        assertSame(world.snapshot(), world.snapshots().value());
        assertEquals(new Count(12), world.snapshot().get(b, Count.class).orElseThrow());
        assertEquals(new Count(11), first.get(b, Count.class).orElseThrow(), "the first is as it was");
        assertEquals(ms(40), world.time());
    }

    @Test
    @DisplayName("an entity made in a step hears events at once and first steps in the next")
    void spawnedInAStepStepsInTheNext() {
        AtomicReference<EntityId> child = new AtomicReference<>();
        World world = world((actor, act) -> {
            if (actor.n() == 0) {
                EntityId id = act.spawn(Log.empty());
                assertEquals(Log.empty(), act.get(id, Log.class).orElseThrow(), "it can be read already");
                act.send(id, "welcome");
                child.set(id);
            }
            return new Actor(actor.n() + 1);
        });
        world.spawn(new Actor(0));

        world.step(DT);
        assertEquals(List.of("hear welcome in 1"), lines(world, child.get()));
        world.step(DT);
        assertEquals(List.of("hear welcome in 1", "step 2"), lines(world, child.get()));
    }

    @Test
    @DisplayName("events are heard after every step, in the order sent, and the events they send in the same step")
    void eventsAreHeardInOrderInsideTheStep() {
        AtomicReference<EntityId> log = new AtomicReference<>();
        // The actor passes a number on to the log, then sends itself the next one, three times.
        World world = world(new Behaviour<>() {
            @Override
            public Actor step(Actor actor, Act act) {
                return actor;
            }

            @Override
            public Actor hear(Actor actor, Object event, Act act) {
                act.send(log.get(), event);
                if ((Integer) event < 3) {
                    act.send(act.self(), (Integer) event + 1);
                }
                return actor;
            }
        });
        log.set(world.spawn(Log.empty()));
        EntityId relay = world.spawn(new Actor(0));
        world.post(log.get(), "posted");
        world.post(relay, 1);

        Snapshot s = world.step(DT);
        assertEquals(List.of("step 1", "hear posted in 1", "hear 1 in 1", "hear 2 in 1", "hear 3 in 1"),
                lines(world, log.get()));
        assertEquals(7, s.delivered(), "one posted to the log, then three to the relay and three to the log");
        assertEquals(0, world.pendingEvents());
    }

    @Test
    @DisplayName("an ended entity neither steps nor hears, its events are dropped, and its slot comes back newer")
    void anEndedEntityIsGone() {
        AtomicReference<EntityId> victim = new AtomicReference<>();
        World world = world((actor, act) -> {
            act.send(victim.get(), "too late");
            act.destroy(victim.get());
            act.destroy(victim.get());        // twice does nothing
            assertFalse(act.alive(victim.get()));
            act.remove(Actor.class);
            return actor;
        });
        victim.set(world.spawn(Log.empty()));
        world.spawn(new Actor(0));

        Snapshot s = world.step(DT);
        assertFalse(s.alive(victim.get()), "gone from the step that ended it");
        assertTrue(s.get(victim.get(), Log.class).isEmpty());
        assertEquals(1, s.dropped());

        EntityId next = world.spawn(new Count(0));
        assertEquals(victim.get().slot(), next.slot(), "the slot is reused");
        assertEquals(victim.get().generation() + 1, next.generation(), "by a newer entity");
        world.post(victim.get(), "stale");
        world.post(EntityId.NONE, "to nothing");
        assertEquals(2, world.step(DT).dropped(), "an old id names nothing");
    }

    @Test
    @DisplayName("an entity can end itself before it was due to do more, and what it returns is dropped")
    void destroySelf() {
        World world = world((actor, act) -> {
            act.destroySelf();
            return new Actor(actor.n() + 1);
        });
        EntityId id = world.spawn(new Actor(0), Log.empty());
        assertEquals(0, world.step(DT).size());
        assertFalse(world.alive(id));
    }

    @Test
    @DisplayName("parts come and go as it runs, the id stays, and a behaviour goes with its part")
    void partsComeAndGo() {
        World world = world((actor, act) -> {
            if (actor.n() == 0) {
                act.set(new Count(100));
            } else {
                act.remove(Count.class);
                act.remove(Count.class);       // twice does nothing
            }
            return new Actor(actor.n() + 1);
        });
        EntityId other = world.spawn(new Actor(1), new Count(5));
        EntityId id = world.spawn(new Actor(0));

        Snapshot first = world.step(DT);
        assertEquals(new Count(101), first.get(id, Count.class).orElseThrow(), "a later behaviour sees the new part");
        assertTrue(first.get(other, Count.class).isEmpty());
        assertEquals(new Actor(2), first.get(other, Actor.class).orElseThrow(), "the part it kept moved with it");
        assertTrue(world.step(DT).get(id, Count.class).isEmpty());

        world.set(id, new Count(7));
        assertEquals(new Count(7), world.get(id, Count.class).orElseThrow(), "from outside, between steps");
        world.remove(id, Actor.class);
        assertEquals(new Count(8), world.step(DT).get(id, Count.class).orElseThrow());
    }

    @Test
    @DisplayName("two entities answering each other for ever are cut at the step's limit and carried to the next")
    void aLoopIsCutAtTheLimit() {
        World world = World.create(rules().maxDeliveries(10).behaviour(Count.class, new Behaviour<>() {
            @Override
            public Count step(Count count, Act act) {
                return count;
            }

            @Override
            public Count hear(Count count, Object from, Act act) {
                act.send((EntityId) from, act.self());
                return new Count(count.n() + 1);
            }
        }).build());
        EntityId a = world.spawn(new Count(0));
        EntityId b = world.spawn(new Count(0));
        world.post(a, b);

        Snapshot first = world.step(DT);
        assertEquals(10, first.delivered());
        assertEquals(1, first.deferred());
        Snapshot second = world.step(DT);
        assertEquals(10, second.delivered(), "the step goes on, a limit a step");
        assertEquals(new Count(10), second.get(a, Count.class).orElseThrow());
        assertEquals(new Count(10), second.get(b, Count.class).orElseThrow());
    }

    @Test
    @DisplayName("a behaviour that throws stops the world, and it says where")
    void aThrowStopsTheWorld() {
        World world = world((actor, act) -> {
            throw new IllegalArgumentException("boom");
        });
        world.spawn(new Actor(0));
        assertThrows(IllegalArgumentException.class, () -> world.step(DT));
        IllegalStateException after = assertThrows(IllegalStateException.class, () -> world.step(DT));
        assertTrue(after.getMessage().contains("step 1"), after.getMessage());
        assertThrows(IllegalStateException.class, world::save, "half a step is not saved");
        assertEquals(Snapshot.EMPTY, world.snapshot(), "nothing half-made is published");
    }

    @Test
    @DisplayName("a behaviour returning null stops the world, naming the entity")
    void aNullPartStopsTheWorld() {
        World world = world((actor, act) -> null);
        EntityId id = world.spawn(new Actor(0));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> world.step(DT));
        assertTrue(e.getMessage().contains(id.toString()), e.getMessage());
    }

    @Test
    @DisplayName("an Act kept past its call, a step inside a step and a behaviour setting its own part are refused")
    void misuseIsRefused() {
        AtomicReference<Act> kept = new AtomicReference<>();
        AtomicReference<World> self = new AtomicReference<>();
        World world = world((actor, act) -> {
            kept.set(act);
            assertThrows(IllegalStateException.class, () -> self.get().step(DT));
            assertThrows(IllegalStateException.class, () -> self.get().spawn(new Count(0)));
            assertThrows(IllegalArgumentException.class, () -> act.set(new Actor(9)));
            return actor;
        });
        self.set(world);
        world.spawn(new Actor(0));
        world.step(DT);
        assertThrows(IllegalStateException.class, () -> kept.get().self());
        assertThrows(NullPointerException.class, () -> world.spawn(new Count(0), null));
        assertThrows(IllegalArgumentException.class, () -> world.spawn(new Count(0), new Count(1)), "one of a kind");
        record Undeclared() { }
        assertThrows(IllegalArgumentException.class, () -> world.spawn(new Undeclared()));
        assertEquals(1, world.step(DT).size(), "a refused spawn leaves nothing behind");
    }
}
