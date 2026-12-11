package io.github.jeffnyman.gruevm.zmachine.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ZsciiTest {
    private static int unicode(int zscii, int version) {
        return Zscii.toUnicode(zscii, version, UnicodeTranslationTable.DEFAULT);
    }

    @Test
    void nullPrintsNothing() {
        assertEquals(Zscii.NONE, unicode(0, 5));
    }

    @Test
    void tabAndSentenceSpaceExistOnlyInVersion6() {
        assertEquals('\t', unicode(9, 6));
        assertEquals(' ', unicode(11, 6));
        assertEquals(Zscii.NONE, unicode(9, 5));
        assertEquals(Zscii.NONE, unicode(11, 5));
    }

    @Test
    void newlineIsALineFeed() {
        assertEquals('\n', unicode(13, 3));
    }

    @Test
    void theAsciiRangeIsItself() {
        for (int c = 32; c <= 126; c++) {
            assertEquals(c, unicode(c, 5));
        }
    }

    @Test
    void extraCharactersComeFromTheTable() {
        assertEquals('ä', unicode(155, 5));
        assertEquals('¿', unicode(223, 5));
        assertEquals(Zscii.NONE, unicode(224, 5), "past the end of the default table");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 8, 10, 12, 27, 31, 127, 128, 129, 154, 252, 253, 254, 255, 256, 1023})
    void codesUndefinedForOutputPrintNothing(int zscii) {
        assertEquals(Zscii.NONE, unicode(zscii, 6));
    }

    @Test
    void lowersCapitalsAndExtraCharactersWithALowerCase() {
        assertEquals('a', Zscii.toLower('A', UnicodeTranslationTable.DEFAULT));
        assertEquals('1', Zscii.toLower('1', UnicodeTranslationTable.DEFAULT));
        // [zm 3.8.5.3] 158 is A-umlaut and 155 a-umlaut in the default table.
        assertEquals(155, Zscii.toLower(158, UnicodeTranslationTable.DEFAULT));
        assertEquals(155, Zscii.toLower(155, UnicodeTranslationTable.DEFAULT));
    }

    @ParameterizedTest
    @ValueSource(ints = {129, 132, 133, 144, 145, 154, 252, 253, 254})
    void knowsTheFunctionKeys(int zscii) {
        assertEquals(true, Zscii.isFunctionKey(zscii));
    }

    @ParameterizedTest
    @ValueSource(ints = {13, 27, 128, 155, 251, 255})
    void knowsWhatIsNotAFunctionKey(int zscii) {
        assertEquals(false, Zscii.isFunctionKey(zscii));
    }
}
