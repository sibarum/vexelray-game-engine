package dev.vexelray.game.demo;

import dev.vexelray.canvas.Color;
import dev.vexelray.game.fractal.Fractals;
import dev.vexelray.game.fractal.MandelbulbStyle;
import dev.vexelray.game.fractal.MandelbulbStyleLayout;
import dev.vexelray.game.fractal.MengerStyle;
import dev.vexelray.game.fractal.MengerStyleLayout;
import dev.vexelray.game.fractal.OrbitStyle;
import dev.vexelray.game.fractal.OrbitStyleLayout;
import dev.vexelray.game.math.Rotor;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.render.March;
import dev.vexelray.game.render.WorldShaders;
import dev.vexelray.game.shadelets.BoxStyle;
import dev.vexelray.game.shadelets.BoxStyleLayout;
import dev.vexelray.game.shadelets.CoatStyle;
import dev.vexelray.game.shadelets.CoatStyleLayout;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.Environment;
import dev.vexelray.game.shadelets.FilmStyle;
import dev.vexelray.game.shadelets.FilmStyleLayout;
import dev.vexelray.game.shadelets.FinishStyle;
import dev.vexelray.game.shadelets.FinishStyleLayout;
import dev.vexelray.game.shadelets.FogStyle;
import dev.vexelray.game.shadelets.FogStyleLayout;
import dev.vexelray.game.shadelets.FullStyle;
import dev.vexelray.game.shadelets.FullStyleLayout;
import dev.vexelray.game.shadelets.ReliefStyle;
import dev.vexelray.game.shadelets.ReliefStyleLayout;
import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.game.shadelets.MirrorRayStyle;
import dev.vexelray.game.shadelets.MirrorRayStyleLayout;
import dev.vexelray.game.shadelets.ShadowRayStyle;
import dev.vexelray.game.shadelets.ShadowRayStyleLayout;
import dev.vexelray.game.shadelets.SkyConesStyle;
import dev.vexelray.game.shadelets.SkyConesStyleLayout;
import dev.vexelray.game.shadelets.Shell;
import dev.vexelray.game.shadelets.SkyStyle;
import dev.vexelray.game.shadelets.SkyStyleLayout;
import dev.vexelray.game.shadelets.SolidStyle;
import dev.vexelray.game.shadelets.SolidStyleLayout;
import dev.vexelray.game.shadelets.SunStyle;
import dev.vexelray.game.shadelets.SunStyleLayout;
import dev.vexelray.game.shadelets.ToneStyle;
import dev.vexelray.game.shadelets.ToneStyleLayout;
import dev.vexelray.game.shadelets.WorldComposition;
import dev.vexelray.game.shadelets.WorldLook;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.shader.ClipDepth;
import dev.vexelray.shader.Lens;

import java.util.ArrayList;
import java.util.List;

/**
 * The place: a sponge 21.6 m across, sunk in level ground to just under the floor of its second-largest tunnels. So the
 * largest are halls with the ground for a floor, the next are corridors a person just walks through, a step up from it,
 * and the rest are windows and grain.
 *
 * <p>In the first hall stand four things drawn through their shells: a ball and a tilted block carved from the sponge,
 * gold and polished stone where they are cut, a gem cut from a Mandelbulb, and a plain block of tempered steel.
 */
final class Sponge {

    static final WorldComposition COMPOSITION = CoreWorld.composition().with(Fractals.ALL);

    static final Lens LENS = new Lens(1.2, new ClipDepth(0.05, 150));

    /** Half the sponge's side. */
    static final float HALF = 10.8f;

    /** Where the ground is. A corridor's floor is at a ninth of {@link #HALF} below 0. */
    static final float GROUND = -HALF / 9 - 0.2f;

    /** Linear, before tone. Far things fade into it. */
    private static final Color HORIZON = Color.rgb(0.50f, 0.68f, 0.98f);
    private static final SkyStyle SKY =
            new SkyStyle(Color.rgb(0.08f, 0.24f, 0.75f), HORIZON, Color.rgb(0.15f, 0.13f, 0.09f));

    /** The tables, and the names of what a body stands on. */
    record Place(WorldTables tables, int[] solid) {
    }

    /** The grain of the gem's cut faces, out of the bulb's own orbits. */
    private static final ReliefStyle RELIEF = new ReliefStyle(0.015f, 0.015f, 0.3f, 0.003f);

    private Sponge() {
    }

