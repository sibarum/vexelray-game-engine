/**
 * The world as data, the step, and the clock that drives it. {@link dev.vexelray.game.core.World} holds entities as
 * data, made and destroyed while it runs, dispatches their events inside its step, and publishes each finished step as
 * a {@link dev.vexelray.game.core.Snapshot}; {@link dev.vexelray.game.core.WorldSteps} steps it from a fixed kronometer
 * rate. Nothing here touches a device, a window, the framework or the runtime, so a world is stepped and judged in a
 * plain test. See docs/architecture.md, "The world and its lanes" and "The runtime underneath".
 */
package dev.vexelray.game.core;
