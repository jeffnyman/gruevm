package io.github.jeffnyman.gruevm.zmachine.screen;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * [zm 8] The screen as Versions 1 to 5, 7, and 8 see it: a lower window that
 * scrolls and buffers its text a word at a time, an upper window that's a grid,
 * and in Versions 1 to 3 a status line.
 *
 * <p>The model keeps the state the game controls (the current window, style,
 * colors, font, and buffering) and hands the frontend's {@link Screen} what it
 * has to show.
 */
public final class ScreenModel implements Display {
    /** [zm 8.7.2] The lower window's number. */
    public static final int LOWER = 0;
    /** [zm 8.7.2] The upper window's number. */
    public static final int UPPER = 1;

    private static final int FORCE_FIXED_PITCH = 1 << 1;

    private final Screen screen;
    private final StoryHeader header;
    private final int version;
    private final UnicodeTranslationTable extraCharacters;
    private final UpperWindow upperWindow;
    private final List<Character> word = new ArrayList<>();
    private final List<TextAttributes> wordAttributes = new ArrayList<>();
    private int lowerColumn;
    private int linesSincePause;
    private boolean pagingSuppressed;
    private boolean upperChanged;
    private boolean pausing;
    private int currentWindow;
    private int style;
    private ScreenColor foreground;
    private ScreenColor background;
    private int font;
    private boolean buffering;
    private Cell[] statusLine;

    /** A model for the story in {@code memory}, shown on {@code screen}. */
    public ScreenModel(Screen screen, StoryHeader header, ZMemory memory) {
        this.screen = Objects.requireNonNull(screen, "screen");
        this.header = Objects.requireNonNull(header, "header");
        version = header.version();
        extraCharacters = UnicodeTranslationTable.forStory(header, memory);
        upperWindow = new UpperWindow(screen.width(), Math.max(screen.height(), 1), defaultAttributes());
        reset();
    }

    /** The frontend's screen. */
    @Override
    public Screen screen() {
        return screen;
    }

    /** [zm 8.4] The width in characters. */
    public int width() {
        return screen.width();
    }

    /** [zm 8.4] The height in lines. */
    @Override
    public int height() {
        return Math.max(screen.height(), 1);
    }

    /** [zm 8.4.2] Units are characters before Version 6, so a character is 1 unit wide. */
    @Override
    public int fontWidth() {
        return 1;
    }

    /** The upper window. */
    public UpperWindow upperWindow() {
        return upperWindow;
    }

    /** [zm 8.2] The status line as last shown, or null if there's none. */
    public List<Cell> statusLine() {
        return statusLine == null ? null : List.of(statusLine);
    }

    /** The window text goes to: {@link #LOWER} or {@link #UPPER}. */
    @Override
    public int currentWindow() {
        return currentWindow;
    }

    /** [zm 7.1.1.1] Whether text printed now belongs in a transcript, which only the lower window's does. */
    @Override
    public boolean echoesToTranscript() {
        return currentWindow == LOWER;
    }

    /** [zm op:print_table] The column a table starts in. */
    @Override
    public int tableColumn() {
        return upperWindow.cursorColumn();
    }

    /** [zm op:buffer_mode] Whether the lower window is buffering text a word at a time. */
    public boolean isBuffering() {
        return buffering;
    }

    /** [zm 8.2] The rows the status line takes from the screen: one in Versions 1 to 3. */
    public int statusLineRows() {
        return version <= 3 ? 1 : 0;
    }

    /** The most lines the upper window may have. */
    public int maxUpperLines() {
        return Math.max(height() - statusLineRows(), 0);
    }

    /**
     * Whether the game has paused, for input or to quit, which is when a
     * frontend that shows the upper window only now and then should show it.
     */
    public boolean isPausing() {
        return pausing;
    }

