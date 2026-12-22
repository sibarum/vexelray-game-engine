package dev.vexelray.game.core;

/**
 * What an entity does because it holds a part: its step, and what it does with an event sent to it. This is the easy
 * way to write one, a call per entity; work that is the same for thousands is a {@link WorldSystem}.
 *
 * <p>A behaviour belongs to a part ({@link Rules.Builder#behaviour}), so an entity gets it by being given the part and
 * loses it with the part, and a save that holds the parts holds everything. It keeps nothing of its own: what an
 * entity remembers is in its parts, or a save and a replay would miss it.
 *
 * <p>Both methods take the part and return its next value; returning the one given changes nothing and costs nothing.
 * Anything else the entity does (its other parts, send, spawn, destroy) goes through the {@link Act} it is handed,
 * and only while it runs.
 *
 * @param <P> the part
 */
public interface Behaviour<P extends Record> {

    /** Once in each step, for every entity with the part that was in the world when the step began, in id order. */
    P step(P part, Act act);

    /**
     * For each event sent to an entity with the part, in the order they were sent, after everything has stepped.
     * Ignores it by default.
     */
    default P hear(P part, Object event, Act act) {
        return part;
    }
}
