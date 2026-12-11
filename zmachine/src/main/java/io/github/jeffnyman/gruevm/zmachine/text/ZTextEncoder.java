package io.github.jeffnyman.gruevm.zmachine.text;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Encodes a word the way the dictionary stores it, so that typed input can be
 * matched against dictionary entries.
 *
 * <p>[zm 3.7] Encoding for the dictionary isn't the reverse of printing.
 * Abbreviations are never used, the result is exactly 6 Z-characters in
 * Versions 1 to 3 and 9 from Version 4, anything longer is cut off even in the
 * middle of a multi-Z-character construction, and the padding character must be
 * 5. An encoder that's wrong here doesn't print anything odd; it just never
 * matches the words in the game's dictionary.
 *
 * <p>The encoder doesn't convert to lower case. [zm 3.7] says typed text should
 * be, and the lexer does that before encoding. Keeping it out of here means a
 * dictionary entry can be decoded and re-encoded to exactly its original bytes.
 */
public final class ZTextEncoder {
    private final int version;
    private final AlphabetTable alphabets;

    /** An encoder for the given version, using {@code alphabets}. */
    public ZTextEncoder(int version, AlphabetTable alphabets) {
        this.version = version;
        this.alphabets = Objects.requireNonNull(alphabets, "alphabets");
    }

    /** The encoder for a story file, using whatever alphabet table its text decoder uses. */
    public static ZTextEncoder forStory(StoryHeader header, ZMemory memory) {
        Objects.requireNonNull(header, "header");
        return new ZTextEncoder(header.version(), AlphabetTable.forStory(header, memory));
    }

    /** [zm 3.7] The fixed number of Z-characters in an encoded word: 6 in Versions 1 to 3, 9 from Version 4. */
    public int zCharacterCount() {
        return version <= 3 ? 6 : 9;
    }

    /** [zm 13.3] and [zm 13.4] The encoded word's size in bytes: 4 or 6. */
    public int encodedLength() {
        return zCharacterCount() / 3 * 2;
    }

    /**
     * Encodes ASCII text. Anything outside ASCII has no single ZSCII code
     * without a translation table, so it's refused here; pass ZSCII codes to
     * the other forms for that.
     */
    public byte[] encodeWord(String text) {
        Objects.requireNonNull(text, "text");
        int[] zscii = new int[text.length()];
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 127) {
                throw new IllegalArgumentException("Only ASCII can be encoded from a string; pass ZSCII codes instead.");
            }
            zscii[i] = c;
        }
        return encodeWord(zscii);
    }

    /** Encodes a word given as 8-bit ZSCII, which is what a text buffer holds. */
    public byte[] encodeWord(byte[] zscii) {
        int[] wide = new int[zscii.length];
        for (int i = 0; i < zscii.length; i++) {
            wide[i] = zscii[i] & 0xFF;
        }
        return encodeWord(wide);
    }

    /**
     * Encodes a word given as ZSCII codes.
     *
     * <p>[zm 3.8] ZSCII codes are ten-bit values, and [zm 3.4] the escape carries
     * all ten bits, even though [zm 3.8.1] nothing above 255 is defined. Inform
     * has been known to put such codes in a dictionary anyway, so a decoded
     * entry has to be re-encodable without loss, which is why this takes
     * {@code int}s.
     */
    public byte[] encodeWord(int[] zscii) {
        int limit = zCharacterCount();
        List<Integer> zCharacters = new ArrayList<>(limit + 4);

        // [zm 3.2.2] In Versions 1 and 2 a shift lock changes which alphabet is
        // in force. From Version 3 nothing does, so this stays A0 and every
        // non-A0 character costs a shift.
        Alphabet locked = Alphabet.A0;

        for (int i = 0; i < zscii.length && zCharacters.size() < limit; i++) {
            Placement placement = classify(zscii[i]);

            if (placement.alphabet() != locked) {
                if (version <= 2) {
                    // [zm 3.7.1] Use a shift lock rather than a single shift
                    // when the next character comes from the same alphabet as
                    // this one. Both kinds are relative to the alphabet in
                    // force: forward one is 2 or 4, forward two is 3 or 5.
                    int forward = ((placement.alphabet().ordinal() - locked.ordinal()) + 3) % 3;
                    boolean nextIsSame = i + 1 < zscii.length
                            && classify(zscii[i + 1]).alphabet() == placement.alphabet();
                    if (nextIsSame) {
                        zCharacters.add(3 + forward);
                        locked = placement.alphabet();
                    } else {
                        zCharacters.add(1 + forward);
                    }
                } else {
                    // [zm 3.2.3] Absolute single shifts: 4 for A1 and 5 for A2.
                    zCharacters.add(placement.alphabet() == Alphabet.A1 ? 4 : 5);
                }
            }

            if (placement.zCharacter() < 0) {
                // [zm 3.4] Not in any alphabet, so the ZSCII escape: 6 in A2,
                // then the top five bits, then the bottom five.
                zCharacters.add(6);
                zCharacters.add(zscii[i] >> 5);
                zCharacters.add(zscii[i] & 0x1F);
            } else {
                zCharacters.add(placement.zCharacter());
            }
        }

        // [zm 3.7] Cut to the fixed length, leaving any construction that didn't
        // fit incomplete rather than omitting it, and pad with 5s.
        while (zCharacters.size() > limit) {
            zCharacters.removeLast();
        }
        while (zCharacters.size() < limit) {
            zCharacters.add(5);
        }

        return pack(zCharacters);
    }

    // Where a ZSCII code is found: an alphabet and a Z-character, or A2 with -1
    // for a code that's in none of them and needs the escape.
    private record Placement(Alphabet alphabet, int zCharacter) {}

    // Searches A0 first, so that a character present in more than one table
    // gets the cheapest encoding.
    private Placement classify(int zscii) {
        for (Alphabet alphabet : Alphabet.values()) {
            // [zm 3.4] Z-character 6 of A2 is the escape, not a character, so
            // its slot in the table is never a match.
            int first = alphabet == Alphabet.A2 ? 7 : AlphabetTable.FIRST_Z_CHARACTER;
            for (int z = first; z <= AlphabetTable.LAST_Z_CHARACTER; z++) {
                if (alphabets.zscii(alphabet, z) == zscii) {
                    return new Placement(alphabet, z);
                }
            }
        }
        return new Placement(Alphabet.A2, -1);
    }

    // [zm 3.2] Three Z-characters to a word, most significant first, and the
    // top bit set on the last word.
    private byte[] pack(List<Integer> zCharacters) {
        int count = zCharacterCount();
        byte[] bytes = new byte[encodedLength()];
        for (int i = 0; i < count; i += 3) {
            int word = (zCharacters.get(i) << 10) | (zCharacters.get(i + 1) << 5) | zCharacters.get(i + 2);
            if (i + 3 == count) {
                word |= 0x8000;
            }
            bytes[i / 3 * 2] = (byte) (word >>> 8);
            bytes[(i / 3 * 2) + 1] = (byte) word;
        }
        return bytes;
    }
}
