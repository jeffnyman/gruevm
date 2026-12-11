package io.github.jeffnyman.gruevm.zmachine.input;

import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Objects;

/**
 * A keyboard made from a {@link Reader}: the console, a string, or a file of
 * plain text, one command per line.
 *
 * <p>It has no clock, so it never runs a timer and reports that [zm 10.5.3]
 * timed input is unavailable, and it has no notion of a cursor or an input
 * line, so a game that wants a character at a time gets the characters of the
 * next line one by one, and the return for a line with nothing on it. Both
 * are what a terminal that reads a line at a time can honestly offer.
 *
 * <p>When the reader runs out, reading throws an {@link InputEndedException}
 * rather than inventing a command.
 */
public final class TextReaderInput implements Input {
    private final BufferedReader reader;
    private final UnicodeTranslationTable extraCharacters;

    // The rest of a line whose first character went to a read_char.
    private final Deque<Integer> keys = new ArrayDeque<>();

    /** A keyboard reading lines from {@code reader}, with the story's extra characters. */
    public TextReaderInput(Reader reader, UnicodeTranslationTable extraCharacters) {
        Objects.requireNonNull(reader, "reader");
        this.reader = reader instanceof BufferedReader buffered ? buffered : new BufferedReader(reader);
        this.extraCharacters = Objects.requireNonNull(extraCharacters, "extraCharacters");
    }

    @Override
    public LineInput readLine(LineInputRequest request) {
        Objects.requireNonNull(request, "request");
        keys.clear();
        String line = nextLine();
        var text = new ArrayList<>(request.initial());

        for (int i = 0; i < line.length() && text.size() < request.maxLength(); i++) {
            // [zm 10.7] Only ZSCII characters can be read, so a character with
            // no code is as if it hadn't been typed.
            int zscii = Zscii.fromUnicode(line.charAt(i), extraCharacters);
            if (zscii != Zscii.NONE) {
                text.add(zscii);
            }
        }
        return new LineInput(text, Zscii.NEWLINE);
    }

    @Override
    public int readKey(InputTimer timer) {
        // The characters of the next line, one per read, or the return itself
        // when the line is empty, which is the best a line-at-a-time reader
        // can do.
        if (!keys.isEmpty()) {
            return keys.removeFirst();
        }

        String line = nextLine();
        for (int i = 0; i < line.length(); i++) {
            int zscii = Zscii.fromUnicode(line.charAt(i), extraCharacters);
            if (zscii != Zscii.NONE) {
                keys.addLast(zscii);
            }
        }
        return keys.isEmpty() ? Zscii.NEWLINE : keys.removeFirst();
    }

    private String nextLine() {
        try {
            String line = reader.readLine();
            if (line == null) {
                throw new InputEndedException();
            }
            return line;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
