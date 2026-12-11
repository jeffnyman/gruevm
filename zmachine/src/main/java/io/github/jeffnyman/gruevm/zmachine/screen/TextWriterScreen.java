package io.github.jeffnyman.gruevm.zmachine.screen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * A screen that is a stream of text: the lower window goes to a {@link Writer},
 * and the upper window is shown only when asked for.
 *
 * <p>Enough for a transcript, a test, or a console without cursor control. It
 * declares no upper window and no status line, so a game that reads the header
 * knows it's talking to a teletype, and it doesn't ask the model to wrap or
 * page, since whatever shows the stream does that. The width and height are
 * still reported, because [zm 8.4] the header must hold some dimensions and
 * games lay text out by them; the height is 255 unless told otherwise, which
 * [zm 8.4.1] means infinite.
 *
 * <p>[zm 8.4.1 deviates] The standard advises against 255, for the sake of games
 * that send the cursor to the bottom of the screen, but a stream has no bottom
 * to send it to, and a game that sizes its work by the height then rolls its
 * dice as it does on the other interpreters whose plain frontends say 255, so a
 * script made on one of those plays here unchanged.
 *
 * <p>[zm 16] The character graphics font is offered, as the nearest Unicode
 * characters, and so is the fixed-pitch font, which a stream of text is in
 * anyway. A game that has switched to the graphics font for a border needs the
 * fixed-pitch font said yes to before it can switch back, since
 * [zm op:set_font] a refused font leaves the current one in force: Journey
 * prints its command menu that way, and would print it in runes otherwise.
 *
 * <p>Lines end with a line feed whatever the platform, so that what's written
 * reads the same everywhere.
 */
public final class TextWriterScreen implements Screen {
    private static final char LINE_FEED = 0x0A;

    private final Writer writer;
    private final int width;
    private final int height;
    private final boolean showUpperWindow;

    // The upper window as last shown and as last seen, one string per row, for
    // telling a repaint from a keystroke's echo.
    private String[] shown = new String[0];
    private String[] seen = new String[0];
    private final StringBuilder line = new StringBuilder();

    /** A screen of 80 by 255 that doesn't show the upper window. */
    public TextWriterScreen(Writer writer) {
        this(writer, 80, 255, false);
    }

    /**
     * A screen of {@code width} by {@code height}, which shows the upper window
     * whenever the game pauses with it changed, if {@code showUpperWindow}.
     */
    public TextWriterScreen(Writer writer, int width, int height, boolean showUpperWindow) {
        this.writer = Objects.requireNonNull(writer, "writer");
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("A screen needs at least one line of one column.");
        }
        this.width = width;
        this.height = height;
        this.showUpperWindow = showUpperWindow;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    /**
     * [zm 8.8.1] A Version 6 screen is measured in units, and the unit is the
     * interpreter's to choose. A cell here is 4 units wide and 1 unit high,
     * which isn't a shape any pixel screen has but is the shape Infocom's games
     * assume when they have no pictures: they measure text sideways in pixels,
     * through output stream 3, with constants that want a screen at least 320
     * wide, and they count downward in lines.
     */
    @Override
    public int fontWidth() {
        return 4;
    }

    @Override
    public Set<ScreenCapability> capabilities() {
        return EnumSet.of(ScreenCapability.CHARACTER_GRAPHICS_FONT, ScreenCapability.FIXED_PITCH);
    }

    @Override
    public ScreenColor defaultForeground() {
        return ScreenColor.WHITE;
    }

    @Override
    public ScreenColor defaultBackground() {
        return ScreenColor.BLACK;
    }

    @Override
    public boolean canPrint(char character) {
        return !Character.isISOControl(character);
    }

