package io.github.jeffnyman.gruevm.zmachine.input;

/**
 * The input ran out while the game was still waiting for some: a script or a
 * pipe was shorter than the play. A caller driving a game from a script
 * catches this to learn the script is done, rather than having a command
 * invented.
 */
public final class InputEndedException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** The input has ended. */
    public InputEndedException() {
        super("The input has ended.");
    }
}
