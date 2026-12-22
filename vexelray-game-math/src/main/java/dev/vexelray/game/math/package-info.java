/**
 * Transforms, in the geometric algebra of space: a turn is a {@link dev.vexelray.game.math.Rotor}, a placement a
 * {@link dev.vexelray.game.math.Motor}, and what each does as an amount, to be scaled and blended, is a
 * {@link dev.vexelray.game.math.Bivec} and a {@link dev.vexelray.game.math.Screw}. No Euler angles, and no matrices.
 *
 * <p>All are records of floats, so they are parts, or fields of parts, as they are. They are worked out in doubles.
 *
 * <p>A turn is said by the plane it is in and which way round, from one direction towards another, and never by an axis,
 * so nothing here depends on which hand the axes are drawn for. The engine's own: x is right, y up, z forward. See
 * docs/architecture.md, "Transforms".
 */
package dev.vexelray.game.math;
