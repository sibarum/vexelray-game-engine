package dev.vexelray.game.core;

import java.util.Map;

/**
 * Reads a part from a save made when it had an older version, where adding fields cannot express what changed. A
 * part with none reads an older save by keeping every field and giving the ones added since their zero.
 */
@FunctionalInterface
public interface Upgrade {

    /**
     * One entity's part, by field path ({@code position.x}), boxed.
     *
     * @param from   the version the save was made with
     * @param fields the fields as that version had them; the caller's own copy, free to change
     * @return the fields as the part has them now; one left out gets its zero, one it does not have is refused
     */
    Map<String, Object> upgrade(int from, Map<String, Object> fields);
}
