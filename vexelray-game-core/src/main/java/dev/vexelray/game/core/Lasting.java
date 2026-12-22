package dev.vexelray.game.core;

import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * The part that names an entity for good: what a scene, a script or another machine calls it, where an
 * {@link EntityId} means something only inside one run of one world. An entity is given it once and keeps it, no two
 * alive share one, and the world finds an entity by it ({@link World#find}).
 *
 * <p>Every world knows this part; it is not declared.
 */
public record Lasting(long high, long low) {

    /** The id an author's tools wrote down. */
    public static Lasting of(UUID id) {
        return new Lasting(id.getMostSignificantBits(), id.getLeastSignificantBits());
    }

    /** A new one. Inside a step take it from {@link Act#random()}, so a replay names the same entities the same. */
    public static Lasting from(RandomGenerator random) {
        return new Lasting(random.nextLong(), random.nextLong());
    }

    @Override
    public String toString() {
        return new UUID(high, low).toString();
    }
}
