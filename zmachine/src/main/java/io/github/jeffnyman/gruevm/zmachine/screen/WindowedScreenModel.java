package io.github.jeffnyman.gruevm.zmachine.screen;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * [zm 8.8] The screen model of Version 6: eight windows over one screen, each
 * with its own cursor, margins, style, colors, font, and attributes.
 *
 * <p>[zm 8.8.1] The display is an array of pixels, and everything is measured
 * in units. Here the screen is kept as a grid of character cells, and a unit is
 * whatever fraction of a cell the frontend's font size makes it: a terminal
 * reports a font 1 unit wide and 1 high, so its units are cells outright. A
 * frontend with real pixels and a fixed-pitch font reports its font size and
 * the arithmetic still holds, one cell per character.
 *
 * <p>[zm 8.8.3] Windows are invisible and usually lie on top of each other.
 * Nothing printed belongs to a window afterward; the cells are the screen, and
 * a window is only where the next thing goes. That is why one grid serves all
 * eight.
 *
 * <p>Pictures aren't here yet, so the game is told through the header that
 * there are none, which the Infocom games answer by running in their text-only
 * modes.
 */
public final class WindowedScreenModel implements Display {
    /** [zm 8.8.3] How many windows there are. */
    public static final int WINDOW_COUNT = 8;

    /** [zm 8.8.3] The window number that means the current window. */
    public static final int CURRENT_WINDOW = -3;

    private static final int FORCE_FIXED_PITCH = 1 << 1;

    private final Screen screen;
    private final StoryHeader header;
    private final UnicodeTranslationTable extraCharacters;
    private final ZWindow[] windows = new ZWindow[WINDOW_COUNT];
    private final List<Character> word = new ArrayList<>();
    private final List<TextAttributes> wordAttributes = new ArrayList<>();
    private final StringBuilder streamRun = new StringBuilder();
    private TextAttributes streamAttributes;
    private int streamRow = -1;
    private int streamColumn;
    private Cell[][] cells;
    private int currentWindow;
    private boolean cursorVisible = true;
    private boolean zorkZeroInterruptOrder;
    private boolean sharedColors;
    private IntConsumer newlineInterrupt;
    private boolean split;
    private boolean changed;
    private boolean pagingSuppressed;
    private boolean quiet;

    /** A model for the story in {@code memory}, shown on {@code screen}. */
    public WindowedScreenModel(Screen screen, StoryHeader header, ZMemory memory) {
        this.screen = Objects.requireNonNull(screen, "screen");
        this.header = Objects.requireNonNull(header, "header");
        extraCharacters = UnicodeTranslationTable.forStory(header, memory);
        for (int number = 0; number < WINDOW_COUNT; number++) {
            windows[number] = new ZWindow(number);
        }
        cells = newCells(width(), height());
        reset();
    }

    @Override
    public Screen screen() {
        return screen;
    }

    /** The screen's width in cells. */
    public int width() {
        return Math.max(screen.width(), 1);
    }

    /** The screen's height in cells. */
    @Override
    public int height() {
        return Math.max(screen.height(), 1);
    }

    @Override
    public int fontWidth() {
        return Math.max(screen.fontWidth(), 1);
    }

    /** [zm 8.1.1] A character's height in units. */
    public int fontHeight() {
        return Math.max(screen.fontHeight(), 1);
    }

    /** [zm 8.4.3] The screen's width in units. */
    public int unitsWide() {
        return width() * fontWidth();
    }

    /** [zm 8.4.3] The screen's height in units. */
    public int unitsHigh() {
        return height() * fontHeight();
    }

    /** The window with {@code number}, 0 to 7. */
    public ZWindow window(int number) {
        return windows[number];
    }

    @Override
    public int currentWindow() {
        return currentWindow;
    }

    /** The window text goes to. */
    public ZWindow current() {
        return windows[currentWindow];
    }

    @Override
    public boolean echoesToTranscript() {
        return current().copiesToTranscript();
    }

    /** [zm op:set_cursor] Whether the cursor is shown; -1 turns it off and -2 on again. */
    public boolean cursorVisible() {
        return cursorVisible;
    }

    /**
     * [zm 8.8.3.2.2.1] Whether the Zork Zero order of events applies to newline
     * interrupts: move to the new line first, then call the routine. The
     * interpreter sets this for that one story.
     */
    public void setZorkZeroInterruptOrder(boolean on) {
        zorkZeroInterruptOrder = on;
    }

    /**
     * [zm 8.8.3.2.2] What to call with the packed address of a window's
     * newline interrupt routine when its countdown reaches zero. The
     * interpreter runs the routine.
     */
    public void setNewlineInterrupt(IntConsumer routine) {
        newlineInterrupt = routine;
    }

