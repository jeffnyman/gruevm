package io.github.jeffnyman.gruevm.zmachine.lexing;

import static io.github.jeffnyman.gruevm.zmachine.lexing.DictionaryTableTest.dictionary;
import static io.github.jeffnyman.gruevm.zmachine.lexing.DictionaryTableTest.inDictionaryOrder;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.jeffnyman.gruevm.zmachine.lexing.Lexer.Span;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class LexerTest {
    private static final byte[] SEPARATORS = {'.', ',', '"'};

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    @Test
    void splitsTheStandardsExample() {
        // [zm 13.6.1] "fred,go fishing" is four words.
        assertEquals(List.of(new Span(0, 4), new Span(4, 1), new Span(5, 2), new Span(8, 7)),
                Lexer.split(ascii("fred,go fishing"), SEPARATORS));
    }

    @Test
    void ignoresRunsOfSpaces() {
        assertEquals(List.of(new Span(2, 4), new Span(8, 4)), Lexer.split(ascii("  take  lamp  "), SEPARATORS));
    }

    @Test
    void makesEachSeparatorAWord() {
        assertEquals(List.of(new Span(0, 1), new Span(1, 2), new Span(3, 1), new Span(4, 1)),
                Lexer.split(ascii("\"hi\"."), SEPARATORS));
    }

    @Test
    void findsNothingInEmptyText() {
        assertEquals(List.of(), Lexer.split(ascii(""), SEPARATORS));
        assertEquals(List.of(), Lexer.split(ascii("   "), SEPARATORS));
    }

    @Test
    void looksUpEachWordInLowerCase() {
        String[] words = inDictionaryOrder("take", "lamp", ",", "lanter");
        var dictionary = dictionary(true, words);
        int take = dictionary.lookup("take");
        int lamp = dictionary.lookup("lamp");
        int comma = dictionary.lookup(",");
        int lantern = dictionary.lookup("lanter");

        assertEquals(List.of(
                new Token(0, 4, take),
                new Token(5, 4, lamp),
                new Token(9, 1, comma),
                new Token(11, 7, lantern),
                new Token(19, 5, 0)),
                Lexer.analyze(ascii("TAKE Lamp, LANTERN xyzzy"), dictionary));
    }
}
