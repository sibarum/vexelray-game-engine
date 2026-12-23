package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.StyleLayout;

import java.util.List;
import java.util.Optional;

/**
 * What a world shader was composed of: each shadelet's name, role, the id the shader dispatches on, and the layout it
 * reads its style with. {@link WorldTable} writes looks against it.
 */
public record WorldManifest(List<Entry> entries) {

    public enum Role { SOURCE, MODIFIER, MATERIAL, SKY, LIGHT, SHADOW, OPENNESS, MIRROR, AIR, DISPLAY }

    /**
     * One compiled shadelet.
     *
     * @param id     its place among its role's; the composites, of the air and of the display, are numbered together
     * @param layout how its style is laid out
     */
    public record Entry(String name, Role role, int id, StyleLayout layout) {
    }

    public WorldManifest {
        entries = List.copyOf(entries);
    }

    /** The shadelet named, if the shader has it in that role. */
    public Optional<Entry> find(String name, Role role) {
        return entries.stream().filter(e -> e.role() == role && e.name().equals(name)).findFirst();
    }
}
