package dev.vexelray.game.core;

import sibarum.kronometer.Dur;

/**
 * What an entity may do while its behaviour runs. Valid only for that call: kept past it, it throws.
 *
 * <p>Everything here takes effect inside the world's step, in a fixed order (see {@link World#step}), so two runs
 * given the same spawns and events end in the same snapshot.
 */
public interface Act {

    /** The entity this behaviour belongs to. */
    EntityId self();

    /** The step being run, counted from 1. */
    long step();

    /** The world's time at the end of this step. */
    Dur time();

    /** How much world time this step covers. */
    Dur dt();

    /**
     * Sends an event to an entity. It is heard in this step, after every event sent before it. One sent to an id that
     * names nothing by then is dropped and counted ({@link Snapshot#dropped()}).
     */
    void send(EntityId to, Object event);

    /**
     * Makes an entity. It can hear events from now on, and first steps in the next step, since a step runs the
     * entities that were alive when it began.
     */
    <S> EntityId spawn(Behaviour<S> behaviour, S state);

    /**
     * Ends an entity at once: it neither steps nor hears again, and events already sent to it are dropped. Its slot
     * is free for reuse from the next step. Ending one already ended does nothing.
     */
    void destroy(EntityId id);

    /** {@code destroy(self())}. The state this call returns is still the entity's last. */
    default void destroySelf() {
        destroy(self());
    }
}
