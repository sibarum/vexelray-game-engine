package dev.vexelray.game.render;

import dev.vexelray.canvas.Color;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.game.fractal.Fractals;
import dev.vexelray.game.fractal.MengerStyle;
import dev.vexelray.game.fractal.MengerStyleLayout;
import dev.vexelray.game.fractal.Twin;
import dev.vexelray.game.math.Motor;
import dev.vexelray.game.math.Rotor;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.Environment;
import dev.vexelray.game.shadelets.FullStyle;
import dev.vexelray.game.shadelets.FullStyleLayout;
import dev.vexelray.game.shadelets.ReliefStyle;
import dev.vexelray.game.shadelets.ReliefStyleLayout;
import dev.vexelray.game.shadelets.Shell;
import dev.vexelray.game.shadelets.SolidStyle;
import dev.vexelray.game.shadelets.SolidStyleLayout;
import dev.vexelray.game.shadelets.SphereStyle;
import dev.vexelray.game.shadelets.SphereStyleLayout;
import dev.vexelray.game.shadelets.SunStyle;
import dev.vexelray.game.shadelets.SunStyleLayout;
import dev.vexelray.game.shadelets.SkyStyle;
import dev.vexelray.game.shadelets.SkyStyleLayout;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.game.shadelets.WorldLook;
import dev.vexelray.game.shadelets.WorldShadelet;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.shader.ClipDepth;
import dev.vexelray.shader.Lens;
import dev.vexelray.shader.Shadings;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Objects drawn through their shells against the same objects marched whole by the {@link WorldTechnique}, which the CPU
 * twin vouches for: the same surfaces, cuts, light and depth. On a real device; skipped where there is none.
 */
class ShellTechniqueTest {

    private static final int W = 900;
    private static final int H = 600;
    private static final Lens LENS = new Lens(1.3, new ClipDepth(0.05, 40));
    private static final WorldComposition COMPOSITION = CoreWorld.composition().with(Fractals.ALL)
            .with(List.of(WorldShadelet.Light.of(Shadings.unlit())));
    private static final WorldShader MARCH = new WorldShader(COMPOSITION, LENS, March.DEFAULT) {
    };
    private static final ShellShader SHELLS = new ShellShader(COMPOSITION, LENS, March.DEFAULT) {
    };
    private static final Look.Use INSIDE = flat(1, 0, 0);
    private static final Look.Use CUT = flat(0, 1, 0);
    private static final WorldLook CARVED = WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(3)), INSIDE)
            .cut(CUT, ReliefStyleLayout.use("relief", new ReliefStyle(0, 0.15f, 0.8f, 0.005f)));

    private static Look.Use flat(float r, float g, float b) {
        return SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(r, g, b), 1, 0, 0));
    }

    private static Camera.Numbers numbers(Vec eye, Vec at) {
        float[] n = new float[Camera.FLOATS];
        Camera.write(Motor.looking(eye, at, new Vec(0.3f, 1, 0.1f)), (i, v) -> n[i] = v);
        return i -> n[i];
    }

    private static final int CARVED_ONE = 0;

    /** A carved ball, a plain solid that stands into it, and a marched ball between them and in both. */
    private static WorldTables scene(boolean shelled, boolean lit, int[] names) {
        WorldTables.Builder world = WorldTables.of(COMPOSITION);
        Shell ball = Shell.ball(1, 3);
        Shell block = Shell.box(0.4f, 0.8f, 0.3f).turned(Rotor.turn(Vec.X, Vec.Z, 0.5));
        WorldLook plain = WorldLook.of(FullStyleLayout.use("full", new FullStyle()), flat(0.8f, 0.8f, 0.2f));
        if (shelled) {
            names[CARVED_ONE] = world.shelled(CARVED, ball, 0.2f, 0, 0, 1.1f);
            world.shelled(plain, block, -1.2f, 0.1f, -0.2f, 1);
        } else {
            names[CARVED_ONE] = world.add(CARVED, ball, 0.2f, 0, 0, 1.1f);
            world.add(plain, block, -1.2f, 0.1f, -0.2f, 1);
        }
        world.add(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)), flat(0.2f, 0.3f, 0.9f)),
                0.9f, 0.7f, -0.6f, 0.5f);
        world.environment(new Environment(SKY,
                lit ? List.of(SunStyleLayout.use("sun", new SunStyle(0.45f, 0.8f, -0.55f, Color.WHITE, 2)))
                        : List.of(Look.Use.of("shading:" + Shadings.unlit().id())), List.of()));
        return world.build();
    }

    private static final Look.Use SKY = SkyStyleLayout.use("sky", SkyStyle.even(Color.rgb(0.3f, 0.3f, 0.6f)));

    private static Pictures.Picture drawn(boolean shelled, boolean shellsFirst, Vec eye, Vec at) {
        return drawn(scene(shelled, true, new int[1]), shellsFirst, eye, at);
    }

    private static Pictures.Picture drawn(WorldTables tables, boolean shellsFirst, Vec eye, Vec at) {
        Camera.Numbers camera = numbers(eye, at);
        WorldTechnique march = new WorldTechnique(MARCH, tables, camera);
        ShellTechnique shells = new ShellTechnique(SHELLS, tables, camera);
        return shellsFirst ? Pictures.draw(W, H, shells, march) : Pictures.draw(W, H, march, shells);
    }

