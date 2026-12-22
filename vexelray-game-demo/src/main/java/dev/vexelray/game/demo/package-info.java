/**
 * The first game: a Menger sponge to walk through. See docs/architecture.md, "The first game".
 *
 * <p>{@link dev.vexelray.game.demo.WorldLane} holds the world and steps it on a thread of its own;
 * {@link dev.vexelray.game.demo.Screen} holds the window, turns the camera and draws. Everything between them is a message.
 */
package dev.vexelray.game.demo;
