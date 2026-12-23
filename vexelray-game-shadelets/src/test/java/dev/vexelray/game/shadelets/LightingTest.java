package dev.vexelray.game.shadelets;

import dev.supirvast.lang.testing.LangTests;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

/** The tests in {@code light.svl}: that no light is made or lost, on the CPU and the GPU. */
class LightingTest {

    @TestFactory
    Stream<DynamicTest> theFile() {
        return LangTests.of(Lighting.CODE);
    }
}
