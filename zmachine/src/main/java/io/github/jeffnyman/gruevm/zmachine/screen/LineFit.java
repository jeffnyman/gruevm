package io.github.jeffnyman.gruevm.zmachine.screen;

/** Where words break on a grid of fixed width. */
final class LineFit {
    private LineFit() {}

    /** Whether a word starting at {@code column} must move to the next line to fit. */
    static boolean breaks(int column, int word, int width) {
        return column > 0 && column + word > width && word <= width;
    }

    /** Whether the line is full at {@code column}. */
    static boolean full(int column, int width) {
        return column >= width;
    }
}
