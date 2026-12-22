package dev.vexelray.game.math;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static dev.vexelray.game.math.AlgebraTest.motor;
import static dev.vexelray.game.math.AlgebraTest.rotor;
import static dev.vexelray.game.math.AlgebraTest.vec;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What turns and placements are used for: which way round they go, that they undo, and the ways between them. */
class TransformTest {

    private static void near(Vec want, Vec got, double within, String what) {
        assertTrue(want.minus(got).length() <= within, what + ": " + got + ", not " + want);
    }

    /** The same turn, whichever of its two signs each has. */
    private static void same(Rotor want, Rotor got, double within) {
        for (Vec v : new Vec[] {Vec.X, Vec.Y, Vec.Z}) {
            near(want.apply(v), got.apply(v), within, "" + v);
        }
    }

    @Test
    void aTurnGoesTheWayItIsSaid() {
        double quarter = Math.PI / 2;
        near(Vec.X, Rotor.turn(Vec.Z, Vec.X, quarter).apply(Vec.Z), 1e-6, "right");
        near(Vec.Y, Rotor.turn(Vec.Z, Vec.Y, quarter).apply(Vec.Z), 1e-6, "up");
        near(Vec.Z.times(-1), Rotor.turn(Vec.Z, Vec.X, quarter).apply(Vec.X), 1e-6, "and what was right is behind");
        near(Vec.Y, Rotor.turn(Vec.Z, Vec.X, 1).apply(Vec.Y), 1e-6, "off the plane nothing turns");
        near(Vec.of(Math.sin(0.3), 0, Math.cos(0.3)), Rotor.turn(Vec.Z, new Vec(5, 0, 5), 0.3).apply(Vec.Z), 1e-6,
                "by the angle asked, whatever the angle between the two");
        near(Vec.of(0.5, 0, Math.sqrt(0.75)), Rotor.exp(new Bivec(0, (float) (Math.PI / 6), 0)).apply(Vec.Z), 1e-6, "zx");
        // The right hand one is done first.
        near(Vec.X, Rotor.turn(Vec.Y, Vec.X, quarter).times(Rotor.turn(Vec.Z, Vec.Y, quarter)).apply(Vec.Z), 1e-6, "");
        assertThrows(IllegalArgumentException.class, () -> Rotor.turn(Vec.Z, new Vec(0, 0, -2), 1));
    }

    @Test
    void undoing() {
        Random random = new Random(3);
        for (int k = 0; k < 1000; k++) {
            Motor m = motor(random);
            Vec p = vec(random, 3);
            near(p, m.reverse().apply(m.apply(p)), 1e-5, "there and back");
            Motor o = motor(random);
            near(m.apply(o.apply(p)), m.times(o).apply(p), 1e-5, "one after the other");
            same(m.turn(), Rotor.exp(m.turn().log()), 2e-6);
            assertTrue(m.turn().log().size() <= Math.PI + 1e-6, "the shorter way");
            Motor again = Motor.exp(m.log());
            same(m.turn(), again.turn(), 2e-6);
            near(m.move(), again.move(), 2e-5, "exp of log");
        }
    }

    /** Where the formulas for an angle of nothing take over from the others, and at half a turn. */
    @Test
    void theAnglesWhereFormulasBreak() {
        Random random = new Random(4);
        for (double angle : new double[] {0, 1e-9, 1e-7, 1e-5, 1.99e-4, 2.01e-4, 1e-3, 9.99e-3, 1.001e-2, 3.1, 3.14159,
                Math.PI}) {
            for (int k = 0; k < 50; k++) {
                Vec a = vec(random, 1).unit();
                Vec b = vec(random, 1).unit();
                Bivec plane = a.wedge(b);
                Bivec by = plane.times((float) (angle / plane.size()));
                Screw screw = new Screw(by, vec(random, 1));
                Motor m = Motor.exp(screw);
                assertEquals(angle, m.turn().log().size(), 1e-6 + angle * 1e-6);
                Motor again = Motor.exp(m.log());
                same(m.turn(), again.turn(), 2e-6);
                near(m.move(), again.move(), 1e-5, "at " + angle);
                // Two halves of a steady motion are the whole of it.
                Motor half = Motor.exp(screw.times(0.5f));
                near(m.move(), half.times(half).move(), 2e-6, "halves at " + angle);
            }
        }
    }

