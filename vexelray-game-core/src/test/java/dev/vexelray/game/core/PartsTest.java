package dev.vexelray.game.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import sibarum.kronometer.Dur;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Parts as columns: what a part may be, the systems that run over them, and the snapshots that share them. */
class PartsTest {

    private static final Dur DT = Dur.ms(20);

    enum Colour { RED, GREEN }

    record Vec(float x, float y) { }

    record Position(Vec at) { }

    record Velocity(Vec by) { }

    record Everything(float f, double d, int i, long l, boolean b, EntityId e, String s, Colour c, List<Vec> list,
                      Vec nested, Dur time) { }

    record Frozen() { }

    private static Rules.Builder rules() {
        return Rules.builder().part("position", Position.class).part("velocity", Velocity.class)
                .part("everything", Everything.class).part("frozen", Frozen.class);
    }

    private static final WorldSystem MOVE = (rows, step) -> {
        float[] x = rows.floats(Position.class, "at.x");
        Column dx = rows.read(Velocity.class, "by.x");
        for (int row = 0; row < rows.size(); row++) {
            x[row] += dx.floatAt(row);
        }
    };

    @Test
    @DisplayName("a part of every kind of field comes back as it went in, and a list is copied")
    void everyKindOfField() {
        World world = World.create(rules().build());
        List<Vec> list = new ArrayList<>(List.of(new Vec(1, 2)));
        Everything put = new Everything(1.5f, 2.5, -3, 1L << 40, true, EntityId.NONE, "s", Colour.GREEN, list,
                new Vec(-0f, Float.NaN), DT);
        EntityId id = world.spawn(put);
        list.clear();
        Everything got = world.step(DT).get(id, Everything.class).orElseThrow();
        assertEquals(List.of(new Vec(1, 2)), got.list(), "the caller's list is not the world's");
        assertEquals(put.nested(), got.nested());
        assertEquals(List.of(1.5f, 2.5, -3, 1L << 40, true, EntityId.NONE, "s", Colour.GREEN, DT),
                List.of(got.f(), got.d(), got.i(), got.l(), got.b(), got.e(), got.s(), got.c(), got.time()));
        assertEquals(List.of("at.x", "at.y"), world.rules().type(Position.class).fields().stream()
                .map(PartType.Field::path).toList());
        assertThrows(NullPointerException.class, () -> World.create(rules().build()).spawn(new Position(null)));
    }

    @Test
    @DisplayName("a part that could change after it was published is refused when it is declared")
    void mutablePartsAreRefused() {
        record Array(float[] values) { }
        record Anything(Object value) { }
        record Unordered(Set<String> names) { }
        record Hidden(List<Array> arrays) { }
        record Raw(@SuppressWarnings("rawtypes") List list) { }
        for (Class<? extends Record> type : Rules.with(Array.class, Anything.class, Unordered.class, Hidden.class,
                Raw.class)) {
            assertThrows(IllegalArgumentException.class, () -> Rules.builder().part("bad", type), type.getName());
        }
        assertThrows(IllegalArgumentException.class, () -> rules().part("position", Vec.class), "a name taken");
        assertThrows(IllegalArgumentException.class, () -> rules().part("again", Position.class), "a record taken");
    }

    @Test
    @DisplayName("a system runs over every table with its parts, whatever else they have, and no other")
    void aSystemRunsOverColumns() {
        AtomicInteger calls = new AtomicInteger();
        World world = World.create(rules()
                .system(Rules.with(Position.class, Velocity.class), MOVE)
                .system(Rules.with(Position.class), (rows, step) -> {
                    calls.incrementAndGet();
                    assertThrows(IllegalArgumentException.class, () -> rows.ints(Position.class, "at.x"));
                    assertThrows(IllegalArgumentException.class, () -> rows.floats(Position.class, "at.z"));
                    rows.floats(Position.class, "at.x");
                    assertThrows(IllegalStateException.class, () -> rows.read(Position.class, "at.x"));
                }).build());
        EntityId still = world.spawn(new Position(new Vec(1, 0)));
        EntityId moving = world.spawn(new Position(new Vec(1, 0)), new Velocity(new Vec(2, 0)));
        EntityId tagged = world.spawn(new Frozen(), new Velocity(new Vec(3, 0)), new Position(new Vec(1, 0)));

        Snapshot s = world.step(DT);
        assertEquals(1f, s.get(still, Position.class).orElseThrow().at().x());
        assertEquals(3f, s.get(moving, Position.class).orElseThrow().at().x());
        assertEquals(4f, s.get(tagged, Position.class).orElseThrow().at().x());
        assertEquals(3, calls.get(), "one call a table");
        assertEquals(2, s.with(Position.class, Velocity.class).size());

        float[] out = new float[2];
        s.with(Frozen.class).getFirst().column(Position.class, "at.x").copyInto(out, 1);
        assertArrayEquals(new float[] {0, 4}, out);
    }

