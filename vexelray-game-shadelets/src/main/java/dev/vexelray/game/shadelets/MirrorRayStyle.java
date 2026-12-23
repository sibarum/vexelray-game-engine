package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * Mirrors by rays: from every surface smooth enough to show it, one is marched to what is there. What it meets is lit by the
 * world's lights and sky, and mirrors only the sky in its turn.
 *
 * @param steps the most steps a ray takes, a whole number
 * @param reach how far it goes, in the world's units; the sky is beyond
 * @param trust the least share of an estimated distance it moves by, as {@link ShadowRayStyle}'s
 */
@Style
public record MirrorRayStyle(float steps, float reach, float trust) {

    public MirrorRayStyle {
        ShadowRayStyle.checked(steps, reach, trust);
    }
}
