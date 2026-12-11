package io.github.jeffnyman.gruevm.zmachine.screen;

/** What a frontend screen can show, which [zm 11] the header tells the game. */
public enum ScreenCapability {
    /** [zm 8.2] A Version 3 status line. */
    STATUS_LINE,
    /** [zm 8.6.1.2] An upper window. */
    UPPER_WINDOW,
    /** [zm 8.3] Colors. */
    COLORS,
    /** [zm 8.7.1.1] Bold. */
    BOLD,
    /** Italic. */
    ITALIC,
    /** A fixed-pitch font. */
    FIXED_PITCH,
    /** [zm 16] The character graphics font. */
    CHARACTER_GRAPHICS_FONT,
    /** [zm 11.1.4] A proportional default font. */
    PROPORTIONAL_FONT,
    /**
     * The screen is a grid of fixed width, which the model must wrap words to
     * and page by.
     */
    FIXED_GRID
}