    /**
     * [zm 8.3] Whether all windows share one pair of colors and a change to
     * either recolors everything on the screen, which is how the Amiga's two
     * logical text colors behaved and what Infocom's Version 6 games expect
     * under the Amiga number. The interpreter sets this.
     */
    public void setSharedColors(boolean on) {
        sharedColors = on;
    }

    /** Whether all windows share one pair of colors. */
    public boolean sharedColors() {
        return sharedColors;
    }

    /** The cursor's row on the screen, in cells from 0, for a frontend that shows a cursor. */
    public int cursorRow() {
        return Math.clamp(rowOf(current().y + current().cursorY - 1), 0, height() - 1);
    }

    /** The cursor's column on the screen, in cells from 0. */
    public int cursorColumn() {
        return Math.clamp(columnOf(current().x + current().cursorX - 1), 0, width() - 1);
    }

    @Override
    public int tableColumn() {
        return current().cursorX;
    }

    /**
     * The attributes text is printed in right now: the current window's style,
     * forced to fixed pitch where [zm 8.1] the header's bit or font 4 says so,
     * and its colors and font.
     */
    public TextAttributes attributes() {
        ZWindow window = current();
        int style = window.style;
        if (window.font == TextAttributes.FIXED_PITCH_FONT || (header.flags2() & FORCE_FIXED_PITCH) != 0) {
            style |= TextAttributes.FIXED_PITCH;
        }
        return new TextAttributes(style, window.foreground, window.background, window.font);
    }

    /** The cell at a row and column, counted from 0. */
    public Cell cell(int row, int column) {
        ensureSize();
        return cells[row][column];
    }

    /** The characters of a row as a string, for display and tests. */
    public String rowText(int row) {
        var text = new StringBuilder(cells[row].length);
        for (Cell cell : cells[row]) {
            text.append(cell.character());
        }
        return text.toString();
    }

    private boolean isGrid() {
        return screen.capabilities().contains(ScreenCapability.FIXED_GRID);
    }

    /**
     * [zm 8.8.3.3] Puts the windows as they are at the start: all at (1,1),
     * window 0 filling the screen and selected, window 1 as wide as the screen
     * with no height, the rest with no size at all. Window 0 wraps, scrolls,
     * copies to the transcript, and buffers; the others only buffer.
     *
     * <p>[zm 8.8.3.3] numbers the attributes from 1 in one sentence and from 0
     * elsewhere, and read literally would leave window 0 without wrapping,
     * which [zm 8.8.3.1.1] says it has by default. Frotz gives window 0 all
     * four, and so does this.
     */
    @Override
    public void reset() {
        word.clear();
        wordAttributes.clear();
        quiet = false;
        split = false;
        pagingSuppressed = false;
        cursorVisible = true;
        currentWindow = 0;

        for (ZWindow window : windows) {
            window.y = 1;
            window.x = 1;
            window.height = 0;
            window.width = 0;
            window.cursorY = 1;
            window.cursorX = 1;
            window.leftMargin = 0;
            window.rightMargin = 0;
            window.newlineInterruptRoutine = 0;
            window.interruptCountdown = 0;
            window.style = TextAttributes.ROMAN;
            window.foreground = screen.defaultForeground();
            window.background = screen.defaultBackground();
            window.trueForeground = screen.defaultForeground().trueColor();
            window.trueBackground = screen.defaultBackground().trueColor();
            window.font = TextAttributes.NORMAL_FONT;
            window.fontWidth = fontWidth();
            window.fontHeight = fontHeight();
            window.lineCount = 0;
            window.attributes = window.number() == 0
                    ? ZWindow.WRAPPING | ZWindow.SCROLLING | ZWindow.TRANSCRIPT | ZWindow.BUFFERING
                    : ZWindow.BUFFERING;
        }

        windows[0].height = unitsHigh();
        windows[0].width = unitsWide();
        windows[1].width = unitsWide();

        cells = newCells(width(), height());
        fillCells(0, 0, height(), width(), Cell.blank(blankFor(windows[0])));
        screen.eraseLowerWindow(windows[0].background);
        streamRow = -1;
        streamColumn = 0;
        changed = true;
        sync();
    }

    /** [zm op:print_char] and every other printing opcode arrive here, one ZSCII code at a time. */
    @Override
    public void print(int zscii) {
        if (zscii == Zscii.NEWLINE) {
            newLine();
            return;
        }
        int unicode = Zscii.toUnicode(zscii, 6, extraCharacters);
        if (unicode != Zscii.NONE) {
            print((char) unicode);
        }
    }

