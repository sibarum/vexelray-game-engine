package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * Relief from the source's own traps, taken as a height: the surface is lit as if it leaned with their slope at that very
 * point. Only its light changes, not its shape. Meant for a cut face, whose traps are the inside of the solid.
 *
 * @param trapA how high it stands for each unit of the first trap, in the object's units; below 0 it is sunk
 * @param trapB for each unit of the second
 * @param most  the steepest it leans, however steep the traps are: 1 is 45 degrees. A gentle slope is hardly changed by
 *              it. Above 0
 * @param grain the finest detail wanted, in the object's units: where a pixel is wider the relief fades out, so it does
 *              not shimmer from far off. Above 0
 */
@Style
public record ReliefStyle(float trapA, float trapB, float most, float grain) {

    public ReliefStyle {
        if (!(most > 0) || !(grain > 0)) {
            throw new IllegalArgumentException("relief leans and has a grain, not " + most + " and " + grain);
        }
    }
}
