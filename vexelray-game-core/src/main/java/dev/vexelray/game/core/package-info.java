/**
 * The world as data, the step, and the clock that drives it. {@link dev.vexelray.game.core.World} holds entities made of
 * parts, plain records that its {@link dev.vexelray.game.core.Rules} declare, and keeps them as packed columns. A
 * {@link dev.vexelray.game.core.Behaviour} acts for one entity at a time and a
 * {@link dev.vexelray.game.core.WorldSystem} over a table of them. Each finished step is published as a
 * {@link dev.vexelray.game.core.Snapshot}, and a {@link dev.vexelray.game.core.Save} is a world to go on from;
 * {@link dev.vexelray.game.core.WorldSteps} steps it from a fixed kronometer rate. Nothing here touches a device, a
 * window, the framework or the runtime, so a world is stepped and judged in a plain test. See docs/architecture.md,
 * "Entities", "The world and its lanes" and "The runtime underneath".
 */
package dev.vexelray.game.core;
