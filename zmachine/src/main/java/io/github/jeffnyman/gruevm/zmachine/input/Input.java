package io.github.jeffnyman.gruevm.zmachine.input;

/**
 * Where the player's keypresses come from: input stream 0, the keyboard, in
 * the standard's terms.
 *
 * <p>[zm 10.2] Keypresses are drawn from the current input stream, of which
 * there are two: the keyboard and a file of commands. The file is the
 * interpreter's to read, since [zm 10.2.1] its format is the machine's own,
 * so this interface is only the keyboard side. Whatever sits behind it
 * produces ZSCII, because [zm 10.7] the only characters that can be read are
 * the ZSCII characters defined for input.
 *
 * <p>Echoing is the frontend's job too. [zm 7.1.1.1] The text a player types
 * is shown on the screen as it's typed, which a terminal does by itself, and
 * the interpreter doesn't print it again.
 */
public interface Input {
    /** A keyboard with no keys, which ends the input at the first read. */
    Input NONE = new Input() {
        @Override
        public LineInput readLine(LineInputRequest request) {
            throw new InputEndedException();
        }

        @Override
        public int readKey(InputTimer timer) {
            throw new InputEndedException();
        }
    };

    /**
     * [zm 10.5.3] and [zm 10.6] Whether this source can time input and call
     * the interrupt routine a game asks for. The game is told through bit 7 of
     * Flags 1.
     */
    default boolean supportsTimedInput() {
        return false;
    }

    /**
     * [zm 10.3] Whether this source reports mouse clicks. The game is told
     * through bit 5 of Flags 2.
     */
    default boolean supportsMouse() {
        return false;
    }

    /**
     * [zm 10.3.2] The click behind the last click character this source
     * returned, or null when there was none.
     */
    default MouseClick lastClick() {
        return null;
    }

    /**
     * Reads a whole command, for the read opcode.
     *
     * <p>A source that honors the request's timer calls its interrupt at each
     * interval and, if the interrupt says so, stops reading, returning what was
     * typed so far with terminator 0.
     *
     * @throws InputEndedException if there's no more input
     */
    LineInput readLine(LineInputRequest request);

    /**
     * Reads a single keypress, for the read_char opcode, as a ZSCII code
     * defined for input, or 0 if the timer's interrupt ended the wait.
     *
     * @param timer the timer to run while waiting, or null for none
     * @throws InputEndedException if there's no more input
     */
    int readKey(InputTimer timer);
}
