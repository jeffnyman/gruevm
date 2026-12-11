package io.github.jeffnyman.gruevm.zmachine.saves;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AuxiliaryFileNameTest {
    @Test
    void isUpperCaseWithNoExtension() {
        assertEquals("SCORES", AuxiliaryFileName.sanitize("scores"));
        assertEquals("HIGH", AuxiliaryFileName.sanitize("high.scores.dat"));
    }

    @Test
    void losesCharactersAFileNameCannotHave() {
        assertEquals("ETCPASSWD", AuxiliaryFileName.sanitize("/etc/passwd"));
        assertEquals("AB", AuxiliaryFileName.sanitize("a<>:\"|?*\\b\u0007"));
        assertEquals("MY GAME", AuxiliaryFileName.sanitize("  my game  "));
    }

    @Test
    void isNullWhenNothingIsLeft() {
        assertEquals("NULL", AuxiliaryFileName.sanitize(""));
        assertEquals("NULL", AuxiliaryFileName.sanitize(".aux"));
        assertEquals("NULL", AuxiliaryFileName.sanitize("??"));
    }
}
