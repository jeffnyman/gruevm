package io.github.jeffnyman.gruevm.zmachine.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;

class CommandFileTest {
    private static final LineInputRequest REQUEST =
            new LineInputRequest(80, List.of(), TerminatingCharacters.NEWLINE_ONLY, null);

    private static CommandFile file(String text) {
        return new CommandFile(new StringReader(text), UnicodeTranslationTable.DEFAULT);
    }

    private static List<Integer> codes(String text) {
        return text.chars().boxed().toList();
    }

    @Test
    void readsACommandALineAtATime() {
        var file = file("take lamp\nlook\n");

        assertEquals(new LineInput(codes("take lamp"), 13), file.readLine(REQUEST));
        assertEquals(new LineInput(codes("look"), 13), file.readLine(REQUEST));
        assertNull(file.readLine(REQUEST));
    }

    @Test
    void readsBracketedCodesAndATimeout() {
        var file = file("caf[155]\nlook unde[0]\n");

        // [zm 3.8.5.3] 155 is a-umlaut in the default table.
        assertEquals(new LineInput(List.of((int) 'c', (int) 'a', (int) 'f', 155), 13), file.readLine(REQUEST));
        assertEquals(new LineInput(codes("look unde"), 0), file.readLine(REQUEST));
    }

    @Test
    void takesABracketThatIsNotACodeAsItself() {
        assertEquals(new LineInput(codes("[x] [12"), 13), file("[x] [12\n").readLine(REQUEST));
    }

    @Test
    void skipsFrotzHotKeys() {
        assertEquals(new LineInput(codes("ab"), 13), file("a[1001]b\n").readLine(REQUEST));
    }

    @Test
    void keepsAClicksPositionRatherThanTakingItForKeys() {
        var file = file("[254][10][6]\n");

        assertEquals(254, file.readKey());
        assertEquals(new MouseClick(10, 6, 1), file.lastClick());
        assertFalse(file.hasMore());
    }

    @Test
    void endsACommandAtATerminatorOnlyIfTheGameAllowsIt() {
        var keypad = new LineInputRequest(80, List.of(), TerminatingCharacters.NEWLINE_ONLY, null);

        // Keypad 9 isn't a terminator here, so it's kept as a key.
        assertEquals(new LineInput(List.of((int) 'a', 154), 13), file("a[154]\n").readLine(keypad));
    }

    @Test
    void cutsACommandToTheLimitAndContinuesFromWhatWasTyped() {
        var request = new LineInputRequest(4, codes("ab"), TerminatingCharacters.NEWLINE_ONLY, null);

        assertEquals(new LineInput(codes("abcd"), 13), file("cdef\n").readLine(request));
    }

    @Test
    void handsOutTheKeysOfALineOneAtATime() {
        var file = file("xy\n\n");

        assertEquals('x', file.readKey());
        assertTrue(file.hasPendingKeys());
        assertEquals('y', file.readKey());
        assertEquals(13, file.readKey());
        assertEquals(-1, file.readKey());
    }

    @Test
    void startsACommandOnALineOfItsOwn() {
        var file = file("xy\nlook\n");

        file.readKey();

        assertEquals(new LineInput(codes("look"), 13), file.readLine(REQUEST));
    }

    @Test
    void takesARecordedTimeoutOnlyWhenItComesNext() {
        var file = file("look\n[0]\n");

        assertFalse(file.takeTimeout());
        file.readLine(REQUEST);
        assertTrue(file.takeTimeout());
        assertFalse(file.hasMore());
    }

    @Test
    void writesCommandsAndKeysAsItReadsThem() {
        assertEquals("turn it on.[154]", CommandFile.format(codes("turn it on."), 154, null));
        assertEquals("take lamp", CommandFile.format(codes("take lamp"), 13, null));
        assertEquals("[91]x[155]", CommandFile.format(List.of((int) '[', (int) 'x', 155), 13, null));
        assertEquals("[254][10][6]", CommandFile.formatKey(254, new MouseClick(10, 6, 1)));
        assertEquals("", CommandFile.formatKey(13, null));
        assertEquals("q", CommandFile.formatKey('q', null));
    }
}
