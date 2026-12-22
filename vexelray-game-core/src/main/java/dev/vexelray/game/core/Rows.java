package dev.vexelray.game.core;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * One table as a {@link WorldSystem} sees it: every entity with exactly some set of parts, a row each, a column per
 * field. Rows are from 0 to {@link #size()}; an array may be longer than that, and what lies past it means nothing.
 *
 * <p>A column is either read ({@link #read}) or taken to write ({@link #floats} and its kind, whose array holds the
 * values as they are). Take only what will be written: taking one copies it if a snapshot still holds it.
 */
public final class Rows {

    private final Table table;
    private final Rules rules;
    private final Set<Store> written = new HashSet<>();
    private boolean valid = true;

    Rows(Table table, Rules rules) {
        this.table = table;
        this.rules = rules;
    }

    void end() {
        valid = false;
    }

    /** How many entities it has. One ended during this call is still a row until it returns. */
    public int size() {
        check();
        return table.size;
    }

    public EntityId id(int row) {
        check();
        Objects.checkIndex(row, table.size);
        return table.id(row);
    }

    /** Whether these entities have {@code part}: for one the system can use but does not need. */
    public boolean has(Class<? extends Record> part) {
        check();
        return table.find(rules.type(part)) >= 0;
    }

    /** A field to read, by its path in the part: {@code "x"}, {@code "position.x"}. As it is now, for good. */
    public Column read(Class<? extends Record> part, String path) {
        Store store = store(part, path);
        if (written.contains(store)) {
            throw new IllegalStateException(path + " of " + part.getName() + " is being written; read its array");
        }
        return store.freeze(table.size);
    }

    public float[] floats(Class<? extends Record> part, String path) {
        return (float[]) write(part, path, Kind.FLOAT);
    }

    public double[] doubles(Class<? extends Record> part, String path) {
        return (double[]) write(part, path, Kind.DOUBLE);
    }

    public int[] ints(Class<? extends Record> part, String path) {
        return (int[]) write(part, path, Kind.INT);
    }

    public long[] longs(Class<? extends Record> part, String path) {
        return (long[]) write(part, path, Kind.LONG);
    }

    public boolean[] booleans(Class<? extends Record> part, String path) {
        return (boolean[]) write(part, path, Kind.BOOLEAN);
    }

    private Object write(Class<? extends Record> part, String path, Kind kind) {
        Store store = store(part, path);
        if (store.kind != kind) {
            throw new IllegalArgumentException(path + " of " + part.getName() + " is " + store.kind + ", not " + kind);
        }
        if (part == Lasting.class) {
            throw new IllegalArgumentException("a lasting id is given once and never changes");
        }
        written.add(store);
        return store.own(0);
    }

    private Store store(Class<? extends Record> part, String path) {
        check();
        PartType type = rules.type(part);
        int at = table.find(type);
        if (at < 0) {
            throw new IllegalArgumentException("these entities have no " + type.name() + "; ask has() first");
        }
        return table.cells[at][type.layout.field(path)];
    }

    private void check() {
        if (!valid) {
            throw new IllegalStateException("Rows are valid only during the call they were handed to");
        }
    }
}
