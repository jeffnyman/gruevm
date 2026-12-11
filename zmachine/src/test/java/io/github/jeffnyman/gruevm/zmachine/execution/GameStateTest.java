package io.github.jeffnyman.gruevm.zmachine.execution;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.instructions.Instruction;
import org.junit.jupiter.api.Test;

class GameStateTest {
    private static final int ROUTINE = 0x600; // packed $300 in Version 3

    private static GameState state(StoryBuilder story) {
        var memory = new ZMemory(story.build());
        return new GameState(memory, new StoryHeader(memory));
    }

    // A routine with two locals, $1111 and $2222.
    private static GameState withRoutine() {
        return state(TestStory.story(3).set(ROUTINE, 2).word(ROUTINE + 1, 0x1111).word(ROUTINE + 3, 0x2222));
    }

    @Test
    void startsAtTheInitialProgramCounterWithNoLocals() {
        var state = state(TestStory.story(3));

        assertEquals(TestStory.CODE, state.programCounter());
        assertEquals(1, state.frameNumber());
        var thrown = assertThrows(HaltException.class, () -> state.readVariable(1));
        assertEquals("Local variable 1 does not exist; the current routine has 0.", thrown.getMessage());
    }

    @Test
    void startsInsideTheMainRoutineInVersion6() {
        // [zm 5.4] The packed address $180 is the routine at $600 in a story
        // with no routine offset; it has one local and its code at $601.
        var state = state(TestStory.story(6).word(0x06, 0x180).set(ROUTINE, 1));

        assertEquals(ROUTINE + 1, state.programCounter());
        assertEquals(1, state.frameNumber());
        assertEquals(0, state.readVariable(1));
        var thrown = assertThrows(HaltException.class, () -> state.returnValue(0));
        assertEquals("The game's starting routine cannot return.", thrown.getMessage());
    }

    @Test
    void readsAndWritesGlobalsInTheTable() {
        var state = state(TestStory.story(3));

        state.writeVariable(0x11, 0x1234);

        assertEquals(0x1234, state.memory().readWord(TestStory.GLOBALS + 2));
        assertEquals(0x1234, state.readVariable(0x11));
    }

    @Test
    void callsWithArgumentsOverwritingTheInitialValues() {
        var state = withRoutine();

        state.callRoutine(ROUTINE / 2, new int[] {0x0005}, 0x10, 0x510);

        assertEquals(ROUTINE + 5, state.programCounter());
        assertEquals(2, state.frameNumber());
        assertEquals(5, state.readVariable(1));
        assertEquals(0x2222, state.readVariable(2));
        assertEquals(1, state.currentFrame().argumentCount());
    }

    @Test
    void returnsToTheCallerAndStoresTheResult() {
        var state = withRoutine();
        state.push(0x0A);
        state.callRoutine(ROUTINE / 2, new int[0], 0, 0x510);
        state.push(0x0B);

        state.returnValue(0x99);

        // The routine's own stack is gone, and the result is pushed onto the
        // caller's.
        assertEquals(0x510, state.programCounter());
        assertArrayEquals(new int[] {0x0A, 0x99}, state.stack());
    }

    @Test
    void givesEachRoutineAnEmptyStack() {
        var state = withRoutine();
        state.push(1);

        state.callRoutine(ROUTINE / 2, new int[0], Instruction.NONE, 0x510);

        assertFalse(state.hasStackValue());
        var thrown = assertThrows(HaltException.class, state::pop);
        assertEquals("The stack is empty for the current routine.", thrown.getMessage());
    }

    @Test
    void callingAddressZeroStoresFalseAndCarriesOn() {
        var state = state(TestStory.story(3));
        state.writeVariable(0x10, 9);

        state.callRoutine(0, new int[] {1, 2}, 0x10, 0x510);

        assertEquals(0, state.readVariable(0x10));
        assertEquals(0x510, state.programCounter());
        assertEquals(1, state.frameNumber());
    }

    @Test
    void replacesTheTopOfTheStackInPlace() {
        var state = state(TestStory.story(3));
        state.push(1);
        state.push(2);

        state.writeVariableInPlace(0, 7);

        assertEquals(7, state.readVariableInPlace(0));
        assertArrayEquals(new int[] {1, 7}, state.stack());
    }

    @Test
    void refusesAFrameThatIsNotThere() {
        var state = state(TestStory.story(3));

        var thrown = assertThrows(HaltException.class, () -> state.throwTo(3, 0));

        assertEquals("There is no stack frame 3 to throw to; the chain is 1 deep.", thrown.getMessage());
    }

    @Test
    void restartsWithTheOriginalMemoryButKeepsFlags2() {
        var state = withRoutine();
        state.writeVariable(0x10, 0x1234);
        state.writeWord(0x10, 0x0003); // the transcript and fixed-pitch bits
        state.callRoutine(ROUTINE / 2, new int[0], Instruction.NONE, 0x510);
        state.push(5);

        state.restart();

        assertEquals(0, state.readVariable(0x10));
        assertEquals(0x0003, state.memory().readWord(0x10));
        assertEquals(1, state.frameNumber());
        assertEquals(0, state.stack().length);
        assertEquals(TestStory.CODE, state.programCounter());
    }

    @Test
    void snapshotsAndRestoresTheWholeStateOfPlayButFlags2() {
        var state = withRoutine();
        state.push(7);
        state.callRoutine(ROUTINE / 2, new int[] {0x4444}, 0x10, 0x510);
        state.push(9);
        state.setProgramCounter(0x520);
        var saved = state.snapshot();

        // The game goes on and changes everything.
        state.writeVariable(1, 0x5555);
        state.push(10);
        state.writeVariable(0x11, 0x6666);
        state.returnValue(3);
        state.setProgramCounter(0x530);
        state.writeWord(0x10, 0x0001); // the transcript bit, the player's

        state.restore(saved);

        assertEquals(0x520, state.programCounter());
        assertEquals(2, state.frameNumber());
        assertEquals(0x4444, state.readVariable(1));
        assertEquals(0x2222, state.readVariable(2));
        assertArrayEquals(new int[] {7, 9}, state.stack());
        assertEquals(1, state.stackDepth());
        assertEquals(0, state.readVariable(0x11));
        assertEquals(0x0001, state.memory().readWord(0x10));
        assertEquals(1, state.currentFrame().argumentCount());

        // And the routine returns where it was always going to.
        state.returnValue(4);
        assertEquals(0x510, state.programCounter());
        assertEquals(4, state.readVariable(0x10));
    }

    @Test
    void keepsASnapshotApartFromTheGameThatGoesOn() {
        var state = withRoutine();
        state.callRoutine(ROUTINE / 2, new int[0], Instruction.NONE, 0x510);
        var saved = state.snapshot();

        state.writeVariable(1, 0x5555);
        state.writeVariable(0x10, 0x6666);
        state.restore(saved);
        state.writeVariable(1, 0x7777);
        state.restore(saved);

        assertEquals(0x1111, state.readVariable(1));
        assertEquals(0, state.readVariable(0x10));
    }

    @Test
    void refusesAStateFromAStoryOfAnotherSize() {
        var state = withRoutine();
        var other = state(TestStory.story(3).memoryMap(0x400, 0x500)).snapshot();

        var thrown = assertThrows(IllegalArgumentException.class, () -> state.restore(other));
        assertEquals("The saved game has 1024 bytes of dynamic memory, but this story has 1280.", thrown.getMessage());
    }
}
