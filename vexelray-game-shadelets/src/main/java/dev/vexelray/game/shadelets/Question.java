package dev.vexelray.game.shadelets;

/**
 * What a surface asks of the world around it. Whoever lights it asks in line, of the answer the {@link Environment} names, or
 * is given the answer: worked out before, at other pixels than its own, and kept in a picture.
 */
public enum Question {

    /** How much of each light gets here: of the environment's first four, one each in a {@code vec4}. */
    SHADOW,
    /** What is left of the sky over it, as {@link WorldShadelet.Openness#left} has it. */
    SKY,
    /** What its mirror finds, in {@code .xyz}. A coat's mirror is another, and is always asked in line. */
    MIRROR
}