    /**
     * Prints one character to the current window. [zm 8.8.3.1.2] With
     * buffering on, the character joins the word being built, and the word is
     * placed when a space or a newline ends it, so that it wraps whole. Without
     * buffering the character goes straight to the screen and wraps wherever it
     * must.
     */
    public void print(char character) {
        if (!current().buffers()) {
            place(character, attributes());
        } else if (character == ' ') {
            flushWord();
            placeSpace();
        } else {
            word.add(character);
            wordAttributes.add(attributes());
        }
    }

    @Override
    public void printUnicode(char character) {
        print(canPrint(character) ? character : '?');
    }

    @Override
    public boolean canPrint(char character) {
        return screen.canPrint(character) && !Character.isISOControl(character);
    }

    /**
     * [zm op:new_line] Ends the line in the current window: the cursor goes to
     * the left margin of the next line, and a window that has run out of lines
     * scrolls if it may.
     */
    public void newLine() {
        flushWord();
        newLineIn(current());
    }

    @Override
    public void nextTableRow(int startColumn) {
        flushWord();
        ZWindow window = current();
        window.cursorY += fontHeight();
        window.cursorX = startColumn;
        changed = true;
    }

    /**
     * [zm op:set_window] Selects the window text goes to. Each window keeps its
     * own cursor, so nothing else moves.
     *
     * @return false if the number names no window
     */
    public boolean setWindow(int window) {
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        flushWord();
        currentWindow = target.number();
        changed = true;
        sync();
        return true;
    }

    /**
     * [zm 8.8.4.1] Tiles windows 0 and 1 vertically: window 1 gets the given
     * height at the top and window 0 what is left below.
     *
     * <p>[zm op:split_window] A cursor keeps its absolute position on the
     * screen, which changes its position relative to a window whose origin
     * moved, unless it has left the window altogether, in which case it goes to
     * the window's top left.
     */
    public void splitWindow(int units) {
        flushWord();
        split = true;
        units = Math.clamp(units, 0, unitsHigh());

        ZWindow top = windows[1];
        ZWindow bottom = windows[0];
        int topCursor = top.y + top.cursorY - 1;
        int bottomCursor = bottom.y + bottom.cursorY - 1;

        top.y = 1;
        top.height = units;
        bottom.y = units + 1;
        bottom.height = unitsHigh() - units;

        restoreCursor(top, topCursor);
        restoreCursor(bottom, bottomCursor);
        changed = true;
        sync();
    }

    private static void restoreCursor(ZWindow window, int absoluteY) {
        int relative = absoluteY - window.y + 1;
        if (relative < 1 || relative + window.fontHeight - 1 > window.height) {
            window.cursorY = 1;
            window.cursorX = window.leftMargin + 1;
        } else {
            window.cursorY = relative;
        }
    }

    /**
     * [zm op:erase_window] Clears a window to its background, or with -1 the
     * whole screen unsplit, or with -2 the whole screen as it is.
     *
     * <p>[zm 8.8.5.3.1] Erasing -1 clears everything to window 0's background,
     * [zm 8.8.4.2] unsplits if a split has happened, and selects window 0.
     * [zm 8.8.5.3.2] Erasing -2 clears to the current background and changes
     * nothing else. A window's own cursor goes back to its top left when it is
     * erased.
     *
     * @return false if the number names no window
     */
    public boolean eraseWindow(int window) {
        flushWord();
        switch (window) {
            case -1 -> {
                fillCells(0, 0, height(), width(), Cell.blank(blankFor(windows[0])));
                if (split) {
                    splitWindow(0);
                }
                currentWindow = 0;
                resetCursor(windows[0]);
                screen.eraseLowerWindow(windows[0].background);
                streamColumn = 0;
                streamRow = -1;
            }
            case -2 -> {
                fillCells(0, 0, height(), width(), Cell.blank(blankFor(current())));
                screen.eraseLowerWindow(current().background);
                streamColumn = 0;
                streamRow = -1;
            }
            default -> {
                // [zm 8.8.3] -3 names the current window here as in every
                // other window operation; Arthur erases it so on the way out.
                ZWindow target = resolve(window);
                if (target == null) {
                    return false;
                }
                int[] rect = cellRect(target);
                fillCells(rect[0], rect[1], rect[2], rect[3], Cell.blank(blankFor(target)));
                resetCursor(target);
            }
        }
        changed = true;
        sync();
        return true;
    }

