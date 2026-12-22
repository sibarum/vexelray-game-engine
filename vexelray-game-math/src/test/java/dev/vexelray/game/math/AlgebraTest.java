package dev.vexelray.game.math;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Rotors and motors against the algebra they claim to be: a geometric product written from its rule alone, basis vectors
 * that square to 1 and change sign when swapped, and one more, e0, that squares to 0.
 */
class AlgebraTest {

    /** A multivector: the coefficient of each product of basis vectors, whose bits are e0 (1), e1 (2), e2 (4), e3 (8). */
    private static double[] product(double[] a, double[] b) {
        double[] out = new double[16];
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                if ((i & j & 1) != 0) {
                    continue;
                }
                int swaps = 0;
                for (int k = i >> 1; k != 0; k >>= 1) {
                    swaps += Integer.bitCount(k & j);
                }
                out[i ^ j] += (swaps % 2 == 0 ? 1 : -1) * a[i] * b[j];
            }
        }
        return out;
    }

    private static double[] reverse(double[] a) {
        double[] out = a.clone();
        for (int i = 0; i < 16; i++) {
            int grade = Integer.bitCount(i);
            out[i] *= grade % 4 >= 2 ? -1 : 1;
        }
        return out;
    }

    private static double[] vector(double e0, Vec v) {
        double[] out = new double[16];
        out[1] = e0;
        out[2] = v.x();
        out[4] = v.y();
        out[8] = v.z();
        return out;
    }

    private static double[] of(Rotor r) {
        double[] out = new double[16];
        out[0] = r.s();
        out[4 | 8] = r.yz();
        out[2 | 8] = -r.zx();  // e3e1 is -e1e3
        out[2 | 4] = r.xy();
        return out;
    }

    /** {@code (1 - e0 move / 2) turn}. */
    private static double[] of(Motor m) {
        double[] e0 = new double[16];
        e0[1] = -0.5;
        double[] move = product(e0, vector(0, m.move()));
        move[0] = 1;
        return product(move, of(m.turn()));
    }

    static Vec vec(Random random, double size) {
        return Vec.of(random.nextGaussian() * size, random.nextGaussian() * size, random.nextGaussian() * size);
    }

    static Rotor rotor(Random random) {
        double[] q = {random.nextGaussian(), random.nextGaussian(), random.nextGaussian(), random.nextGaussian()};
        double l = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        return new Rotor((float) (q[0] / l), (float) (q[1] / l), (float) (q[2] / l), (float) (q[3] / l));
    }

    static Motor motor(Random random) {
        return new Motor(rotor(random), vec(random, 3));
    }

    @Test
    void aRotorTurnsAsItsSandwichDoes() {
        Random random = new Random(1);
        for (int k = 0; k < 1000; k++) {
            Rotor r = rotor(random);
            Vec v = vec(random, 1);
            assertArrayEquals(product(product(of(r), vector(0, v)), reverse(of(r))), vector(0, r.apply(v)), 2e-6);
            Rotor o = rotor(random);
            assertArrayEquals(product(of(r), of(o)), of(r.times(o)), 1e-6);
            assertArrayEquals(reverse(of(r)), of(r.reverse()), 0);
        }
    }

    /** A plane is a vector here, {@code n + d e0} for the points where {@code n . x + d = 0}. */
    @Test
    void aMotorPlacesAsItsSandwichDoes() {
        Random random = new Random(2);
        for (int k = 0; k < 1000; k++) {
            Motor m = motor(random);
            Vec point = vec(random, 3);
            Vec n = vec(random, 1).unit();
            double[] plane = product(product(of(m), vector(-n.dot(point), n)), reverse(of(m)));
            Vec placed = m.apply(point);
            assertEquals(0, plane[2] * placed.x() + plane[4] * placed.y() + plane[8] * placed.z() + plane[1], 1e-5,
                    "the plane through a point goes where the point does");
            Motor o = motor(random);
            assertArrayEquals(product(of(m), of(o)), of(m.times(o)), 1e-5);
        }
    }
}
