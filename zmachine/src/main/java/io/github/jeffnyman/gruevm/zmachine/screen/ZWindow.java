package io.github.jeffnyman.gruevm.zmachine.screen;

/**
 * [zm 8.8.3] One of Version 6's eight windows: where it is, its cursor and
 * margins, its newline interrupt, how text in it looks, and its attributes,
 * all measured in units.
 */
public final class ZWindow {
    /** [zm 8.8.3.1.1] The window wraps text at its right margin. */
    public static final int WRAPPING = 1;
    /** [zm 8.8.3.1.3] The window scrolls when text reaches its bottom. */
    public static final int SCROLLING = 1 << 1;
    /** [zm 8.8.3.1.4] Text printed in the window is copied to the transcript. */
    public static final int TRANSCRIPT = 1 << 2;
    /** [zm 8.8.3.1.2] The window buffers text a word at a time. */
    public static final int BUFFERING = 1 << 3;

    /** [zm 8.8.3.2.6] A line count that means never pause. */
    public static final int NEVER_PAUSE = -999;

    private final int number;
    int y = 1;
    int x = 1;
    int height;
    int width;
    int cursorY = 1;
    int cursorX = 1;
    int leftMargin;
    int rightMargin;
    int newlineInterruptRoutine;
    int interruptCountdown;
    int style;
    ScreenColor foreground;
    ScreenColor background;
    int font = TextAttributes.NORMAL_FONT;
    int fontWidth = 1;
    int fontHeight = 1;
    int attributes;
    int lineCount;
    int trueForeground;
    int trueBackground;

    ZWindow(int number) {
        this.number = number;
    }

    /** The window's number, 0 to 7. */
    public int number() {
        return number;
    }

    /** [zm 8.8.3.2.1] The top edge, in units from 1. */
    public int y() {
        return y;
    }

    /** [zm 8.8.3.2.1] The left edge, in units from 1. */
    public int x() {
        return x;
    }

    /** [zm 8.8.3.2.1] The height in units. */
    public int height() {
        return height;
    }

    /** [zm 8.8.3.2.1] The width in units. */
    public int width() {
        return width;
    }

    /** [zm 8.8.3.2.1] The cursor's line, in units from the window's top. */
    public int cursorY() {
        return cursorY;
    }

    /** [zm 8.8.3.2.1] The cursor's column, in units from the window's left. */
    public int cursorX() {
        return cursorX;
    }

    /** The current font. */
    public int font() {
        return font;
    }

    /** [zm 8.8.3.1] The attribute bits. */
    public int attributes() {
        return attributes;
    }

    /** The first unit below the window. */
    public int bottom() {
        return y + height;
    }

    /** The first unit to the window's right. */
    public int right() {
        return x + width;
    }

    boolean wraps() {
        return (attributes & WRAPPING) != 0;
    }

    boolean scrolls() {
        return (attributes & SCROLLING) != 0;
    }

    boolean copiesToTranscript() {
        return (attributes & TRANSCRIPT) != 0;
    }

    boolean buffers() {
        return (attributes & BUFFERING) != 0;
    }

    /**
     * [zm 8.8.3.2] A property by number.
     *
     * @throws IllegalArgumentException for a number outside 0 to 17
     */
    public int property(int property) {
        return switch (property) {
            case 0 -> y;
            case 1 -> x;
            case 2 -> height;
            case 3 -> width;
            case 4 -> cursorY;
            case 5 -> cursorX;
            case 6 -> leftMargin;
            case 7 -> rightMargin;
            case 8 -> newlineInterruptRoutine;
            case 9 -> interruptCountdown;
            case 10 -> style;
            case 11 -> (background.number() << 8) | (foreground.number() & 0xFF);
            case 12 -> font;
            case 13 -> (fontHeight << 8) | (fontWidth & 0xFF);
            case 14 -> attributes;
            case 15 -> lineCount;
            case 16 -> trueForeground;
            case 17 -> trueBackground;
            default -> throw new IllegalArgumentException("Window properties are numbered 0 to 17: " + property);
        };
    }

    /**
     * [zm op:put_wind_prop] Writes a property. Only 0 to 15 can be written.
     *
     * @return false for a property that can't be written
     */
    boolean putProperty(int property, int value) {
        switch (property) {
            case 0 -> y = value;
            case 1 -> x = value;
            case 2 -> height = value;
            case 3 -> width = value;
            case 4 -> cursorY = value;
            case 5 -> cursorX = value;
            case 6 -> leftMargin = value;
            case 7 -> rightMargin = value;
            case 8 -> newlineInterruptRoutine = value & 0xFFFF;
            case 9 -> interruptCountdown = value;
            case 10 -> style = value & 0x0F;
            case 11 -> {
                foreground = colorOf((byte) value);
                background = colorOf((byte) (value >> 8));
            }
            case 12 -> font = value;
            case 13 -> {
                fontWidth = value & 0xFF;
                fontHeight = (value >> 8) & 0xFF;
            }
            case 14 -> attributes = value & 0x0F;
            case 15 -> lineCount = value;
            default -> {
                return false;
            }
        }
        return true;
    }

    // A color number written straight into property 11 need not name a color,
    // and is kept as the nearest thing there is: the current color.
    private ScreenColor colorOf(int number) {
        ScreenColor color = ScreenColor.of(number);
        return color == null ? ScreenColor.CURRENT : color;
    }
}