    /**
     * [zm op:erase_line] Clears from the cursor: with 1 to the right margin,
     * otherwise the given number of units less one, clipped to the margin.
     * [zm 8.8.5.2] The cursor does not move.
     */
    public void eraseLine(int value) {
        flushWord();
        ZWindow window = current();
        int from = window.x + window.cursorX - 1;
        int limit = rightLimit(window);
        int to = value == 1 ? limit : Math.min(from + value - 2, limit);

        if (to >= from) {
            int row = rowOf(window.y + window.cursorY - 1);
            int first = columnOf(from);
            int last = columnOf(to);
            if (row >= 0 && row < height() && window.cursorY <= window.height) {
                fillCells(row, first, 1, last - first + 1, Cell.blank(blankFor(window)));
            }
        }
        changed = true;
    }

    /**
     * [zm op:set_cursor] Moves a window's cursor, or with y of -1 hides the
     * cursor and -2 shows it again.
     *
     * <p>[zm 8.8.3.5] It is illegal to move the cursor outside the window, and a
     * position outside is brought inside rather than reported, since the
     * Infocom games do it in passing. A position outside the margins goes to
     * the left margin of its line, as the opcode says.
     *
     * @return false if the number names no window
     */
    public boolean setCursor(int y, int x, int window) {
        flushWord();
        if (y == -1) {
            cursorVisible = false;
            return true;
        }
        if (y == -2) {
            cursorVisible = true;
            return true;
        }
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        target.cursorY = Math.clamp(y, 1, Math.max(target.height, 1));
        target.cursorX = Math.clamp(x, 1, Math.max(target.width, 1));
        keepInsideMargins(target);
        changed = true;
        return true;
    }

    /**
     * [zm op:get_cursor] The current window's cursor as y and x in units,
     * [zm 8.8.3.2.7] after flushing buffered text so that it is accurate.
     */
    public int[] cursor() {
        flushWord();
        return new int[] {current().cursorY, current().cursorX};
    }

    @Override
    public void setTextStyle(int style) {
        ZWindow window = current();
        window.style = style == 0 ? TextAttributes.ROMAN : window.style | (style & 0x0F);
    }

    /**
     * [zm op:buffer_mode] Left undefined in Version 6 by the standard; this
     * does what Frotz does and sets the current window's buffering attribute.
     */
    @Override
    public void setBuffering(boolean enabled) {
        flushWord();
        ZWindow window = current();
        window.attributes = enabled ? window.attributes | ZWindow.BUFFERING : window.attributes & ~ZWindow.BUFFERING;
    }

    /**
     * [zm op:set_colour] Sets a window's colors, with 0 meaning keep the
     * current one, 1 the default, and [zm 8.3.1] -1 the color under the
     * cursor.
     *
     * @return false if a number is not a color, or [zm 8.3.6] if transparent is
     *     asked for as a foreground, which is a diagnostic and is otherwise
     *     ignored
     */
    public boolean setColors(ScreenColor foreground, ScreenColor background, int window) {
        flushWord();
        ZWindow target = resolve(window);
        if (target == null || foreground == null || background == null
                || !foreground.isLegal(6) || !background.isLegal(6) || foreground == ScreenColor.TRANSPARENT) {
            return false;
        }

        TextAttributes under = cellUnderCursor(target).attributes();
        target.foreground = choose(foreground, target.foreground, screen.defaultForeground(), under.foreground());
        target.background = choose(background, target.background, screen.defaultBackground(), under.background());
        target.trueForeground = target.foreground.trueColor();
        target.trueBackground = target.background == ScreenColor.TRANSPARENT
                ? ScreenColor.TRUE_TRANSPARENT
                : target.background.trueColor();
        shareColors(target);
        return true;
    }

    private static ScreenColor choose(ScreenColor asked, ScreenColor current, ScreenColor fallback,
            ScreenColor underCursor) {
        return switch (asked) {
            case CURRENT -> current;
            case DEFAULT -> fallback;
            case UNDER_CURSOR -> underCursor;
            default -> asked;
        };
    }

    /**
     * [zm op:set_true_colour] Sets a window's colors from 15-bit values, shown
     * as the nearest standard colors, with the exact values kept for
     * [zm 8.8.3.2.8] the true color properties.
     *
     * @return false if the window doesn't exist or a value can't be a color
     */
    public boolean setTrueColors(int foreground, int background, int window) {
        flushWord();
        ZWindow target = resolve(window);
        if (target == null || foreground <= ScreenColor.TRUE_TRANSPARENT
                || background < ScreenColor.TRUE_TRANSPARENT) {
            return false;
        }

        TextAttributes under = cellUnderCursor(target).attributes();
        target.foreground = translate(foreground, target.foreground, screen.defaultForeground(), under.foreground());
        target.background = translate(background, target.background, screen.defaultBackground(), under.background());
        target.trueForeground = foreground >= 0 ? foreground : target.foreground.trueColor();
        if (background >= 0) {
            target.trueBackground = background;
        } else if (background == ScreenColor.TRUE_TRANSPARENT) {
            target.trueBackground = ScreenColor.TRUE_TRANSPARENT;
        } else {
            target.trueBackground = target.background.trueColor();
        }
        shareColors(target);
        return true;
    }

