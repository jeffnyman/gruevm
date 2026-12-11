package io.github.jeffnyman.gruevm.zmachine.input;

import java.util.List;
import java.util.Objects;

/**
 * What the read opcode asks of an input source.
 *
 * @param maxLength [zm op:read] the most characters the source may accept,
 *     counting the ones in {@code initial}. The interpreter cuts anything
 *     longer, but a source that knows the limit can refuse keystrokes as a
 *     real keyboard would.
 * @param initial [zm op:read] characters left over from an interrupted
 *     earlier read, which the source continues from rather than starting
 *     afresh. The game has already shown them, so the source shouldn't.
 * @param terminators [zm 10.5.2] which keys end the command
 * @param timer [zm op:read] the timer to run while waiting, or null for none
 */
public record LineInputRequest(int maxLength, List<Integer> initial, TerminatingCharacters terminators,
        InputTimer timer) {
    public LineInputRequest {
        initial = List.copyOf(Objects.requireNonNull(initial, "initial"));
        Objects.requireNonNull(terminators, "terminators");
    }

    /** The same request, continuing from {@code text}. */
    public LineInputRequest withInitial(List<Integer> text) {
        return new LineInputRequest(maxLength, text, terminators, timer);
    }
}
