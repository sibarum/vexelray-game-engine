package dev.vexelray.game.core;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/** A part's record taken apart into fields and put together again. */
final class Layout {

    /** Where a record's fields are read from. */
    interface Cells {
        Object get(int field);
    }

    private static final Set<Class<?>> LISTED = Set.of(String.class, EntityId.class, Float.class, Double.class,
            Integer.class, Long.class, Boolean.class);

    final List<PartType.Field> fields;
    private final Node root;

    Layout(Class<? extends Record> type) {
        List<PartType.Field> found = new ArrayList<>();
        this.root = new Node(type, "", found, new ArrayDeque<>());
        this.fields = List.copyOf(found);
    }

    void write(Record part, Store[] cells, int row) {
        root.write(part, cells, row);
    }

    Record read(Cells cells) {
        return root.read(cells);
    }

    int field(String path) {
        for (int i = 0; i < fields.size(); i++) {
            if (fields.get(i).path().equals(path)) {
                return i;
            }
        }
        throw new IllegalArgumentException("no field " + path + " among "
                + fields.stream().map(PartType.Field::path).toList());
    }

    private static final class Node {
        private final Class<?> type;
        private final MethodHandle make;
        private final MethodHandle[] get;
        private final String[] path;
        private final Node[] nested;        // null where the component is a field
        private final int[] field;

        Node(Class<?> type, String prefix, List<PartType.Field> fields, Deque<Class<?>> inside) {
            if (inside.contains(type)) {
                throw new IllegalArgumentException("a part cannot hold itself: " + type.getName() + " in " + prefix);
            }
            inside.push(type);
            RecordComponent[] parts = type.getRecordComponents();
            this.type = type;
            this.get = new MethodHandle[parts.length];
            this.path = new String[parts.length];
            this.nested = new Node[parts.length];
            this.field = new int[parts.length];
            try {
                MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
                Class<?>[] types = Arrays.stream(parts).map(RecordComponent::getType).toArray(Class<?>[]::new);
                this.make = lookup.findConstructor(type, MethodType.methodType(void.class, types))
                        .asSpreader(Object[].class, parts.length)
                        .asType(MethodType.methodType(Object.class, Object[].class));
                for (int i = 0; i < parts.length; i++) {
                    path[i] = prefix + parts[i].getName();
                    get[i] = lookup.unreflect(parts[i].getAccessor())
                            .asType(MethodType.methodType(Object.class, Object.class));
                    Kind kind = kind(parts[i].getGenericType(), parts[i].getType());
                    if (kind != null) {
                        field[i] = fields.size();
                        fields.add(new PartType.Field(path[i], kind, parts[i].getGenericType().getTypeName()));
                    } else if (parts[i].getType().isRecord()) {
                        nested[i] = new Node(parts[i].getType(), path[i] + ".", fields, inside);
                    } else {
                        throw new IllegalArgumentException("a part cannot hold " + path[i] + ", a "
                                + parts[i].getGenericType().getTypeName() + ": only float, double, int, long, boolean,"
                                + " String, EntityId, enums, records of these, and lists of them");
                    }
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalArgumentException("cannot read the record " + type.getName(), e);
            }
            inside.pop();
        }

        void write(Object part, Store[] cells, int row) {
            for (int i = 0; i < get.length; i++) {
                Object value;
                try {
                    value = (Object) get[i].invokeExact(part);
                } catch (Throwable e) {
                    throw rethrow(e);
                }
                if (value == null) {
                    throw new NullPointerException("a part's field is never null: " + path[i] + " of "
                            + type.getName());
                }
                if (nested[i] != null) {
                    nested[i].write(value, cells, row);
                } else {
                    // A list's elements are immutable by its type, so a copy of the list is deeply so.
                    cells[field[i]].set(row, value instanceof List<?> list ? List.copyOf(list) : value);
                }
            }
        }

        Record read(Cells cells) {
            Object[] values = new Object[get.length];
            for (int i = 0; i < values.length; i++) {
                values[i] = nested[i] != null ? nested[i].read(cells) : cells.get(field[i]);
            }
            try {
                return (Record) (Object) make.invokeExact(values);
            } catch (Throwable e) {
                throw rethrow(e);
            }
        }
    }

    private static Kind kind(Type generic, Class<?> type) {
        if (type == float.class) {
            return Kind.FLOAT;
        } else if (type == double.class) {
            return Kind.DOUBLE;
        } else if (type == int.class) {
            return Kind.INT;
        } else if (type == long.class) {
            return Kind.LONG;
        } else if (type == boolean.class) {
            return Kind.BOOLEAN;
        } else if (type == EntityId.class) {
            return Kind.ENTITY;
        } else if (type == String.class || type.isEnum() || type == List.class && generic instanceof ParameterizedType p
                && listed(p.getActualTypeArguments()[0], new ArrayDeque<>())) {
            return Kind.VALUE;
        }
        return null;
    }

    /** Whether a list may hold it: immutable all the way down, and no list inside, so copying the list is enough. */
    private static boolean listed(Type element, Deque<Class<?>> inside) {
        if (!(element instanceof Class<?> type)) {
            return false;
        }
        if (LISTED.contains(type) || type.isPrimitive() || type.isEnum()) {
            return true;
        }
        if (!type.isRecord() || inside.contains(type)) {
            return false;
        }
        inside.push(type);
        boolean all = Arrays.stream(type.getRecordComponents()).allMatch(c -> listed(c.getGenericType(), inside));
        inside.pop();
        return all;
    }

    private static RuntimeException rethrow(Throwable e) {
        if (e instanceof RuntimeException r) {
            return r;
        }
        if (e instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(e);
    }
}
