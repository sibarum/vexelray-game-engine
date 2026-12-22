package dev.vexelray.game.character;

import dev.vexelray.game.fractal.Fractals;
import dev.vexelray.game.fractal.MandelbulbStyle;
import dev.vexelray.game.fractal.MandelbulbStyleLayout;
import dev.vexelray.game.fractal.MengerStyle;
import dev.vexelray.game.fractal.MengerStyleLayout;
import dev.vexelray.game.fractal.Twin;
import dev.vexelray.game.shadelets.BoxStyle;
import dev.vexelray.game.shadelets.BoxStyleLayout;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.World;
import dev.vexelray.game.shadelets.WorldLook;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A body on a fractal: it does not fall through, stick or jitter. The sponge is 54 across with its top at 0 and a floor
 * under it, so its holes are 18, 6, 2 and 2/3 wide, and so on down.
 */
class FractalWalkTest {

    private static final double DT = 1 / 60.0;
    private static final float HALF = 27;
    private static final float SPEED = 4;

    /** Too wide for the holes of the fourth level, by a little: 0.8 against 2/3. */
    private static final Walker BODY = new Walker(0.4f, 1.8f, 0.36f, (float) Math.toRadians(50), 10, 50, 5, 40, 8);

    private static Ground sponge(int levels) {
        World world = new World(CoreWorld.composition().with(Fractals.ALL));
        int sponge = world.add(WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(levels))), 0, -HALF, 0, HALF);
        int floor = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(99, 1, 99))), 0, -2 * HALF - 1, 0, 1);
        Twin twin = new Twin(world.composition);
        twin.tables(world.tables());
        return Ground.of(twin, sponge, floor);
    }

    /** The sponge by its definition: solid unless, at some level, two of the point's three base 3 digits are 1. */
    private static boolean solid(double x, double y, double z, int levels) {
        double[] p = {(x + HALF) / (2 * HALF), (y + 2 * HALF) / (2 * HALF), (z + HALF) / (2 * HALF)};
        if (p[1] < 0) {
            return true;
        }
        for (double c : p) {
            if (c < 0 || c >= 1) {
                return false;
            }
        }
        for (int level = 0; level < levels; level++) {
            int middles = 0;
            for (int k = 0; k < 3; k++) {
                double three = p[k] * 3;
                int digit = (int) three;
                p[k] = three - digit;
                middles += digit == 1 ? 1 : 0;
            }
            if (middles >= 2) {
                return false;
            }
        }
        return true;
    }

    /** Points on the body's skin and down its middle, against the definition and not the distance it walks by. */
    private static void outside(Stance s, int levels, Random random) {
        double in = BODY.radius() * (1 - 5e-3);
        for (int k = 0; k < 24; k++) {
            double up = BODY.radius() + (k % 4) / 3.0 * (BODY.height() - 2 * BODY.radius());
            double a = random.nextDouble() * 2 * Math.PI;
            double c = k < 4 ? 0 : random.nextDouble() * 2 - 1;
            double ring = k < 4 ? 0 : Math.sqrt(1 - c * c);
            assertTrue(!solid(s.x() + in * ring * Math.cos(a), s.y() + up + in * c, s.z() + in * ring * Math.sin(a), levels),
                    "part of it is in the sponge: " + s);
        }
    }

    private static Steer towards(double angle) {
        return new Steer((float) (SPEED * Math.cos(angle)), (float) (SPEED * Math.sin(angle)), false);
    }

    @Test
    void holesNarrowerThanItAreFlatGround() {
        Walking walking = new Walking(sponge(6));
        // Along the top between the wide holes, over 27 holes of 2/3 and many hundreds of less.
        Stance s = Stance.at(-26, 0.5f, -26);
        float y = Float.NaN;
        for (int k = 0; k < 780; k++) {
            s = walking.walk(BODY, s, k < 30 ? Steer.STAY : new Steer(SPEED, 0, false), DT);
            if (k == 30) {
                y = s.y();
            } else if (k > 30) {
                assertTrue(s.grounded(), "" + s);
                assertEquals(y, s.y(), 1e-4, "step " + k);
            }
        }
        assertEquals(24, s.x(), 0.5, "and it was not slowed");
        assertEquals(0, y, 1e-3);
    }

    /** Wandering over it and down through it, changing its mind. */
    @Test
    void itWandersWithoutFallingThroughStickingOrShaking() {
        int levels = 3;
        Walking walking = new Walking(sponge(levels));
        Random random = new Random(5);
        double walked = 0;
        double lowest = 0;
        int blocked = 0;
        for (int body = 0; body < 10; body++) {
            Stance s = Stance.at(random.nextFloat() * 44 - 22, 0.2f, random.nextFloat() * 44 - 22);
            while (solid(s.x(), s.y() - 0.4, s.z(), levels) && body % 2 == 1) {
                s = Stance.at(random.nextFloat() * 44 - 22, 0.2f, random.nextFloat() * 44 - 22);  // over a hole
            }
            for (int leg = 0; leg < 25; leg++) {
                double heading = Math.hypot(s.x(), s.z()) > 24 ? Math.atan2(-s.z(), -s.x())
                        : random.nextDouble() * 2 * Math.PI;
                Steer steer = towards(heading);
                if (random.nextInt(4) == 0) {
                    steer = new Steer(steer.x(), steer.z(), true);
                }
                Stance from = s;
                Stance last = s;
                int turns = 0;
                double dyBefore = 0;
                for (int k = 0; k < 60; k++) {
                    last = s;
                    s = walking.walk(BODY, s, steer, DT);
                    outside(s, levels, random);
                    double dy = s.y() - last.y();
                    if (last.grounded() && s.grounded() && Math.abs(dy) > 1e-3) {
                        turns += dy * dyBefore < 0 ? 1 : 0;
                        dyBefore = dy;
                    }
                }
                assertTrue(turns <= 1, "it goes up and down " + turns + " times: " + s);
                lowest = Math.min(lowest, s.y());
                walked += Math.hypot(s.x() - from.x(), s.z() - from.z());
                double moving = Math.hypot(s.x() - last.x(), s.z() - last.z());
                if (s.grounded() && moving < 0.05 * SPEED * DT) {
                    blocked++;
                    double path = 0;
                    Steer press = new Steer(steer.x(), steer.z(), false);
                    Stance pressed = s;
                    for (int k = 0; k < 30; k++) {
                        pressed = walking.walk(BODY, pressed, press, DT);  // what it still had along the wall runs out
                    }
                    Stance on = pressed;
                    for (int k = 0; k < 30; k++) {
                        Stance next = walking.walk(BODY, on, press, DT);
                        path += Math.hypot(next.x() - on.x(), next.z() - on.z());
                        on = next;
                    }
                    double shake = path - Math.hypot(on.x() - pressed.x(), on.z() - pressed.z());
                    assertTrue(shake < 1e-3, "pressed to a wall it shakes by " + shake + ": " + s);
                    assertTrue(canLeave(walking, s), "it is stuck: " + s);
                }
            }
        }
        System.out.printf("wandered %.0f, down to %.1f, stopped by walls %d times%n", walked, lowest, blocked);
        assertTrue(walked > 400, "walked " + walked);
        assertTrue(lowest < -10, "it went down into it: " + lowest);
        assertTrue(blocked > 5, "it met walls: " + blocked);
    }

    /** Whether some way out of eight is open at close to the speed asked. */
    private static boolean canLeave(Walking walking, Stance s) {
        for (int k = 0; k < 8; k++) {
            Stance to = s;
            for (int n = 0; n < 15; n++) {
                to = walking.walk(BODY, to, towards(k * Math.PI / 4 + 0.1), DT);
            }
            if (Math.hypot(to.x() - s.x(), to.z() - s.z()) > 0.6 * SPEED * 15 * DT) {
                return true;
            }
        }
        return false;
    }

    /** The detail drawn may change as the camera nears; what a body stands on does not, once it is finer than the body. */
    @Test
    void detailFinerThanItChangesNothing() {
        Walking coarse = new Walking(sponge(3));
        Walking fine = new Walking(sponge(8));
        Random random = new Random(6);
        Stance a = Stance.at(4, 0.2f, 12);
        Stance b = a;
        double most = 0;
        for (int leg = 0; leg < 30; leg++) {
            Steer steer = towards(random.nextDouble() * 2 * Math.PI);
            for (int k = 0; k < 40; k++) {
                a = coarse.walk(BODY, a, steer, DT);
                b = fine.walk(BODY, b, steer, DT);
                most = Math.max(most, Math.hypot(Math.hypot(a.x() - b.x(), a.z() - b.z()), a.y() - b.y()));
            }
        }
        System.out.printf("3 levels and 8 part by %.2g%n", most);
        assertEquals(0, most, 1e-5);
    }

    /** Rough everywhere, with a distance that is only an estimate: its middle stays out by proof. */
    @Test
    void itWalksOverAMandelbulb() {
        World world = new World(CoreWorld.composition().with(Fractals.ALL));
        int bulb = world.add(WorldLook.of(MandelbulbStyleLayout.use("mandelbulb", new MandelbulbStyle(8, 5))), 0, 0, 0, 20);
        Twin twin = new Twin(world.composition);
        twin.tables(world.tables());
        Walking walking = new Walking(Ground.of(twin, bulb));
        Random random = new Random(7);
        double walked = 0;
        int grounded = 0;
        int steps = 0;
        for (int body = 0; body < 4; body++) {
            Stance s = Stance.at(random.nextFloat() * 6 - 3, 24, random.nextFloat() * 6 - 3);
            for (int leg = 0; leg < 10; leg++) {
                Steer steer = towards(Math.atan2(-s.z(), -s.x()) + random.nextGaussian());
                Stance from = s;
                for (int k = 0; k < 40; k++, steps++) {
                    s = walking.walk(BODY, s, steer, DT);
                    grounded += s.grounded() ? 1 : 0;
                    for (double up = 0.4; up < 1.5; up += 0.33) {
                        assertTrue(!twin.at(bulb, s.x(), (float) (s.y() + up), s.z()).solid(), "it got in: " + s);
                    }
                }
                walked += Math.hypot(s.x() - from.x(), s.z() - from.z());
            }
        }
        System.out.printf("on the bulb: walked %.0f, on the ground %d of %d steps%n", walked, grounded, steps);
        assertTrue(walked > 30, "walked " + walked);
    }
}
