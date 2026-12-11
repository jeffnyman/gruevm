package io.github.jeffnyman.gruevm.zmachine.lexing;

import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextEncoder;
import java.util.Arrays;
import java.util.Objects;

/**
 * A dictionary table: the word separators, and the sorted list of encoded words
 * that typed input is matched against.
 *
 * <p>[zm 13.1] The game's own dictionary is in static memory at the address in
 * header word $08, but [zm 13.6] the tokenise opcode may supply any table in the
 * same format, so this reads one from any address.
 *
 * <p>The entries are read from memory on demand rather than copied, which
 * matters for the user dictionaries a game can build during play.
 */
public final class DictionaryTable {
    private final ZMemory memory;
    private final ZTextDecoder decoder;
    private final ZTextEncoder encoder;
    private final int address;
    private final byte[] wordSeparators;
    private final int entryLength;
    private final int count;
    private final boolean sorted;
    private final int firstEntryAddress;

    /**
     * Reads the dictionary at {@code address}.
     *
     * @throws StoryFormatException if the entry length is too short to hold an
     *     encoded word
     */
    public DictionaryTable(ZMemory memory, int address, ZTextDecoder decoder, ZTextEncoder encoder) {
        this.memory = Objects.requireNonNull(memory, "memory");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.address = address;

        // [zm 13.2] A count, that many separator codes, the entry length, and
        // the number of entries as a word.
        int separatorCount = memory.readByte(address);
        wordSeparators = memory.copyOf(address + 1, separatorCount);
        entryLength = memory.readByte(address + 1 + separatorCount);

        // [zm op:tokenise] A negative count means that many entries, unsorted,
        // which a game uses for a dictionary it edits in play.
        short signedCount = (short) memory.readWord(address + 2 + separatorCount);
        sorted = signedCount >= 0;
        count = Math.abs(signedCount);

        firstEntryAddress = address + 4 + separatorCount;

        // [zm 13.2] At least 4 bytes in Versions 1 to 3 and 6 from Version 4,
        // since [zm 13.3] and [zm 13.4] that's the encoded word alone.
        if (entryLength < encoder.encodedLength()) {
            throw new StoryFormatException("Dictionary entries are " + entryLength
                    + " bytes, but an encoded word alone needs " + encoder.encodedLength() + ".");
        }
    }

    /** [zm 13.1] The game's own dictionary, from the header. */
    public static DictionaryTable standard(ZMemory memory, StoryHeader header, ZTextDecoder decoder,
            ZTextEncoder encoder) {
        return new DictionaryTable(memory, header.dictionaryAddress(), decoder, encoder);
    }

    /** The byte address of the table. */
    public int address() {
        return address;
    }

    /**
     * The ZSCII codes that divide words and count as words themselves.
     *
     * <p>[zm 13.2] Typically the full stop, comma, and double quote, and never a
     * space. [zm 13.2.1] Each must be defined in ZSCII for both input and
     * output.
     */
    public byte[] wordSeparators() {
        return wordSeparators.clone();
    }

    /** [zm 13.2] The size of each entry in bytes. */
    public int entryLength() {
        return entryLength;
    }

    /** The number of entries. */
    public int count() {
        return count;
    }

    /** Whether the entries are in order, which [zm 13.5] the game's own dictionary must be, and a user dictionary need not be. */
    public boolean isSorted() {
        return sorted;
    }

    /** The byte address of the first entry. */
    public int firstEntryAddress() {
        return firstEntryAddress;
    }

    /**
     * [zm 13.3] and [zm 13.4] The size of the encoded word that begins each
     * entry: 4 bytes in Versions 1 to 3 and 6 from Version 4. The rest of the
     * entry is data the interpreter ignores.
     */
    public int encodedLength() {
        return encoder.encodedLength();
    }

    /** The byte address of entry {@code index}, counting from 0. */
    public int entryAddress(int index) {
        Objects.checkIndex(index, count);
        return firstEntryAddress + (index * entryLength);
    }

    /** The encoded text of entry {@code index}. */
    public byte[] encodedText(int index) {
        return memory.copyOf(entryAddress(index), encodedLength());
    }

    /** Entry {@code index}, decoded to text. */
    public String word(int index) {
        return decoder.decode(entryAddress(index));
    }

    /**
     * Finds the entry whose encoded text matches, returning its address or 0 if
     * there's none.
     *
     * <p>[zm 13.5] Entries are in numerical order of their encoded text read as a
     * big-endian number, which is there so that a binary search works. Comparing
     * the bytes as unsigned values from the left is the same ordering. An
     * unsorted user dictionary is searched from end to end instead.
     */
    public int lookupEncoded(byte[] encoded) {
        if (encoded.length != encodedLength()) {
            throw new IllegalArgumentException("An encoded word is " + encodedLength() + " bytes.");
        }

        if (!sorted) {
            for (int i = 0; i < count; i++) {
                if (Arrays.equals(encodedText(i), encoded)) {
                    return entryAddress(i);
                }
            }
            return 0;
        }

        int low = 0;
        int high = count - 1;
        while (low <= high) {
            int middle = low + ((high - low) / 2);
            int comparison = Arrays.compareUnsigned(encodedText(middle), encoded);
            if (comparison == 0) {
                return entryAddress(middle);
            }
            if (comparison < 0) {
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        return 0;
    }

    /** Encodes a word given as ZSCII and looks it up. The word is used as given; lower-casing typed input is the lexer's job. */
    public int lookup(byte[] zscii) {
        return lookupEncoded(encoder.encodeWord(zscii));
    }

    /** Encodes an ASCII word and looks it up. */
    public int lookup(String word) {
        return lookupEncoded(encoder.encodeWord(word));
    }
}
