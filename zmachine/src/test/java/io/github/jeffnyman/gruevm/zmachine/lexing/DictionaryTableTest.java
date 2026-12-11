package io.github.jeffnyman.gruevm.zmachine.lexing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextEncoder;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class DictionaryTableTest {
    static final int DICTIONARY = 0x200;

    /**
     * A Version 3 story whose dictionary holds {@code words} in the order
     * given, with 7-byte entries, the separators . , and ", and a negative
     * count when {@code sorted} is false.
     */
    static DictionaryTable dictionary(boolean sorted, String... words) {
        var memory = new ZMemory(StoryBuilder.version(3, 2048).memoryMap(0x700, 0x700).word(0x08, DICTIONARY).build());
        var header = new StoryHeader(memory);
        var encoder = ZTextEncoder.forStory(header, memory);

        memory.writeByte(DICTIONARY, 3);
        memory.writeByte(DICTIONARY + 1, '.');
        memory.writeByte(DICTIONARY + 2, ',');
        memory.writeByte(DICTIONARY + 3, '"');
        memory.writeByte(DICTIONARY + 4, 7);
        memory.writeWord(DICTIONARY + 5, sorted ? words.length : -words.length);
        for (int i = 0; i < words.length; i++) {
            byte[] encoded = encoder.encodeWord(words[i]);
            for (int b = 0; b < encoded.length; b++) {
                memory.writeByte(DICTIONARY + 7 + (i * 7) + b, encoded[b]);
            }
        }
        return new DictionaryTable(memory, DICTIONARY, new ZTextDecoder(memory, header), encoder);
    }

    /** {@code words} sorted as [zm 13.5] requires: by encoded value. */
    static String[] inDictionaryOrder(String... words) {
        var encoder = new ZTextEncoder(3, io.github.jeffnyman.gruevm.zmachine.text.AlphabetTable.DEFAULT);
        return Arrays.stream(words)
                .sorted((a, b) -> Arrays.compareUnsigned(encoder.encodeWord(a), encoder.encodeWord(b)))
                .toArray(String[]::new);
    }

    @Test
    void readsTheHeader() {
        var dictionary = dictionary(true, "lamp", "north");
        assertArrayEquals(new byte[] {'.', ',', '"'}, dictionary.wordSeparators());
        assertEquals(7, dictionary.entryLength());
        assertEquals(2, dictionary.count());
        assertTrue(dictionary.isSorted());
        assertEquals(DICTIONARY + 7, dictionary.firstEntryAddress());
        assertEquals(DICTIONARY + 14, dictionary.entryAddress(1));
        assertEquals(4, dictionary.encodedLength());
    }

    @Test
    void decodesItsWords() {
        var dictionary = dictionary(true, "lamp", "north");
        assertEquals("north", dictionary.word(1));
    }

    @Test
    void findsEveryWordInASortedDictionary() {
        String[] words = inDictionaryOrder("north", "south", "east", "west", "lamp", "take", "drop", "inventory", "a");
        var dictionary = dictionary(true, words);
        for (int i = 0; i < words.length; i++) {
            assertEquals(dictionary.entryAddress(i), dictionary.lookup(words[i]), words[i]);
        }
        assertEquals(0, dictionary.lookup("xyzzy"));
        assertEquals(0, dictionary.lookup("aa"));
    }

    @Test
    void searchesAnUnsortedDictionaryEndToEnd() {
        // [zm op:tokenise] A negative count: the binary search would miss
        // these, out of order as they are.
        var dictionary = dictionary(false, "west", "east", "north");
        assertFalse(dictionary.isSorted());
        assertEquals(3, dictionary.count());
        assertEquals(dictionary.entryAddress(0), dictionary.lookup("west"));
        assertEquals(dictionary.entryAddress(2), dictionary.lookup("north"));
        assertEquals(0, dictionary.lookup("south"));
    }

    @Test
    void matchesAWordByWhatItTruncatesTo() {
        var dictionary = dictionary(true, "lanter");
        assertEquals(dictionary.entryAddress(0), dictionary.lookup("lantern"));
    }

    @Test
    void refusesEntriesTooShortForAnEncodedWord() {
        var memory = new ZMemory(StoryBuilder.version(3).build());
        var header = new StoryHeader(memory);
        memory.writeByte(0x200, 0);
        memory.writeByte(0x201, 3);
        var e = assertThrows(StoryFormatException.class, () -> new DictionaryTable(memory, 0x200,
                new ZTextDecoder(memory, header), ZTextEncoder.forStory(header, memory)));
        assertEquals("Dictionary entries are 3 bytes, but an encoded word alone needs 4.", e.getMessage());
    }

    @Test
    void refusesAnEncodedWordOfTheWrongLength() {
        var dictionary = dictionary(true, "lamp");
        assertThrows(IllegalArgumentException.class, () -> dictionary.lookupEncoded(new byte[6]));
        assertThrows(IndexOutOfBoundsException.class, () -> dictionary.entryAddress(1));
    }

    @Test
    void readsTheStandardDictionaryFromTheHeader() {
        var memory = new ZMemory(StoryBuilder.version(3).word(0x08, 0x200).set(0x201, 4).build());
        var header = new StoryHeader(memory);
        var dictionary = DictionaryTable.standard(memory, header, new ZTextDecoder(memory, header),
                ZTextEncoder.forStory(header, memory));
        assertEquals(0x200, dictionary.address());
        assertEquals(4, dictionary.entryLength());
        assertEquals(0, dictionary.count());
        assertEquals(0, dictionary.lookup("anything"));
    }
}
