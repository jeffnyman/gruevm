package io.github.jeffnyman.gruevm.zmachine.text;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Translates Z-characters 6 to 31 into ZSCII, for each of the three alphabets.
 *
 * <p>[zm 3.5] Z-characters 0 to 5 have fixed meanings that depend on the
 * version, and everything from 6 upward goes through a table like this one.
 * [zm 3.5.3] Versions 2 to 4 use a fixed table, [zm 3.5.4] Version 1 differs
 * from it only in the A2 row, and [zm 3.5.5] from Version 5 a story file may
 * supply its own table through the header.
 *
 * <p>Z-character 6 in A2 is never looked up here. [zm 3.4] It's the ZSCII
 * escape, and the decoder acts on it before consulting the table. Its slot
 * holds 0 so that a stray lookup produces a null rather than a letter.
 */
public final class AlphabetTable {
    /** The lowest Z-character the table covers. */
    public static final int FIRST_Z_CHARACTER = 6;

    /** The highest Z-character the table covers. */
    public static final int LAST_Z_CHARACTER = 31;

    /** Entries per alphabet, which is Z-characters 6 to 31. */
    public static final int ENTRIES_PER_ALPHABET = LAST_Z_CHARACTER - FIRST_Z_CHARACTER + 1;

    /** [zm 3.5.5.1] The size of a table in memory: three blocks of 26. */
    public static final int LENGTH_IN_BYTES = 3 * ENTRIES_PER_ALPHABET;

    private static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    /**
     * [zm 3.5.3] The table for Versions 2 to 4, which also serves any later
     * version that doesn't supply its own. The A2 row begins with the escape
     * slot, then a newline for Z-character 7, then the 24 punctuation
     * characters and digits.
     */
    public static final AlphabetTable DEFAULT = new AlphabetTable(
            ascii(LOWER + UPPER + "\0\r" + "0123456789.,!?_#'\"/\\-:()"));

    /**
     * [zm 3.5.4] The table for Version 1, whose A2 row has no newline
     * (Z-character 1 is the newline in that version) and uses the room for a
     * less-than sign instead.
     */
    public static final AlphabetTable VERSION_1 = new AlphabetTable(
            ascii(LOWER + UPPER + "\0" + "0123456789.,!?_#'\"/\\<-:()"));

    private final byte[] zscii;

    private AlphabetTable(byte[] zscii) {
        this.zscii = zscii;
    }

    /**
     * Picks the table a story file uses.
     *
     * <p>[zm 3.5.5] From Version 5, a non-zero word at $34 in the header is the
     * byte address of a table specific to the story file. Before Version 5 that
     * word isn't consulted, whatever it holds.
     */
    public static AlphabetTable forStory(StoryHeader header, ZMemory memory) {
        Objects.requireNonNull(header, "header");
        Objects.requireNonNull(memory, "memory");

        if (header.version() == 1) {
            return VERSION_1;
        }
        if (header.version() < 5 || header.alphabetTableAddress() == 0) {
            return DEFAULT;
        }
        return read(memory, header.alphabetTableAddress());
    }

    /**
     * Reads a story file's own table from memory.
     *
     * <p>[zm 3.5.5.1] The table is 78 bytes, three blocks of 26 ZSCII values
     * for Z-characters 6 to 31 of A0, A1, and A2 in that order. Whatever the
     * block for A2 says about its first two entries, Z-character 6 is still the
     * escape and Z-character 7 is still a newline, so those two are overwritten
     * here rather than trusted.
     */
    public static AlphabetTable read(ZMemory memory, int address) {
        byte[] zscii = memory.copyOf(address, LENGTH_IN_BYTES);
        zscii[index(Alphabet.A2, 6)] = 0;
        zscii[index(Alphabet.A2, 7)] = (byte) Zscii.NEWLINE;
        return new AlphabetTable(zscii);
    }

    /** The ZSCII value for {@code zCharacter}, from 6 to 31, in {@code alphabet}. */
    public int zscii(Alphabet alphabet, int zCharacter) {
        if (zCharacter < FIRST_Z_CHARACTER || zCharacter > LAST_Z_CHARACTER) {
            throw new IllegalArgumentException("Z-character must be 6 to 31: " + zCharacter);
        }
        return zscii[index(alphabet, zCharacter)] & 0xFF;
    }

    private static int index(Alphabet alphabet, int zCharacter) {
        return (alphabet.ordinal() * ENTRIES_PER_ALPHABET) + (zCharacter - FIRST_Z_CHARACTER);
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
