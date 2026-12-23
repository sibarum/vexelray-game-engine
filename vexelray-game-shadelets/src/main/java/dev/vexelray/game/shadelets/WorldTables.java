package dev.vexelray.game.shadelets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A world's tables as a shader and the CPU twin read them, whole: the looks, the environment, the objects' records, and
 * the list of objects a march goes through. For a world that is put together once and then only looked at.
 *
 * <pre>{@code
 * WorldTables.Builder world = WorldTables.of(composition);
 * int sponge = world.add(look, 0, 0, 0, 10);
 * WorldTables tables = world.environment(environment).build();
 * }</pre>
 *
 * Compared by identity: it is a snapshot, not a value.
 */
public final class WorldTables {

    private final float[] floats;
    private final int objectsAt;
    private final int objects;
    private final int environment;
    private final List<Shelled> shells;

    /** An object drawn through its shell: its name, the shell, and where its record says it is. */
    public record Shelled(int object, Shell shell, float x, float y, float z, float scale) {
    }

    private WorldTables(float[] floats, int objectsAt, int objects, int environment, List<Shelled> shells) {
        this.shells = List.copyOf(shells);
        this.floats = floats;
        this.objectsAt = objectsAt;
        this.objects = objects;
        this.environment = environment;
    }

    public static Builder of(WorldComposition composition) {
        return new Builder(new WorldTable(composition.manifest()));
    }

    /** A copy of the whole buffer, to upload or to give a twin. */
    public float[] floats() {
        return floats.clone();
    }

    /** Where in the buffer the list of objects starts: one float each, the object's name. */
    public int objectsAt() {
        return objectsAt;
    }

    /** How many objects are in the list. */
    public int objects() {
        return objects;
    }

    /** The environment's name, as {@link WorldComposition.Functions#shade} takes it. */
    public int environment() {
        return environment;
    }

    /** The objects a march does not go through, since their shells are drawn instead. */
    public List<Shelled> shells() {
        return shells;
    }

    /** Puts a world together. Confined to one thread. */
    public static final class Builder {

        private final WorldTable table;
        private final List<float[]> records = new ArrayList<>();
        private final List<Integer> names = new ArrayList<>();
        private final List<Shelled> shells = new ArrayList<>();
        private int next = WorldTable.RECORDS_BASE;
        private Environment environment = new Environment(List.of(), List.of());

        private Builder(WorldTable table) {
            this.table = table;
        }

        /**
         * Puts an object in, as {@link WorldTable#record} takes it.
         *
         * @return its name: what the shader's functions and the twin call it
         */
        public int add(WorldLook look, float x, float y, float z, float scale, float... instance) {
            int name = put(table.record(look, x, y, z, scale, instance));
            names.add(name);
            return name;
        }

        /** The same, cut to a shell, and marched with the rest: for a few, or to compare. */
        public int add(WorldLook look, Shell shell, float x, float y, float z, float scale, float... instance) {
            int name = unseen(look, shell, x, y, z, scale, instance);
            names.add(name);
            return name;
        }

        /**
         * Puts an object in that is drawn through its shell: rasterised, and marched from where a ray enters it to where
         * it leaves. A picture that only marches does not show it.
         *
         * @return its name
         */
        public int shelled(WorldLook look, Shell shell, float x, float y, float z, float scale, float... instance) {
            int name = unseen(look, shell, x, y, z, scale, instance);
            shells.add(new Shelled(name, shell, x, y, z, scale));
            return name;
        }

        /**
         * Puts an object in that nothing draws, only asks about. {@link FullStyle} in the shell of a carved object is what
         * a body meets of it when it should not find the holes.
         *
         * @return its name
         */
        public int unseen(WorldLook look, Shell shell, float x, float y, float z, float scale, float... instance) {
            return put(table.record(look, shell, x, y, z, scale, instance));
        }

        private int put(float[] record) {
            int name = next;
            records.add(record);
            next += record.length;
            return name;
        }

        /** The lights and composites every object shares; none at all until this is said. */
        public Builder environment(Environment environment) {
            this.environment = environment;
            return this;
        }

        public WorldTables build() {
            int env = table.environment(environment);
            float[] looks = table.floats();
            float[] all = Arrays.copyOf(looks, next + names.size() + shells.size());
            int at = WorldTable.RECORDS_BASE;
            for (float[] record : records) {
                System.arraycopy(record, 0, all, at, record.length);
                at += record.length;
            }
            for (int name : names) {
                all[at++] = name;
            }
            for (Shelled shelled : shells) {
                all[at++] = shelled.object();
            }
            // A mirror sees them all, however each is drawn.
            all[env + WorldComposition.SEEN_AT] = next;
            all[env + WorldComposition.SEEN_AT + 1] = names.size() + shells.size();
            return new WorldTables(all, next, names.size(), env, shells);
        }
    }
}
