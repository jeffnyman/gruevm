package io.github.jeffnyman.gruevm.zmachine.screen;

/**
 * One character position in a grid, and how it looks.
 *
 * @param character what's there
 * @param attributes how it's drawn
 */
public record Cell(char character, TextAttributes attributes) {
    /** [zm 8.7.3.2] Erased space: in the given colors, but never in reverse video. */
    public static Cell blank(TextAttributes attributes) {
        return new Cell(' ', attributes.withStyle(attributes.style() & ~TextAttributes.REVERSE_VIDEO));
    }
}
