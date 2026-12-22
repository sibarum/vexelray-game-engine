package dev.vexelray.game.demo;

import dev.vexelray.framework.core.WindowOpened;
import dev.vexelray.game.character.Ground;
import dev.vexelray.game.character.Stance;
import dev.vexelray.game.character.Steer;
import dev.vexelray.game.character.Walker;
import dev.vexelray.game.character.Walking;
import dev.vexelray.game.core.EntityId;
import dev.vexelray.game.core.Rules;
import dev.vexelray.game.core.World;
import dev.vexelray.game.core.WorldSteps;
import dev.vexelray.game.demo.Messages.Beat;
import dev.vexelray.game.demo.Messages.Going;
import dev.vexelray.game.demo.Messages.Seen;
import dev.vexelray.game.fractal.Twin;
import dev.vexelray.game.math.Vec;
import dev.vexelray.runtime.api.Component;
import dev.vexelray.runtime.api.Subscribe;
import dev.vexelray.runtime.core.Timer;
import sibarum.atchung.Sender;
import sibarum.kronometer.Dur;
import sibarum.kronometer.Kron;

import java.time.Duration;

/**
 * The world, on a thread of its own: one person on the sponge's twin, sixty steps a second. It asks the {@link Timer} for
 * the moment each step comes due, and tells the window where the eye is when that changes.
 */
@Component(lane = "world")
public final class WorldLane implements AutoCloseable {

    /** A step, in nanoseconds. */
    static final long STEP = 1_000_000_000L / 60;

    /** The eye above the soles, of a person {@link #HEIGHT} tall. */
    static final float EYE = 1.65f;
    static final float HEIGHT = 1.8f;

    /** How fast the eye catches up with a step climbed at once: most of it in a tenth of a second. */
    private static final double SETTLE = Math.exp(-15.0 * STEP / 1e9);

    private final Timer timer;
    private final Sender<Seen> seen;
    private final Kron kron = Kron.driven();
    private final World world;
    private final WorldSteps steps;
    private final EntityId person;
    private final long origin = System.nanoTime();

    private Going going = new Going(0, 0, false, 0);
    private long jumps;
    private Stance stance = Stance.at(0, Sponge.GROUND + 0.01f, -Sponge.HALF - 6);
    /** How far the eye still is from where the body carries it, up. */
    private double lag;
    private Vec first = eye();
    private Vec second = first;
    private Vec last = first;
    private boolean rested;
    private boolean started;

    public WorldLane(Timer timer, Sender<Seen> seen) {
        this.timer = timer;
        this.seen = seen;
        Sponge.Place place = Sponge.place();
        Twin twin = new Twin(Sponge.COMPOSITION);
        twin.tables(place.tables().floats());
        world = World.create(Rules.builder().part("walker", Walker.class).part("steer", Steer.class)
                .part("stance", Stance.class).behaviour(Stance.class, new Walking(Ground.of(twin, place.solid()))).build());
        person = world.spawn(Walker.person(HEIGHT), stance, Steer.STAY);
        steps = new WorldSteps(world, kron.fixed("world", Dur.ns(STEP)).maxCatchUp(4));
    }

    /** The first window is up: the world starts. One opened later, the key bindings' say, starts nothing. */
    @Subscribe
    public void opened(WindowOpened m) {
        if (!started) {
            started = true;
            beat(new Beat());
        }
    }

    @Subscribe
    public void going(Going g) {
        going = g;
    }

    /** Runs the steps due, and asks to be told when the next is. */
    @Subscribe
    public void beat(Beat b) {
        long now = System.nanoTime();
        kron.tick(now - origin);
        if (steps.pending() > 0) {
            // One tick may carry several: they all go the way the person last asked.
            boolean jump = going.jump() || going.jumps() != jumps;
            jumps = going.jumps();
            world.post(person, new Steer(going.x(), going.z(), jump));
            Stance before = stance;
            int ran = steps.run();
            stance = world.snapshot().get(person, Stance.class).orElseThrow();
            if (before.grounded() && stance.grounded()) {
                lag += before.y() - stance.y();
            }
            lag *= Math.pow(SETTLE, ran);
            if (Math.abs(lag) < 1e-4) {
                lag = 0;
            }
            first = second;
            second = last;
            last = eye();
            boolean rest = first.equals(last) && second.equals(last);
            if (!rest || !rested) {
                seen.send(new Seen(first, second, last, now - since(), stance.grounded(), rest));
            }
            rested = rest;
        }
        timer.after(Duration.ofNanos(Math.max(1, STEP - since())), Messages.BEAT_TOPIC, new Beat());
    }

    /** How long ago the last step was due, by the clock as it was last ticked. */
    private long since() {
        return (long) (steps.phase(kron.now()) * (double) STEP);
    }

    private Vec eye() {
        return new Vec(stance.x(), (float) (stance.y() + EYE + lag), stance.z());
    }

    @Override
    public void close() {
        steps.close();
        kron.close();
    }
}