private static double apart(Pictures.Picture a, int x, int y, Pictures.Picture b, int u, int v) {
    double d = 0;
    for (int c = 0; c < 3; c++) {
        d = Math.max(d, Math.abs(a.linear(x, y, c) - b.linear(u, v, c)));
    }
    return d;
}

/** Whether a pixel is in the middle of a face, with its own colour two pixels each way. */
private static boolean flat(Pictures.Picture p, int x, int y) {
    for (int v = Math.max(0, y - 2); v <= Math.min(H - 1, y + 2); v++) {
        for (int u = Math.max(0, x - 2); u <= Math.min(W - 1, x + 2); u++) {
            if (apart(p, x, y, p, u, v) > 0.03) {
                return false;
            }
        }
    }
    return true;
}

/** The share of pixels that differ. Those in the middle of a face are held to be next to none. */
private static double unlike(String what, Pictures.Picture a, Pictures.Picture b) {
        int off = 0;
        int amid = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                if (apart(a, x, y, b, x, y) > 0.03) {
                    off++;
                    amid += flat(a, x, y) && flat(b, x, y) ? 1 : 0;
                }
            }
        }
        System.out.printf("[shells] %s: %d of %d pixels differ, %d amid a face%n", what, off, W * H, amid);
        assertTrue(amid < 20, amid + " pixels differ amid a face");
        return off / (double) (W * H);
    }

    private static final Vec OUTSIDE = new Vec(1.6f, 1.4f, -2.9f);
    private static final Vec MIDDLE = new Vec(-0.1f, 0, 0);

    @Test
    void throughItsShellAnObjectIsWhatTheMarchDraws() {
        Pictures.Picture whole = drawn(false, false, OUTSIDE, MIDDLE);
        // Outlines and the edges of cuts are found half a pixel apart; nothing else is.
        assertTrue(unlike("from outside", drawn(true, false, OUTSIDE, MIDDLE), whole) < 0.02);
        assertTrue(unlike("drawn before the march", drawn(true, true, OUTSIDE, MIDDLE), whole) < 0.02);
    }

    /** In the middle of the sponge's largest tunnel, the shell all around. */
    @Test
    void anEyeInTheShellSeesWhatIsAroundIt() {
        Vec eye = new Vec(0.2f, 0, 0);
        Vec at = new Vec(1.2f, 0.5f, 0.9f);
        assertTrue(unlike("from inside", drawn(true, false, eye, at), drawn(false, false, eye, at)) < 0.02);
    }

    /** Each pixel of the carved ball has the material the twin says it should: cut where the ray enters solid. */
    @Test
    void cutFacesAndTheInsideHaveTheirOwnMaterials() {
        int[] names = new int[1];
        // In its own colours, unlit: a highlight has none.
        WorldTables tables = scene(true, false, names);
        Pictures.Picture picture = drawn(tables, false, OUTSIDE, MIDDLE);
        Twin twin = new Twin(COMPOSITION);
        twin.tables(tables.floats());
        Camera camera = new Camera(Motor.looking(OUTSIDE, MIDDLE, new Vec(0.3f, 1, 0.1f)), LENS);
        Shell shell = tables.shells().getFirst().shell();
        int cut = 0;
        int inside = 0;
        int off = 0;
        int amid = 0;
        for (int y = 2; y < H; y += 5) {
            for (int x = 2; x < W; x += 5) {
                double r = picture.linear(x, y, 0);
                double g = picture.linear(x, y, 1);
                double b = picture.linear(x, y, 2);
                if (b > 0.01 || r + g < 0.02) {
                    continue; // not the carved ball
                }
                Camera.Ray ray = camera.ray(x + 0.5, y + 0.5, W, H);
                Optional<Twin.Hit> hit = twin.cast(names[CARVED_ONE], ray.from().x(), ray.from().y(), ray.from().z(),
                        ray.along().x(), ray.along().y(), ray.along().z(), 40, 1e-3f);
                if (r > 0.01 && g > 0.01) {
                    continue; // the plain block
                }
                if (hit.isEmpty()) {
                    off++;
                    continue;
                }
                Vec p = new Vec((hit.get().x() - 0.2f) / 1.1f, hit.get().y() / 1.1f, hit.get().z() / 1.1f);
                boolean onShell = shell.over(p) > -3e-3;
                cut += onShell ? 1 : 0;
                inside += onShell ? 0 : 1;
                if (onShell != g > r) {
                    off++;
                    amid += flat(picture, x, y) ? 1 : 0;
                }
            }
        }
        System.out.printf("[cut] %d pixels on the cut, %d inside, %d the wrong way, %d amid a face%n", cut, inside, off, amid);
        assertTrue(amid < 5, amid + " amid a face have the other's material");
        assertTrue(cut > 200 && inside > 100, "both are seen: " + cut + ", " + inside);
        // Along the edges of a cut the march stops half a pixel short of the twin.
        assertTrue(off < (cut + inside) / 25, off + " have the other's material");
    }
}
