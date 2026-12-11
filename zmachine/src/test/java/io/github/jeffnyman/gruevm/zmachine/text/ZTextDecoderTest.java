package io.github.jeffnyman.gruevm.zmachine.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ZTextDecoderTest {
    private static final int TEXT = 0x200;
    private static final int ABBREVIATIONS = 0x300;

    // Z-characters for the letters of A0: a is 6, z is 31.
    private static int z(char letter) {
        return Character.toLowerCase(letter) - 'a' + 6;
    }

    private static ZTextDecoder decoder(StoryBuilder builder) {
        var memory = new ZMemory(builder.build());
        return new ZTextDecoder(memory, new StoryHeader(memory));
    }

    private static String decode(int version, int... zCharacters) {
        return decoder(StoryBuilder.version(version).zText(TEXT, zCharacters)).decode(TEXT);
    }

    @Nested
    class FromVersion3 {
        @Test
        void readsLowerCaseFromA0() {
            assertEquals("cave", decode(3, z('c'), z('a'), z('v'), z('e')));
        }

        @Test
        void zCharacter0IsASpace() {
            assertEquals("a b", decode(3, z('a'), 0, z('b')));
        }

        @Test
        void shift4ReadsOneCharacterFromA1() {
            assertEquals("Zork", decode(3, 4, z('z'), z('o'), z('r'), z('k')));
        }

        @Test
        void shift5ReadsOneCharacterFromA2() {
            // A2: 8 is '0', 18 is '.', 7 is a newline.
            assertEquals("0.", decode(3, 5, 8, 5, 18));
            assertEquals("a\nb", decode(3, z('a'), 5, 7, z('b')));
        }

        @Test
        void shiftsDoNotLock() {
            assertEquals("Ab", decode(3, 4, z('a'), z('b')));
        }

        @Test
        void ignoresPaddingShiftsAtTheEnd() {
            assertEquals("a", decode(3, z('a')));
        }

        @Test
        void escapesToATenBitZsciiCode() {
            // 5, 6 begins the escape; 'A' is 65, top five bits 2, bottom five 1.
            assertEquals("A", decode(3, 5, 6, 2, 1));
            // 155 is the first extra character: top 4, bottom 27.
            assertEquals("ä", decode(3, 5, 6, 4, 27));
        }

        @Test
        void dropsAnEscapeTheStringEndsInTheMiddleOf() {
            // [zm 3.6.1] Ending straight after the escape, and after its top
            // five bits. (Padding would complete an escape that ended any
            // earlier, since the padding 5s are Z-characters like any other.)
            assertEquals("a", decode(3, z('a'), 5, 6));
            assertEquals("abc", decode(3, z('a'), z('b'), z('c'), 5, 6, 2));
        }

        @Test
        void dropsAnAbbreviationTheStringEndsInTheMiddleOf() {
            // The last Z-character introduces an abbreviation, with no second
            // Z-character to say which one.
            var decoder = decoder(StoryBuilder.version(3).word(0x18, ABBREVIATIONS)
                    .word(ABBREVIATIONS, 0x380 / 2).zText(0x380, z('x'))
                    .word(TEXT, 0x8000 | (z('a') << 10) | (z('b') << 5) | 1));
            assertEquals("ab", decoder.decode(TEXT));
        }

        @Test
        void z6OutsideA2IsALetterNotAnEscape() {
            assertEquals("a", decode(3, 6));
        }

        @Test
        void readsAbbreviationsFromAllThreeBanks() {
            var builder = StoryBuilder.version(3).word(0x18, ABBREVIATIONS);
            int strings = 0x380;
            // Entries 0, 33, and 95, one in each bank.
            builder.word(ABBREVIATIONS + (0 * 2), strings / 2).zText(strings, z('t'), z('h'), z('e'));
            builder.word(ABBREVIATIONS + (33 * 2), (strings + 4) / 2).zText(strings + 4, z('o'), z('f'));
            builder.word(ABBREVIATIONS + (95 * 2), (strings + 8) / 2).zText(strings + 8, 4, z('x'));
            builder.zText(TEXT, 1, 0, 0, 2, 1, 0, 3, 31);

            assertEquals("the of X", decoder(builder).decode(TEXT));
        }

        @Test
        void startsAnAbbreviationFreshAndResumesAfterIt() {
            var builder = StoryBuilder.version(3).word(0x18, ABBREVIATIONS);
            builder.word(ABBREVIATIONS, 0x380 / 2).zText(0x380, z('h'), z('i'));
            builder.zText(TEXT, 4, 1, 0, z('a'));
            // The shift before the abbreviation is consumed by it, not carried in.
            assertEquals("hia", decoder(builder).decode(TEXT));
        }

        @Test
        void refusesAnAbbreviationInsideAnAbbreviation() {
            var builder = StoryBuilder.version(3).word(0x18, ABBREVIATIONS);
            builder.word(ABBREVIATIONS, 0x380 / 2).zText(0x380, 1, 0);
            builder.zText(TEXT, 1, 0);

            var e = assertThrows(StoryFormatException.class, () -> decoder(builder).decode(TEXT));
            assertEquals("An abbreviation string uses an abbreviation, which the standard does not allow.",
                    e.getMessage());
        }

        @Test
        void refusesAnAbbreviationWhenThereIsNoTable() {
            var e = assertThrows(StoryFormatException.class, () -> decode(3, 1, 0));
            assertEquals("The text uses an abbreviation, but the story file has no abbreviations table.",
                    e.getMessage());
        }

        @Test
        void reportsWhereTheStringEnds() {
            var decoder = decoder(StoryBuilder.version(3).zText(TEXT, z('a'), z('b'), z('c'), z('d')));
            assertEquals(new ZTextDecoder.Decoded("abcd", TEXT + 4), decoder.decodeWithEnd(TEXT));
            assertEquals(TEXT + 4, decoder.skipString(TEXT));
        }

        @Test
        void givesZsciiCodesBeforeTranslation() {
            var decoder = decoder(StoryBuilder.version(3).zText(TEXT, z('a'), 0, 5, 7));
            List<Integer> codes = new ArrayList<>();
            decoder.decodeZscii(TEXT, codes::add);
            assertEquals(List.of(97, 32, 13), codes);
        }
    }

    @Nested
    class Version1 {
        @Test
        void zCharacter1IsANewline() {
            assertEquals("a\nb", decode(1, z('a'), 1, z('b')));
        }

        @Test
        void usesItsOwnA2Row() {
            // With no newline slot, Z-character 7 in A2 is '0' in Version 1, and
            // '<' sits at 27, where later versions have '\'.
            assertEquals("0<", decode(1, 3, 7, 3, 27));
            assertEquals("\\", decode(2, 3, 27));
        }

        @Test
        void shiftsTemporarilyWith2And3() {
            assertEquals("Ab", decode(1, 2, z('a'), z('b')));
            assertEquals("0a", decode(1, 3, 7, z('a')));
        }

        @Test
        void locksWith4And5() {
            assertEquals("AB", decode(1, 4, z('a'), z('b')));
            assertEquals("01", decode(1, 5, 7, 8));
        }

        @Test
        void locksWrapAroundFromA2ToA0() {
            assertEquals("Ab", decode(1, 4, z('a'), 4, 4, z('b')));
        }

        @Test
        void temporaryShiftsAreMeasuredFromTheLockedAlphabet() {
            // Locked in A1, a shift of 2 moves one forward, to A2, for one
            // character, and then A1 is current again.
            assertEquals("A0B", decode(1, 4, z('a'), 2, 7, z('b')));
        }

        @Test
        void consecutiveTemporaryShiftsDoNotAccumulate() {
            // Two shifts of 2 from A0 land in A1, as one would, following Frotz.
            // Measured from the current alphabet they would reach A2 instead,
            // where Z-character 7 is '0'.
            assertEquals("B", decode(1, 2, 2, z('b')));
        }
    }

    @Nested
    class Version2 {
        @Test
        void zCharacter1IsAnAbbreviation() {
            var builder = StoryBuilder.version(2).word(0x18, ABBREVIATIONS);
            builder.word(ABBREVIATIONS + 2, 0x380 / 2).zText(0x380, z('o'), z('k'));
            builder.zText(TEXT, 1, 1);
            assertEquals("ok", decoder(builder).decode(TEXT));
        }

        @Test
        void shiftsAndLocksAsInVersion1() {
            assertEquals("Ab", decode(2, 2, z('a'), z('b')));
            assertEquals("AB", decode(2, 4, z('a'), z('b')));
        }

        @Test
        void hasANewlineInA2() {
            assertEquals("\n", decode(2, 3, 7));
        }
    }

    @Nested
    class StoryTables {
        @Test
        void usesTheStorysAlphabetTableFromVersion5() {
            var builder = StoryBuilder.version(5).word(0x34, 0x380);
            for (int i = 0; i < AlphabetTable.LENGTH_IN_BYTES; i++) {
                builder.set(0x380 + i, 'A' + (i % 26));
            }
            builder.zText(TEXT, 6, 7, 5, 6, 2, 1, 5, 7);
            // A0 6 is the table's first entry; A2 6 is still the escape and A2 7
            // still a newline, whatever the table says.
            var decoder = decoder(builder);
            assertEquals("ABA\n", decoder.decode(TEXT));
            assertEquals('C', decoder.alphabets().zscii(Alphabet.A2, 8));
        }

        @Test
        void ignoresTheAlphabetTableWordBeforeVersion5() {
            var builder = StoryBuilder.version(4).word(0x34, 0x380);
            for (int i = 0; i < AlphabetTable.LENGTH_IN_BYTES; i++) {
                builder.set(0x380 + i, 'X');
            }
            builder.zText(TEXT, z('a'));
            assertEquals("a", decoder(builder).decode(TEXT));
        }

        @Test
        void usesTheStorysUnicodeTableFromVersion5() {
            var builder = StoryBuilder.version(5)
                    .word(0x36, 0x380).word(0x380, 3).word(0x386, 0x390)
                    .set(0x390, 2).word(0x391, 0x263A).word(0x393, 0x0007)
                    .zText(TEXT, 5, 6, 4, 27, 5, 6, 4, 28, 5, 6, 4, 29);
            // 155 is a smiley, 156 a control code that prints nothing, and 157
            // is past the end of a two-entry table.
            assertEquals("☺", decoder(builder).decode(TEXT));
        }
    }
}
