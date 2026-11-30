package dev.vexelray.game.core;

/**
 * What an entity does: its step, and what it does with an event sent to it. A behaviour is world data, made and
 * dropped as the world runs, never a framework part (architecture.md, <em>What is declared, and what is loaded</em>).
 *
 * <p>Both methods take the entity's state and return its next one. The state should be immutable, since a snapshot
 * carries it off the world's thread as it is; a behaviour that changes its state in place changes a picture that may
 * already be drawing. Anything else the entity does (send, spawn, destroy) goes through the {@link Act} it is handed,
 * and only while it runs.
 *
 * @param <S> the entity's state
 */
public interface Behaviour<S> {

    /** Once in each step, for every entity alive when the step began, in id order. */
    S step(S state, Act act);

    /**
     * For each event sent to this entity, in the order they were sent, after every entity has stepped. Ignores it by
     * default.
     */
    default S hear(S state, Object event, Act act) {
        return state;
    }
}
