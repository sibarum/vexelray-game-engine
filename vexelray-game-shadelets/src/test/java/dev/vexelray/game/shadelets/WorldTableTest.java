package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Look;
import dev.vexelray.canvas.shadelet.StyleLayout;
import dev.vexelray.canvas.shadelet.StyleView;
import dev.vexelray.shader.Bindings;
import dev.supirvast.vastir.core.Expr;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** What a composition and its table refuse, leave out and remember. */
class WorldTableTest {

    private static final Look.Use SPHERE = SphereStyleLayout.use("sphere", new SphereStyle(1));

    private final WorldTable table = new WorldTable(CoreWorld.composition().manifest());

    @Test
    void aLookIsWrittenOnce() {
        int first = table.look(WorldLook.of(SPHERE));
        int version = table.version();
        assertEquals(first, table.look(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(1)))));
        assertEquals(version, table.version());
        assertNotEquals(first, table.look(WorldLook.of(SphereStyleLayout.use("sphere", new SphereStyle(2)))));
        assertNotEquals(version, table.version());
    }

    /** A look the shader cannot make the shape of is refused; one it cannot paint all of is painted less. */
    @Test
    void aMissingShapeIsRefusedAndAMissingMaterialLeftOut() {
        Look.Use missing = new Look.Use("missing", new float[0]);
        assertThrows(IllegalArgumentException.class, () -> table.look(WorldLook.of(missing)));
        assertThrows(IllegalArgumentException.class, () -> table.look(WorldLook.of(SPHERE).modified(missing)));
        assertThrows(IllegalArgumentException.class, () -> table.look(WorldLook.of(new Look.Use("solid",
                new float[SolidStyleLayout.LAYOUT.sharedFloats()]))), "a material is not a shape");
        int look = table.look(WorldLook.of(SPHERE, missing));
        assertEquals(0f, table.floats()[look + 4], "no materials");
        int environment = table.environment(new Environment(missing, List.of(missing), List.of(missing)));
        assertEquals(WorldComposition.NO_SKY, table.floats()[environment], "no sky");
        assertEquals(0f, table.floats()[environment + WorldComposition.LIGHTS], "no lights");
        assertEquals(0f, table.floats()[environment + WorldComposition.LIGHTS + 1], "no composites");
    }

    @Test
    void aRecordIsWhatItsLookAsksFor() {
        assertThrows(IllegalArgumentException.class, () -> table.look(WorldLook.of(new Look.Use("sphere",
                new float[2]))), "two floats for a radius");
        assertThrows(IllegalArgumentException.class, () -> table.record(WorldLook.of(SPHERE), 0, 0, 0, 1, 5));
        assertThrows(IllegalArgumentException.class, () -> table.record(WorldLook.of(SPHERE), 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> table.record(WorldLook.of(SPHERE), 0, 0, 0, Float.NaN));
    }

    @Test
    void aCompositionRefusesWhatItCannotTellApart() {
        assertThrows(IllegalArgumentException.class, () -> CoreWorld.composition().with(List.of(CoreWorld.SPHERE)));
        assertThrows(IllegalArgumentException.class, () -> WorldComposition.of(List.of(CoreWorld.SUN)), "no source");
        assertThrows(IllegalArgumentException.class, () -> CoreWorld.composition().with(List.of(new Lamp())),
                "a light with an object's fields");
    }

    private static final class Lamp implements WorldShadelet.Light {
        @Override
        public String name() {
            return "lamp";
        }

        @Override
        public StyleLayout style() {
            return TintStyleLayout.LAYOUT;
        }

        @Override
        public Expr radiance(LitPoint at, StyleView style, Bindings bindings) {
            return at.point().albedo();
        }
    }
}
