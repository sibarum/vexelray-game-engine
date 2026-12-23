package dev.vexelray.game.fractal;

import dev.vexelray.game.math.Rotor;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.FullStyle;
import dev.vexelray.game.shadelets.FullStyleLayout;
import dev.vexelray.game.shadelets.Shell;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.game.shadelets.WorldLook;
import dev.vexelray.game.shadelets.WorldTables;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shells as solids, and what they cut as the twin has it. */
class ShellTest {

    private static final WorldComposition COMPOSITION = CoreWorld.composition().with(Fractals.ALL);
    private static final WorldLook SPONGE = WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(3)));
    private static final WorldLook FULL = WorldLook.of(FullStyleLayout.use("full", new FullStyle()));

    /** By the divergence theorem, so a face missing, doubled or turned inside out shows. */
    private static double volume(Shell shell) {
        double sum = 0;
        for (Shell.Face face : shell.faces()) {
            double area = 0;
            List<Vec> c = face.corners();
            for (int k = 2; k < c.size(); k++) {
                Vec u = c.get(k - 1).minus(c.getFirst());
                Vec v = c.get(k).minus(c.getFirst());
                var w = u.wedge(v);
                area += Math.sqrt((double) w.yz() * w.yz() + (double) w.zx() * w.zx() + (double) w.xy() * w.xy()) / 2;
            }
            sum += area * face.plane().distance() / 3;
        }
        return sum;
    }

    @Test
    void shellsHoldWhatTheirShapesHold() {
        assertEquals(8 * 0.5 * 0.7 * 0.9, volume(Shell.box(0.5f, 0.7f, 0.9f)), 1e-5);
        Shell ball = Shell.ball(1, 4);
        assertEquals(162, ball.faces().size());
        double sphere = 4 * Math.PI / 3;
        assertTrue(volume(ball) > sphere && volume(ball) < 1.03 * sphere, "just around the sphere: " + volume(ball));
        assertEquals(volume(ball), volume(ball.turned(Rotor.turn(Vec.X, Vec.Y, 0.7))), 1e-4);
        // An octahedron, and a point inside it that changes nothing.
        Shell eight = Shell.around(List.of(Vec.X, Vec.Y, Vec.Z, Vec.X.times(-1), Vec.Y.times(-1), Vec.Z.times(-1),
                new Vec(0.1f, 0.2f, 0.1f)));
        assertEquals(8, eight.faces().size());
        assertEquals(4.0 / 3, volume(eight), 1e-5);
        // A cube's corners: four to a face, and each face once.
        List<Vec> cube = new ArrayList<>();
        for (int k = 0; k < 8; k++) {
            cube.add(new Vec(2 + (k & 1), (k >> 1) & 1, k >> 2));
        }
        assertEquals(6, Shell.around(cube).faces().size());
        assertEquals(1, volume(Shell.around(cube)), 1e-5);
    }

    @Test
    void planesThatDoNotCloseAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> Shell.of(List.of(new Shell.Plane(Vec.X, 1),
                new Shell.Plane(Vec.Y, 1), new Shell.Plane(Vec.Z, 1), new Shell.Plane(Vec.X.times(-1), 1))));
        assertThrows(IllegalArgumentException.class, () -> Shell.of(List.of(new Shell.Plane(Vec.X, -2),
                new Shell.Plane(Vec.X.times(-1), 1), new Shell.Plane(Vec.Y, 1), new Shell.Plane(Vec.Y.times(-1), 1),
                new Shell.Plane(Vec.Z, 1), new Shell.Plane(Vec.Z.times(-1), 1))));
    }

    /** The cut solid is what is in both, and no point is said to be clear that is not. */
    @Test
    void aCutObjectIsWhatIsInBoth() {
        Shell shell = Shell.ball(0.9f, 2).turned(Rotor.turn(Vec.X, Vec.Z, 0.4));
        WorldTables.Builder world = WorldTables.of(COMPOSITION);
        int whole = world.add(SPONGE, 1, 2, 3, 2);
        int cut = world.shelled(SPONGE, shell, 1, 2, 3, 2);
        int plain = world.unseen(FULL, shell, 1, 2, 3, 2);
        WorldTables tables = world.build();
        assertEquals(1, tables.objects());
        assertEquals(1, tables.shells().size());
        Twin twin = new Twin(COMPOSITION);
        twin.tables(tables.floats());

        Random random = new Random(5);
        int in = 0;
        for (int k = 0; k < 4000; k++) {
            float x = 1 + (random.nextFloat() - 0.5f) * 5;
            float y = 2 + (random.nextFloat() - 0.5f) * 5;
            float z = 3 + (random.nextFloat() - 0.5f) * 5;
            double over = 2 * shell.over(new Vec((x - 1) / 2, (y - 2) / 2, (z - 3) / 2));
            Twin.Sample both = twin.at(cut, x, y, z);
            Twin.Sample field = twin.at(whole, x, y, z);
            assertEquals(Math.max(over, 0), twin.off(cut, x, y, z), 2e-6);
            assertEquals(0, twin.off(whole, x, y, z));
            assertEquals(over, twin.at(plain, x, y, z).distance(), 2e-6);
            assertEquals(Math.max(over, field.distance()), both.distance(), 2e-6);
            if (Math.abs(over) > 1e-5) {
                assertEquals(over < 0 && field.solid(), both.solid());
            }
            in += both.solid() ? 1 : 0;
            // Nowhere in the radius said to be clear does it change from solid to not.
            for (int d = 0; d < 6; d++) {
                Vec way = new Vec(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f).unit()
                        .times(both.clear() * 0.999f);
                Twin.Sample there = twin.at(cut, x + way.x(), y + way.y(), z + way.z());
                assertTrue(there.solid() == both.solid() || Math.abs(there.distance()) < 1e-5,
                        "at " + x + ", " + y + ", " + z + " " + both + " but " + there);
            }
        }
        assertTrue(in > 150, "some of the points are in it: " + in);
    }
}