    @Override
    public void print(String text, TextAttributes attributes) {
        if (attributes.font() != TextAttributes.CHARACTER_GRAPHICS_FONT) {
            write(text);
            return;
        }
        var glyphs = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            glyphs.append(CharacterGraphics.toUnicode(text.charAt(i)));
        }
        write(glyphs.toString());
    }

    @Override
    public void newLine() {
        append(String.valueOf(LINE_FEED));
        line.setLength(0);
    }

    @Override
    public void eraseLowerWindow(ScreenColor background) {}

    @Override
    public void eraseToEndOfLine(ScreenColor background) {}

    @Override
    public void morePrompt() {}

    @Override
    public void updateUpperWindow(ScreenModel model) {
        // Only a pause, for input or to quit, is a moment to show the window; a
        // game redraws it several times in a turn (Beyond Zork paints the
        // title, then the map, then the text) and a stream wants the finished
        // picture once.
        if (!showUpperWindow || !model.isPausing()) {
            return;
        }

        // [zm 16] Cells in the character graphics font are written as the same
        // Unicode characters the lower window gets, so a map drawn in it reads
        // as a map.
        UpperWindow upper = model.upperWindow();
        String[] rows = new String[upper.lines()];
        var builder = new StringBuilder(upper.width());
        for (int row = 0; row < rows.length; row++) {
            builder.setLength(0);
            for (int column = 1; column <= upper.width(); column++) {
                Cell cell = upper.cell(row + 1, column);
                builder.append(cell.attributes().font() == TextAttributes.CHARACTER_GRAPHICS_FONT
                        ? CharacterGraphics.toUnicode(cell.character())
                        : cell.character());
            }
            rows[row] = builder.toString();
        }

        int[] sinceSeen = difference(seen, rows);
        int[] sinceShown = difference(shown, rows);
        seen = rows;
        if (sinceShown[0] == 0) {
            return;
        }

        // A key typed into the window changes one cell, and the keys of a
        // command stay on one row, so that's not a repaint yet.
        if (sinceSeen[0] <= 1 && sinceShown[1] <= 1) {
            return;
        }

        shown = rows;
        int last = rows.length;
        while (last > 0 && isBlank(rows[last - 1])) {
            last--;
        }
        if (last == 0) {
            return;
        }

        // A line in progress, a prompt as a rule, is ended, the window written,
        // and the line begun again, so that what the player types next still
        // follows the prompt.
        String interrupted = line.toString();
        var out = new StringBuilder();
        if (!interrupted.isEmpty()) {
            out.append(LINE_FEED);
        }
        for (int row = 0; row < last; row++) {
            out.append(trimEnd(rows[row])).append(LINE_FEED);
        }
        out.append(LINE_FEED).append(interrupted);
        append(out.toString());
    }

    // Writes text and remembers it as part of the line in progress, so that an
    // upper window written out in the middle of a line, which is where a prompt
    // leaves the stream, can be followed by that line begun again.
    private void write(String text) {
        append(text);
        line.append(text);
    }

    private void append(String text) {
        try {
            writer.write(text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Whitespace as .NET's char.IsWhiteSpace has it, which Rezrov trims by:
    // the Unicode separators and the controls from tab to carriage return and
    // next line. Java's own idea of it leaves out the no-break space.
    private static boolean isWhiteSpace(char character) {
        int type = Character.getType(character);
        return type == Character.SPACE_SEPARATOR || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR
                || (character >= 0x09 && character <= 0x0D) || character == 0x85;
    }

    private static boolean isBlank(String text) {
        return trimEnd(text).isEmpty();
    }

    private static String trimEnd(String text) {
        int end = text.length();
        while (end > 0 && isWhiteSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    // How many cells differ between two sets of rows, and how many rows hold a
    // difference. Rows one has and the other doesn't count as wholly different.
    private static int[] difference(String[] before, String[] after) {
        int cells = 0;
        int rows = 0;
        for (int row = 0; row < Math.max(before.length, after.length); row++) {
            int changed = 0;
            if (row >= before.length || row >= after.length) {
                changed = Math.max(row < before.length ? before[row].length() : 0,
                        row < after.length ? after[row].length() : 0);
            } else {
                for (int column = 0; column < before[row].length(); column++) {
                    if (before[row].charAt(column) != after[row].charAt(column)) {
                        changed++;
                    }
                }
            }
            if (changed > 0) {
                cells += changed;
                rows++;
            }
        }
        return new int[] {cells, rows};
    }
}