    private static ScreenColor translate(int trueColor, ScreenColor current, ScreenColor fallback,
            ScreenColor underCursor) {
        return switch (trueColor) {
            case ScreenColor.TRUE_DEFAULT -> fallback;
            case ScreenColor.TRUE_CURRENT -> current;
            case ScreenColor.TRUE_UNDER_CURSOR -> underCursor;
            case ScreenColor.TRUE_TRANSPARENT -> ScreenColor.TRANSPARENT;
            default -> ScreenColor.nearest(trueColor, 6);
        };
    }

    /**
     * [zm op:set_font] Selects a font for a window if it is available.
     *
     * @return the previous font, or 0 if the one asked for is unavailable or
     *     the window does not exist, or the current font when 0 is asked for
     */
    public int setFont(int font, int window) {
        ZWindow target = resolve(window);
        if (target == null) {
            return 0;
        }
        if (font == 0) {
            return target.font;
        }
        if (!isFontAvailable(font)) {
            return 0;
        }
        int previous = target.font;
        target.font = font;
        return previous;
    }

    /** [zm 8.1.2] Which fonts the frontend can show, as for the other versions. */
    public boolean isFontAvailable(int font) {
        return switch (font) {
            case TextAttributes.NORMAL_FONT -> true;
            case TextAttributes.CHARACTER_GRAPHICS_FONT ->
                screen.capabilities().contains(ScreenCapability.CHARACTER_GRAPHICS_FONT);
            case TextAttributes.FIXED_PITCH_FONT -> screen.capabilities().contains(ScreenCapability.FIXED_PITCH);
            default -> false;
        };
    }

    /**
     * [zm op:set_margins] Sets a window's margins, and if the cursor is now
     * outside them moves it to the left margin.
     *
     * @return false if the number names no window
     */
    public boolean setMargins(int left, int right, int window) {
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        flushWord();
        target.leftMargin = Math.max(left, 0);
        target.rightMargin = Math.max(right, 0);
        keepInsideMargins(target);
        return true;
    }

    /**
     * [zm op:move_window] Moves a window. Nothing on the screen changes; only
     * where the next thing goes.
     *
     * @return false if the number names no window
     */
    public boolean moveWindow(int window, int y, int x) {
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        flushWord();
        target.y = y;
        target.x = x;
        return true;
    }

    /**
     * [zm op:window_size] Resizes a window. [zm 8.8.3.4] A cursor left outside
     * goes to the left margin on the top line.
     *
     * @return false if the number names no window
     */
    public boolean windowSize(int window, int height, int width) {
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        flushWord();
        target.height = Math.max(height, 0);
        target.width = Math.max(width, 0);
        if (target.cursorY + fontHeight() - 1 > target.height || target.cursorX + fontWidth() - 1 > target.width) {
            resetCursor(target);
        }
        return true;
    }

    /**
     * [zm op:window_style] Changes a window's attributes: sets them outright
     * (0), sets the given bits (1), clears them (2), or flips them (3).
     *
     * @return false if the number names no window
     */
    public boolean windowStyle(int window, int flags, int operation) {
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        flushWord();
        int bits = flags & 0x0F;
        target.attributes = switch (operation) {
            case 1 -> target.attributes | bits;
            case 2 -> target.attributes & ~bits;
            case 3 -> target.attributes ^ bits;
            default -> bits;
        };
        return true;
    }

    /**
     * [zm op:get_wind_prop] Reads a window property, [zm 8.8.3.2.7] after
     * flushing buffered text so that the cursor is accurate.
     *
     * @return null if the window or property does not exist
     */
    public Integer property(int window, int property) {
        ZWindow target = resolve(window);
        if (target == null || property < 0 || property > 17) {
            return null;
        }
        flushWord();
        return target.property(property);
    }

    /**
     * [zm op:put_wind_prop] Writes a window property. Only 0 to 15 may be
     * written.
     *
     * @return false if the window or property does not exist or can't be
     *     written
     */
    public boolean putProperty(int window, int property, int value) {
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        flushWord();
        return target.putProperty(property, value);
    }

    /**
     * [zm op:output_stream] The width text has to fit in when wrapped as a
     * window would wrap it: the window's width less its margins, or the
     * screen's width for a number that names no window.
     */
    public int textWidth(int window) {
        ZWindow target = resolve(window);
        if (target == null) {
            return unitsWide();
        }
        return Math.max(target.width - target.leftMargin - target.rightMargin, 0);
    }

