package dev.vexelray.game.core;

import java.util.Optional;
import java.util.random.RandomGenerator;

/** What an entity may do while its {@link Behaviour} runs: a {@link Step}, and its own parts. */
public interface Act extends Step {

    /** The entity this behaviour runs for. */
    EntityId self();

    /** The entity's own part, if it has one. */
    default <P extends Record> Optional<P> get(Class<P> part) {
        return get(self(), part);
    }

    /**
     * Gives the entity a part, or replaces the one it has. The behaviour's own part is refused: that one is what the
     * behaviour returns.
     */
    void set(Record part);

    /**
     * Takes a part off the entity, if it has it. Taking off the behaviour's own part is how it stops; what this call
     * then returns is dropped.
     */
    void remove(Class<? extends Record> part);

    /** The world's random numbers: seeded with the world, part of its state, and in its save. */
    RandomGenerator random();

    /** {@code destroy(self())}. What this call returns is then dropped. */
    default void destroySelf() {
        destroy(self());
    }
}
