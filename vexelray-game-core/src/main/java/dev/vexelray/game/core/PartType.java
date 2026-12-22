package dev.vexelray.game.core;

import java.util.List;
import java.util.Objects;

/**
 * One kind of part a world knows: a record, under a name and a version that a save keeps. Declared to a
 * {@link Rules.Builder}, which checks that the record is deeply immutable and works out its columns.
 *
 * <p>A record field that is a {@code float}, {@code double}, {@code int}, {@code long} or {@code boolean} is a packed
 * column, a nested record is flattened into its own fields ({@code position.x}), and an {@link EntityId}, a string,
 * an enum or a list of those is a column too. Nothing else is taken: an array or a mutable object would let a
 * snapshot change after it was published, and a set or a map has no order two runs would agree on.
 */
public final class PartType {

    /**
     * One column of a part.
     *
     * @param path its name, with the records it is nested in: {@code position.x}
     * @param kind how it is stored
     * @param type its declared Java type, as {@link java.lang.reflect.Type#getTypeName()} writes it
     */
    public record Field(String path, Kind kind, String type) { }

    private final String name;
    private final int version;
    private final Class<? extends Record> type;
    final Upgrade upgrade;
    final Layout layout;
    /** Its place in its {@link Rules}, by which a table's parts are ordered. */
    final int index;

    PartType(String name, int version, Class<? extends Record> type, Upgrade upgrade, int index) {
        this.name = Objects.requireNonNull(name, "name");
        this.version = version;
        this.type = type;
        this.upgrade = upgrade;
        this.layout = new Layout(type);
        this.index = index;
        if (name.isBlank()) {
            throw new IllegalArgumentException("a part needs a name: " + type.getName());
        }
        if (version < 1) {
            throw new IllegalArgumentException("a part's version is from 1, not " + version + ": " + name);
        }
    }

    /** What a save calls it. */
    public String name() {
        return name;
    }

    /** Which shape of it this is, from 1. */
    public int version() {
        return version;
    }

    /** The record it is written as. */
    public Class<? extends Record> type() {
        return type;
    }

    /** Its columns, in the record's order. */
    public List<Field> fields() {
        return layout.fields;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PartType p && p.type == type && p.version == version && p.name.equals(name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, version, type);
    }

    @Override
    public String toString() {
        return name + " v" + version + " (" + type.getName() + ")";
    }
}
