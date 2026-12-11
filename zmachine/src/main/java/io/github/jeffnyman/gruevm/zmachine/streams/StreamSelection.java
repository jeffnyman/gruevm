package io.github.jeffnyman.gruevm.zmachine.streams;

/** What came of selecting or deselecting an output stream. */
public enum StreamSelection {
    /** Done. */
    SELECTED,
    /** There's no stream of that number. */
    UNKNOWN,
    /** [zm 7.1.2.1.1] Stream 3 is already nested as deep as it may go. */
    TOO_DEEP,
    /** [zm 7.6.5.2] No file was available for a transcript or a record of commands. */
    UNAVAILABLE
}
