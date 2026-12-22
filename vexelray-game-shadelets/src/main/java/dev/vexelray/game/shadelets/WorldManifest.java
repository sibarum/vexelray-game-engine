package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.StyleLayout;

import java.util.List;
import java.util.Optional;

/**
 * What a world shader was composed of: each shadelet's name, role, the id the shader dispatches on, and the layout it
 * reads its style with. {@link WorldTable} writes looks against it.
 */
public record WorldManifest(List<Entry> entries) {

    public enum Role { SOURCE, MODIFIER, MATERIAL, LIGHT, COMPOSITE }

    /**
     * One compiled shadelet.
     *
     * @param id     its place among its role's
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

    /** One line a shadelet: {@code role id name sharedFloats instanceFloats layoutHash}, as the canvas's is. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            sb.append(e.role()).append(' ').append(e.id()).append(' ').append(e.name()).append(' ')
                    .append(e.layout().sharedFloats()).append(' ').append(e.layout().instanceFloats()).append(' ')
                    .append(Long.toHexString(e.layout().hash())).append('\n');
        }
        return sb.toString();
    }

    /**
     * A digest of the shadelets, their ids and layouts, and the code {@link WorldComposition} puts around them. A
     * compiled shader is named by it, so SPIR-V built against other layouts is never loaded in its place.
     */
    public long hash() {
        String text = WorldComposition.CODE_REVISION + '\n' + toText();
        long h = 0xcbf29ce484222325L;   // FNV-1a, 64-bit, as StyleLayout#hash
        for (int k = 0; k < text.length(); k++) {
            h ^= text.charAt(k);
            h *= 0x100000001b3L;
        }
        return h;
    }
}
