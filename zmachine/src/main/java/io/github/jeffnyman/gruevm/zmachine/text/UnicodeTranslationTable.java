package io.github.jeffnyman.gruevm.zmachine.text;

import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.Objects;

/**
 * Says what the "extra characters", ZSCII 155 to 251, look like, by giving each
 * one a Unicode code point.
 *
 * <p>[zm 3.8.5] Different story files want different things from this range:
 * accented Latin letters, other alphabets, symbols. [zm 3.8.5.1] Each is named
 * by a 16-bit Unicode code, and nothing outside the Basic Multilingual Plane is
 * reachable. [zm 3.8.5.2] Versions 1 to 4 always use the default table; from
 * Version 5 a story file may supply its own.
 */
public final class UnicodeTranslationTable {
    /** The first ZSCII code the table can define. */
    public static final int FIRST_ZSCII = 155;

    /** The last ZSCII code the table can define. */
    public static final int LAST_ZSCII = 251;

    /**
     * [zm 3.8.5] The most entries a table can hold, since ZSCII 252 to 254 are
     * input codes and 255 is reserved.
     */
    public static final int MAXIMUM_ENTRIES = LAST_ZSCII - FIRST_ZSCII + 1;

    /**
     * [zm 3.8.5.3] The default table, which covers ZSCII 155 to 223 with the
     * accented letters and punctuation of ISO 8859-1 plus the two oe ligatures.
     */
    public static final UnicodeTranslationTable DEFAULT = new UnicodeTranslationTable((""
            + "äöüÄÖÜß»«"   // 155 to 163
            + "ëïÿËÏ"       // 164 to 168
            + "áéíóúýÁÉÍÓÚÝ" // 169 to 180
            + "àèìòùÀÈÌÒÙ"   // 181 to 190
            + "âêîôûÂÊÎÔÛ"   // 191 to 200
            + "åÅøØãñõÃÑÕ"   // 201 to 210
            + "æÆçÇþðÞÐ"     // 211 to 218
            + "£œŒ¡¿"        // 219 to 223
            ).toCharArray());

    private final char[] unicode;

    private UnicodeTranslationTable(char[] unicode) {
        this.unicode = unicode;
    }

    /**
     * Picks the table a story file uses.
     *
     * <p>[zm 3.8.5.2] Under Versions 1 to 4 the default table is always used.
     * From Version 5, if word 3 of the header extension table is present and
     * non-zero, it's the byte address of the story's own table.
     */
    public static UnicodeTranslationTable forStory(StoryHeader header, ZMemory memory) {
        Objects.requireNonNull(header, "header");
        Objects.requireNonNull(memory, "memory");

        if (header.version() < 5) {
            return DEFAULT;
        }
        int address = header.unicodeTranslationTableAddress();
        return address == 0 ? DEFAULT : read(memory, address);
    }

    /**
     * Reads a story file's own table from memory.
     *
     * <p>[zm 3.8.5.2.1] One byte giving a count N, then N words. [zm 3.8.5.2.2]
     * That defines ZSCII 155 to 155+N-1, and N may be zero. [zm 3.8.5.2.3] Each
     * word is the Unicode code for the next ZSCII value in turn.
     *
     * @throws StoryFormatException if the table claims more entries than the
     *     extra character range has room for
     */
    public static UnicodeTranslationTable read(ZMemory memory, int address) {
        int count = memory.readByte(address);
        if (count > MAXIMUM_ENTRIES) {
            throw new StoryFormatException("A Unicode translation table can define at most " + MAXIMUM_ENTRIES
                    + " characters, but this one claims " + count + ".");
        }

        char[] unicode = new char[count];
        for (int i = 0; i < count; i++) {
            unicode[i] = (char) memory.readWord(address + 1 + (i * 2));
        }
        return new UnicodeTranslationTable(unicode);
    }

    /** The number of ZSCII codes this table defines, starting at 155. */
    public int size() {
        return unicode.length;
    }

    /** The Unicode character for an extra character, or {@link Zscii#NONE} if the table doesn't define it. */
    public int unicodeFor(int zscii) {
        int index = zscii - FIRST_ZSCII;
        return index < 0 || index >= unicode.length ? Zscii.NONE : unicode[index];
    }

    /** The ZSCII code for a Unicode character, or {@link Zscii#NONE} if the table has none. */
    public int zsciiFor(char character) {
        for (int i = 0; i < unicode.length; i++) {
            if (unicode[i] == character) {
                return FIRST_ZSCII + i;
            }
        }
        return Zscii.NONE;
    }
}
