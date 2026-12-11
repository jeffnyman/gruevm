package io.github.jeffnyman.gruevm.zmachine.saves;

import java.io.IOException;

/**
 * A saved game that can't be restored: not a Quetzal file, saved from another
 * story, or missing or mangled in one of its chunks.
 */
public final class SavedGameException extends IOException {
    private static final long serialVersionUID = 1L;

    /** An exception that says what's wrong with the saved game. */
    public SavedGameException(String message) {
        super(message);
    }
}
