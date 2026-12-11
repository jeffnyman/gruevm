package io.github.jeffnyman.gruevm.core.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

class GlulxRandomTest {
    @Test
    void reproducesRezrovsRecording() {
        var recording = RecordedSequence.load("glulx-random.txt");
        GlulxRandom random = null;
        int checked = 0;

        for (var step : recording.steps()) {
            switch (step.operation()) {
                case "new" -> random = new GlulxRandom(step.argument(0));
                case "seed" -> random.seed(step.argument(0));
                case "seedrandomly" -> random.seedRandomly();
                case "next" -> {
                    assertNotNull(random, step::toString);
                    assertEquals(step.argument(0), random.next(), step::toString);
                    checked++;
                }
                case "range" -> {
                    assertNotNull(random, step::toString);
                    assertEquals(step.argument(1), random.inRange(step.argument(0)), step::toString);
                    checked++;
                }
                default -> fail("unknown operation at " + step);
            }
        }

        assertTrue(checked > 400, "the recording should hold a substantial number of values");
    }

    @Test
    void aPositiveRangeGivesZeroToRangeLessOne() {
        var random = new GlulxRandom();
        for (int i = 0; i < 10_000; i++) {
            int value = random.inRange(6);
            assertTrue(value >= 0 && value < 6, () -> "out of range: " + value);
        }
    }

    @Test
    void aNegativeRangeGivesRangePlusOneToZero() {
        var random = new GlulxRandom();
        for (int i = 0; i < 10_000; i++) {
            int value = random.inRange(-6);
            assertTrue(value > -6 && value <= 0, () -> "out of range: " + value);
        }
    }

    @Test
    void sameSessionSeedGivesTheSameSequence() {
        var first = new GlulxRandom(1234);
        var second = new GlulxRandom(1234);
        for (int i = 0; i < 100; i++) {
            assertEquals(first.next(), second.next());
        }
    }
}
