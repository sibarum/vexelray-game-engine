package dev.vexelray.game.character;

/**
 * A part: a body that walks, and what it can do. Lengths are the world's units, times seconds.
 *
 * <p>It is a column of balls, {@code radius} wide and {@code height} tall, no more than a radius apart. Between two of
 * them its side is up to a seventh of the radius further in.
 *
 * @param radius    how wide it is, and with that how fine a detail it can feel
 * @param height    how tall, at least twice the radius
 * @param step      the tallest step it walks up, and down without falling
 * @param slope     the steepest slope it stands on, in radians
 * @param gravity   how fast it gains falling speed
 * @param fall      the fastest it falls
 * @param jump      how fast it leaves the ground when it jumps: {@code sqrt(2 * gravity * h)} to rise by {@code h}
 * @param push      how fast it gains or loses walking speed on the ground
 * @param airPush   and in the air
 */
public record Walker(float radius, float height, float step, float slope, float gravity, float fall, float jump,
                     float push, float airPush) {

    public Walker {
        // Written so that a NaN is refused.
        if (!(radius > 0) || !(height >= 2 * radius) || !(step >= 0) || !(slope > 0) || !(slope < Math.PI / 2)
                || !(gravity > 0) || !(fall > 0) || !(jump >= 0) || !(push > 0) || !(airPush >= 0)) {
            throw new IllegalArgumentException("no body walks like this: radius " + radius + ", height " + height
                    + ", step " + step + ", slope " + slope + ", gravity " + gravity + ", fall " + fall + ", jump " + jump
                    + ", push " + push + ", airPush " + airPush);
        }
    }

    /** A person this tall, whose metre is the world's unit. */
    public static Walker person(float height) {
        return new Walker(height / 6, height, height / 5, (float) Math.toRadians(50), 9.81f, 50, 4.5f, 40, 8);
    }
}
