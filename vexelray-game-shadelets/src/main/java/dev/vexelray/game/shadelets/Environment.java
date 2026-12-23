package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Look;

import java.util.List;

/**
 * What every object in a world shares: its sky, its lights, which add up, its composites, which run in order on the way to the eye,
 * and who answers what its surfaces ask of the world ({@link WorldShadelet.Shadow}, {@link WorldShadelet.Openness},
 * {@link WorldShadelet.Mirror}). Where nobody is named, a light goes through everything, a surface finds the whole sky, and a mirror
 * the sky alone. All of it is in the world's tables, so it is changed without another shader.
 *
 * @param sky        what a ray that meets nothing sees and surfaces mirror; null is black, and lights nothing
 * @param lights     none leaves only what surfaces emit
 * @param composites those of the air, and then those of the display ({@link WorldShadelet.Where}); none leaves the colour as it
 *                   was lit, linear and unbounded
 * @param answers    what is asked by the surfaces an eye sees
 * @param mirror     what their mirrors ask, or null
 * @param mirrored   what is asked by the surfaces seen in those mirrors, which seldom need answers as good; null for the same
 */
public record Environment(Look.Use sky, List<Look.Use> lights, List<Look.Use> composites, Answers answers, Look.Use mirror,
                          Answers mirrored) {

    /** Who says how much of a light gets to a surface and how much of the sky is left over it; null for nobody. */
    public record Answers(Look.Use shadow, Look.Use openness) {

        /** Nothing stands in any light's way. */
        public static final Answers NONE = new Answers(null, null);
    }

    public Environment {
        answers = answers == null ? Answers.NONE : answers;
        mirrored = mirrored == null ? answers : mirrored;
        lights = List.copyOf(lights);
        composites = List.copyOf(composites);
    }

    /** One with no sky. */
    public Environment(List<Look.Use> lights, List<Look.Use> composites) {
        this(null, lights, composites);
    }

    /** One whose surfaces ask nothing. */
    public Environment(Look.Use sky, List<Look.Use> lights, List<Look.Use> composites) {
        this(sky, lights, composites, null, null, null);
    }

    /** This one with a shadow and an openness, either of them null for none, wherever a surface is seen. */
    public Environment shaded(Look.Use shadow, Look.Use openness) {
        return new Environment(sky, lights, composites, new Answers(shadow, openness), mirror, null);
    }

    /** This one, its surfaces mirroring what {@code mirror} finds. */
    public Environment mirroring(Look.Use mirror) {
        return new Environment(sky, lights, composites, answers, mirror, mirrored);
    }

    /**
     * This one, what is seen in its mirrors mirroring only the sky and asking these: cheaper ones, as a rule, since a pixel of a
     * mirror pays for both. Said after {@link #shaded}, which is of them all.
     */
    public Environment mirroring(Look.Use mirror, Look.Use shadow, Look.Use openness) {
        return new Environment(sky, lights, composites, answers, mirror, new Answers(shadow, openness));
    }
}
