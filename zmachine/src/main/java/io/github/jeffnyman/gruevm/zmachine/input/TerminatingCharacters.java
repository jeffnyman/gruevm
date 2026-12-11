package io.github.jeffnyman.gruevm.zmachine.input;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * The keys that end a command being read.
 *
 * <p>[zm 10.5.2] Commands are normally terminated by a newline.
 * [zm 10.5.2.1] In Version 5 and later a game may add to that with a
 * terminating characters table, whose byte address is in the header word at
 * $2E: a zero-terminated list of input codes, each of which also finishes the
 * command. Only function keys are permitted, and 255 means any function key.
 */
public final class TerminatingCharacters {
    /** [zm 10.5.2] Only a newline ends a command, which is all there is before Version 5. */
    public static final TerminatingCharacters NEWLINE_ONLY = new TerminatingCharacters(Set.of(), false);

    private final Set<Integer> codes;
    private final boolean anyFunctionKey;

    private TerminatingCharacters(Set<Integer> codes, boolean anyFunctionKey) {
        this.codes = Set.copyOf(codes);
        this.anyFunctionKey = anyFunctionKey;
    }

    /**
     * Reads the story's terminating characters table, if its version has one
     * and it names one.
     *
     * <p>[zm 10.5.2.1] Entries that aren't function keys aren't permitted, and
     * are skipped rather than honored, since a game that listed a letter can't
     * have meant to stop input on it. Frotz reads the table the same way.
     */
    public static TerminatingCharacters read(ZMemory memory, StoryHeader header) {
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(header, "header");
        if (header.version() < 5 || header.terminatingCharactersTableAddress() == 0) {
            return NEWLINE_ONLY;
        }

        var codes = new HashSet<Integer>();
        boolean anyFunctionKey = false;
        for (int address = header.terminatingCharactersTableAddress(); address < memory.length(); address++) {
            int code = memory.readByte(address);
            if (code == 0) {
                break;
            }
            if (code == Zscii.ANY_FUNCTION_KEY) {
                anyFunctionKey = true;
            } else if (Zscii.isFunctionKey(code)) {
                codes.add(code);
            }
        }
        return new TerminatingCharacters(codes, anyFunctionKey);
    }

    /** The function keys the table names, not counting 255. */
    public Set<Integer> codes() {
        return codes;
    }

    /** [zm 10.5.2.1] Whether the table contains 255, so that any function key ends a command. */
    public boolean anyFunctionKey() {
        return anyFunctionKey;
    }

    /** Whether a key ends the command: a newline always, and a function key the table allows. */
    public boolean isTerminator(int zscii) {
        return zscii == Zscii.NEWLINE
                || (Zscii.isFunctionKey(zscii) && (anyFunctionKey || codes.contains(zscii)));
    }
}
