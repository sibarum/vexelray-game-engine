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
 */
public record WorldLook(Look.Use source, List<Look.Use> modifiers, List<Look.Use> materials) {

    public WorldLook {
        modifiers = List.copyOf(modifiers);
        materials = List.copyOf(materials);
    }

    /** A source and its materials, no modifiers. */
    public static WorldLook of(Look.Use source, Look.Use... materials) {
        return new WorldLook(source, List.of(), List.of(materials));
    }

    /** This look with {@code more} around what it has. */
    public WorldLook modified(Look.Use... more) {
        List<Look.Use> all = new java.util.ArrayList<>(modifiers);
        all.addAll(List.of(more));
        return new WorldLook(source, all, materials);
    }
}
