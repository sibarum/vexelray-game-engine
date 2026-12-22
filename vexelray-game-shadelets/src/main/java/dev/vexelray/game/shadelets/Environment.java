package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Look;

import java.util.List;

/**
 * What every object in a world shares: its lights, which add up, and its composites, which run in order on the way to
 * the eye.
 *
 * @param lights     none leaves only what surfaces emit
 * @param composites none leaves the colour as it was lit, linear and unbounded
 */
public record Environment(List<Look.Use> lights, List<Look.Use> composites) {

    public Environment {
        lights = List.copyOf(lights);
        composites = List.copyOf(composites);
    }
}
