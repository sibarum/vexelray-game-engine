package dev.vexelray.game.math;

/**
 * A {@link Motor} as an amount: a steady turn and a steady move, both at once, along the thing's own directions as it
 * turns. Any placement is reached from any other by one, which is a turn about some line and a slide along it. Over a
 * time it is a velocity.
 *
 * @param turn what it turns by, in radians
 * @param move what its middle would move by, were it not turning
 */
public record Screw(Bivec turn, Vec move) {

    public static final Screw NONE = new Screw(Bivec.ZERO, Vec.ZERO);

    public Screw plus(Screw o) {
        return new Screw(turn.plus(o.turn), move.plus(o.move));
    }

    public Screw times(float by) {
        return new Screw(turn.times(by), move.times(by));
    }
}
