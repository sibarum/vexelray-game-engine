package dev.vexelray.game.character;

import dev.vexelray.game.core.EntityId;
import dev.vexelray.game.core.Rules;
import dev.vexelray.game.core.World;
import dev.vexelray.game.fractal.Twin;
import org.junit.jupiter.api.Test;
import sibarum.kronometer.Dur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a body walks, on ground whose every distance is a line of arithmetic. */
class WalkingTest {

    private static final double DT = 1 / 60.0;
    private static final Walker BODY = new Walker(0.4f, 1.8f, 0.36f, (float) Math.toRadians(50), 10, 50, 5, 40, 8);

    /** An exact distance. */
    private interface Shape {
        double at(double x, double y, double z);
    }

    private static final Shape FLOOR = (x, y, z) -> y;

    private static Shape box(double x0, double y0, double z0, double x1, double y1, double z1) {
        return (x, y, z) -> {
            double a = Math.max(x0 - x, x - x1);
            double b = Math.max(y0 - y, y - y1);
            double c = Math.max(z0 - z, z - z1);
            double out = Math.sqrt(Math.pow(Math.max(a, 0), 2) + Math.pow(Math.max(b, 0), 2)
                    + Math.pow(Math.max(c, 0), 2));
            return out + Math.min(0, Math.max(a, Math.max(b, c)));
        };
    }

    /** Ground that rises along x at an angle, through the origin. */
    private static Shape ramp(double degrees) {
        double a = Math.toRadians(degrees);
        return (x, y, z) -> y * Math.cos(a) - x * Math.sin(a);
    }

    private static Ground ground(Shape... shapes) {
        Shape all = (x, y, z) -> {
            double d = Double.POSITIVE_INFINITY;
            for (Shape s : shapes) {
                d = Math.min(d, s.at(x, y, z));
            }
            return d;
        };
        return new Ground() {
            @Override
            public Twin.Sample at(float x, float y, float z) {
                return new Twin.Sample((float) all.at(x, y, z), 1, 0, 0);
            }

            @Override
            public float[] normal(float x, float y, float z, float eps) {
                double a = all.at(x + eps, y, z) - all.at(x - eps, y, z);
                double b = all.at(x, y + eps, z) - all.at(x, y - eps, z);
                double c = all.at(x, y, z + eps) - all.at(x, y, z - eps);
                double l = Math.max(1e-20, Math.sqrt(a * a + b * b + c * c));
                return new float[] {(float) (a / l), (float) (b / l), (float) (c / l)};
            }
        };
    }

    private static Stance walk(Ground ground, Walker body, Stance s, Steer steer, int steps) {
        Walking walking = new Walking(ground);
        for (int k = 0; k < steps; k++) {
            s = walking.walk(body, s, steer, DT);
        }
        return s;
    }

    private static Stance settled(Ground ground, float x, float y, float z) {
        Stance s = walk(ground, BODY, Stance.at(x, y, z), Steer.STAY, 60);
        assertTrue(s.grounded(), "it lands: " + s);
        return s;
    }

    @Test
    void itWalksAtTheSpeedAskedAndStandsStill() {
        Ground flat = ground(FLOOR);
        Stance start = settled(flat, 0, 1, 0);
        assertEquals(0, start.y(), 1e-3);
        Stance walking = walk(flat, BODY, start, new Steer(3, 0, false), 60);
        assertEquals(3, walking.vx(), 1e-4);
        assertEquals(3, walk(flat, BODY, walking, new Steer(3, 0, false), 60).x() - walking.x(), 1e-3);
        assertEquals(start.y(), walking.y(), 1e-6, "and its height does not tremble");

        Stance still = walk(flat, BODY, walking, Steer.STAY, 60);
        assertEquals(still, walk(flat, BODY, still, Steer.STAY, 600), "to the last bit");
    }

    @Test
    void aSlopeIsClimbedOrItIsNot() {
        for (int degrees : new int[] {10, 30, 45}) {
            Ground ramp = ground(ramp(degrees));
            Stance s = settled(ramp, 0, 0.5f, 0);
            assertEquals(s, walk(ramp, BODY, s, Steer.STAY, 300), "it does not creep down " + degrees);
            Stance up = walk(ramp, BODY, s, new Steer(3, 0, false), 120);
            assertEquals(6, up.x() - s.x(), 0.2, "up " + degrees + " at the speed asked");
            Stance down = walk(ramp, BODY, up, new Steer(-3, 0, false), 60);
            assertTrue(down.grounded(), "down " + degrees + " without leaving it");
            assertEquals(Math.tan(Math.toRadians(degrees)), (up.y() - down.y()) / (up.x() - down.x()), 1e-2);
        }
        Ground steep = ground(FLOOR, ramp(60));
        Stance s = settled(steep, -3, 0.1f, 0);
        Stance at = walk(steep, BODY, s, new Steer(3, 0, false), 240);
        assertEquals(0, at.y(), 0.04, "60 degrees is a wall, but for the little it is let down to feel for footing");
        assertEquals(at.y(), walk(steep, BODY, at, new Steer(3, 0, false), 1).y(), 1e-4, "and it is steady there");
        Stance along = walk(steep, BODY, at, new Steer(3, 3, false), 60);
        assertEquals(3, along.z() - at.z(), 0.3, "to be walked along");
        Stance slid = walk(steep, BODY, Stance.at(3, 6, 0), Steer.STAY, 180);
        assertEquals(0, slid.y(), 2e-3, "and to slide down");
        assertTrue(slid.grounded());
    }