    /**
     * [zm op:scroll_window] Scrolls a window's contents up by the given number
     * of units, or down for a negative number, filling with the window's
     * background. [zm 8.8.3.6] Any window can be scrolled, whatever its
     * scrolling attribute.
     *
     * @return false if the number names no window
     */
    public boolean scrollWindow(int window, int units) {
        ZWindow target = resolve(window);
        if (target == null) {
            return false;
        }
        flushWord();
        scrollCells(target, units);
        changed = true;
        return true;
    }

    /** [zm 8.8.6] Whether pictures can be shown, which they can't yet. */
    public boolean picturesAvailable() {
        return false;
    }

    @Override
    public void prepareForInput(boolean suppressPaging) {
        flushWord();
        pagingSuppressed = suppressPaging;
        // [zm 8.8.3.2.6] The player has had a chance to read, so every window's
        // count of unread lines starts over.
        for (ZWindow window : windows) {
            if (window.lineCount != ZWindow.NEVER_PAUSE) {
                window.lineCount = 0;
            }
        }
        changed = true;
        sync();
    }

    /**
     * Records typed input at the cursor, since the frontend showed it as it was
     * typed and the cells and cursor must agree with what is on the screen.
     */
    @Override
    public void inputEnded(LineInput typed) {
        if (typed == null) {
            return;
        }
        quiet = true;
        try {
            for (int code : typed.text()) {
                int unicode = Zscii.toUnicode(code, 6, extraCharacters);
                if (unicode != Zscii.NONE) {
                    place((char) unicode, attributes());
                }
            }
            if (typed.terminator() == Zscii.NEWLINE) {
                newLineIn(current());
            }
        } finally {
            quiet = false;
        }
        changed = true;
    }

    @Override
    public void flush() {
        flushWord();
        flushStream();
        sync();
    }

    @Override
    public void finish() {
        flush();
    }

    // [zm 8.3] Under the Amiga rule, one window's new colors become every
    // window's, and every cell on the screen changes to match.
    private void shareColors(ZWindow source) {
        if (!sharedColors) {
            return;
        }
        for (ZWindow window : windows) {
            window.foreground = source.foreground;
            window.background = source.background;
            window.trueForeground = source.trueForeground;
            window.trueBackground = source.trueBackground;
        }
        ensureSize();
        ScreenColor background = source.background == ScreenColor.TRANSPARENT
                ? screen.defaultBackground()
                : source.background;
        for (Cell[] row : cells) {
            for (int column = 0; column < row.length; column++) {
                TextAttributes was = row[column].attributes();
                row[column] = new Cell(row[column].character(),
                        new TextAttributes(was.style(), source.foreground, background, was.font()));
            }
        }
        changed = true;
    }

    // The window a number names: 0 to 7, or -3 for the current one.
    private ZWindow resolve(int window) {
        if (window == CURRENT_WINDOW) {
            return current();
        }
        return window >= 0 && window < WINDOW_COUNT ? windows[window] : null;
    }

    private TextAttributes blankFor(ZWindow window) {
        ScreenColor background = window.background == ScreenColor.TRANSPARENT
                ? screen.defaultBackground()
                : window.background;
        return new TextAttributes(TextAttributes.ROMAN, window.foreground, background, window.font);
    }

    private static void resetCursor(ZWindow window) {
        window.cursorY = 1;
        window.cursorX = window.leftMargin + 1;
        if (window.lineCount != ZWindow.NEVER_PAUSE) {
            window.lineCount = 0;
        }
    }

    // [zm op:set_cursor] and [zm op:set_margins] A cursor outside the margins
    // goes to the left margin of its line.
    private void keepInsideMargins(ZWindow window) {
        if (window.cursorX < window.leftMargin + 1
                || window.cursorX + fontWidth() - 1 > window.width - window.rightMargin) {
            window.cursorX = window.leftMargin + 1;
        }
    }

    // The last usable x coordinate on the current line of a window, in
    // absolute units.
    private static int rightLimit(ZWindow window) {
        return window.x + window.width - 1 - window.rightMargin;
    }

    private static boolean fits(ZWindow window, int units) {
        return window.x + window.cursorX - 1 + units - 1 <= rightLimit(window);
    }

    private Cell cellUnderCursor(ZWindow window) {
        int row = rowOf(window.y + window.cursorY - 1);
        int column = columnOf(window.x + window.cursorX - 1);
        return row >= 0 && row < height() && column >= 0 && column < width()
                ? cells[row][column]
                : Cell.blank(blankFor(window));
    }

