package io.github.jeffnyman.gruevm.zmachine.instructions;

import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.List;

/**
 * The few bytes at the start of a routine, before its first instruction.
 *
 * <p>[zm 5.2] A routine begins with a byte giving how many local variables it
 * has, 0 to 15. [zm 5.2.1] In Versions 1 to 4 that many words of initial values
 * follow; from Version 5 the locals start at zero and there's nothing more.
 * [zm 5.3] Execution begins at the byte after that, and there's no end marker: a
 * routine ends when it returns.
 *
 * @param address where the routine begins
 * @param initialLocals the initial value of each local, one per local the
 *     routine has
 * @param codeAddress where the first instruction begins
 */
public record RoutineHeader(int address, List<Integer> initialLocals, int codeAddress) {
    /** [zm 5.2] The most locals a routine can have. */
    public static final int MAX_LOCALS = 15;

    /** Keeps the list of initial values from changing. */
    public RoutineHeader {
        initialLocals = List.copyOf(initialLocals);
    }

    /** How many local variables the routine has. */
    public int localCount() {
        return initialLocals.size();
    }

    /**
     * Reads the header of the routine at {@code address}.
     *
     * @throws StoryFormatException if the local count is more than 15, which
     *     usually means the address isn't a routine at all
     */
    public static RoutineHeader read(ZMemory memory, int version, int address) {
        int count = memory.readByte(address);
        if (count > MAX_LOCALS) {
            throw new StoryFormatException("The routine at %04X claims %d locals, and a routine can have at most %d."
                    .formatted(address, count, MAX_LOCALS));
        }

        Integer[] initial = new Integer[count];
        int at = address + 1;
        for (int i = 0; i < count; i++) {
            if (version <= 4) {
                initial[i] = memory.readWord(at);
                at += 2;
            } else {
                initial[i] = 0;
            }
        }
        return new RoutineHeader(address, List.of(initial), at);
    }
}
