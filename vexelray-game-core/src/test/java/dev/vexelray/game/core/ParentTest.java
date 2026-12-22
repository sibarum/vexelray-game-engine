package dev.vexelray.game.core;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import sibarum.kronometer.Dur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The engine's own parts: what an entity hangs on, and the id it keeps for good. */
class ParentTest {

    private static final Dur DT = Dur.ms(20);

    record Killer(EntityId of) { }

    record Steps(int n) { }

    @Test
    @DisplayName("ending a parent ends all that hangs on it, except what was taken off")
    void endingAParent() {
        World world = World.create(Rules.EMPTY);
        EntityId train = world.spawn();
        EntityId lamp = world.spawn(new Parent(train));
        EntityId moth = world.spawn(new Parent(lamp));
        EntityId rider = world.spawn(new Parent(train));
        EntityId moved = world.spawn(new Parent(train));
        EntityId platform = world.spawn();
        world.remove(rider, Parent.class);
        world.set(moved, new Parent(platform));

        world.destroy(train);
        assertEquals(List.of(rider, moved, platform), world.step(DT).ids());
        world.destroy(platform);
        assertFalse(world.alive(moved), "it hangs where it was moved to");
        assertFalse(world.alive(moth));
    }

    @Test
    @DisplayName("inside a step the children go at once, one spawned in that step included")
    void insideAStep() {
        AtomicReference<EntityId> born = new AtomicReference<>();
        World world = World.create(Rules.builder().part("killer", Killer.class).part("steps", Steps.class)
                .behaviour(Killer.class, (killer, act) -> {
                    born.set(act.spawn(new Parent(killer.of())));
                    act.destroy(killer.of());
                    assertFalse(act.alive(born.get()));
                    return killer;
                })
                .behaviour(Steps.class, (steps, act) -> {
                    throw new AssertionError("a child of an ended parent stepped");
                }).build());
        EntityId parent = world.spawn();
        world.spawn(new Parent(parent), new Steps(0));
        EntityId killer = world.spawn(new Killer(parent));
        assertEquals(List.of(killer), world.step(DT).ids());
        assertFalse(world.alive(born.get()));
    }

    @Test
    @DisplayName("a parent is alive and no chain comes round")
    void badParents() {
        World world = World.create(Rules.EMPTY);
        EntityId a = world.spawn();
        EntityId b = world.spawn(new Parent(a));
        EntityId c = world.spawn(new Parent(b));
        assertThrows(IllegalArgumentException.class, () -> world.set(a, new Parent(c)));
        assertThrows(IllegalArgumentException.class, () -> world.set(a, new Parent(a)));
        assertThrows(IllegalArgumentException.class, () -> world.spawn(new Parent(EntityId.NONE)));
        world.destroy(a);
        assertEquals(0, world.step(DT).size());
        assertThrows(IllegalArgumentException.class, () -> world.spawn(new Parent(c)));
    }

    @Test
    @DisplayName("a lasting id finds its entity while it lives, is no other's, and never changes")
    void lastingIds() {
        World world = World.create(Rules.EMPTY);
        Lasting door = Lasting.of(UUID.fromString("00000000-0000-0001-0000-000000000002"));
        assertEquals("00000000-0000-0001-0000-000000000002", door.toString());
        EntityId id = world.spawn(door);
        assertEquals(id, world.find(door).orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> world.spawn(door));
        assertThrows(IllegalArgumentException.class, () -> world.set(id, new Lasting(3, 4)));
        assertThrows(IllegalArgumentException.class, () -> world.remove(id, Lasting.class));
        world.set(id, door);        // the same one is no change

        world.destroy(id);
        assertTrue(world.find(door).isEmpty());
        EntityId again = world.spawn();
        world.set(again, door);
        assertEquals(again, world.find(door).orElseThrow(), "free again once its entity ended");
    }
}
