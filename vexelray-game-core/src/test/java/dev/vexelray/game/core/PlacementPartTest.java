package dev.vexelray.game.core;

import java.util.List;

import dev.vexelray.game.math.Motor;
import dev.vexelray.game.math.Vec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import sibarum.kronometer.Dur;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** game-math's records are parts as they are. */
class PlacementPartTest {

    record Placed(Motor at) { }

    @Test
    @DisplayName("a placement is a column for each of its numbers, and is saved to the last bit")
    void aMotorIsAPart() {
        Rules rules = Rules.builder().part("placed", Placed.class)
                .system(Rules.with(Placed.class), (rows, step) -> {
                    float[] x = rows.floats(Placed.class, "at.move.x");
                    for (int row = 0; row < rows.size(); row++) {
                        x[row] += 1;
                    }
                }).build();
        assertEquals(List.of("at.turn.s", "at.turn.yz", "at.turn.zx", "at.turn.xy", "at.move.x", "at.move.y", "at.move.z"),
                rules.type(Placed.class).fields().stream().map(PartType.Field::path).toList());
        Motor start = Motor.looking(new Vec(1, 2, 3), new Vec(-4, 0, 9), Vec.Y);
        World world = World.create(rules);
        EntityId id = world.spawn(new Placed(start));
        world.step(Dur.ms(20));
        Placed moved = new Placed(new Motor(start.turn(), start.move().plus(Vec.X)));
        assertEquals(moved, world.get(id, Placed.class).orElseThrow());
        assertEquals(moved, World.restore(rules, world.save()).get(id, Placed.class).orElseThrow());
    }
}