    /**
     * How text printed now looks. [zm 8.7.2.4] Anything in the upper window, or
     * printed while [zm 8.1] the header forces fixed pitch, is fixed pitch.
     */
    public TextAttributes attributes() {
        int shown = style;
        if (currentWindow == UPPER || font == TextAttributes.FIXED_PITCH_FONT
                || (header.flags2() & FORCE_FIXED_PITCH) != 0) {
            shown |= TextAttributes.FIXED_PITCH;
        }
        return new TextAttributes(shown, foreground, background, font);
    }

    /** [zm 8.2] How the status line looks: reverse video, in the default colors. */
    public TextAttributes statusAttributes() {
        return defaultAttributes().withStyle(TextAttributes.REVERSE_VIDEO | TextAttributes.FIXED_PITCH);
    }

    /** The screen as at the start of a game. */
    @Override
    public void reset() {
        // The word still being gathered has already been printed by the game,
        // so it's written out rather than dropped. Infocom's own ZIP test ends
        // its read check by printing "End of test." and restarting.
        flushWord();
        style = TextAttributes.ROMAN;
        foreground = screen.defaultForeground();
        background = screen.defaultBackground();
        font = TextAttributes.NORMAL_FONT;
        buffering = true;
        statusLine = null;
        pagingSuppressed = false;
        eraseWindow(-1);
    }

    /** Prints a ZSCII code. */
    @Override
    public void print(int zscii) {
        if (zscii == Zscii.NEWLINE) {
            newLine();
            return;
        }
        int unicode = Zscii.toUnicode(zscii, version, extraCharacters);
        if (unicode != Zscii.NONE) {
            print((char) unicode);
        }
    }

    /** Prints a character. */
    public void print(char character) {
        if (currentWindow == UPPER) {
            printUpper(character);
        } else if (!buffering) {
            emit(List.of(character), List.of(attributes()));
        } else if (character == ' ') {
            flushWord();
            emitSpace();
        } else {
            word.add(character);
            wordAttributes.add(attributes());
        }
    }

    /** [zm op:print_unicode] Prints a Unicode character, or a question mark if the screen can't. */
    @Override
    public void printUnicode(char character) {
        print(canPrint(character) ? character : '?');
    }

    /** [zm op:check_unicode] Whether the screen can show {@code character}. */
    @Override
    public boolean canPrint(char character) {
        return screen.canPrint(character) && !Character.isISOControl(character);
    }

    /** Ends the line. */
    public void newLine() {
        if (currentWindow == UPPER) {
            // [zm 8.7.3.1] The upper window never scrolls, so on its last line
            // a newline only returns to the left.
            upperWindow.setCursorColumn(1);
            if (upperWindow.cursorRow() < Math.max(upperWindow.lines(), 1)) {
                upperWindow.setCursorRow(upperWindow.cursorRow() + 1);
            }
            upperChanged = true;
            return;
        }
        flushWord();
        newLineLower(false);
    }

    /**
     * [zm op:set_window] Selects a window. [zm 8.7.2] Selecting the upper
     * window puts its cursor at the top left.
     *
     * @throws IllegalArgumentException for a window other than 0 or 1
     */
    public void setWindow(int window) {
        if (window != LOWER && window != UPPER) {
            throw new IllegalArgumentException("Only windows 0 and 1 exist before Version 6: " + window);
        }
        flushWord();
        currentWindow = window;
        if (window == UPPER) {
            upperWindow.setCursorRow(1);
            upperWindow.setCursorColumn(1);
        } else {
            sync();
        }
    }

    /**
     * [zm op:split_window] Gives the upper window {@code lines} lines. [zm 8.7.2.1]
     * In Version 3 the new upper window is cleared.
     */
    public void splitWindow(int lines) {
        fitUpper();
        flushWord();
        lines = Math.clamp(lines, 0, maxUpperLines());
        upperWindow.setLines(lines);
        if (upperWindow.cursorRow() > lines) {
            upperWindow.setCursorRow(1);
            upperWindow.setCursorColumn(1);
        }
        if (version == 3 && lines > 0) {
            upperWindow.clear(blankAttributes());
        }
        upperChanged = true;
        sync();
    }

