package io.github.jeffnyman.gruevm.zmachine;

import java.io.Serial;

/** A story file that can't be a Z-Machine story, with the reason why. */
public final class StoryFormatException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** A story file rejected for the reason given in {@code message}. */
    public StoryFormatException(String message) {
        super(message);
    }
}
