package io.github.jeffnyman.gruevm.zmachine.input;

import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Input stream 1: a file of commands, read back in the format that output
 * stream 4 writes.
 *
 * <p>[zm 10.2] and [zm 10.2.1] The second input stream is a file in the format
 * output stream 4 records in. [zm 7.1.2.3] That stream holds the player's
 * whole commands and the keypresses read by read_char, one per line, and the
 * remarks on section 7 suggest a style for what plain text can't carry, which
 * Frotz adopted and this follows so that the two can exchange files:
 *
 * <pre>
 * take lamp              an ordinary command
 * turn it on.[154]       command, full stop, then keypad 9
 * look unde[0]           timed out input
 * [254][10][6]           mouse-click at (10,6)
 * </pre>
 *
 * <p>A code in square brackets is a ZSCII value, and a plain character is
 * itself. A line's last code, if it's a terminator, is the key that ended the
 * command; otherwise the command ended with a carriage return, which is never
 * written.
 *
 * <p>[zm 10.2.2] A game can't tell which stream it's reading from, and an
 * interpreter is free to play a whole game from a file.
 */
public final class CommandFile implements AutoCloseable {
    private final BufferedReader reader;
    private final UnicodeTranslationTable extraCharacters;

    // The keys of the line being handed out one read_char at a time, and how
    // many of them have gone.
    private List<Integer> keys;
    private int keyIndex;
    private String pending;
    private MouseClick lastClick;

    /** A file of commands read from {@code reader}, with the story's extra characters. */
    public CommandFile(Reader reader, UnicodeTranslationTable extraCharacters) {
        Objects.requireNonNull(reader, "reader");
        this.reader = reader instanceof BufferedReader buffered ? buffered : new BufferedReader(reader);
        this.extraCharacters = Objects.requireNonNull(extraCharacters, "extraCharacters");
    }

    /**
     * [zm 10.3.2] The position of the last click read, from the two codes that
     * follow a click character in the file, or null.
     */
    public MouseClick lastClick() {
        return lastClick;
    }

    /**
     * Reads the next command, or returns null when the file has ended.
     *
     * <p>A timer in the request isn't this class's business: a timed-out read
     * that was recorded is in the file as a line ending in [0], and the
     * interpreter decides, before asking for a line, whether the game's timer
     * has its say first.
     */
    public LineInput readLine(LineInputRequest request) {
        Objects.requireNonNull(request, "request");

        // Whatever a line of keys still held is left behind: a command starts
        // on a line of its own.
        keys = null;
        List<Integer> codes = readCodes();
        if (codes == null) {
            return null;
        }

        var text = new ArrayList<>(request.initial());
        int terminator = Zscii.NEWLINE;
        for (int code : codes) {
            if (code == Zscii.NULL || request.terminators().isTerminator(code)) {
                terminator = code;
                break;
            }
            if (text.size() < request.maxLength()) {
                text.add(code);
            }
        }
        return new LineInput(text, terminator);
    }

    /**
     * Reads the next keypress, or returns -1 when the file has ended. A line
     * with nothing on it is the return key, and a line with more than one code
     * on it gives them to the reads that follow, one each, before the next
     * line is looked at.
     *
     * <p>The format has one key per line, so a longer line isn't something a
     * recording writes. It's what a person writes for a game that takes its
     * whole command through read_char, as Bureaucracy and Custard do: the
     * command on one line, then a line with nothing on it for the return.
     */
    public int readKey() {
        if (hasPendingKeys()) {
            return keys.get(keyIndex++);
        }

        keys = null;
        List<Integer> codes = readCodes();
        if (codes == null) {
            return -1;
        }
        if (codes.isEmpty()) {
            return Zscii.NEWLINE;
        }
        keys = codes;
        keyIndex = 1;
        return codes.get(0);
    }

    /** Whether the file has anything left: a line still to read, or keys of the last one. */
    public boolean hasMore() {
        return hasPendingKeys() || peekLine() != null;
    }

    /** Whether keys of the last line read are still to be handed out. */
    public boolean hasPendingKeys() {
        return keys != null && keyIndex < keys.size();
    }

    /**
     * Takes a line of {@code [0]}, the code a recording writes for a read that
     * timed out, if that's what comes next. The interpreter asks this after a
     * timer has ended a replayed read on its own, so that a recorded timeout
     * isn't then taken for a keypress.
     */
    public boolean takeTimeout() {
        if (hasPendingKeys() || !"[0]".equals(peekLine())) {
            return false;
        }
        keys = null;
        nextLine();
        return true;
    }

