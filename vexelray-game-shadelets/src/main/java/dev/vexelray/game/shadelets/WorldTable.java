package dev.vexelray.game.shadelets;

import dev.vexelray.game.math.Vec;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.diag.Diagnostics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Writes looks and environments into the table a world shader reads ({@link WorldComposition}'s layout), and objects'
 * records to go above them.
 *
 * <p>A look is written the first time it is asked for and never again, so its offset lasts. <b>What a missing shadelet
 * does depends on what it was for.</b> A look whose source or modifier the shader does not have is refused: without it
 * the object would be another shape, and the world stands on, picks and collides with shapes. A missing material, sky,
 * light, answer or composite is left out and said once through {@link Diagnostics#dropped}, as the canvas does with its painters.
 */
public final class WorldTable {

    /**
     * Where objects' records start. Below it are the looks, environments and styles, which grow as new ones are seen; a
     * fixed line, so records can be laid out while a look is still being added.
     */
    public static final int RECORDS_BASE = 1 << 16;

    private record Written(int offset, int instanceFloats, Map<String, Integer> instanceAt) {
    }

    private final WorldManifest manifest;
    private final Map<WorldLook, Written> looks = new HashMap<>();
    private final Map<Environment, Integer> environments = new HashMap<>();
    private final Map<Shell, Integer> shells = new HashMap<>();
    private float[] data = new float[256];
    private int size;
    private int version;

    public WorldTable(WorldManifest manifest) {
        this.manifest = manifest;
    }

    /** The look's offset, adding it the first time it is seen. */
    public int look(WorldLook look) {
        return written(look).offset;
    }

    /** Floats of per-instance values an object of this look carries. */
    public int instanceFloats(WorldLook look) {
        return written(look).instanceFloats;
    }

    /**
     * Where {@code shadelet}'s per-instance values start among an object's; -1 if the look has no part of that name. A
     * look that names one twice is asked about its first.
     */
    public int instanceAt(WorldLook look, String shadelet) {
        return written(look).instanceAt.getOrDefault(shadelet, -1);
    }

    /** The environment's offset, adding it the first time it is seen: what the shader's functions are given. */
    public int environment(Environment environment) {
        Integer known = environments.get(environment);
        if (known != null) {
            return known;
        }
        List<List<Part>> named = List.of(one(environment.sky(), WorldManifest.Role.SKY),
                one(environment.answers().shadow(), WorldManifest.Role.SHADOW),
                one(environment.answers().openness(), WorldManifest.Role.OPENNESS),
                one(environment.mirror(), WorldManifest.Role.MIRROR),
                one(environment.mirrored().shadow(), WorldManifest.Role.SHADOW),
                one(environment.mirrored().openness(), WorldManifest.Role.OPENNESS));
        List<Part> lights = optional(environment.lights(), WorldManifest.Role.LIGHT);
        List<Part> composites = optional(environment.composites(), WorldManifest.Role.AIR, WorldManifest.Role.DISPLAY);
        for (int k = 1; k < composites.size(); k++) {
            if (composites.get(k).entry.role() == WorldManifest.Role.AIR
                    && composites.get(k - 1).entry.role() == WorldManifest.Role.DISPLAY) {
                throw new IllegalArgumentException("'" + composites.get(k).entry.name() + "' is of the air, so it cannot come after '"
                        + composites.get(k - 1).entry.name() + "', which is of how that is shown");
            }
        }
        int[][] namedStyles = named.stream().map(this::styles).toArray(int[][]::new);
        int[] lightStyles = styles(lights);
        int[] compositeStyles = styles(composites);
        int offset = size;
        for (int k = 0; k < named.size(); k++) {
            put(named.get(k).isEmpty() ? WorldComposition.NOBODY : named.get(k).getFirst().entry.id());
            put(named.get(k).isEmpty() ? 0 : namedStyles[k][0]);
        }
        // The list of what there is to see is whoever's who lays the objects out: none, until they say.
        put(0);
        put(0);
        putWorld(lights, lightStyles);
        putWorld(composites, compositeStyles);
        environments.put(environment, offset);
        version++;
        return offset;
    }

    /** The shell's offset, adding it the first time it is seen. */
    public int shell(Shell shell) {
        Integer known = shells.get(shell);
        if (known != null) {
            return known;
        }
        int offset = size;
        put(shell.faces().size());
        float around = 0;
        for (Shell.Face face : shell.faces()) {
            for (Vec corner : face.corners()) {
                around = Math.max(around, (float) corner.length());
            }
        }
        put(Math.nextUp(around));
        for (Shell.Face face : shell.faces()) {
            Shell.Plane plane = face.plane();
            put(plane.normal().x());
            put(plane.normal().y());
            put(plane.normal().z());
            put(plane.distance());
        }
        shells.put(shell, offset);
        version++;
        return offset;
    }

    /** {@link #record(WorldLook, float, float, float, float, float...)}, of an object cut to {@code shell}. */
    public float[] record(WorldLook look, Shell shell, float x, float y, float z, float scale, float... instance) {
        float[] out = record(look, x, y, z, scale, instance);
        out[5] = shell(shell);
        return out;
    }

    /**
     * An object's record, for its host to put at {@link #RECORDS_BASE} or above; the offset it goes to is the object's
     * name in the shader.
     *
     * @param scale    how large, evenly on every axis; above 0
     * @param instance its per-instance values, in look order: {@link #instanceFloats} of them
     */
    public float[] record(WorldLook look, float x, float y, float z, float scale, float... instance) {
        Written w = written(look);
        if (instance.length != w.instanceFloats) {
            throw new IllegalArgumentException("an object of this look carries " + w.instanceFloats
                    + " per-instance floats, not " + instance.length);
        }
        if (!(scale > 0) || Float.isInfinite(scale)) {
            throw new IllegalArgumentException("an object's scale is above 0, not " + scale);
        }
        float[] out = new float[WorldComposition.RECORD_HEADER + instance.length];
        out[0] = w.offset;
        out[1] = x;
        out[2] = y;
        out[3] = z;
        out[4] = scale;
        out[5] = WorldComposition.NO_SHELL;
        System.arraycopy(instance, 0, out, WorldComposition.RECORD_HEADER, instance.length);
        return out;
    }

    /** Moves whenever the table does: a host uploads {@link #floats()} again when it differs from the last it saw. */
    public int version() {
        return version;
    }

    /** The looks, environments and styles, to upload at offset 0. */
    public float[] floats() {
        return Arrays.copyOf(data, size);
    }

    private record Part(WorldManifest.Entry entry, Look.Use use) {
    }

    private Written written(WorldLook look) {
        Written known = looks.get(look);
        if (known != null) {
            return known;
        }
        Part source = required(look.source(), WorldManifest.Role.SOURCE);
        List<Part> modifiers = look.modifiers().stream()
                .map(use -> required(use, WorldManifest.Role.MODIFIER)).toList();
        List<Part> materials = optional(look.materials(), WorldManifest.Role.MATERIAL);
        List<Part> cut = optional(look.cut(), WorldManifest.Role.MATERIAL);

        // Styles first, so the look's entries can name where they went.
        int sourceStyle = style(source);
        int[] modifierStyles = styles(modifiers);
        int[] materialStyles = styles(materials);
        int[] cutStyles = styles(cut);

        int offset = size;
        Map<String, Integer> instanceAt = new HashMap<>();
        int instance = put(source, sourceStyle, 0, instanceAt);
        put(modifiers.size());
        for (int k = 0; k < modifiers.size(); k++) {
            instance = put(modifiers.get(k), modifierStyles[k], instance, instanceAt);
        }
        int materialsFrom = instance;
        instance = put(materials, materialStyles, materialsFrom, instanceAt);
        // Said of one surface only, a look's materials are both's, down to an object's own values.
        instance = look.cut().isEmpty() ? put(materials, materialStyles, materialsFrom, instanceAt)
                : put(cut, cutStyles, instance, instanceAt);
        Written written = new Written(offset, instance, Map.copyOf(instanceAt));
        looks.put(look, written);
        version++;
        return written;
    }

/** A count and that many entries. */
private int put(List<Part> parts, int[] styles, int instance, Map<String, Integer> instanceAt) {
    put(parts.size());
    for (int k = 0; k < parts.size(); k++) {
        instance = put(parts.get(k), styles[k], instance, instanceAt);
    }
    return instance;
}

/** One {@code (id, shared offset, instance offset)}; returns where the next part's instance values start. */
    private int put(Part part, int style, int instance, Map<String, Integer> instanceAt) {
        put(part.entry.id());
        put(style);
        put(WorldComposition.RECORD_HEADER + instance);
        instanceAt.putIfAbsent(part.entry.name(), instance);
        return instance + part.entry.layout().instanceFloats();
    }

    private void putWorld(List<Part> parts, int[] styles) {
        put(parts.size());
        for (int k = 0; k < parts.size(); k++) {
            put(parts.get(k).entry.id());
            put(styles[k]);
        }
    }

    private Part required(Look.Use use, WorldManifest.Role role) {
        return manifest.find(use.shadelet(), role).map(entry -> checked(entry, use))
                .orElseThrow(() -> new IllegalArgumentException("the " + word(role) + " '" + use.shadelet()
                        + "' is not in this world's shader, and without it the object is another shape"));
    }

    private List<Part> optional(List<Look.Use> uses, WorldManifest.Role... roles) {
        List<Part> parts = new ArrayList<>();
        for (Look.Use use : uses) {
            Stream.of(roles).flatMap(role -> manifest.find(use.shadelet(), role).stream()).findFirst().ifPresentOrElse(entry -> parts.add(checked(entry, use)),
                    () -> Diagnostics.dropped("world-shadelet:" + use.shadelet(),
                            "the " + (roles.length > 1 ? "composite" : word(roles[0])) + " '" + use.shadelet() + "'",
                            "the world's shader was not composed with it, so what names it is drawn without it; add it "
                                    + "to the game's WorldComposition to draw it"));
        }
        return parts;
    }

    /** The one part a world names in a role, or none. */
    private List<Part> one(Look.Use use, WorldManifest.Role role) {
        return use == null ? List.of() : optional(List.of(use), role);
    }

    private static Part checked(WorldManifest.Entry entry, Look.Use use) {
        int floats = entry.layout().sharedFloats();
        if (use.shared().length != floats) {
            throw new IllegalArgumentException("'" + entry.name() + "' takes " + floats + " shared floats, not "
                    + use.shared().length);
        }
        return new Part(entry, use);
    }

    private static String word(WorldManifest.Role role) {
        return role.name().toLowerCase(Locale.ROOT);
    }

    private int[] styles(List<Part> parts) {
        return parts.stream().mapToInt(this::style).toArray();
    }

    private int style(Part part) {
        int offset = size;
        for (float v : part.use.shared()) {
            put(v);
        }
        return offset;
    }

    private void put(float v) {
        if (size == RECORDS_BASE) {
            throw new IllegalStateException("the world's table is full at " + RECORDS_BASE + " floats: a look is shared "
                    + "by many objects, and what differs between them goes in per-instance fields");
        }
        if (size == data.length) {
            data = Arrays.copyOf(data, data.length * 2);
        }
        data[size++] = v;
    }
}
