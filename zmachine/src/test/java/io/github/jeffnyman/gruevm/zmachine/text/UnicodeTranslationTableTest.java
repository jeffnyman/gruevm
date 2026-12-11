package io.github.jeffnyman.gruevm.zmachine.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import org.junit.jupiter.api.Test;

class UnicodeTranslationTableTest {
    // [zm 3.8.5.3] The default table's code points for ZSCII 155 to 223,
    // written out independently of the table under test.
    private static final int[] DEFAULT_CODE_POINTS = {
        0xE4, 0xF6, 0xFC, 0xC4, 0xD6, 0xDC, 0xDF, 0xBB, 0xAB, // 155
        0xEB, 0xEF, 0xFF, 0xCB, 0xCF, // 164
        0xE1, 0xE9, 0xED, 0xF3, 0xFA, 0xFD, 0xC1, 0xC9, 0xCD, 0xD3, 0xDA, 0xDD, // 169
        0xE0, 0xE8, 0xEC, 0xF2, 0xF9, 0xC0, 0xC8, 0xCC, 0xD2, 0xD9, // 181
        0xE2, 0xEA, 0xEE, 0xF4, 0xFB, 0xC2, 0xCA, 0xCE, 0xD4, 0xDB, // 191
        0xE5, 0xC5, 0xF8, 0xD8, 0xE3, 0xF1, 0xF5, 0xC3, 0xD1, 0xD5, // 201
        0xE6, 0xC6, 0xE7, 0xC7, 0xFE, 0xF0, 0xDE, 0xD0, // 211
        0xA3, 0x153, 0x152, 0xA1, 0xBF, // 219
    };

    @Test
    void theDefaultTableMatchesTheStandard() {
        assertEquals(69, UnicodeTranslationTable.DEFAULT.size());
        for (int i = 0; i < DEFAULT_CODE_POINTS.length; i++) {
            assertEquals(DEFAULT_CODE_POINTS[i], UnicodeTranslationTable.DEFAULT.unicodeFor(155 + i),
                    "ZSCII " + (155 + i));
        }
    }

    @Test
    void definesNothingOutsideItsRange() {
        assertEquals(Zscii.NONE, UnicodeTranslationTable.DEFAULT.unicodeFor(154));
        assertEquals(Zscii.NONE, UnicodeTranslationTable.DEFAULT.unicodeFor(224));
    }

    @Test
    void readsAStorysTable() {
        var memory = new ZMemory(StoryBuilder.version(5).set(0x200, 2).word(0x201, 0x3B1).word(0x203, 0x3B2).build());
        var table = UnicodeTranslationTable.read(memory, 0x200);
        assertEquals(2, table.size());
        assertEquals(0x3B1, table.unicodeFor(155));
        assertEquals(0x3B2, table.unicodeFor(156));
        assertEquals(Zscii.NONE, table.unicodeFor(157));
    }

    @Test
    void allowsAnEmptyTable() {
        var memory = new ZMemory(StoryBuilder.version(5).build());
        assertEquals(0, UnicodeTranslationTable.read(memory, 0x200).size());
    }

    @Test
    void refusesMoreEntriesThanTheRangeHolds() {
        var memory = new ZMemory(StoryBuilder.version(5).set(0x200, 98).build());
        var e = assertThrows(StoryFormatException.class, () -> UnicodeTranslationTable.read(memory, 0x200));
        assertEquals("A Unicode translation table can define at most 97 characters, but this one claims 98.",
                e.getMessage());
    }

    @Test
    void usesTheDefaultBeforeVersion5() {
        var memory = new ZMemory(StoryBuilder.version(4).word(0x36, 0x380).word(0x380, 3).word(0x386, 0x390).build());
        assertSame(UnicodeTranslationTable.DEFAULT, UnicodeTranslationTable.forStory(new StoryHeader(memory), memory));
    }
}
