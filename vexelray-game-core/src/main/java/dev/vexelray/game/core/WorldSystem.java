package dev.vexelray.game.core;

/**
 * A behaviour over many entities at once: every one that holds certain parts, as columns, in a loop with no call per
 * entity. Declared to {@link Rules.Builder#system}.
 *
 * <p>It is called once a step for each table that has the parts and is not empty, tables being ordered by which parts
 * they have. <b>What it does may not depend on the order of the rows</b>, which follows what came and went: a sum of
 * floats over rows does, and so does which entity it spawns first.
 */
@FunctionalInterface
public interface WorldSystem {

    /** Runs over one table. Neither argument, nor an array taken from {@code rows}, may be kept past the call. */
    void run(Rows rows, Step step);
}
