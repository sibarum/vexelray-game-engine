package dev.vexelray.game.demo;

import dev.vexelray.game.math.Vec;
import sibarum.atchung.Topic;

/** Every message between the window and the world. */
final class Messages {

    private Messages() {
    }

    /** Which way the person wants to go: from the window to the world, whenever it changes. */
    static final Topic<Going> GOING_TOPIC = Topic.edge(Going.class);

    /**
     * @param x     how fast along x, in metres a second, and {@code z} along z
     * @param jump  whether jump is held
     * @param jumps how often it has been pressed, so a press let go of before the world next stepped still counts
     */
    record Going(float x, float z, boolean jump, long jumps) {
    }

    /** Where the person's eye is: from the world to the window. The newest is all that matters. */
    static final Topic<Seen> SEEN_TOPIC = Topic.state(Seen.class);

    /**
     * The eye at the last three steps, so a frame a little late or early still falls between two.
     *
     * @param at       when {@code last} was, by {@link System#nanoTime()}
     * @param grounded whether the person stands on something
     * @param rest     whether the three are one place, and nothing follows until they move
     */
    record Seen(Vec first, Vec second, Vec last, long at, boolean grounded, boolean rest) {
    }

    /** The world's own beat: a step may be due. */
    static final Topic<Beat> BEAT_TOPIC = Topic.edge(Beat.class);

    record Beat() {
    }
}
