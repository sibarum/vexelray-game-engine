package dev.vexelray.game.character;

/**
 * A part: where a body is and how it is moving.
 *
 * @param y        of its lowest point, {@code x} and {@code z} being of its middle
 * @param grounded whether it stands on something it can walk on. If so {@code vy} is 0
 */
public record Stance(float x, float y, float z, float vx, float vy, float vz, boolean grounded) {

    /** At rest in the air: it finds its feet in the first step. */
    public static Stance at(float x, float y, float z) {
        return new Stance(x, y, z, 0, 0, 0, false);
    }
}
