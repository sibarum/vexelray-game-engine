package dev.vexelray.game.core;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import sibarum.kronometer.Dur;

/**
 * The world as one finished step left it: what crosses to the view, never the world itself (architecture.md,
 * <em>The world and its lanes</em>). Immutable as far as its entities' states are.
 *
 * @param step      the step that made it, from 1; 0 before the first
 * @param time      the world's time at the end of that step
 * @param entities  every entity alive at the end of the step, in id order
 * @param delivered events heard in the step
 * @param dropped   events in the step whose entity had ended or never was
 * @param deferred  events left for the next step because the step reached its limit ({@link World#maxDeliveries})
 */
public record Snapshot(long step, Dur time, List<Entity> entities, int delivered, int dropped, int deferred) {

    /** Before the first step: nothing in it, no time passed. */
    public static final Snapshot EMPTY = new Snapshot(0, Dur.ZERO, List.of(), 0, 0, 0);

    /** One entity in a snapshot, and its state as the step left it. */
    public record Entity(EntityId id, Object state) {
        public Entity {
            Objects.requireNonNull(id, "id");
        }
    }

    public Snapshot {
        Objects.requireNonNull(time, "time");
        entities = List.copyOf(entities);
    }

    /** The state of {@code id}, if it was alive at the end of the step. */
    public Optional<Object> state(EntityId id) {
        int at = Collections.binarySearch(entities, new Entity(id, null),
                (a, b) -> a.id().compareTo(b.id()));
        return at >= 0 ? Optional.ofNullable(entities.get(at).state()) : Optional.empty();
    }

    /** The state of {@code id} as a {@code type}, if it was alive and has one. */
    public <S> Optional<S> state(EntityId id, Class<S> type) {
        return state(id).filter(type::isInstance).map(type::cast);
    }

    /** How many entities were alive at the end of the step. */
    public int size() {
        return entities.size();
    }
}
