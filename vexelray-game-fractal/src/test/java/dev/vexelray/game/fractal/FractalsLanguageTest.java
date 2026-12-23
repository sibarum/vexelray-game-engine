package dev.vexelray.game.fractal;

import dev.supirvast.lang.testing.LangTests;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The tests in {@code fractals.svl}, and the one number it and a style both say. */
class FractalsLanguageTest {

    @TestFactory
    Stream<DynamicTest> theFile() {
        return LangTests.of(Fractals.CODE);
    }

    @Test
    void anOrbitHasRoomForEveryIterationAStyleAllows() {
        assertEquals(MandelbulbStyle.MOST, Fractals.CODE.program().constant("MOST"));
    }
}
