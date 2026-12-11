package io.github.jeffnyman.gruevm.accept;

/** How an acceptance run came to an end. */
public enum AcceptanceEnding {
    /** The game quit. */
    QUIT,

    /** The script ran out while the game wanted more. */
    SCRIPT_ENDED,

    /** The game reached something the interpreter can't do yet. */
    NOT_SUPPORTED,

    /** The game or the interpreter failed. */
    FAILED,
}
