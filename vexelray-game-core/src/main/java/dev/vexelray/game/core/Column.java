package dev.vexelray.game.core;

import java.util.Objects;

/**
 * One field of one part, for every entity of a table: an array nothing can write any more. It is what crosses to a
 * view, and it is immutable, so it is read from any thread. A world that goes on to change the field copies the array
 * first, and one that does not shares it with the next snapshot.
 */
public final class Column {

    final Kind kind;
    final Object array;
    private final int size;

    Column(Kind kind, Object array, int size) {
        this.kind = kind;
        this.array = array;
        this.size = size;
    }

    /** How it is stored, which says which of the reads below applies. */
    public Kind kind() {
        return kind;
    }

    /** How many rows it has. */
    public int size() {
        return size;
    }

    public float floatAt(int row) {
        return ((float[]) at(Kind.FLOAT, row))[row];
    }

    public double doubleAt(int row) {
        return ((double[]) at(Kind.DOUBLE, row))[row];
    }

    public int intAt(int row) {
        return ((int[]) at(Kind.INT, row))[row];
    }

    public long longAt(int row) {
        return ((long[]) at(Kind.LONG, row))[row];
    }

    public boolean booleanAt(int row) {
        return ((boolean[]) at(Kind.BOOLEAN, row))[row];
    }

    public EntityId entityAt(int row) {
        return EntityId.unpack(((long[]) at(Kind.ENTITY, row))[row]);
    }

    /** The row's value whatever its kind, boxed. */
    public Object valueAt(int row) {
        return kind.get(at(kind, row), row);
    }

    /** Copies every row of a {@link Kind#FLOAT} column into {@code out} from {@code at} on: towards a device feed. */
    public void copyInto(float[] out, int at) {
        if (kind != Kind.FLOAT) {
            throw new IllegalStateException("a " + kind + " column is not FLOAT");
        }
        if (size > 0) {
            System.arraycopy(array, 0, out, at, size);
        }
    }

    private Object at(Kind wanted, int row) {
        if (kind != wanted) {
            throw new IllegalStateException("a " + kind + " column is not " + wanted);
        }
        Objects.checkIndex(row, size);      // the array may be longer than what is alive in it
        return array;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Column c && c.kind == kind && c.size == size && kind.same(array, c.array, size);
    }

    @Override
    public int hashCode() {
        int hash = kind.ordinal();
        for (int row = 0; row < size; row++) {
            hash = 31 * hash + kind.get(array, row).hashCode();
        }
        return hash;
    }
}
