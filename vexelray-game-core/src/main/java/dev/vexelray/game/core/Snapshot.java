package dev.vexelray.game.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import sibarum.kronometer.Dur;

/**
 * The world as one finished step left it: what crosses to the view, never the world itself (architecture.md,
 * <em>The world and its lanes</em>). Deeply immutable, so any thread reads it. It is the world's own columns, and a
 * column no step has changed since is the same array in the next snapshot.
 *
 * <p>Two are equal when everything in them is, the place of each entity's row included.
 */
public final class Snapshot {

    /** Before the first step: nothing in it, no time passed. */
    public static final Snapshot EMPTY = new Snapshot(0, Dur.ZERO, List.of(), 0, 0, 0);

    /** Every entity with exactly one set of parts, a row each. */
    public static final class Table {
        private final Column ids;
        private final List<PartType> parts;
        private final List<List<Column>> columns;

        Table(Column ids, List<PartType> parts, List<List<Column>> columns) {
            this.ids = ids;
            this.parts = parts;
            this.columns = columns;
        }

        public int size() {
            return ids.size();
        }

        public EntityId id(int row) {
            return ids.entityAt(row);
        }

        /** The entities, an {@link Kind#ENTITY} column. */
        public Column ids() {
            return ids;
        }

        public List<PartType> parts() {
            return parts;
        }

        /** The columns of the {@code part}-th of {@link #parts()}, in the order of its {@link PartType#fields()}. */
        public List<Column> columns(int part) {
            return columns.get(part);
        }

        public boolean has(Class<? extends Record> part) {
            return find(part) >= 0;
        }

        /** One field of a part these entities have, by its path: {@code "position.x"}. */
        public Column column(Class<? extends Record> part, String path) {
            int at = find(part);
            if (at < 0) {
                throw new IllegalArgumentException("these entities have no " + part.getName());
            }
            return columns.get(at).get(parts.get(at).layout.field(path));
        }

        /** One entity's part, if these have it. */
        public <P extends Record> Optional<P> get(int row, Class<P> part) {
            Objects.checkIndex(row, size());
            int at = find(part);
            if (at < 0) {
                return Optional.empty();
            }
            List<Column> from = columns.get(at);
            return Optional.of(part.cast(parts.get(at).layout.read(field -> from.get(field).valueAt(row))));
        }

        private int find(Class<?> part) {
            for (int p = 0; p < parts.size(); p++) {
                if (parts.get(p).type() == part) {
                    return p;
                }
            }
            return -1;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Table t && t.ids.equals(ids) && t.parts.equals(parts) && t.columns.equals(columns);
        }

        @Override
        public int hashCode() {
            return Objects.hash(ids, parts);
        }
    }

    /** Where each slot's entity is: its table, or -1, and its row. */
    private record Index(int[] table, int[] row) { }

    private final long step;
    private final Dur time;
    private final List<Table> tables;
    private final int delivered;
    private final int dropped;
    private final int deferred;
    /** Made by the first lookup. Two threads may both make it, and they make the same one. */
    private Index index;

    Snapshot(long step, Dur time, List<Table> tables, int delivered, int dropped, int deferred) {
        this.step = step;
        this.time = time;
        this.tables = List.copyOf(tables);
        this.delivered = delivered;
        this.dropped = dropped;
        this.deferred = deferred;
    }

    /** The step that made it, from 1; 0 before the first. */
    public long step() {
        return step;
    }

    /** The world's time at the end of that step. */
    public Dur time() {
        return time;
    }

    /** Events heard in the step. */
    public int delivered() {
        return delivered;
    }

    /** Events in the step whose entity had ended or never was. */
    public int dropped() {
        return dropped;
    }

    /** Events left for the next step because the step reached its limit ({@link Rules#maxDeliveries}). */
    public int deferred() {
        return deferred;
    }

    /** Every table with an entity in it, ordered by which parts each has. */
    public List<Table> tables() {
        return tables;
    }

    /** The tables whose entities have all of {@code parts}: what a view goes over. */
    @SafeVarargs
    public final List<Table> with(Class<? extends Record>... parts) {
        return tables.stream().filter(t -> Arrays.stream(parts).allMatch(t::has)).toList();
    }

    /** Every entity alive at the end of the step, in id order. */
    public List<EntityId> ids() {
        List<EntityId> ids = new ArrayList<>(size());
        for (Table table : tables) {
            for (int row = 0; row < table.size(); row++) {
                ids.add(table.id(row));
            }
        }
        ids.sort(null);
        return List.copyOf(ids);
    }

    /** Whether {@code id} was alive at the end of the step. */
    public boolean alive(EntityId id) {
        Index at = index();
        return id.slot() < at.table.length && at.table[id.slot()] >= 0
                && tables.get(at.table[id.slot()]).id(at.row[id.slot()]).equals(id);
    }

    /** An entity's part as the step left it, if it was alive and had one. */
    public <P extends Record> Optional<P> get(EntityId id, Class<P> part) {
        return alive(id) ? tables.get(index().table[id.slot()]).get(index().row[id.slot()], part) : Optional.empty();
    }

    /** How many entities were alive at the end of the step. */
    public int size() {
        int size = 0;
        for (Table table : tables) {
            size += table.size();
        }
        return size;
    }

    private Index index() {
        Index made = index;
        if (made == null) {
            int slots = 0;
            for (Table table : tables) {
                for (int row = 0; row < table.size(); row++) {
                    slots = Math.max(slots, table.id(row).slot() + 1);
                }
            }
            made = new Index(new int[slots], new int[slots]);
            Arrays.fill(made.table, -1);
            for (int t = 0; t < tables.size(); t++) {
                for (int row = 0; row < tables.get(t).size(); row++) {
                    int slot = tables.get(t).id(row).slot();
                    made.table[slot] = t;
                    made.row[slot] = row;
                }
            }
            index = made;
        }
        return made;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Snapshot s && s.step == step && s.time.equals(time) && s.delivered == delivered
                && s.dropped == dropped && s.deferred == deferred && s.tables.equals(tables);
    }

    @Override
    public int hashCode() {
        return Objects.hash(step, time, tables);
    }

    @Override
    public String toString() {
        return "Snapshot[step " + step + ", " + time + ", " + size() + " entities in " + tables.size() + " tables]";
    }
}
