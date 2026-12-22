package dev.vexelray.game.shadelets;

import java.util.ArrayList;
import java.util.List;

/** A composition, its table and some objects in it, for a test to ask about. */
final class World {

    final WorldComposition composition;
    final WorldTable table;
    final WorldComposition.Functions functions;
    private final List<float[]> records = new ArrayList<>();
    private int next = WorldTable.RECORDS_BASE;

    World(WorldComposition composition) {
        this.composition = composition;
        this.table = new WorldTable(composition.manifest());
        this.functions = composition.functions(Backends.TABLES);
    }

    /** Puts an object in, and returns its name in the shader. */
    int add(WorldLook look, float x, float y, float z, float scale, float... instance) {
        float[] record = table.record(look, x, y, z, scale, instance);
        int object = next;
        records.add(record);
        next += record.length;
        return object;
    }

    float[] tables() {
        float[] all = new float[next];
        float[] looks = table.floats();
        System.arraycopy(looks, 0, all, 0, looks.length);
        int at = WorldTable.RECORDS_BASE;
        for (float[] record : records) {
            System.arraycopy(record, 0, all, at, record.length);
            at += record.length;
        }
        return all;
    }

    float[][] distanceAt(String name, double tolerance, float[]... rows) {
        return Backends.call(name, functions.distanceAt(), functions.all(), tables(), tolerance, rows);
    }

    float[][] normalAt(String name, double tolerance, float[]... rows) {
        return Backends.call(name, functions.normalAt(), functions.all(), tables(), tolerance, rows);
    }

    float[][] shade(String name, double tolerance, float[]... rows) {
        return Backends.call(name, functions.shade(), functions.all(), tables(), tolerance, rows);
    }

    float[][] composite(String name, double tolerance, float[]... rows) {
        return Backends.call(name, functions.composite(), functions.all(), tables(), tolerance, rows);
    }
}