    /** Made anew at each call: the world's lane and the window each have their own, and share nothing. */
    static Place place() {
        WorldTables.Builder world = WorldTables.of(COMPOSITION);
        WorldLook stone = WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(5)),
                OrbitStyleLayout.use("orbit", new OrbitStyle(Color.rgb(0.80f, 0.38f, 0.14f), Color.rgb(0.10f, 0.26f, 0.42f),
                        0.75f, 0.9f, 0)));
        WorldLook earth = WorldLook.of(BoxStyleLayout.use("box", new BoxStyle(200, 1, 200)),
                SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(0.16f, 0.19f, 0.12f), 1, 0, 0)));
        int sponge = world.add(stone, 0, 0, 0, HALF);
        int ground = world.add(earth, 0, GROUND - 1, 0, 1);

        // Tempered steel: a rough metal, blue and straw under the oxide the heat left on it.
        WorldLook full = WorldLook.of(FullStyleLayout.use("full", new FullStyle()),
                SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(0.56f, 0.55f, 0.53f), 0.32f, 1, 0)),
                FilmStyleLayout.use("film", new FilmStyle(75, 2.3f)));
        // Gold where it is cut.
        WorldLook gilded = WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(4)),
                        OrbitStyleLayout.use("orbit", new OrbitStyle(Color.rgb(0.75f, 0.22f, 0.06f),
                                Color.rgb(0.95f, 0.62f, 0.16f), 0.75f, 0.9f, 0)))
                .cut(SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(1.00f, 0.71f, 0.29f), 0.2f, 1, 0)));
        // Dark stone, polished.
        WorldLook slate = WorldLook.of(MengerStyleLayout.use("menger", new MengerStyle(4)),
                        OrbitStyleLayout.use("orbit", new OrbitStyle(Color.rgb(0.10f, 0.55f, 0.50f),
                                Color.rgb(0.55f, 0.85f, 0.55f), 0.75f, 0.9f, 0)))
                .cut(SolidStyleLayout.use("solid", new SolidStyle(Color.rgb(0.05f, 0.06f, 0.09f), 0.6f, 0, 0)),
                        CoatStyleLayout.use("coat", new CoatStyle(1, 0.06f)));
        // Its orbits in relief, iridescent, under a flat polish.
        WorldLook jewel = WorldLook.of(MandelbulbStyleLayout.use("mandelbulb", new MandelbulbStyle(8, 6)),
                        OrbitStyleLayout.use("orbit", new OrbitStyle(Color.rgb(0.70f, 0.10f, 0.35f),
                                Color.rgb(0.95f, 0.70f, 0.30f), 0.6f, 0.9f, 0)))
                .cut(OrbitStyleLayout.use("orbit", new OrbitStyle(Color.rgb(0.10f, 0.16f, 0.55f),
                        Color.rgb(0.75f, 0.85f, 0.95f), 0.4f, 0.9f, 0)),
                        FinishStyleLayout.use("finish", new FinishStyle(0.25f, 0, 2.4f)),
                        FilmStyleLayout.use("film", new FilmStyle(420, 1.4f)),
                        ReliefStyleLayout.use("relief", RELIEF),
                        CoatStyleLayout.use("coat", new CoatStyle(1, 0.05f)));

        // A ball is walked around, not into: a body meets its shell, whole.
        Shell round = Shell.ball(1, 4);
        world.shelled(gilded, round, -2, GROUND + 1.25f, -7.6f, 1.3f);
        int ball = world.unseen(full, round, -2, GROUND + 1.25f, -7.6f, 1.3f);
        // The block and the gem are met as they are carved.
        Shell tilted = Shell.box(0.62f, 0.62f, 0.62f).turned(Rotor.turn(Vec.X, Vec.Y, 0.6).times(Rotor.turn(Vec.Y, Vec.Z, 0.5)));
        int block = world.shelled(slate, tilted, 2.1f, GROUND + 1.1f, -7.4f, 1.3f);
        int gem = world.shelled(jewel, gem(), 1.9f, GROUND + 1.3f, -2.4f, 1.3f);
        int plain = world.shelled(full, Shell.box(0.45f, 0.5f, 0.45f).turned(Rotor.turn(Vec.X, Vec.Z, 0.4)),
                -2.1f, GROUND + 0.5f, -3.4f, 1);
        Look.Use shadow = ShadowRayStyleLayout.use("shadow-ray", new ShadowRayStyle(96, 40, 0.5f));
        world.environment(new Environment(SkyStyleLayout.use("sky", SKY),
                List.of(SunStyleLayout.use("sun", new SunStyle(0.45f, 0.8f, -0.55f, Color.rgb(1, 0.88f, 0.70f), 3.2f, 0.012f))),
                List.of(FogStyleLayout.use("fog", new FogStyle(HORIZON, 0.005f)),
                        ToneStyleLayout.use("tone", new ToneStyle(1.2f))))
                .shaded(shadow, SkyConesStyleLayout.use("sky-cones", new SkyConesStyle(6, 8, 0.6f)))
                .mirroring(MirrorRayStyleLayout.use("mirror-ray", new MirrorRayStyle(96, 40, 0.5f))));
        return new Place(world.build(), new int[] {sponge, ground, ball, block, gem, plain});
    }

    /** Cut like a stone: a flat top, eight faces leaning in to it, eight upright, and eight running down to a point. */
    private static Shell gem() {
        List<Shell.Plane> planes = new ArrayList<>();
        planes.add(new Shell.Plane(Vec.Y, 0.55f));
        for (int k = 0; k < 8; k++) {
            double around = Math.PI / 4 * k;
            float x = (float) Math.cos(around);
            float z = (float) Math.sin(around);
            planes.add(new Shell.Plane(new Vec(x, 1.1f, z), 1.12f));
            planes.add(new Shell.Plane(new Vec(x, 0, z), 0.88f));
            planes.add(new Shell.Plane(new Vec(x, -0.95f, z), 0.95f));
        }
        return Shell.of(planes);
    }

    /** What draws it, lowered to SPIR-V by the build. */
    public static final class Shaders extends WorldShaders {
        public Shaders() {
            // In the shells, half of what the gem's estimate says: twice as fast as what is proved of it, and nearer the truth in
            // as many steps.
            super(COMPOSITION, LENS, March.DEFAULT, new March(192, 5e-4, 0.5), Looks.ALL);
        }
    }
}
