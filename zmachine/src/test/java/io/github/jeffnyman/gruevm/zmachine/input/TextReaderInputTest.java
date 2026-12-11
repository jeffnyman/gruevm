package io.github.jeffnyman.gruevm.zmachine.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;

class TextReaderInputTest {
    private static TextReaderInput input(String text) {
        return new TextReaderInput(new StringReader(text), UnicodeTranslationTable.DEFAULT);
    }

    private static LineInputRequest request(int maxLength, String initial) {
        return new LineInputRequest(maxLength, initial.chars().boxed().toList(), TerminatingCharacters.NEWLINE_ONLY,
                null);
    }

    @Test
    void readsALineAsZsciiEndedByTheReturnKey() {
        assertEquals(new LineInput(List.of((int) 'G', (int) 'o', 155), 13),
                input("Goä\n").readLine(request(80, "")));
    }

    @Test
    void dropsCharactersWithNoZsciiCode() {
        assertEquals(new LineInput(List.of((int) 'a', (int) 'b'), 13), input("a中b\n").readLine(request(80, "")));
    }

    @Test
    void continuesFromWhatWasTypedAndStopsAtTheLimit() {
        assertEquals(new LineInput(List.of((int) 'a', (int) 'b', (int) 'c'), 13),
                input("cde\n").readLine(request(3, "ab")));
    }

    @Test
    void givesALineToReadCharOneKeyAtATime() {
        var input = input("ab\n\n");

        assertEquals('a', input.readKey(null));
        assertEquals('b', input.readKey(null));
        assertEquals(13, input.readKey(null));
    }

    @Test
    void forgetsTheRestOfALineWhenAWholeCommandIsRead() {
        var input = input("ab\nlook\n");
        input.readKey(null);

        assertEquals(new LineInput(List.of((int) 'l', (int) 'o', (int) 'o', (int) 'k'), 13),
                input.readLine(request(80, "")));
    }

    @Test
    void saysSoWhenTheInputEnds() {
        var input = input("");

        assertThrows(InputEndedException.class, () -> input.readLine(request(80, "")));
        assertThrows(InputEndedException.class, () -> input.readKey(null));
    }

    @Test
    void hasNoClock() {
        assertFalse(input("").supportsTimedInput());
    }
}