    /**
     * [zm op:erase_window] Erases a window: -1 unsplits the screen and clears
     * it, -2 clears it without unsplitting.
     *
     * @return false for a window that doesn't exist
     */
    public boolean eraseWindow(int window) {
        flushWord();
        switch (window) {
            case -1 -> {
                upperWindow.setLines(0);
                upperWindow.clear(blankAttributes());
                upperWindow.setCursorRow(1);
                upperWindow.setCursorColumn(1);
                currentWindow = LOWER;
                eraseLower();
            }
            case -2 -> {
                upperWindow.clear(blankAttributes());
                eraseLower();
            }
            case LOWER -> eraseLower();
            case UPPER -> {
                upperWindow.clear(blankAttributes());
                upperWindow.setCursorRow(1);
                upperWindow.setCursorColumn(1);
            }
            default -> {
                return false;
            }
        }
        upperChanged = true;
        sync();
        return true;
    }

    /** [zm op:erase_line] Erases from the cursor to the end of its line. */
    public void eraseLine() {
        flushWord();
        if (currentWindow == UPPER) {
            // [zm 8.7.3.4]
            if (upperWindow.cursorColumn() <= width()) {
                upperWindow.clearRow(upperWindow.cursorRow(), upperWindow.cursorColumn(), blankAttributes());
            }
            upperChanged = true;
        } else {
            screen.eraseToEndOfLine(background);
        }
    }

    /**
     * [zm op:set_cursor] Moves the upper window's cursor. Nothing happens in the
     * lower window.
     *
     * <p>A position outside the window is the game's error. The cursor is put
     * as near it as it can go, and a row below the window grows the window to
     * reach it, which is what games that do this expect.
     *
     * @return false if the position was outside the upper window
     */
    public boolean setCursor(int row, int column) {
        fitUpper();
        flushWord();
        if (currentWindow != UPPER) {
            return true;
        }
        boolean legal = true;
        if (column < 1 || column > width()) {
            column = 1;
            legal = false;
        }
        if (row < 1) {
            row = 1;
            legal = false;
        }
        if (row > upperWindow.lines()) {
            legal = false;
            row = Math.min(row, maxUpperLines());
            if (row > upperWindow.lines()) {
                splitWindow(row);
            }
        }
        upperWindow.setCursorRow(Math.max(row, 1));
        upperWindow.setCursorColumn(column);
        return legal;
    }

    /** [zm op:get_cursor] The upper window's cursor, as row then column. */
    public int[] cursor() {
        flushWord();
        return new int[] {upperWindow.cursorRow(), upperWindow.cursorColumn()};
    }

    /** [zm op:set_text_style] Adds a style, or with 0 clears them all. */
    @Override
    public void setTextStyle(int newStyle) {
        style = newStyle == 0 ? TextAttributes.ROMAN : style | (newStyle & 0x0F);
    }

    /** [zm op:buffer_mode] Turns buffering on or off. */
    @Override
    public void setBuffering(boolean enabled) {
        flushWord();
        buffering = enabled;
    }

    /**
     * [zm op:set_colour] Sets the colors, where current keeps one and default
     * returns it to the screen's.
     *
     * @return false if either isn't a color of this version
     */
    public boolean setColors(ScreenColor newForeground, ScreenColor newBackground) {
        flushWord();
        if (newForeground == null || newBackground == null
                || !newForeground.isLegal(version) || !newBackground.isLegal(version)) {
            return false;
        }
        foreground = resolve(newForeground, foreground, screen.defaultForeground());
        background = resolve(newBackground, background, screen.defaultBackground());
        return true;
    }

    /**
     * [zm op:set_true_colour] Sets the colors from true colors, [zm 8.3.7.1] as
     * the nearest standard ones.
     *
     * @return false if either is negative without meaning default or current
     */
    public boolean setTrueColors(int trueForeground, int trueBackground) {
        ScreenColor newForeground = translate(trueForeground);
        ScreenColor newBackground = translate(trueBackground);
        if (newForeground == null || newBackground == null) {
            return false;
        }
        return setColors(newForeground, newBackground);
    }

