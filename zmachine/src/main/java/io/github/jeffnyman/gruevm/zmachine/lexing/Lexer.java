package io.github.jeffnyman.gruevm.zmachine.lexing;

import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Lexical analysis: breaking typed text into words and looking each one up in a
 * dictionary.
 *
 * <p>[zm 13.6] This happens both when a game command is accepted and when the
 * tokenise opcode asks for it, and the only difference is which dictionary is
 * used, so the dictionary is a parameter here.
 */
public final class Lexer {
    /** Where a word begins in the text, and how long it is. */
    public record Span(int start, int length) {}

    private Lexer() {}

    /**
     * Breaks text into words and looks each one up.
     *
     * <p>[zm 13.6.2] Each word is encoded in dictionary form and searched for.
     * [zm 3.7] Typed text is converted to lower case first, which is done here
     * for the ASCII letters. Words are then matched exactly as the encoder
     * produces them, so a long word matches the dictionary entry it truncates
     * to, which is what makes "lanter" and "lantern" the same word to a
     * Version 3 game.
     */
    public static List<Token> analyze(byte[] text, DictionaryTable dictionary) {
        Objects.requireNonNull(dictionary, "dictionary");

        List<Token> tokens = new ArrayList<>();
        for (Span span : split(text, dictionary.wordSeparators())) {
            byte[] word = Arrays.copyOfRange(text, span.start(), span.start() + span.length());
            for (int i = 0; i < word.length; i++) {
                if (word[i] >= 'A' && word[i] <= 'Z') {
                    word[i] += 'a' - 'A';
                }
            }
            tokens.add(new Token(span.start(), span.length(), dictionary.lookup(word)));
        }
        return tokens;
    }

    /**
     * Breaks text into words, returning where each begins and how long it is.
     *
     * <p>[zm 13.6.1] Spaces divide words and are otherwise ignored. Word
     * separators divide words too, but each one is a word in its own right, so
     * "fred,go fishing" is four words: fred, the comma, go, and fishing.
     */
    public static List<Span> split(byte[] text, byte[] separators) {
        List<Span> words = new ArrayList<>();
        int start = -1;

        for (int i = 0; i < text.length; i++) {
            byte c = text[i];
            boolean isSpace = c == Zscii.SPACE;

            if (!isSpace && !contains(separators, c)) {
                if (start < 0) {
                    start = i;
                }
                continue;
            }

            if (start >= 0) {
                words.add(new Span(start, i - start));
                start = -1;
            }
            if (!isSpace) {
                words.add(new Span(i, 1));
            }
        }

        if (start >= 0) {
            words.add(new Span(start, text.length - start));
        }
        return words;
    }

    private static boolean contains(byte[] bytes, byte value) {
        for (byte b : bytes) {
            if (b == value) {
                return true;
            }
        }
        return false;
    }
}
