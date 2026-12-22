package dev.vexelray.game.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import sibarum.kronometer.Dur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Going on from a save, and running the same thing twice. */
class SaveTest {

    private static final Dur DT = Dur.ms(20);

    record Animal(int age, float x) { }

    record Hungry(int since) { }

    /** Animals wander, breed, grow hungry, hang on their parents and die, all by the world's random numbers. */
    private static Rules rules() {
        return Rules.builder().part("animal", Animal.class).part("hungry", Hungry.class)
                .behaviour(Animal.class, new Behaviour<>() {
                    @Override
                    public Animal step(Animal animal, Act act) {
                        if (act.random().nextInt(4) == 0) {
                            EntityId kid = act.random().nextBoolean()
                                    ? act.spawn(new Animal(0, animal.x()), new Parent(act.self()))
                                    : act.spawn(new Animal(0, animal.x()), Lasting.from(act.random()));
                            act.send(kid, act.step());
                        }
                        if (act.random().nextInt(6) == 0) {
                            act.set(new Hungry(animal.age()));
                        } else if (act.random().nextInt(3) == 0) {
                            act.remove(Hungry.class);
                        }
                        if (animal.age() > 3 && act.random().nextInt(6) == 0) {
                            act.destroySelf();
                        }
                        return new Animal(animal.age() + 1, animal.x() + act.random().nextFloat());
                    }

                    @Override
                    public Animal hear(Animal animal, Object event, Act act) {
                        return new Animal(animal.age(), animal.x() + (Long) event);
                    }
                })
                .system(Rules.with(Animal.class, Hungry.class), (rows, step) -> {
                    float[] x = rows.floats(Animal.class, "x");
                    for (int row = 0; row < rows.size(); row++) {
                        x[row] *= 0.5f;
                    }
                }).build();
    }

    private static World start(long seed) {
        World world = World.create(rules(), seed);
        for (int i = 0; i < 20; i++) {
            world.spawn(new Animal(0, i));
        }
        return world;
    }

    private static List<Snapshot> run(World world, int steps) {
        List<Snapshot> out = new ArrayList<>();
        for (int i = 0; i < steps; i++) {
            out.add(world.step(DT));
        }
        return out;
    }

    @Test
    @DisplayName("the same seed, start and steps give the same snapshots, and another seed does not")
    void aReplay() {
        List<Snapshot> first = run(start(1), 60);
        assertEquals(first, run(start(1), 60));
        assertNotEquals(first.getLast(), run(start(2), 60).getLast());
        assertTrue(first.getLast().size() > 20 && first.getLast().tables().size() > 3,
                "enough came and went to mean something: " + first.getLast());
    }

    @Test
    @DisplayName("a world restored from a save goes on exactly as the one it was saved from")
    void goingOnFromASave() {
        World world = start(1);
        run(world, 30);
        EntityId some = world.snapshot().ids().getFirst();
        world.post(some, 5L);
        world.destroy(world.snapshot().ids().get(3));
        Save save = world.save();

        World restored = World.restore(rules(), save);
        assertEquals(save.snapshot(), restored.snapshot());
        assertEquals(world.time(), restored.time());
        List<Snapshot> went = run(world, 30);
        assertEquals(went, run(restored, 30));
        assertEquals(went, run(World.restore(rules(), save), 30), "and the save is still what it was");
    }

    // The same part, as three versions of a game had it.

    record DoorV1(float angle, String key) { }

    record DoorV2(float angle, String key, int knocks, String sign, List<String> notes, EntityId keeper) { }

    record DoorV3(float degrees, String key) { }

    record DoorV2Enum(float angle, String key, Thread.State state) { }

    record DoorV2Retyped(double angle, String key) { }

    private static Save doors() {
        World world = World.create(Rules.builder().part("door", DoorV1.class).build());
        world.spawn(new DoorV1(0.5f, "brass"));
        world.spawn(new DoorV1(0.25f, "iron"), new Lasting(1, 2));
        return world.save();
    }

    private static final EntityId BRASS = new EntityId(0, 0);
    private static final EntityId IRON = new EntityId(1, 0);

    @Test
    @DisplayName("an older save's part keeps its fields and has zeros for those added since")
    void addedFields() {
        // Declared after another part, so its place among the parts is not the one it was saved with.
        World world = World.restore(Rules.builder().part("animal", Animal.class).part("door", DoorV2.class, 2)
                .build(), doors());
        assertEquals(new DoorV2(0.5f, "brass", 0, "", List.of(), EntityId.NONE),
                world.get(BRASS, DoorV2.class).orElseThrow());
        assertEquals(IRON, world.find(new Lasting(1, 2)).orElseThrow());
    }

    @Test
    @DisplayName("an upgrade says what adding fields cannot")
    void anUpgrade() {
        Upgrade toDegrees = (from, fields) -> {
            assertEquals(1, from);
            return Map.of("degrees", (Float) fields.get("angle") * 360, "key", fields.get("key"));
        };
        World world = World.restore(Rules.builder().part("door", DoorV3.class, 3, toDegrees).build(), doors());
        assertEquals(new DoorV3(90, "iron"), world.get(IRON, DoorV3.class).orElseThrow());
    }

    @Test
    @DisplayName("a save that cannot be read is refused, saying why, and never read wrong")
    void refusals() {
        refused("these rules do not", Rules.EMPTY);
        refused("still v1", Rules.builder().part("door", DoorV2.class).build());
        refused("[angle]", Rules.builder().part("door", DoorV3.class, 3).build());
        refused("no zero", Rules.builder().part("door", DoorV2Enum.class, 2).build());
        refused("angle was a float", Rules.builder().part("door", DoorV2Retyped.class, 2).build());

        World newer = World.create(Rules.builder().part("door", DoorV2.class, 2).build());
        newer.spawn(new DoorV2(0, "", 0, "", List.of(), EntityId.NONE));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> World.restore(Rules.builder().part("door", DoorV1.class).build(), newer.save()));
        assertTrue(e.getMessage().contains("newer"), e.getMessage());
    }

    private static void refused(String why, Rules rules) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> World.restore(rules, doors()));
        assertTrue(e.getMessage().contains(why), e.getMessage());
    }
}
