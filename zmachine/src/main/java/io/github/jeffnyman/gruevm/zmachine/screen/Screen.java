package io.github.jeffnyman.gruevm.zmachine.screen;

import java.util.Set;

/**
 * A frontend's screen, as the screen model sees it.
 *
 * <p>The model does the Z-Machine's part, buffering words, keeping the upper
 * window as a grid, composing the status line, and hands the frontend only
 * what it has to show. A frontend that is a stream of text implements this
 * as much as one that is a terminal or a window.
 */
public interface Screen {
    /** [zm 8.4] The width in characters. */
    int width();

    /** [zm 8.4] The height in lines, where 255 means infinite. */
    int height();

    /**
     * [zm 8.8.1] A character's width in units, which a Version 6 game lays
     * out by. A terminal's units are its cells.
     */
    default int fontWidth() {
        return 1;
    }

    /** [zm 8.8.1] A character's height in units. */
    default int fontHeight() {
        return 1;
    }

    /** What the screen can show. */
    Set<ScreenCapability> capabilities();

    /** The text color when the game hasn't chosen one. */
    ScreenColor defaultForeground();

    /** The background color when the game hasn't chosen one. */
    ScreenColor defaultBackground();

    /** Whether the screen can show {@code character}. */
    boolean canPrint(char character);

    /** Shows text in the lower window, all in one set of attributes. */
    void print(String text, TextAttributes attributes);

    /** Ends a line the game ended. */
    void newLine();

    /** Ends a line the width ended, which a frontend that lays text out again may forget. */
    default void wrapLine() {
        newLine();
    }

    /** A space swallowed at the right edge of a grid, rather than wrapped. */
    default void swallowedSpace(TextAttributes attributes) {}

    /** [zm 8.7.3.2] Clears the lower window. */
    void eraseLowerWindow(ScreenColor background);

    /** [zm op:erase_line] Clears the lower window's line from the cursor on. */
    void eraseToEndOfLine(ScreenColor background);

    /** [zm 8.4.1] Waits for the player after a screenful. */
    void morePrompt();

    /** The upper window or status line has changed, or the game has paused with them showing. */
    void updateUpperWindow(ScreenModel model);

    /** [zm 8.8] Version 6's windows have changed, or the game has paused with them showing. */
    default void updateWindows(WindowedScreenModel model) {}
}
