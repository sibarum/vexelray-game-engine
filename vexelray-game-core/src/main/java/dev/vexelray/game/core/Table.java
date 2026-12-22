package dev.vexelray.game.core;

import java.util.ArrayList;
import java.util.List;

/** The entities holding exactly one set of parts, a row each. Its rows stay packed: the last fills one that goes. */
final class Table {

    /** Its parts, in their {@link Rules}' order. */
    final PartType[] parts;
    final Store ids;
    final Store[][] cells;
    int size;

    Table(PartType[] parts) {
        this.parts = parts;
        this.ids = new Store(Kind.ENTITY);
        this.cells = new Store[parts.length][];
        for (int p = 0; p < parts.length; p++) {
            cells[p] = parts[p].fields().stream().map(f -> new Store(f.kind())).toArray(Store[]::new);
        }
    }

    Table(PartType[] parts, Store ids, Store[][] cells, int size) {
        this.parts = parts;
        this.ids = ids;
        this.cells = cells;
        this.size = size;
    }

    /** Where {@code part} is among its parts, or -1. */
    int find(PartType part) {
        for (int p = 0; p < parts.length; p++) {
            if (parts[p] == part) {
                return p;
            }
        }
        return -1;
    }

    EntityId id(int row) {
        return (EntityId) ids.get(row);
    }

    int add(EntityId id) {
        ids.set(size, id);
        return size++;
    }

    void write(int part, int row, Record value) {
        parts[part].layout.write(value, cells[part], row);
    }

    Record read(int part, int row) {
        Store[] from = cells[part];
        return parts[part].layout.read(field -> from[field].get(row));
    }

    /** Takes a row out. The entity now in its place, if one moved there, is {@link #id id(row)}. */
    void remove(int row) {
        int last = --size;
        ids.remove(row, last);
        for (Store[] part : cells) {
            for (Store field : part) {
                field.remove(row, last);
            }
        }
    }

    Snapshot.Table freeze() {
        List<List<Column>> columns = new ArrayList<>();
        for (Store[] part : cells) {
            List<Column> fields = new ArrayList<>();
            for (Store field : part) {
                fields.add(field.freeze(size));
            }
            columns.add(List.copyOf(fields));
        }
        return new Snapshot.Table(ids.freeze(size), List.of(parts), List.copyOf(columns));
    }
}