    @Test
    void wallsAreSlidAlongAndCornersStop() {
        Ground room = ground(FLOOR, box(2, 0, -9, 3, 5, 9), box(-9, 0, 4, 9, 5, 5));
        Stance s = settled(room, 0, 0.1f, 0);
        Stance wall = walk(room, BODY, s, new Steer(3, 1, false), 120);
        assertEquals(1.6, wall.x(), 2e-3);
        assertEquals(2, wall.z(), 0.1, "the way along the wall is not lost");
        Stance corner = walk(room, BODY, wall, new Steer(3, 3, false), 120);
        assertEquals(3.6, corner.z(), 2e-3);
        Stance later = walk(room, BODY, corner, new Steer(3, 3, false), 1);
        assertEquals(0, Math.hypot(later.x() - corner.x(), later.z() - corner.z()), 1e-3, "nor does it shake there");
        assertEquals(corner.y(), later.y(), 1e-6);
    }

    @Test
    void stepsAreWalkedUpAndDown() {
        Shape[] stairs = new Shape[6];
        stairs[0] = FLOOR;
        for (int k = 1; k < stairs.length; k++) {
            stairs[k] = box(k, 0, -9, 99, 0.3 * k, 9);
        }
        Ground flight = ground(stairs);
        Stance s = settled(flight, 0, 0.1f, 0);
        Stance up = walk(flight, BODY, s, new Steer(3, 0, false), 180);
        assertEquals(1.5, up.y(), 2e-3);
        assertEquals(9, up.x() - s.x(), 0.6, "without slowing");
        Walking walking = new Walking(flight);
        Stance down = up;
        for (int k = 0; k < 240; k++) {
            down = walking.walk(BODY, down, new Steer(-3, 0, false), DT);
            assertTrue(down.grounded(), "it never leaves the stairs: " + down);
        }
        assertEquals(0, down.y(), 2e-3);

        Ground tall = ground(FLOOR, box(1, 0, -9, 9, 0.5, 9));
        Stance stopped = walk(tall, BODY, settled(tall, 0, 0.1f, 0), new Steer(3, 0, false), 120);
        assertEquals(0, stopped.y(), 2e-3, "one too tall is a wall");
        assertEquals(0.6, stopped.x(), 2e-3);
    }

    @Test
    void aLowCeilingStopsItAndDoesNotTrapIt() {
        Ground low = ground(FLOOR, box(1, 1.7, -9, 9, 3, 9));
        Stance s = settled(low, 0, 0, 0);
        Stance at = walk(low, BODY, s, new Steer(3, 0, false), 120);
        assertTrue(at.x() < 1 && at.grounded() && Math.abs(at.y()) < 2e-3, "" + at);
        assertTrue(walk(low, BODY, at, new Steer(-3, 0, false), 60).x() < at.x() - 2.5);
        Ground enough = ground(FLOOR, box(1, 1.85, -9, 9, 3, 9));
        assertEquals(6, walk(enough, BODY, s, new Steer(3, 0, false), 120).x(), 0.2);
    }

    @Test
    void itJumpsAsHighAsItsSpeedSays() {
        Walking walking = new Walking(ground(FLOOR));
        Stance s = settled(ground(FLOOR), 0, 0, 0);
        double top = 0;
        int air = 0;
        s = walking.walk(BODY, s, new Steer(0, 0, true), DT);
        while (!s.grounded()) {
            top = Math.max(top, s.y());
            air++;
            s = walking.walk(BODY, s, Steer.STAY, DT);
        }
        assertEquals(5.0 * 5 / 2 / 10, top, 5e-3);
        assertEquals(60, air, 1);
        assertEquals(0, s.y(), 2e-3);
    }

    @Test
    void howeverFastItFallsAThinFloorStopsIt() {
        Walker fast = new Walker(0.1f, 0.5f, 0.1f, 0.8f, 1000, 1000, 0, 40, 8);
        Ground sheet = ground(box(-9, -0.001, -9, 9, 0, 9));
        Stance s = walk(sheet, fast, Stance.at(0, 300, 0), Steer.STAY, 60);
        assertTrue(s.grounded(), "" + s);
        assertEquals(0, s.y(), 1e-3);
    }

    @Test
    void oneLeftInsideComesOut() {
        Ground block = ground(FLOOR, box(0, 0, -5, 5, 5, 5));
        Stance out = walk(block, BODY, Stance.at(0.2f, 0, 0), Steer.STAY, 30);
        assertEquals(-0.4, out.x(), 0.1);
        assertTrue(out.grounded());
    }

    @Test
    void aWorldWalksItAndGoesOnFromASave() {
        Ground flat = ground(FLOOR, box(2, 0, -9, 3, 5, 9));
        Rules rules = Rules.builder().part("walker", Walker.class).part("steer", Steer.class)
                .part("stance", Stance.class).behaviour(Stance.class, new Walking(flat)).build();
        World world = World.create(rules);
        EntityId id = world.spawn(BODY, Stance.at(0, 1, 0));
        world.post(id, new Steer(3, 1, false));
        Dur dt = Dur.hz(60);
        for (int k = 0; k < 30; k++) {
            world.step(dt);
        }
        World again = World.restore(rules, world.save());
        for (int k = 0; k < 90; k++) {
            world.step(dt);
            again.step(dt);
        }
        Stance s = world.get(id, Stance.class).orElseThrow();
        assertEquals(1.6, s.x(), 2e-3, "it heard where to go");
        assertEquals(s, again.get(id, Stance.class).orElseThrow());
    }

    @Test
    void aBodyThatCannotBeIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Walker(1, 1.5f, 0, 1, 1, 1, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new Walker(Float.NaN, 3, 0, 1, 1, 1, 1, 1, 1));
        assertFalse(Walker.person(1.8f).radius() > 0.31f);
    }
}
