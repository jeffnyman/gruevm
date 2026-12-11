package io.github.jeffnyman.gruevm.core.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

class ZMachineRandomTest {
    @Test
    void reproducesRezrovsRecording() {
        var recording = RecordedSequence.load("zmachine-random.txt");
        ZMachineRandom random = null;
        int checked = 0;

        for (var step : recording.steps()) {
            switch (step.operation()) {
                case "new" -> random = new ZMachineRandom(step.signedArgument(0));
                case "seed" -> random.seed(step.signedArgument(0));
                case "reseed" -> random.reseed(step.signedArgument(0));
                case "seedrandomly" -> random.seedRandomly();
                case "next" -> {
                    assertNotNull(random, step::toString);
                    assertEquals(step.signedArgument(1), random.next(step.signedArgument(0)), step::toString);
                    checked++;
                }
                default -> fail("unknown operation at " + step);
            }
        }

        assertTrue(checked > 500, "the recording should hold a substantial number of values");
    }

    @Test
    void startsInTheRandomState() {
        assertFalse(new ZMachineRandom().isPredictable());
        assertFalse(new ZMachineRandom(20).isPredictable());
    }

    @Test
    void seedingEntersThePredictableStateAndSeedingRandomlyLeavesIt() {
        var random = new ZMachineRandom(20);

        random.seed(5);
        assertTrue(random.isPredictable());

        random.seedRandomly();
        assertFalse(random.isPredictable());

        random.seed(5000);
        assertTrue(random.isPredictable());

        random.reseed(7);
        assertFalse(random.isPredictable());
    }

    @Test
    void anUnseededGeneratorStaysInRange() {
        var random = new ZMachineRandom();
        for (int i = 0; i < 10_000; i++) {
            int value = random.next(6);
            assertTrue(value >= 1 && value <= 6, () -> "out of range: " + value);
        }
    }

    @Test
    void sameSessionSeedRollsTheSameDice() {
        var first = new ZMachineRandom(1234);
        var second = new ZMachineRandom(1234);
        for (int i = 0; i < 100; i++) {
            assertEquals(first.next(32767), second.next(32767));
        }
    }

    @Test
    void refusesAnEmptyRange() {
        var random = new ZMachineRandom(1);
        assertThrows(IllegalArgumentException.class, () -> random.next(0));
        assertThrows(IllegalArgumentException.class, () -> random.next(-3));
    }
}
