package io.github.jeffnyman.gruevm.zmachine.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TerminatingCharactersTest {
    private static TerminatingCharacters read(StoryBuilder story) {
        var memory = new ZMemory(story.build());
        return TerminatingCharacters.read(memory, new StoryHeader(memory));
    }

    @Test
    void isOnlyTheNewlineBeforeVersion5() {
        assertSame(TerminatingCharacters.NEWLINE_ONLY, read(StoryBuilder.version(4).word(0x2E, 0x40).set(0x40, 129)));
    }

    @Test
    void isOnlyTheNewlineWithoutATable() {
        assertSame(TerminatingCharacters.NEWLINE_ONLY, read(StoryBuilder.version(5)));
    }

    @Test
    void readsTheFunctionKeysAndSkipsAnythingElse() {
        var keys = read(StoryBuilder.version(5).word(0x2E, 0x40).set(0x40, 129).set(0x41, 'a').set(0x42, 254));

        assertEquals(Set.of(129, 254), keys.codes());
        assertTrue(keys.isTerminator(13));
        assertTrue(keys.isTerminator(129));
        assertFalse(keys.isTerminator(130));
        assertFalse(keys.isTerminator('a'));
    }

    @Test
    void takesAnyFunctionKeyFor255() {
        var keys = read(StoryBuilder.version(5).word(0x2E, 0x40).set(0x40, 255));

        assertTrue(keys.anyFunctionKey());
        assertTrue(keys.isTerminator(154));
        assertFalse(keys.isTerminator('x'));
    }
}
