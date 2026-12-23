package dev.vexelray.game.character;

import dev.vexelray.game.fractal.Fractals;
import dev.vexelray.game.fractal.MengerStyle;
import dev.vexelray.game.fractal.MengerStyleLayout;
import dev.vexelray.game.fractal.Twin;
import dev.vexelray.game.shadelets.BoxStyle;
import dev.vexelray.game.shadelets.BoxStyleLayout;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.FullStyle;
import dev.vexelray.game.shadelets.FullStyleLayout;
import dev.vexelray.game.shadelets.Shell;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.game.shadelets.WorldLook;
import dev.vexelray.game.shadelets.WorldTables;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One carved object met two ways: as it is carved, or as the shell it was cut to. */
class ShellWalkTest {

    private static final WorldComposition COMPOSITION = CoreWorld.composition().with(Fractals.ALL);
    private static final Walker BODY = Walker.person(1);

    /** Walks along z at a sponge cut to a ball of radius 5, whose largest tunnel is on the way; where it gets to. */
    private static Stance walked(boolean whole, float x, int steps) {
        WorldTables.Builder world = WorldTables.of(COMPOSITION);
        Shell shell = Shell.ball(1, 4);
        // The tunnel is a third of 10 across, and its floor is the ground.
        float up = 5f / 3;
        int carved = world.shelled(WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(2))), shell, 0, up, 0, 5);
        int full = world.unseen(WorldLook.of(FullStyleLayout.use("full", new FullStyle())), shell, 0, up, 0, 5);
        int ground = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(50, 1, 50))), 0, -1, 0, 1);
        Twin twin = new Twin(COMPOSITION);
        twin.tables(world.build().floats());
        Walking walking = new Walking(Ground.of(twin, whole ? full : carved, ground));
        Stance s = Stance.at(x, 0.01f, -8);
        for (int k = 0; k < steps; k++) {
            s = walking.walk(BODY, s, new Steer(0, 3, false), 1 / 60.0);
        }
        return s;
    }

    @Test
    void aBodyWalksThroughWhatIsCarved() {
        Stance s = walked(false, 0, 320);
        assertEquals(8, s.z(), 0.2, "out of the far side, slowed by nothing but getting up to speed: " + s);
        assertTrue(s.grounded());
    }

/** What is skipped for being farther off changes no answer but how much is proved clear, which it never lowers. */
@Test
void skippingWhatIsElsewhereChangesNothing() {
    WorldTables.Builder world = WorldTables.of(COMPOSITION);
    WorldLook sponge = WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(3)));
    int ground = world.add(WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(50, 1, 50))), 0, -1, 0, 1);
    int a = world.shelled(sponge, Shell.ball(1, 2), -2, 1, 0, 1.2f);
    int b = world.shelled(sponge, Shell.box(0.7f, 0.5f, 0.6f), 1, 1, 0.5f, 1.5f);
    Twin twin = new Twin(COMPOSITION);
    twin.tables(world.build().floats());
    Ground all = Ground.of(twin, ground, a, b);
    java.util.Random random = new java.util.Random(3);
    for (int k = 0; k < 3000; k++) {
        float x = random.nextFloat() * 8 - 4;
        float y = random.nextFloat() * 4 - 0.5f;
        float z = random.nextFloat() * 6 - 3;
        float least = Float.POSITIVE_INFINITY;
        float clear = Float.POSITIVE_INFINITY;
        for (int object : new int[] {ground, a, b}) {
            least = Math.min(least, twin.at(object, x, y, z).distance());
            clear = Math.min(clear, twin.at(object, x, y, z).clear());
        }
        assertEquals(least, all.at(x, y, z).distance());
        assertTrue(all.at(x, y, z).clear() >= clear * 0.99999f);
    }
}

@Test
void andIsStoppedByTheShell() {
        Stance s = walked(true, 0, 320);
        assertTrue(s.z() < -4 && s.z() > -5.5, "at the face of the ball: " + s);
    }

    /** Beside the tunnel the ball is solid either way, and its cut face is where the shell is. */
    @Test
    void aCutFaceStopsItWhereTheShellDoes() {
        Stance carved = walked(false, 2.6f, 60);
        Stance shell = walked(true, 2.6f, 60);
        assertEquals(shell.z(), carved.z(), 0.05);
    }
}