    /**
     * [zm op:set_font] Changes the font, returning the previous one, or 0 if
     * the font isn't available, in which case it doesn't change. Font 0 asks
     * which font is in use.
     */
    public int setFont(int newFont) {
        if (newFont == 0) {
            return font;
        }
        if (!isFontAvailable(newFont)) {
            return 0;
        }
        int previous = font;
        font = newFont;
        return previous;
    }

    /** Whether the screen offers {@code candidate}. */
    public boolean isFontAvailable(int candidate) {
        return switch (candidate) {
            case TextAttributes.NORMAL_FONT -> true;
            case TextAttributes.CHARACTER_GRAPHICS_FONT ->
                screen.capabilities().contains(ScreenCapability.CHARACTER_GRAPHICS_FONT);
            case TextAttributes.FIXED_PITCH_FONT -> screen.capabilities().contains(ScreenCapability.FIXED_PITCH);
            default -> false;
        };
    }

    /** [zm op:print_table] Moves to the next row of a table, which starts at {@code startColumn}. */
    @Override
    public void nextTableRow(int startColumn) {
        if (currentWindow == UPPER) {
            flushWord();
            upperWindow.setCursorRow(Math.min(upperWindow.cursorRow() + 1, Math.max(upperWindow.lines(), 1)));
            upperWindow.setCursorColumn(startColumn);
            upperChanged = true;
        } else {
            newLine();
        }
    }

    /**
     * [zm 8.2] Shows the Version 3 status line: the location, and the score and
     * moves, or the time if {@code timeGame}.
     */
    public void showStatusLine(String name, boolean timeGame, int first, int second) {
        if (version > 3) {
            return;
        }
        statusLine = StatusBar.compose(name, timeGame, first, second, width(), statusAttributes());
        upperChanged = true;
        sync();
    }

    /**
     * The game is about to wait for input. [zm 8.4.1] The player has the chance
     * to read the screen, so paging starts counting again, and it's a pause.
     *
     * @param suppressPaging whether the input comes from a file of commands,
     *     with nobody to page for
     */
    @Override
    public void prepareForInput(boolean suppressPaging) {
        flushWord();
        linesSincePause = 0;
        pagingSuppressed = suppressPaging;
        upperChanged = true;
        pause();
    }

    /**
     * Input has ended. A line the player ended with a newline leaves the lower
     * window at the start of the next line, where the frontend's echo left it.
     * Input played from a file was printed by the model itself and needs
     * nothing here.
     */
    @Override
    public void inputEnded(LineInput typed) {
        if (typed != null && typed.terminator() == Zscii.NEWLINE && currentWindow == LOWER) {
            lowerColumn = 0;
        }
    }

    /** Shows whatever is waiting to be shown. */
    @Override
    public void flush() {
        flushWord();
        sync();
    }

    /** [zm op:quit] The game is over: everything is shown, and it's a pause. */
    @Override
    public void finish() {
        flushWord();
        upperChanged = true;
        pause();
    }

    private TextAttributes defaultAttributes() {
        return new TextAttributes(TextAttributes.ROMAN, screen.defaultForeground(), screen.defaultBackground(),
                TextAttributes.NORMAL_FONT);
    }

    // [zm 8.7.3.2] Erased space is in the current colors but never reverse
    // video, which Cell.blank takes care of.
    private TextAttributes blankAttributes() {
        return new TextAttributes(TextAttributes.ROMAN, foreground, background, font);
    }

    private boolean isGrid() {
        return screen.capabilities().contains(ScreenCapability.FIXED_GRID);
    }

    private static ScreenColor resolve(ScreenColor asked, ScreenColor current, ScreenColor fallback) {
        return switch (asked) {
            case CURRENT -> current;
            case DEFAULT -> fallback;
            default -> asked;
        };
    }

