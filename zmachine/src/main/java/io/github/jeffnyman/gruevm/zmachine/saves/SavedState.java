package io.github.jeffnyman.gruevm.zmachine.saves;

import java.util.List;
import java.util.Objects;

/**
 * [zm 6.1] The state of play, captured: dynamic memory, the stack, the program
 * counter, and the routine call state with every routine's locals.
 *
 * <p>The editor's note on [zm 6.1] says why there are four things and not one:
 * only dynamic memory is inside the memory map, and the other three live in the
 * interpreter, so saving isn't dumping memory. This is what {@link Quetzal}
 * writes to a file and what the undo cache keeps in memory, and it's a plain
 * copy so that a restored state can't be disturbed by the game that goes on
 * running.
 *
 * @param dynamicMemory the whole of dynamic memory, header included, as it was
 * @param programCounter where execution resumes; for a saved game, the store or
 *     branch data of the save instruction, as [quetzal 5.8] has it
 * @param frames the call chain, oldest first
 * @param stack the whole value stack, oldest word first
 */
public record SavedState(byte[] dynamicMemory, int programCounter, List<SavedFrame> frames, int[] stack) {
    /** A state, holding its own copies of what it's given. */
    public SavedState {
        dynamicMemory = Objects.requireNonNull(dynamicMemory, "dynamicMemory").clone();
        frames = List.copyOf(frames);
        stack = Objects.requireNonNull(stack, "stack").clone();
    }

    /** This state resuming at {@code address} instead. */
    public SavedState withProgramCounter(int address) {
        return new SavedState(dynamicMemory, address, frames, stack);
    }

    /** This state with {@code memory} as its dynamic memory. */
    SavedState withDynamicMemory(byte[] memory) {
        return new SavedState(memory, programCounter, frames, stack);
    }

    @Override
    public byte[] dynamicMemory() {
        return dynamicMemory.clone();
    }

    @Override
    public int[] stack() {
        return stack.clone();
    }
}
