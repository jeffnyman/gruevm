package io.github.jeffnyman.gruevm.zmachine.text;

import java.util.Objects;

/**
 * The Z-Machine's character set, and the rules for turning one of its codes
 * into something displayable.
 *
 * <p>[zm 3.8] ZSCII codes are 10-bit values, 0 to 1023, though [zm 3.8.1]
 * everything from 256 up is undefined, so it's an 8-bit code in practice.
 * Some codes exist only for input and some only for output.
 */
public final class Zscii {
    /** [zm 3.8.2.1] Output only, and has no effect on any stream. */
    public static final int NULL = 0;

    /** [zm 3.8.2.2] Input only. */
    public static final int DELETE = 8;

    /** [zm 3.8.2.3] Output only, and only in Version 6. */
    public static final int TAB = 9;

    /** [zm 3.8.2.4] Output only, and only in Version 6. */
    public static final int SENTENCE_SPACE = 11;

    /** [zm 3.8.2.5] Input and output. */
    public static final int NEWLINE = 13;

    /** [zm 3.8.2.6] Input only. */
    public static final int ESCAPE = 27;

    /** [zm 3.8.3] The first of the codes that agree with ASCII. */
    public static final int SPACE = 32;

    /** [zm 3.8.3] The last of the codes that agree with ASCII. */
    public static final int TILDE = 126;

    /** The value {@link #toUnicode} gives for a code that prints nothing. */
    public static final int NONE = -1;

    private Zscii() {}

    /**
     * The character a ZSCII code prints as, or {@link #NONE} if the code isn't
     * defined for output.
     *
     * <p>This is a plain text rendering. The Version 6 tab and sentence space
     * become an ordinary tab and space, which loses the typographic intent but
     * is the least wrong thing a string can hold.
     *
     * <p>Undefined codes print nothing rather than some substitute, because a
     * corrupt string printed as text can otherwise emit control codes.
     */
    public static int toUnicode(int zscii, int version, UnicodeTranslationTable extraCharacters) {
        Objects.requireNonNull(extraCharacters, "extraCharacters");

        if (zscii == NULL) {
            // [zm 3.8.2.1] Defined for output, but prints nothing.
            return NONE;
        }
        if (zscii == TAB) {
            // [zm 3.8.2.3] A paragraph indent at the start of a line, a space
            // elsewhere, and only in Version 6.
            return version == 6 ? '\t' : NONE;
        }
        if (zscii == SENTENCE_SPACE) {
            // [zm 3.8.2.4] A wider gap between sentences, Version 6.
            return version == 6 ? ' ' : NONE;
        }
        if (zscii == NEWLINE) {
            // [zm 3.8.2.5]
            return '\n';
        }
        if (zscii >= SPACE && zscii <= TILDE) {
            // [zm 3.8.3] These agree with ASCII, and so with Unicode.
            return zscii;
        }
        if (zscii >= UnicodeTranslationTable.FIRST_ZSCII && zscii <= UnicodeTranslationTable.LAST_ZSCII) {
            // [zm 3.8.5] Whatever the story's translation table says, except
            // that [zm 3.8.5.4.5] control codes must not be used, so a table
            // that names one is treated as if it had left the entry undefined.
            int unicode = extraCharacters.unicodeFor(zscii);
            return unicode == NONE || isControlCode(unicode) ? NONE : unicode;
        }

        // [zm 3.8.2] Codes 1 to 31 other than those above, [zm 3.8.3.1] 127
        // and 128, [zm 3.8.4] the input-only keys from 129 to 154, [zm 3.8.6]
        // the clicks at 252 to 254, [zm 3.8.7] 255, and [zm 3.8.1] everything
        // from 256 up.
        return NONE;
    }

    /**
     * [zm 3.8] Whether a code is defined for both input and output: the ASCII
     * range and the extra characters.
     */
    public static boolean isDefinedForInputAndOutput(int zscii) {
        return (zscii >= SPACE && zscii <= TILDE)
                || (zscii >= UnicodeTranslationTable.FIRST_ZSCII && zscii <= UnicodeTranslationTable.LAST_ZSCII);
    }

    /**
     * The ZSCII code for a Unicode character, or {@link #NONE} if there's none.
     *
     * <p>Line feed and carriage return are the newline, backspace and delete
     * are delete, and escape is escape. [zm 3.8.3] The ASCII range is itself,
     * and [zm 3.8.5] anything else is whatever the translation table gives it.
     */
    public static int fromUnicode(char unicode, UnicodeTranslationTable extraCharacters) {
        Objects.requireNonNull(extraCharacters, "extraCharacters");
        return switch (unicode) {
            case 0x0A, 0x0D -> NEWLINE;
            case 0x08, 0x7F -> DELETE;
            case 0x1B -> ESCAPE;
            default -> unicode >= SPACE && unicode <= TILDE ? unicode : extraCharacters.zsciiFor(unicode);
        };
    }

    // [zm 3.8.5.4.5] U+0000 to U+001F and U+007F to U+009F.
    private static boolean isControlCode(int c) {
        return c < 0x20 || (c >= 0x7F && c <= 0x9F);
    }
}
