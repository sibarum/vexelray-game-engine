package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Look;

import java.util.List;
import java.util.Objects;

/**
 * What every object in a world shares: its sky, its lights, which add up, and its composites, which run in order on the way
 * to the eye.
 *
 * @param sky        what a ray that meets nothing sees and surfaces mirror; null is black, and lights nothing
 * @param lights     none leaves only what surfaces emit
 * @param composites none leaves the colour as it was lit, linear and unbounded
 * @param mirrors    how much of the world itself surfaces mirror, besides the sky
 */
public record Environment(Look.Use sky, List<Look.Use> lights, List<Look.Use> composites, Mirrors mirrors) {

    public Environment {
        Objects.requireNonNull(mirrors, "mirrors");
        lights = List.copyOf(lights);
        composites = List.copyOf(composites);
    }

    /** One with no sky. */
    public Environment(List<Look.Use> lights, List<Look.Use> composites) {
        this(null, lights, composites);
    }

    /** One whose mirrors see only the sky. */
    public Environment(Look.Use sky, List<Look.Use> lights, List<Look.Use> composites) {
        this(sky, lights, composites, Mirrors.NONE);
    }

    /** This one, its surfaces mirroring the world as {@code mirrors} says. */
    public Environment seenBy(Mirrors mirrors) {
        return new Environment(sky, lights, composites, mirrors);
    }
}
