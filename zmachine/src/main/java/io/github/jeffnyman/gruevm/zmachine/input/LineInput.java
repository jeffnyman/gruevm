package io.github.jeffnyman.gruevm.zmachine.input;

import java.util.List;
import java.util.Objects;

/**
 * A command as an input source hands it back.
 *
 * @param text the characters typed, as ZSCII, without the terminator. Case is
 *     as typed; [zm op:read] lowering it is the interpreter's job.
 * @param terminator [zm op:read] the key that ended the command: 13 for a
 *     carriage return however the keyboard produced it, a function key from
 *     the terminating characters table, or 0 when the timer's interrupt
 *     stopped the read
 */
public record LineInput(List<Integer> text, int terminator) {
    public LineInput {
        text = List.copyOf(Objects.requireNonNull(text, "text"));
    }
}
