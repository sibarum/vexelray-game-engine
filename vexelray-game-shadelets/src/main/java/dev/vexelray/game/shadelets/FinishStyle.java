package dev.vexelray.game.shadelets;

import dev.vexelray.canvas.shadelet.Style;

/**
 * How a surface is finished, whatever its colour: for over a material that says only that.
 *
 * @param ior what a surface without metal bends light by, which is how much of it reflects straight on: 1.5, most things,
 *            4 percent; water 1.33, 2 percent; sapphire 1.77, 8; diamond 2.42, 17. A metal reflects its albedo instead
 */
@Style
public record FinishStyle(float roughness, float metallic, float ior) {
}
