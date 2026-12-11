package io.github.jeffnyman.gruevm.zmachine.screen;

/**
 * How a run of text looks: its style, colors, and font.
 *
 * @param style [zm 8.7.1] a combination of {@link #REVERSE_VIDEO},
 *     {@link #BOLD}, {@link #ITALIC}, and {@link #FIXED_PITCH}, or
 *     {@link #ROMAN} for none
 * @param foreground the text color
 * @param background the color behind it
 * @param font [zm 8.1.2] the font number
 */
public record TextAttributes(int style, ScreenColor foreground, ScreenColor background, int font) {
    /** [zm op:set_text_style] No style at all. */
    public static final int ROMAN = 0;
    /** Reverse video. */
    public static final int REVERSE_VIDEO = 1;
    /** Bold. */
    public static final int BOLD = 2;
    /** Italic. */
    public static final int ITALIC = 4;
    /** Fixed pitch. */
    public static final int FIXED_PITCH = 8;

    /** [zm 8.1.2] The normal font. */
    public static final int NORMAL_FONT = 1;
    /** The picture font, which is never available. */
    public static final int PICTURE_FONT = 2;
    /** [zm 16] The character graphics font. */
    public static final int CHARACTER_GRAPHICS_FONT = 3;
    /** The fixed-pitch font. */
    public static final int FIXED_PITCH_FONT = 4;

    /** Whether the text is in a fixed-pitch style or font. */
    public boolean isFixedPitch() {
        return (style & FIXED_PITCH) != 0 || font == FIXED_PITCH_FONT;
    }

    /** These attributes with another style. */
    public TextAttributes withStyle(int newStyle) {
        return new TextAttributes(newStyle, foreground, background, font);
    }
}
