package dev.vexelray.game.character;

/**
 * A part: where a body wants to go. It holds until it is changed. Sent to the body as an event it replaces the one it
 * has, and is acted on in the next step.
 *
 * @param x    with {@code z} the velocity it wants, level
 * @param jump whether it jumps whenever it is on the ground
 */
public record Steer(float x, float z, boolean jump) {

    public static final Steer STAY = new Steer(0, 0, false);
}
