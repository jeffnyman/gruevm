package io.github.jeffnyman.gruevm.zmachine.instructions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.List;
import org.junit.jupiter.api.Test;

class RoutineHeaderTest {
    private static final int ROUTINE = 0x200;

    private static RoutineHeader read(int version, StoryBuilder builder) {
        return RoutineHeader.read(new ZMemory(builder.build()), version, ROUTINE);
    }

    @Test
    void readsInitialValuesThroughVersion4() {
        var routine = read(3, StoryBuilder.version(3).set(ROUTINE, 2).word(ROUTINE + 1, 0x1234).word(ROUTINE + 3, 7));

        assertEquals(List.of(0x1234, 7), routine.initialLocals());
        assertEquals(2, routine.localCount());
        assertEquals(ROUTINE + 5, routine.codeAddress());
    }

    @Test
    void startsLocalsAtZeroFromVersion5() {
        var routine = read(5, StoryBuilder.version(5).set(ROUTINE, 2).word(ROUTINE + 1, 0x1234));

        assertEquals(List.of(0, 0), routine.initialLocals());
        assertEquals(ROUTINE + 1, routine.codeAddress());
    }

    @Test
    void refusesMoreThanFifteenLocals() {
        var thrown = assertThrows(StoryFormatException.class, () -> read(3, StoryBuilder.version(3).set(ROUTINE, 16)));

        assertEquals("The routine at 0200 claims 16 locals, and a routine can have at most 15.", thrown.getMessage());
    }
}
