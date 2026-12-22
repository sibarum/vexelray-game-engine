package dev.vexelray.game.core;

import java.util.Objects;

/**
 * The part that hangs an entity on another: a sword in a hand, a lamp on a train. Ending the parent ends everything
 * hung on it, all the way down, unless this part was taken off first. A parent is alive when it is named, and a chain
 * of them never comes round to itself.
 *
 * <p>Every world knows this part; it is not declared.
 */
public record Parent(EntityId of) {
    public Parent {
        Objects.requireNonNull(of, "of");
    }
}