    // [zm 8.8.3.1.2] Places the buffered word: on a new line first if it would
    // otherwise spread across two and the window wraps.
    private void flushWord() {
        if (word.isEmpty()) {
            return;
        }
        ZWindow window = current();
        if (window.wraps() && !fits(window, word.size() * fontWidth()) && window.cursorX > window.leftMargin + 1) {
            newLineIn(window);
        }
        List<Character> characters = List.copyOf(word);
        List<TextAttributes> looks = List.copyOf(wordAttributes);
        word.clear();
        wordAttributes.clear();
        for (int i = 0; i < characters.size(); i++) {
            place(characters.get(i), looks.get(i));
        }
    }

    // A space that does not fit is swallowed rather than wrapped, so that the
    // next word starts the new line.
    private void placeSpace() {
        if (fits(current(), fontWidth())) {
            place(' ', attributes());
        }
    }

    // Puts one character at the cursor of the current window, wrapping or
    // dropping it when the line is full, and advances the cursor.
    private void place(char character, TextAttributes attributes) {
        ZWindow window = current();

        // Window 0 is the story's own voice: whatever else has gone wrong, the
        // game must still be able to talk. Zork Zero, right after a Double
        // Fanucci win, resizes window 0 to a size or position it can never
        // recover from, and prints its congratulations there. Rescuing it to
        // the full screen only when it is truly unusable costs nothing when the
        // game is behaving and saves the one case where it is not.
        if (window.number() == 0 && (window.width <= 0 || window.height <= 0)) {
            window.x = 1;
            window.y = 1;
            window.width = unitsWide();
            window.height = unitsHigh();
            resetCursor(window);
        }

        if (!fits(window, fontWidth())) {
            if (!window.wraps()) {
                // [zm 8.8.3.1.1] The cursor moves to the right margin and stays
                // there, and further text is ignored.
                window.cursorX = Math.max(window.width - window.rightMargin + 1, 1);
                return;
            }
            newLineIn(window);
            if (!fits(window, fontWidth())) {
                return;
            }
        }

        // [zm 8.8.3] Text is clipped to the window, which here means its width:
        // Zork Zero keeps its status text in a window five units high and
        // expects it to show, as Infocom's own interpreters showed it, so
        // height is not clipped, only the screen's edge.
        ensureSize();
        int row = rowOf(window.y + window.cursorY - 1);
        int column = columnOf(window.x + window.cursorX - 1);
        if (row >= 0 && row < height() && column >= 0 && column < width()) {
            // [zm 8.3.6] Transparent text takes whatever background is
            // already there.
            if (attributes.background() == ScreenColor.TRANSPARENT) {
                attributes = new TextAttributes(attributes.style(), attributes.foreground(),
                        cells[row][column].attributes().background(), attributes.font());
            }
            cells[row][column] = new Cell(character, attributes);
        }

        window.cursorX += fontWidth();
        changed = true;

        if (!quiet && !isGrid()) {
            stream(character, attributes, row);
        }
    }

    // [zm 8.8.3.2.2] The newline itself, with the interrupt countdown before
    // it, or [zm 8.8.3.2.2.1] after it for Zork Zero.
    private void newLineIn(ZWindow window) {
        if (!zorkZeroInterruptOrder) {
            countdown(window);
        }

        window.cursorX = window.leftMargin + 1;
        window.cursorY += fontHeight();

        if (window.cursorY + fontHeight() - 1 > window.height) {
            window.cursorY = Math.max(window.cursorY - fontHeight(), 1);
            if (window.scrolls()) {
                pauseIfDue(window);
                scrollCells(window, fontHeight());
            }
            // A window that doesn't scroll keeps its cursor on its last line,
            // as the upper window does before Version 6, and text printed
            // there overprints.
        }

        if (window.lineCount != ZWindow.NEVER_PAUSE) {
            window.lineCount++;
        }

        if (zorkZeroInterruptOrder) {
            countdown(window);
        }

        changed = true;

        if (!quiet && !isGrid()) {
            flushStream();
            screen.newLine();
            streamColumn = 0;
            streamRow = -1;
        }
    }

    private void countdown(ZWindow window) {
        if (window.interruptCountdown != 0 && --window.interruptCountdown == 0 && newlineInterrupt != null) {
            newlineInterrupt.accept(window.newlineInterruptRoutine);
        }
    }

    // [zm 8.8.3.2.6] The frontend pauses when a window is about to scroll away
    // lines the player has not had a chance to read.
    private void pauseIfDue(ZWindow window) {
        if (!isGrid() || pagingSuppressed || quiet || window.lineCount == ZWindow.NEVER_PAUSE) {
            return;
        }
        int lines = window.height / fontHeight();
        if (lines >= 2 && window.lineCount >= lines - 1) {
            changed = true;
            sync();
            screen.morePrompt();
            window.lineCount = 0;
        }
    }

