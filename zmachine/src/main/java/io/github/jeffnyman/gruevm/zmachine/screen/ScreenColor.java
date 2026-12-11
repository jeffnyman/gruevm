package io.github.jeffnyman.gruevm.zmachine.screen;

/**
 * [zm 8.3.1] The colors a game names by number.
 *
 * <p>Numbers 10 to 12 and 15, and -1 for the color under the cursor, exist only
 * in Version 6.
 */
public enum ScreenColor {
    /** -1: the color under the cursor, Version 6 only. */
    UNDER_CURSOR(-1),
    /** 0: the current color. */
    CURRENT(0),
    /** 1: the default color. */
    DEFAULT(1),
    /** 2. */
    BLACK(2),
    /** 3. */
    RED(3),
    /** 4. */
    GREEN(4),
    /** 5. */
    YELLOW(5),
    /** 6. */
    BLUE(6),
    /** 7. */
    MAGENTA(7),
    /** 8. */
    CYAN(8),
    /** 9. */
    WHITE(9),
    /** 10, Version 6 only. */
    LIGHT_GRAY(10),
    /** 11, Version 6 only. */
    MEDIUM_GRAY(11),
    /** 12, Version 6 only. */
    DARK_GRAY(12),
    /** 15, Version 6 only. */
    TRANSPARENT(15);

    /** [zm 8.3.7] The true color that means the default. */
    public static final int TRUE_DEFAULT = -1;
    /** [zm 8.3.7] The true color that means the current color. */
    public static final int TRUE_CURRENT = -2;
    /** [zm 8.3.7] The true color that means the color under the cursor, in Version 6. */
    public static final int TRUE_UNDER_CURSOR = -3;
    /** [zm 8.3.7] The true color that means transparent, in Version 6. */
    public static final int TRUE_TRANSPARENT = -4;

    // [zm 8.3.1] The recommended equivalences, in color number order from
    // black (2) to dark gray (12).
    private static final int[] TRUE_COLORS = {
        0x0000, 0x001D, 0x0340, 0x03BD, 0x59A0, 0x7C1F, 0x77A0, 0x7FFF, 0x5AD6, 0x4631, 0x2D6B,
    };

    private final int number;

    ScreenColor(int number) {
        this.number = number;
    }

    /** The color's number. */
    public int number() {
        return number;
    }

    /** The color with {@code number}, or null if there's none. */
    public static ScreenColor of(int number) {
        for (ScreenColor color : values()) {
            if (color.number == number) {
                return color;
            }
        }
        return null;
    }

    /** Whether this is a color rather than current, default, under-cursor, or transparent. */
    public boolean isActualColor() {
        return number >= BLACK.number && number <= DARK_GRAY.number;
    }

    /** [zm 8.3.1] Whether a game in {@code version} may ask for this color. */
    public boolean isLegal(int version) {
        return switch (this) {
            case CURRENT, DEFAULT, BLACK, RED, GREEN, YELLOW, BLUE, MAGENTA, CYAN, WHITE -> true;
            case LIGHT_GRAY, MEDIUM_GRAY, DARK_GRAY, TRANSPARENT, UNDER_CURSOR -> version == 6;
        };
    }

    /**
     * [zm 8.3.1] The true color recommended for this one.
     *
     * @throws IllegalStateException if this isn't an actual color
     */
    public int trueColor() {
        if (!isActualColor()) {
            throw new IllegalStateException("Only an actual color has a true color: " + this);
        }
        return TRUE_COLORS[number - BLACK.number];
    }

    /** [zm 8.3.7.1] The legal color nearest to a true color. */
    public static ScreenColor nearest(int trueColor, int version) {
        ScreenColor best = BLACK;
        int bestDistance = Integer.MAX_VALUE;
        for (ScreenColor color : values()) {
            if (!color.isActualColor() || !color.isLegal(version)) {
                continue;
            }
            int other = color.trueColor();
            int red = (trueColor & 0x1F) - (other & 0x1F);
            int green = ((trueColor >> 5) & 0x1F) - ((other >> 5) & 0x1F);
            int blue = ((trueColor >> 10) & 0x1F) - ((other >> 10) & 0x1F);
            int distance = red * red + green * green + blue * blue;
            if (distance < bestDistance) {
                best = color;
                bestDistance = distance;
            }
        }
        return best;
    }
}
