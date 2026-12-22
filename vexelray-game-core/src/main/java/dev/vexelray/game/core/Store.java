package dev.vexelray.game.core;

import java.lang.reflect.Array;

/** A column while the world may still write it. Freezing shares its array; the next write copies it. */
final class Store {

    final Kind kind;
    private Object array;
    private boolean shared;

    Store(Kind kind) {
        this.kind = kind;
        this.array = kind.copy(null, 0);
    }

    /** Goes on from a frozen column without copying it. */
    Store(Column column) {
        this.kind = column.kind;
        this.array = column.array;
        this.shared = true;
    }

    Object get(int row) {
        return kind.get(array, row);
    }

    /** Writes a row, growing to it. Writing what is there already does nothing, so the array stays shared. */
    void set(int row, Object value) {
        if (row < Array.getLength(array) && value.equals(kind.get(array, row))) {
            return;
        }
        kind.set(own(row + 1), row, value);
    }

    void copyRow(Store from, int fromRow, int row) {
        Object to = own(row + 1);
        System.arraycopy(from.array, fromRow, to, row, 1);
    }

    /** Fills {@code row} from the last one, which goes. */
    void remove(int row, int last) {
        if (row != last) {
            Object own = own(0);
            System.arraycopy(own, last, own, row, 1);
        }
        if (kind == Kind.VALUE && !shared) {
            ((Object[]) array)[last] = null;
        }
    }

    /** The array, this store's alone and at least {@code capacity} long. */
    Object own(int capacity) {
        int length = Array.getLength(array);
        if (capacity > length) {
            array = kind.copy(array, Math.max(Math.max(capacity, 2 * length), 8));
            shared = false;
        } else if (shared) {
            array = kind.copy(array, length);
            shared = false;
        }
        return array;
    }

    Column freeze(int size) {
        shared = true;
        return new Column(kind, array, size);
    }
}
