package io.github.jeffnyman.gruevm.zmachine.screen;

import io.github.jeffnyman.gruevm.zmachine.input.LineInput;

/**
 * [zm 8] The screen as the game sees it, whichever model the version uses:
 * {@link ScreenModel} for Versions 1 to 5, 7, and 8, and
 * {@link WindowedScreenModel} for Version 6. The output streams and the
 * interpreter print through this, and use the model itself only for what one
 * version has and the other doesn't.
 */
public interface Display {
    /** The frontend's screen. */
    Screen screen();

    /** [zm 8.4] The height in lines. */
    int height();

    /** [zm 8.1.1] A character's width in units. */
    int fontWidth();

    /** The window text goes to. */
    int currentWindow();

    /** [zm 7.1.1.1] Whether text printed now belongs in a transcript. */
    boolean echoesToTranscript();

    /** [zm op:print_table] The column a table starts in. */
    int tableColumn();

    /** Prints a ZSCII code. */
    void print(int zscii);

    /** [zm op:print_unicode] Prints a Unicode character, or a question mark if the screen can't. */
    void printUnicode(char character);

    /** [zm op:check_unicode] Whether the screen can show {@code character}. */
    boolean canPrint(char character);

    /** [zm op:print_table] Moves to the next row of a table, which starts at {@code startColumn}. */
    void nextTableRow(int startColumn);

    /** [zm op:set_text_style] Changes the style, where 0 is roman and the other bits add to it. */
    void setTextStyle(int style);

    /** [zm op:buffer_mode] Turns buffering on or off. */
    void setBuffering(boolean enabled);

    /** The screen as at the start of a game. */
    void reset();

    /**
     * The game is about to wait for input.
     *
     * @param suppressPaging whether the input comes from a file of commands,
     *     with nobody to page for
     */
    void prepareForInput(boolean suppressPaging);

    /**
     * Input has ended. {@code typed} is the line the player typed, which the
     * frontend has already shown, or null when it came from a file and was
     * printed by the interpreter, or for a single key.
     */
    void inputEnded(LineInput typed);

    /** Shows whatever is waiting to be shown. */
    void flush();

    /** [zm op:quit] The game is over: everything is shown. */
    void finish();
}
