package dev.vexelray.game.core;

import java.util.List;
import java.util.Objects;

/**
 * A whole world between two steps, enough to go on from exactly: {@link World#save} makes one and
 * {@link World#restore} takes it. A world restored under the same {@link Rules} steps to the same snapshots the
 * saved one does, entity ids included, so this is a replay's keyframe too.
 *
 * <p>It is a value, not yet a file, and all of the world rather than its difference from a scene (docs/TODO.md).
 *
 * @param snapshot    every entity as it is, which may be later than the last step's snapshot
 * @param random      where the world's random numbers are
 * @param generations the generation of every slot, taken or free
 * @param events      sent and not yet heard, in order
 */
public record Save(Snapshot snapshot, long random, List<Integer> generations, List<Sent> events) {

    /** An event on its way. */
    public record Sent(EntityId to, Object event) {
        public Sent {
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(event, "event");
        }
    }

    public Save {
        Objects.requireNonNull(snapshot, "snapshot");
        generations = List.copyOf(generations);
        events = List.copyOf(events);
    }
}
