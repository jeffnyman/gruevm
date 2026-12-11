package io.github.jeffnyman.gruevm.zmachine.text;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ZTextEncoderTest {
    private static ZTextEncoder encoder(int version) {
        return new ZTextEncoder(version, version == 1 ? AlphabetTable.VERSION_1 : AlphabetTable.DEFAULT);
    }

    // The Z-characters packed in an encoded word, and whether its last word
    // carries the end bit.
    private static List<Integer> zCharacters(byte[] encoded) {
        List<Integer> z = new ArrayList<>();
        for (int i = 0; i < encoded.length; i += 2) {
            int word = ((encoded[i] & 0xFF) << 8) | (encoded[i + 1] & 0xFF);
            z.add((word >>> 10) & 0x1F);
            z.add((word >>> 5) & 0x1F);
            z.add(word & 0x1F);
            assertEquals(i + 2 == encoded.length, (word & 0x8000) != 0, "end bit on the last word only");
        }
        return z;
    }

    @Test
    void encodesSixZCharactersInVersions1To3AndNineFromVersion4() {
        assertEquals(4, encoder(3).encodedLength());
        assertEquals(6, encoder(5).encodedLength());
        assertEquals(List.of(17, 6, 18, 21, 5, 5), zCharacters(encoder(3).encodeWord("lamp")));
        assertEquals(List.of(17, 6, 18, 21, 5, 5, 5, 5, 5), zCharacters(encoder(5).encodeWord("lamp")));
    }

    @Test
    void truncatesToTheFixedLength() {
        // "lantern" and "lanter" are the same word to a Version 3 game.
        assertArrayEquals(encoder(3).encodeWord("lanter"), encoder(3).encodeWord("lantern"));
        assertEquals(List.of(17, 6, 19, 25, 10, 23), zCharacters(encoder(3).encodeWord("lantern")));
    }

    @Test
    void shiftsForUpperCaseAndPunctuationFromVersion3() {
        assertEquals(List.of(4, 6, 5, 18, 5, 5), zCharacters(encoder(3).encodeWord("A.")));
    }

    @Test
    void escapesACharacterInNoAlphabet() {
        // '@' is 64: 5, 6, then 2 and 0.
        assertEquals(List.of(5, 6, 2, 0, 5, 5), zCharacters(encoder(3).encodeWord("@")));
        // An extra character: 155 is top 4, bottom 27.
        assertEquals(List.of(5, 6, 4, 27, 5, 5, 5, 5, 5), zCharacters(encoder(5).encodeWord(new int[] {155})));
    }

    @Test
    void cutsAnEscapeThatDoesNotFit() {
        // "abcd@" in Version 3: a, b, c, d, then 5 and 6 fill the six, and the
        // escape's two halves are lost.
        assertEquals(List.of(6, 7, 8, 9, 5, 6), zCharacters(encoder(3).encodeWord("abcd@")));
    }

    @Test
    void usesAShiftLockForARunInVersions1And2() {
        // Two capitals in a row lock into A1 with 4; a lone capital shifts with 2.
        assertEquals(List.of(4, 6, 7, 5, 5, 5), zCharacters(encoder(2).encodeWord("AB")));
        assertEquals(List.of(2, 6, 7, 5, 5, 5), zCharacters(encoder(2).encodeWord("Ab")));
    }

    @Test
    void shiftsRelativeToTheLockedAlphabetInVersions1And2() {
        // Locked in A1, a lowercase letter is two alphabets forward: 3 for one
        // character. In Version 1, '0' is A2 Z-character 7.
        assertEquals(List.of(4, 6, 7, 3, 8, 5), zCharacters(encoder(1).encodeWord("ABc")));
        assertEquals(List.of(3, 7, 5, 5, 5, 5), zCharacters(encoder(1).encodeWord("0")));
    }

    @Test
    void encodesZsciiBytesUnsigned() {
        assertEquals(List.of(5, 6, 4, 27, 5, 5, 5, 5, 5), zCharacters(encoder(5).encodeWord(new byte[] {(byte) 155})));
    }

    @Test
    void refusesNonAsciiFromAString() {
        assertThrows(IllegalArgumentException.class, () -> encoder(5).encodeWord("ä"));
    }

    @Test
    void usesTheStorysAlphabetTable() {
        // A table whose A0 starts with 'z', so 'z' is Z-character 6.
        var builder = StoryBuilder.version(5).word(0x34, 0x380);
        String a0 = "zyxwvutsrqponmlkjihgfedcba";
        for (int i = 0; i < 26; i++) {
            builder.set(0x380 + i, a0.charAt(i));
        }
        var memory = new ZMemory(builder.build());
        var encoder = ZTextEncoder.forStory(new StoryHeader(memory), memory);
        assertEquals(List.of(6, 31, 5, 5, 5, 5, 5, 5, 5), zCharacters(encoder.encodeWord("za")));
    }

    @Test
    void roundTripsWithTheDecoder() {
        var memory = new ZMemory(StoryBuilder.version(5).build());
        var header = new StoryHeader(memory);
        var encoder = ZTextEncoder.forStory(header, memory);
        byte[] encoded = encoder.encodeWord("x-ray!");
        for (int i = 0; i < encoded.length; i++) {
            memory.writeByte(0x200 + i, encoded[i]);
        }
        assertEquals("x-ray!", new ZTextDecoder(memory, header).decode(0x200));
    }
}