    // [zm 8.3.7] -1 is the default, -2 current, the other negatives are
    // Version 6 only, and the rest are true colors.
    private ScreenColor translate(int trueColor) {
        if (trueColor == ScreenColor.TRUE_DEFAULT) {
            return ScreenColor.DEFAULT;
        }
        if (trueColor == ScreenColor.TRUE_CURRENT) {
            return ScreenColor.CURRENT;
        }
        return trueColor < 0 ? null : ScreenColor.nearest(trueColor, version);
    }

    // A pause is the frontend's moment to show the upper window as the game
    // leaves it.
    private void pause() {
        pausing = true;
        sync();
        pausing = false;
    }

    private void printUpper(char character) {
        fitUpper();
        // [zm 8.7.3.1] A character may be printed at the bottom right, after
        // which the cursor stays put, so anything further is dropped rather
        // than wrapped.
        if (upperWindow.cursorColumn() > width()) {
            return;
        }
        upperWindow.put(upperWindow.cursorRow(), upperWindow.cursorColumn(), new Cell(character, attributes()));
        upperWindow.setCursorColumn(upperWindow.cursorColumn() + 1);
        upperChanged = true;
    }

    // [zm 7.2] Places the buffered word: on a new line first if it would
    // otherwise spread across two, and a word wider than the screen just
    // breaks wherever it must.
    private void flushWord() {
        if (word.isEmpty()) {
            return;
        }
        if (isGrid() && LineFit.breaks(lowerColumn, word.size(), width())) {
            newLineLower(true);
        }
        List<Character> characters = List.copyOf(word);
        List<TextAttributes> looks = List.copyOf(wordAttributes);
        word.clear();
        wordAttributes.clear();
        emit(characters, looks);
    }

    // A space at the right edge of a grid is swallowed rather than wrapped, so
    // that the next word starts the new line.
    private void emitSpace() {
        if (isGrid() && LineFit.full(lowerColumn, width())) {
            screen.swallowedSpace(attributes());
            return;
        }
        emit(List.of(' '), List.of(attributes()));
    }

    // Hands characters to the frontend as runs of equal attributes, breaking
    // the line when a grid runs out of columns.
    private void emit(List<Character> characters, List<TextAttributes> looks) {
        var run = new StringBuilder();
        TextAttributes runAttributes = null;
        for (int i = 0; i < characters.size(); i++) {
            if (isGrid() && LineFit.full(lowerColumn, width())) {
                emitRun(run, runAttributes);
                newLineLower(true);
            }
            if (!run.isEmpty() && !looks.get(i).equals(runAttributes)) {
                emitRun(run, runAttributes);
            }
            runAttributes = looks.get(i);
            run.append(characters.get(i));
            lowerColumn++;
        }
        emitRun(run, runAttributes);
    }

    private void emitRun(StringBuilder run, TextAttributes runAttributes) {
        if (!run.isEmpty()) {
            screen.print(run.toString(), runAttributes);
            run.setLength(0);
        }
    }

    // [zm 8.4.1] The frontend pauses once a screenful has gone by since the
    // player last had a chance to read. A break the width forced is told apart
    // from one the game printed, because a frontend that keeps its text has to
    // forget the first kind to lay the text out again at another width.
    private void newLineLower(boolean wrapped) {
        if (wrapped) {
            screen.wrapLine();
        } else {
            screen.newLine();
        }
        lowerColumn = 0;
        if (!isGrid() || pagingSuppressed) {
            return;
        }
        int lowerHeight = Math.max(height() - statusLineRows() - upperWindow.lines(), 2);
        linesSincePause++;
        if (linesSincePause >= lowerHeight - 1) {
            screen.morePrompt();
            linesSincePause = 0;
        }
    }

    private void eraseLower() {
        screen.eraseLowerWindow(background);
        lowerColumn = 0;
        linesSincePause = 0;
    }

    private void fitUpper() {
        upperWindow.fit(screen.width(), Math.max(screen.height(), 1), blankAttributes());
    }

    private void sync() {
        fitUpper();
        if (upperChanged) {
            upperChanged = false;
            screen.updateUpperWindow(this);
        }
    }
}
