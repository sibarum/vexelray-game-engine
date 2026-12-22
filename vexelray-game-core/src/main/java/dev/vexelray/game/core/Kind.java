package dev.vexelray.game.core;

import java.lang.reflect.Array;
import java.util.Arrays;

/** How a part's field is stored: one array of this kind per field, a row per entity. */
public enum Kind {
    FLOAT(float.class, 0f),
    DOUBLE(double.class, 0d),
    INT(int.class, 0),
    LONG(long.class, 0L),
    BOOLEAN(boolean.class, false),
    /** An {@link EntityId}, packed into a long. A kind of its own, so what holds a reference can be found. */
    ENTITY(long.class, EntityId.NONE),
    /** A string, an enum or a list: one immutable object a row. */
    VALUE(Object.class, null);

    private final Class<?> element;
    private final Object zero;

    Kind(Class<?> element, Object zero) {
        this.element = element;
        this.zero = zero;
    }

    /** What a field added since an old save reads as; null where the kind alone cannot say. */
    Object zero() {
        return zero;
    }

    Object copy(Object array, int length) {
        Object out = Array.newInstance(element, length);
        if (array != null) {
            System.arraycopy(array, 0, out, 0, Math.min(length, Array.getLength(array)));
        }
        return out;
    }

    // Statements, not a switch expression: one of those would promote every number to a double.
    Object get(Object array, int row) {
        switch (this) {
            case FLOAT: return ((float[]) array)[row];
            case DOUBLE: return ((double[]) array)[row];
            case INT: return ((int[]) array)[row];
            case LONG: return ((long[]) array)[row];
            case BOOLEAN: return ((boolean[]) array)[row];
            case ENTITY: return EntityId.unpack(((long[]) array)[row]);
            default: return ((Object[]) array)[row];
        }
    }

    void set(Object array, int row, Object value) {
        switch (this) {
            case FLOAT -> ((float[]) array)[row] = (Float) value;
            case DOUBLE -> ((double[]) array)[row] = (Double) value;
            case INT -> ((int[]) array)[row] = (Integer) value;
            case LONG -> ((long[]) array)[row] = (Long) value;
            case BOOLEAN -> ((boolean[]) array)[row] = (Boolean) value;
            case ENTITY -> ((long[]) array)[row] = ((EntityId) value).pack();
            case VALUE -> ((Object[]) array)[row] = value;
        }
    }

    boolean same(Object a, Object b, int size) {
        return a == b || switch (this) {
            case FLOAT -> Arrays.equals((float[]) a, 0, size, (float[]) b, 0, size);
            case DOUBLE -> Arrays.equals((double[]) a, 0, size, (double[]) b, 0, size);
            case INT -> Arrays.equals((int[]) a, 0, size, (int[]) b, 0, size);
            case LONG, ENTITY -> Arrays.equals((long[]) a, 0, size, (long[]) b, 0, size);
            case BOOLEAN -> Arrays.equals((boolean[]) a, 0, size, (boolean[]) b, 0, size);
            case VALUE -> Arrays.equals((Object[]) a, 0, size, (Object[]) b, 0, size);
        };
    }
}
