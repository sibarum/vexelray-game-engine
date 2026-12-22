package dev.vexelray.game.core;

import java.util.Optional;

import sibarum.kronometer.Dur;

/**
 * What may be done from inside a step. Valid only for the call it was handed to: kept past it, it throws.
 *
 * <p>Everything here takes effect inside the world's step, in a fixed order (see {@link World#step}), so two runs
 * given the same start and the same events end in the same snapshot.
 */
public interface Step {

    /** The step being run, counted from 1. */
    long step();

    /** The world's time at the end of this step. */
    Dur time();

    /** How much world time this step covers. */
    Dur dt();

    /** Whether {@code id} names an entity that has not ended. */
    boolean alive(EntityId id);

    /** An entity's part as it is now, if it is alive and has one. Changing another entity's is asking it to: send. */
    <P extends Record> Optional<P> get(EntityId id, Class<P> part);

    /** The entity with this lasting id, if it is in the world. */
    Optional<EntityId> find(Lasting id);

    /**
     * Sends an event to an entity. It is heard in this step, after every event sent before it. One sent to an id that
     * names nothing by then is dropped and counted ({@link Snapshot#dropped()}). The event should be immutable.
     */
    void send(EntityId to, Object event);

    /**
     * Makes an entity of these parts, each of a different declared type. It can hear events from now on, and first
     * steps in the next step.
     */
    EntityId spawn(Record... parts);

    /**
     * Ends an entity at once, and everything whose {@link Parent} it is: they neither step nor hear again, and events
     * already sent to them are dropped. Their slots are free for reuse from the next step. Ending one already ended
     * does nothing.
     */
    void destroy(EntityId id);
}
