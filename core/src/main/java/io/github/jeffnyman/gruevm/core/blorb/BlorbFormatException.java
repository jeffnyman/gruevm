package io.github.jeffnyman.gruevm.core.blorb;

import java.io.IOException;

/**
 * Bytes that aren't a Blorb file: not an IFRS form, with no resource index
 * first, or with a chunk or index entry outside the file.
 */
public final class BlorbFormatException extends IOException {
    private static final long serialVersionUID = 1L;

    /** An exception that says what's wrong with the file. */
    public BlorbFormatException(String message) {
        super(message);
    }
}