    /** Closes the file, when it runs out or the game goes back to the keyboard. */
    @Override
    public void close() {
        try {
            reader.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * [zm 7.1.2.3] A finished command as one line of the format this class
     * reads: plain characters as themselves, anything else as a bracketed
     * code, and the terminating key last unless it was the return key, which
     * is never written.
     */
    public static String format(List<Integer> text, int terminator, MouseClick click) {
        Objects.requireNonNull(text, "text");
        var line = new StringBuilder(text.size() + 8);
        for (int code : text) {
            appendCode(line, code);
        }
        if (terminator != Zscii.NEWLINE) {
            appendCode(line, terminator);
            appendClick(line, terminator, click);
        }
        return line.toString();
    }

    /**
     * [zm 7.1.2.3] A keypress read by read_char as one line: the key, or
     * nothing at all for the return key, and for a click its position after.
     */
    public static String formatKey(int key, MouseClick click) {
        if (key == Zscii.NEWLINE) {
            return "";
        }
        var line = new StringBuilder(8);
        appendCode(line, key);
        appendClick(line, key, click);
        return line.toString();
    }

    // [zm 7.1.2.3] A click is written with its x and y after it, as
    // "[254][10][6]" in the remarks on section 7.
    private static void appendClick(StringBuilder line, int code, MouseClick click) {
        if (click != null && Zscii.isClick(code)) {
            line.append('[').append(click.x()).append("][").append(click.y()).append(']');
        }
    }

    // A printable ASCII character other than the bracket is itself; everything
    // else, the bracket included, is [code].
    private static void appendCode(StringBuilder line, int code) {
        if (code >= Zscii.SPACE && code <= Zscii.TILDE && code != '[') {
            line.append((char) code);
        } else {
            line.append('[').append(code).append(']');
        }
    }

    // One line of lookahead over the reader, so that the end of the file and a
    // recorded timeout can be seen before a line is taken.
    private String peekLine() {
        if (pending == null) {
            try {
                pending = reader.readLine();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return pending;
    }

    private String nextLine() {
        String line = peekLine();
        pending = null;
        return line;
    }

    // One line of the file as ZSCII codes, or null at the end.
    private List<Integer> readCodes() {
        String line = nextLine();
        if (line == null) {
            return null;
        }

        var codes = new ArrayList<Integer>();
        int[] index = new int[1];
        for (index[0] = 0; index[0] < line.length(); index[0]++) {
            int code = line.charAt(index[0]) == '[' ? readBracketedCode(line, index) : -1;
            if (code >= 0) {
                // Frotz writes its own hot keys as codes from 1000 up, which
                // mean nothing to any other interpreter.
                if (code >= 1000) {
                    continue;
                }
                codes.add(code);

                // [zm 10.3.2] A click is followed by its coordinates, x then
                // y, which are kept for the interpreter rather than taken for
                // keys.
                if (Zscii.isClick(code)) {
                    int[] position = new int[2];
                    for (int coordinate = 0; coordinate < 2 && index[0] + 1 < line.length()
                            && line.charAt(index[0] + 1) == '['; coordinate++) {
                        index[0]++;
                        int value = readBracketedCode(line, index);
                        position[coordinate] = Math.max(value, 0);
                    }
                    lastClick = new MouseClick(position[0], position[1], 1);
                }
            } else {
                int zscii = Zscii.fromUnicode(line.charAt(index[0]), extraCharacters);
                if (zscii != Zscii.NONE) {
                    codes.add(zscii);
                }
            }
        }
        return codes;
    }

    // Reads [digits] starting at the bracket at index[0], leaving index[0] on
    // the closing bracket, or returns -1 and leaves it alone so that a bare
    // bracket is taken as the character it is.
    private static int readBracketedCode(String line, int[] index) {
        int value = 0;
        int end = index[0] + 1;
        while (end < line.length() && line.charAt(end) >= '0' && line.charAt(end) <= '9') {
            value = value * 10 + (line.charAt(end) - '0');
            if (value > 0xFFFF) {
                return -1;
            }
            end++;
        }
        if (end == index[0] + 1 || end >= line.length() || line.charAt(end) != ']') {
            return -1;
        }
        index[0] = end;
        return value;
    }
}