    @Test
    @DisplayName("a snapshot keeps what it had, and shares the columns no step has changed since")
    void snapshotsShareColumns() {
        World world = World.create(rules().system(Rules.with(Position.class, Velocity.class), MOVE).build());
        EntityId id = world.spawn(new Position(new Vec(0, 7)), new Velocity(new Vec(1, 0)));
        Snapshot.Table first = world.step(DT).tables().getFirst();
        Snapshot.Table second = world.step(DT).tables().getFirst();
        assertEquals(1f, first.column(Position.class, "at.x").floatAt(0));
        assertEquals(2f, second.column(Position.class, "at.x").floatAt(0));
        assertSame(first.column(Position.class, "at.y").array, second.column(Position.class, "at.y").array);
        assertSame(first.column(Velocity.class, "by.x").array, second.column(Velocity.class, "by.x").array);

        world.destroy(id);
        assertEquals(id, second.id(0), "an end does not reach back into it");
        assertThrows(IndexOutOfBoundsException.class, () -> second.id(1));
    }

    @Test
    @DisplayName("a system may end and spawn while it holds columns; both take effect after it")
    void structureWaitsForTheSystem() {
        AtomicReference<Rows> kept = new AtomicReference<>();
        World world = World.create(rules().system(Rules.with(Position.class), (rows, step) -> {
            kept.set(rows);
            float[] x = rows.floats(Position.class, "at.x");
            int size = rows.size();
            for (int row = 0; row < size; row++) {
                x[row]++;
                if (rows.id(row).slot() % 2 == 0) {
                    step.destroy(rows.id(row));
                    step.spawn(new Position(new Vec(100, 0)));
                }
            }
            assertEquals(size, rows.size(), "the rows stand still while it runs");
        }).build());
        List<EntityId> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(world.spawn(new Position(new Vec(i, 0))));
        }
        Snapshot s = world.step(DT);
        assertEquals(5, s.size(), "three ended, three made, two stayed");
        assertFalse(s.alive(ids.get(4)));
        assertEquals(2f, s.get(ids.get(1), Position.class).orElseThrow().at().x());
        assertEquals(4f, s.get(ids.get(3), Position.class).orElseThrow().at().x());
        assertEquals(3, s.ids().stream().filter(id -> s.get(id, Position.class).orElseThrow().at().x() == 100).count(),
                "a new one has not stepped");
        assertThrows(IllegalStateException.class, () -> kept.get().size());
    }

    @Test
    @DisplayName("through thousands of random changes the tables hold what a plain map says they should")
    void tablesAgreeWithAMap() {
        World world = World.create(rules().build());
        Random random = new Random(7);
        Map<EntityId, Map<Class<?>, Record>> model = new HashMap<>();
        List<EntityId> ids = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) {
            Record part = switch (random.nextInt(3)) {
                case 0 -> new Position(new Vec(i, -i));
                case 1 -> new Velocity(new Vec(-i, i));
                default -> new Frozen();
            };
            EntityId id = ids.isEmpty() ? null : ids.get(random.nextInt(ids.size()));
            int what = random.nextInt(10);
            if (id == null || what < 3) {
                id = world.spawn(part);
                ids.add(id);
                model.put(id, new HashMap<>(Map.of(part.getClass(), part)));
            } else if (what < 6) {
                world.set(id, part);
                model.get(id).put(part.getClass(), part);
            } else if (what < 8) {
                world.remove(id, part.getClass());
                model.get(id).remove(part.getClass());
            } else {
                world.destroy(id);
                ids.remove(id);
                model.remove(id);
            }
            if (i % 500 == 0) {
                agree(model, world.step(DT));
            }
        }
        agree(model, world.step(DT));
        assertTrue(model.size() > 100, "it held something: " + model.size());
    }

    private static void agree(Map<EntityId, Map<Class<?>, Record>> model, Snapshot s) {
        assertEquals(model.keySet().stream().sorted().toList(), s.ids());
        model.forEach((id, parts) -> {
            for (Class<? extends Record> type : Rules.with(Position.class, Velocity.class, Frozen.class)) {
                assertEquals(parts.get(type), s.get(id, type).orElse(null));
            }
        });
    }
}
