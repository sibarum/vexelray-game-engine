package dev.vexelray.game.fractal;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.Environment;
import dev.vexelray.game.shadelets.SphereStyle;
import dev.vexelray.game.shadelets.SphereStyleLayout;
import dev.vexelray.game.shadelets.World;
import dev.vexelray.game.shadelets.WorldLook;
import dev.vexelray.game.shadelets.WorldShadelet;
import dev.vexelray.shader.Shadings;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a game asks: where a surface is, which way it faces, and what a ray meets. */
class TwinTest {

    private final World world = new World(CoreWorld.composition().with(Fractals.ALL)
            .with(List.of(WorldShadelet.Light.of(Shadings.unlit()))));
    private final int sphere = world.add(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1))), 10, 0, 0, 2);
    private final int sponge = world.add(WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(3))), 0, 0, 0, 3);
    private final int bulb = world.add(WorldLook.of(MandelbulbStyleLayout.use("mandelbulb", new MandelbulbStyle(8, 4))),
            0, 0, -10, 1);
    private final Twin twin = new Twin(world.composition);

    {
        twin.tables(world.tables());
    }

    @Test
    void itAnswersAsTheShaderDoes() {
        Random random = new Random(1);
        float[][] rows = new float[300][];
        for (int k = 0; k < rows.length; k++) {
            int object = new int[] {sphere, sponge, bulb}[k % 3];
            rows[k] = new float[] {object, random.nextFloat() * 8 - 4 + (k % 3 == 0 ? 10 : 0), random.nextFloat() * 8 - 4,
                    random.nextFloat() * 8 - 4 + (k % 3 == 2 ? -10 : 0)};
        }
        float[][] shader = world.distanceAt("twin", 2e-2, rows);
        for (int k = 0; k < rows.length; k++) {
            Twin.Sample s = twin.at((int) rows[k][0], rows[k][1], rows[k][2], rows[k][3]);
            assertArrayEquals(shader[k], new float[] {s.distance(), s.step(), s.trapA(), s.trapB()}, "row " + k);
        }
    }

    @Test
    void raysStopWhereTheGeometryIs() {
        Twin.Hit hit = twin.cast(sphere, 0, 0, 0, 5, 0, 0, 100, 1e-4f).orElseThrow();
        assertEquals(8, hit.along(), 1e-3, "in the world's units, whatever the direction's length");
        assertArrayEquals(new float[] {-1, 0, 0}, twin.normal(sphere, hit.x(), hit.y(), hit.z(), 0.01f), 1e-3f);
        assertTrue(twin.cast(sphere, 0, 5, 0, 1, 0, 0, 100, 1e-4f).isEmpty(), "past it");
        assertTrue(twin.cast(sphere, 0, 0, 0, 1, 0, 0, 7, 1e-4f).isEmpty(), "not by then");
        assertEquals(0, twin.cast(sphere, 10, 0, 0, 1, 0, 0, 7, 1e-4f).orElseThrow().along(), "from inside");

        assertTrue(twin.cast(sponge, 0, 0, 9, 0, 0, -1, 100, 1e-3f).isEmpty(), "through the sponge's middle tunnel");
        Twin.Hit face = twin.cast(sponge, 1.1f, 1.1f, 9, 0, 0, -1, 100, 1e-3f).orElseThrow();
        assertEquals(3, face.z(), 2e-3, "and on its face beside it");
        assertArrayEquals(new float[] {0, 0, 1}, twin.normal(sponge, face.x(), face.y(), 3, 1e-3f), 1e-2f);
        // Down a second-level hole, 2/3 of the way out, there is nothing either.
        assertTrue(twin.cast(sponge, 2, 2, 9, 0, 0, -1, 100, 1e-3f).isEmpty());

        assertThrows(IllegalArgumentException.class, () -> twin.cast(sphere, 0, 0, 0, 0, 0, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> twin.cast(sphere, 0, 0, 0, 1, 0, 0, 1, 0));
    }

    /** No ray at the bulb is ever inside it, which a march that overshot would be. */
    @Test
    void noRayGoesThroughTheBulb() {
        Random random = new Random(2);
        int hits = 0;
        for (int k = 0; k < 150; k++) {
            double a = random.nextDouble() * 2 * Math.PI;
            float x = (float) (3 * Math.cos(a));
            float y = (float) (3 * Math.sin(a));
            var hit = twin.cast(bulb, x, y, -10, -x, -y, random.nextFloat() - 0.5f, 6, 2e-3f);
            if (hit.isPresent()) {
                hits++;
                assertTrue(hit.get().at().distance() > 0, "ray " + k + " got inside: " + hit.get());
            }
        }
        assertTrue(hits > 100, "hits " + hits);
    }

    @Test
    void newTablesAreANewWorld() {
        float before = twin.at(sphere, 0, 0, 0).distance();
        float[] moved = world.tables();
        moved[sphere + 1] = 20;
        assertEquals(before, twin.at(sphere, 0, 0, 0).distance());
        twin.tables(moved);
        assertEquals(before + 10, twin.at(sphere, 0, 0, 0).distance(), 1e-4);
    }

    /** The traps reach the colour. */
    @Test
    void theOrbitIsAColour() {
        WorldLook look = new WorldLook(MengerStyleLayout.use("menger", new MengerStyle(1)), List.of(),
                List.of(OrbitStyleLayout.use("orbit", new OrbitStyle(new Color(1, 0, 0, 1), new Color(0, 0, 1, 1), 0.5f,
                        1, 0))));
        int object = world.add(look, 0, 0, 0, 1);
        int environment = world.table.environment(new Environment(List.of(
                Look.Use.of("shading:" + Shadings.unlit().id())), List.of()));
        float[][] lit = world.shade("orbit", 1e-4,
                new float[] {object, 1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 1, 0, 1, environment, 1e-3f},
                new float[] {object, 1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 1, 1, 0, environment, 1e-3f});
        assertArrayEquals(new float[] {1, 0, 0}, lit[0], 1e-5f, "the near colour, unshaded");
        assertArrayEquals(new float[] {0, 0, 0.5f}, lit[1], 1e-5f, "the far one, shaded by half");
    }
}
