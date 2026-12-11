package io.github.jeffnyman.gruevm.zmachine.execution;

/** Why a run of the interpreter came back. */
public enum StopReason {
    /** [zm op:quit] The game ended. */
    QUIT,
    /** The instruction count ran out with the game still going. */
    LIMIT
}
