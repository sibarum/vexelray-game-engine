package dev.vexelray.game.demo;

import dev.vexelray.framework.shell.VexelApplication;

/** Walks a person through a Menger sponge. {@code README.md} says how to run it, and how to drive it. */
public final class Walk {

    static final String APP = "vexelray-game-demo";
    static final String TITLE = "Inside a Menger sponge";
    static final int W = 1280;
    static final int H = 760;

    private Walk() {
    }

    public static void main(String[] args) {
        VexelApplication.run(new WalkAppWiring(), args);
    }
}