    private void scrollCells(ZWindow window, int units) {
        ensureSize();
        int[] rect = cellRect(window);
        int top = rect[0];
        int left = rect[1];
        int rows = rect[2];
        int columns = rect[3];
        if (rows <= 0 || columns <= 0) {
            return;
        }

        int by = units / fontHeight();
        Cell blank = Cell.blank(blankFor(window));

        if (Math.abs(by) >= rows) {
            fillCells(top, left, rows, columns, blank);
            return;
        }

        if (by > 0) {
            for (int row = top; row < top + rows - by; row++) {
                System.arraycopy(cells[row + by], left, cells[row], left, columns);
            }
            fillCells(top + rows - by, left, by, columns, blank);
        } else if (by < 0) {
            by = -by;
            for (int row = top + rows - 1; row >= top + by; row--) {
                System.arraycopy(cells[row - by], left, cells[row], left, columns);
            }
            fillCells(top, left, by, columns, blank);
        }
    }

    // The cells a window covers, clipped to the screen, as top, left, rows,
    // and columns.
    private int[] cellRect(ZWindow window) {
        if (window.height <= 0 || window.width <= 0) {
            return new int[4];
        }
        int top = Math.max(rowOf(window.y), 0);
        int left = Math.max(columnOf(window.x), 0);
        int bottom = Math.min(lastRowOf(window.y, window.height), height() - 1);
        int right = Math.min(lastColumnOf(window.x, window.width), width() - 1);
        return bottom < top || right < left
                ? new int[4]
                : new int[] {top, left, bottom - top + 1, right - left + 1};
    }

    // The cell a character at a position in units lands in: the one holding the
    // character's middle, so that a character straddling two cells goes where
    // most of it is. Zork Zero keeps a status band five units high and starts
    // its text at unit 6, and the middle rule puts the band's text in the first
    // row and the text's first line in the second, as the pixels would.
    private int rowOf(int unitsY) {
        return Math.floorDiv(unitsY - 1 + fontHeight() / 2, fontHeight());
    }

    private int columnOf(int unitsX) {
        return Math.floorDiv(unitsX - 1 + fontWidth() / 2, fontWidth());
    }

    // The last row or column a window covers: that of the last whole character
    // that fits inside it.
    private int lastRowOf(int unitsY, int unitsHigh) {
        return rowOf(Math.max(unitsY + unitsHigh - fontHeight(), unitsY));
    }

    private int lastColumnOf(int unitsX, int unitsWide) {
        return columnOf(Math.max(unitsX + unitsWide - fontWidth(), unitsX));
    }

    // The frontend may have changed size since the cells were made, as a
    // terminal does when its window is dragged. The cells follow, and what
    // still fits is kept; the windows stay as the game laid them out, since
    // they are the game's to move.
    private void ensureSize() {
        if (cells.length == height() && cells[0].length == width()) {
            return;
        }
        Cell[][] resized = newCells(width(), height());
        Cell blank = Cell.blank(blankFor(windows[0]));
        for (int row = 0; row < height(); row++) {
            Arrays.fill(resized[row], blank);
            if (row < cells.length) {
                System.arraycopy(cells[row], 0, resized[row], 0, Math.min(width(), cells[row].length));
            }
        }
        cells = resized;
        changed = true;
    }

    private void fillCells(int top, int left, int rows, int columns, Cell cell) {
        ensureSize();
        for (int row = Math.max(top, 0); row < Math.min(top + rows, height()); row++) {
            int from = Math.max(left, 0);
            int to = Math.min(left + columns, width());
            if (to > from) {
                Arrays.fill(cells[row], from, to, cell);
            }
        }
    }

    private static Cell[][] newCells(int width, int height) {
        return new Cell[height][width];
    }

    // For a frontend that takes text as a stream rather than painting the
    // grid: text is sent as it is placed, with a line break whenever the
    // cursor has moved to another row since the last text.
    private void stream(char character, TextAttributes attributes, int row) {
        if (streamRow != row && streamColumn > 0) {
            flushStream();
            screen.newLine();
            streamColumn = 0;
        }
        if (!streamRun.isEmpty() && !streamAttributes.equals(attributes)) {
            flushStream();
        }
        streamAttributes = attributes;
        streamRun.append(character);
        streamRow = row;
        streamColumn++;
    }

    private void flushStream() {
        if (!streamRun.isEmpty()) {
            screen.print(streamRun.toString(), streamAttributes);
            streamRun.setLength(0);
        }
    }

    private void sync() {
        if (!changed) {
            return;
        }
        changed = false;
        flushStream();
        screen.updateWindows(this);
    }
}
