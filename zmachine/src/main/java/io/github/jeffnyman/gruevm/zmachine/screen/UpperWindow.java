package io.github.jeffnyman.gruevm.zmachine.screen;

import java.util.Arrays;

/**
 * [zm 8.7.2] The upper window: a grid that never scrolls, with a cursor, of
 * which the game has asked for some number of lines.
 *
 * <p>The grid is as big as the screen, so that what's drawn below the window's
 * current height survives a later split that uncovers it.
 */
public final class UpperWindow {
    private Cell[][] rows;
    private int width;
    private int lines;
    private int cursorRow = 1;
    private int cursorColumn = 1;

    UpperWindow(int width, int maxLines, TextAttributes blank) {
        this.width = width;
        rows = make(width, maxLines, blank);
    }

    /** The width in characters. */
    public int width() {
        return width;
    }

    /** How many lines the game has given the window. */
    public int lines() {
        return lines;
    }

    void setLines(int lines) {
        this.lines = lines;
    }

    /** The cursor's row, counting from 1. */
    public int cursorRow() {
        return cursorRow;
    }

    void setCursorRow(int row) {
        cursorRow = row;
    }

    /** The cursor's column, counting from 1. */
    public int cursorColumn() {
        return cursorColumn;
    }

    void setCursorColumn(int column) {
        cursorColumn = column;
    }

    /** The cell at {@code row} and {@code column}, counting from 1. */
    public Cell cell(int row, int column) {
        return rows[row - 1][column - 1];
    }

    /** The characters of {@code row}, counting from 1. */
    public String rowText(int row) {
        var text = new StringBuilder(width);
        for (Cell cell : rows[row - 1]) {
            text.append(cell.character());
        }
        return text.toString();
    }

    // Resizes the grid to the screen, keeping what fits.
    void fit(int newWidth, int maxLines, TextAttributes blank) {
        if (newWidth == width && maxLines == rows.length) {
            return;
        }
        Cell[][] fitted = make(newWidth, maxLines, blank);
        for (int row = 0; row < Math.min(maxLines, rows.length); row++) {
            System.arraycopy(rows[row], 0, fitted[row], 0, Math.min(newWidth, width));
        }
        rows = fitted;
        width = newWidth;
        lines = Math.min(lines, maxLines);
        cursorRow = Math.clamp(cursorRow, 1, Math.max(maxLines, 1));
        cursorColumn = Math.clamp(cursorColumn, 1, Math.max(newWidth, 1));
    }

    void put(int row, int column, Cell cell) {
        rows[row - 1][column - 1] = cell;
    }

    void clear(TextAttributes attributes) {
        for (Cell[] row : rows) {
            Arrays.fill(row, Cell.blank(attributes));
        }
    }

    void clearRow(int row, int fromColumn, TextAttributes attributes) {
        Arrays.fill(rows[row - 1], fromColumn - 1, width, Cell.blank(attributes));
    }

    private static Cell[][] make(int width, int maxLines, TextAttributes blank) {
        Cell[][] made = new Cell[maxLines][width];
        for (Cell[] row : made) {
            Arrays.fill(row, Cell.blank(blank));
        }
        return made;
    }
}
