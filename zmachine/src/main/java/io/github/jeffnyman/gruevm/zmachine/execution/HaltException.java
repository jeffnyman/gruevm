package io.github.jeffnyman.gruevm.zmachine.execution;

/**
 * The story did something that stops the machine: [zm 2.3.1] a division by
 * zero, a write to static memory, a return from the starting routine, or an
 * error at the fatal error level.
 */
public final class HaltException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** A halt with a message saying why. */
    public HaltException(String message) {
        super(message);
    }
}
