package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Look;

import java.util.List;

/**
 * What makes an object: a source, the modifiers that change it, and the materials it is made of, each named with its
 * shared parameters. Looks are few and shared; what differs object by object is its {@link WorldTable#record record}.
 *
 * <p>Modifiers read from the inside out: {@code [twist, fold]} twists the shape, then mirrors the twisted shape. Every
 * {@link WorldShadelet.Reshape} comes after every {@link WorldShadelet.Domain}, wherever it stands in the list.
 *
 * @param source    the shape
 * @param modifiers from the shape outward
 * @param materials each over the one before; none leaves a plain white surface
 * @param cut       the materials of the faces a {@link Shell} cuts, where the inside of the shape shows; none are the
 *                  same as {@code materials}
 */
public record WorldLook(Look.Use source, List<Look.Use> modifiers, List<Look.Use> materials,
                        List<Look.Use> cut) {

    public WorldLook {
        modifiers = List.copyOf(modifiers);
        materials = List.copyOf(materials);
        cut = List.copyOf(cut);
    }

    /** One material throughout. */
    public WorldLook(Look.Use source, List<Look.Use> modifiers, List<Look.Use> materials) {
        this(source, modifiers, materials, List.of());
    }

    /** A source and its materials, no modifiers. */
    public static WorldLook of(Look.Use source, Look.Use... materials) {
        return new WorldLook(source, List.of(), List.of(materials));
    }

    /** This look with {@code more} around what it has. */
    public WorldLook modified(Look.Use... more) {
        List<Look.Use> all = new java.util.ArrayList<>(modifiers);
        all.addAll(List.of(more));
        return new WorldLook(source, all, materials, cut);
    }

    /** This look with other materials where a shell cuts it. */
    public WorldLook cut(Look.Use... faces) {
        return new WorldLook(source, modifiers, materials, List.of(faces));
    }
}