    @Test
    void betweenIsTheLeastTurn() {
        Random random = new Random(5);
        for (int k = 0; k < 1000; k++) {
            Vec a = vec(random, 1).unit();
            // The last quarter are opposite, or a hair from it.
            Vec b = k < 750 ? vec(random, 1).unit() : a.times(-1).plus(vec(random, k % 2 == 0 ? 0 : 3e-4)).unit();
            Rotor r = Rotor.between(a.times(3), b.times(0.2f));
            near(b, r.apply(a), 1e-6, k + ": it gets there");
            assertEquals(Math.acos(Math.clamp(a.dot(b), -1, 1)), r.log().size(), 2e-3, k + ": by no more than it must");
        }
        same(Rotor.NONE, Rotor.between(Vec.X, Vec.X), 0);
    }

    @Test
    void aCameraLooksAtWhatItIsToldTo() {
        Random random = new Random(6);
        for (int k = 0; k < 1000; k++) {
            Vec eye = vec(random, 3);
            Vec target = vec(random, 3);
            Motor camera = Motor.looking(eye, target, Vec.Y);
            near(eye, camera.apply(Vec.ZERO), 0, "it is where it is put");
            Vec seen = camera.reverse().apply(target);
            near(new Vec(0, 0, (float) target.minus(eye).length()), seen, 1e-5, "straight ahead");
            assertEquals(0, camera.turn().apply(Vec.X).y(), 2e-6, "and level");
            assertTrue(camera.turn().apply(Vec.Y).y() > 0, "the right way up");
        }
        same(Rotor.NONE, Rotor.looking(Vec.Z, Vec.Y), 1e-6);
        same(Rotor.turn(Vec.Z, Vec.X, Math.PI), Rotor.looking(Vec.Z.times(-1), Vec.Y), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> Rotor.looking(Vec.Y, Vec.Y));
    }

    @Test
    void blendingIsEven() {
        Random random = new Random(7);
        for (int k = 0; k < 500; k++) {
            Motor a = motor(random);
            Motor b = motor(random);
            assertEquals(a, a.blend(b, 0));
            assertEquals(b, a.blend(b, 1));
            double whole = a.turn().reverse().times(b.turn()).log().size();
            Vec p = vec(random, 1);
            double step = -1;
            for (int n = 0; n < 8; n++) {
                Motor from = a.blend(b, n / 8.0);
                Motor to = a.blend(b, (n + 1) / 8.0);
                assertEquals(whole / 8, from.turn().reverse().times(to.turn()).log().size(), 1e-5, "it turns evenly");
                double moved = to.apply(p).minus(from.apply(p)).length();
                assertEquals(step < 0 ? moved : step, moved, 2e-5, "and every point of it moves evenly");
                step = moved;
            }
            // The two signs of a rotor are one turn, and the blend does not go the long way for it.
            Rotor r = b.turn();
            same(a.turn().blend(r, 0.3), a.turn().blend(new Rotor(-r.s(), -r.yz(), -r.zx(), -r.xy()), 0.3), 1e-5);
        }
    }

    @Test
    void aLongChainIsStillATurn() {
        Random random = new Random(8);
        Rotor r = Rotor.NONE;
        Rotor small = Rotor.turn(vec(random, 1), vec(random, 1), 0.01);
        for (int k = 0; k < 1_000_000; k++) {
            r = small.times(r);
        }
        assertEquals(1, r.apply(Vec.X).length(), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> new Rotor(0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Rotor(1, 0.1f, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Rotor(Float.NaN, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, Vec.ZERO::unit);
    }
}
