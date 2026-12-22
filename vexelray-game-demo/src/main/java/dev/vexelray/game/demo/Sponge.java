package dev.vexelray.game.demo;

import dev.vexelray.canvas.Color;
import dev.vexelray.game.fractal.Fractals;
import dev.vexelray.game.fractal.MengerStyle;
import dev.vexelray.game.fractal.MengerStyleLayout;
import dev.vexelray.game.fractal.OrbitStyle;
import dev.vexelray.game.fractal.OrbitStyleLayout;
import dev.vexelray.game.render.March;
import dev.vexelray.game.render.WorldShader;
import dev.vexelray.game.shadelets.AmbientStyle;
import dev.vexelray.game.shadelets.AmbientStyleLayout;
import dev.vexelray.game.shadelets.BoxStyle;
import dev.vexelray.game.shadelets.BoxStyleLayout;
import dev.vexelray.game.shadelets.CoreWorld;
import dev.vexelray.game.shadelets.Environment;
import dev.vexelray.game.shadelets.FogStyle;
import dev.vexelray.game.shadelets.FogStyleLayout;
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

import java.util.List;

/**
 * The place: a sponge 21.6 m across, sunk in level ground to just under the floor of its second-largest tunnels. So the
 * largest are halls with the ground for a floor, the next are corridors a person just walks through, a step up from it,
 * and the rest are windows and grain.
 */
final class Sponge {

    static final WorldComposition COMPOSITION = CoreWorld.composition().with(Fractals.ALL);

    static final Lens LENS = new Lens(1.2, new ClipDepth(0.05, 150));

    /** Half the sponge's side. */
    static final float HALF = 10.8f;

    /** Where the ground is. A corridor's floor is at a ninth of {@link #HALF} below 0. */
    static final float GROUND = -HALF / 9 - 0.2f;

    /** Linear, before fog and tone. */
    static final Color SKY = Color.rgb(0.42f, 0.62f, 0.95f);

    /** The tables, and the names of what a body stands on. */
    record Place(WorldTables tables, int[] solid) {
    }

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
        world.environment(new Environment(
                List.of(SunStyleLayout.use("sun", new SunStyle(0.45f, 0.8f, -0.55f, Color.rgb(1, 0.88f, 0.70f), 3.2f)),
                        AmbientStyleLayout.use("ambient", new AmbientStyle(Color.rgb(0.16f, 0.22f, 0.34f)))),
                List.of(FogStyleLayout.use("fog", new FogStyle(SKY, 0.005f)),
                        ToneStyleLayout.use("tone", new ToneStyle(1.2f)))));
        return new Place(world.build(), new int[] {sponge, ground});
    }

    /** What draws it, lowered to SPIR-V by the build. */
    public static final class Shader extends WorldShader {
        public Shader() {
            super(COMPOSITION, LENS, March.DEFAULT);
        }
    }
}
