package io.github.jeffnyman.gruevm.zmachine.streams;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.execution.GameState;
import io.github.jeffnyman.gruevm.zmachine.execution.Output;
import io.github.jeffnyman.gruevm.zmachine.input.CommandFile;
import io.github.jeffnyman.gruevm.zmachine.input.MouseClick;
import io.github.jeffnyman.gruevm.zmachine.screen.Display;
import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * [zm 7] Where printed text goes: the screen (stream 1), the transcript
 * (stream 2), a table in memory (stream 3), and the record of commands
 * (stream 4).
 *
 * <p>[zm 7.1.2.2] While stream 3 is selected, text goes to the table and
 * nowhere else.
 */
public final class OutputStreams implements Output {
    /** [zm 7.1.2.1.1] How deep stream 3 may be nested. */
    public static final int MAX_MEMORY_DEPTH = 16;

    /** [zm op:output_stream] Stream 3 with no width to wrap its text to. */
    public static final int NO_LINE_WIDTH = -1;

    private static final int TRANSCRIPTING = 1;
    private static final char LINE_FEED = 0x0A;

    private final Display screen;
    private final GameState state;
    private final StoryHeader header;
    private final UnicodeTranslationTable extraCharacters;
    private final FileChooser files;
    private final Deque<MemoryStream> memory = new ArrayDeque<>();
    private Writer transcript;
    private boolean transcriptDeclined;
    private Writer record;
    private boolean screenSelected = true;
    private boolean transcriptSelected;

    /** Streams for a game, with stream 1 selected. */
    public OutputStreams(Display screen, GameState state, StoryHeader header,
            UnicodeTranslationTable extraCharacters, FileChooser files) {
        this.screen = Objects.requireNonNull(screen, "screen");
        this.state = Objects.requireNonNull(state, "state");
        this.header = Objects.requireNonNull(header, "header");
        this.extraCharacters = Objects.requireNonNull(extraCharacters, "extraCharacters");
        this.files = Objects.requireNonNull(files, "files");
    }

    /** Whether stream 1, the screen, is selected. */
    public boolean screenSelected() {
        return screenSelected;
    }

    /** Whether stream 2, the transcript, is selected. */
    public boolean transcriptSelected() {
        return transcriptSelected;
    }

    /** How many stream 3 tables are open. */
    public int memoryDepth() {
        return memory.size();
    }

    /** Whether stream 4, the record of commands, is selected. */
    public boolean recordSelected() {
        return record != null;
    }

    /**
     * [zm op:output_stream] Selects stream {@code stream}, or deselects it if
     * it's negative. Stream 3 writes to {@code table}.
     */
    public StreamSelection select(int stream, int table) {
        return select(stream, table, NO_LINE_WIDTH);
    }

    /**
     * [zm op:output_stream] Selects or deselects a stream, as
     * {@link #select(int, int)} does, and in Version 6 has stream 3 wrap its
     * text to {@code lineWidth} units and store it as formatted lines, unless
     * that's {@link #NO_LINE_WIDTH}.
     */
    public StreamSelection select(int stream, int table, int lineWidth) {
        // [zm op:output_stream] Whatever is buffered for the screen is shown
        // before the streams change, as Frotz also flushes.
        screen.flush();
        switch (stream) {
            case 0 -> {
                // [zm op:output_stream] If stream is 0, nothing happens.
            }
            case 1 -> screenSelected = true;
            case -1 -> screenSelected = false;
            case 2 -> {
                return selectTranscript() ? StreamSelection.SELECTED : StreamSelection.UNAVAILABLE;
            }
            case -2 -> deselectTranscript();
            case 3 -> {
                if (memory.size() >= MAX_MEMORY_DEPTH) {
                    return StreamSelection.TOO_DEEP;
                }
                // [zm 7.1.2.1] The table's contents, even its size word, are
                // ignored on selection and unspecified while it's selected.
                memory.push(new MemoryStream(table, lineWidth));
            }
            case -3 -> {
                if (!memory.isEmpty()) {
                    closeMemory();
                }
            }
            case 4 -> {
                if (record == null) {
                    record = files.openCommandRecord();
                    if (record == null) {
                        return StreamSelection.UNAVAILABLE;
                    }
                }
            }
            case -4 -> {
                if (record != null) {
                    flush(record);
                }
                record = null;
            }
            default -> {
                return StreamSelection.UNKNOWN;
            }
        }
        return StreamSelection.SELECTED;
    }

    /**
     * [zm 7.4] Makes stream 2 agree with the transcript bit in Flags 2, which
     * the game may have set or cleared directly.
     *
     * @return false if the game asked for a transcript and none is available
     */
    public boolean syncWithHeader() {
        boolean wanted = (header.flags2() & TRANSCRIPTING) != 0;
        if (wanted == transcriptSelected) {
            return true;
        }
        if (wanted) {
            return selectTranscript();
        }
        deselectTranscript();
        return true;
    }

    @Override
    public void print(int zscii) {
        // [zm 3.8.2.1] The null character prints nothing, and that holds for a
        // memory stream too: praxix writes one into stream 3 and counts on the
        // table not growing by it.
        if (zscii == Zscii.NULL) {
            return;
        }
        if (!memory.isEmpty()) {
            // [zm 7.1.2.2.1] Newlines are written to stream 3 as ZSCII 13,
            // which is what a newline is in ZSCII anyway.
            memory.peek().write(state, zscii & 0xFF, screen.fontWidth());
            return;
        }
        if (screenSelected) {
            screen.print(zscii);
        }
        if (transcript != null && transcriptSelected && screen.echoesToTranscript()) {
            writeToTranscript(zscii);
        }
    }

    /** [zm op:print_unicode] Prints a Unicode character, [zm 7.5] to each stream in its own form. */
    public void printUnicode(char character) {
        if (!memory.isEmpty()) {
            int zscii = Zscii.fromUnicode(character, extraCharacters);
            memory.peek().write(state, zscii != Zscii.NONE && Zscii.isDefinedForInputAndOutput(zscii) ? zscii : '?',
                    screen.fontWidth());
            return;
        }
        if (screenSelected) {
            screen.printUnicode(character);
        }
        if (transcript != null && transcriptSelected && screen.echoesToTranscript()) {
            write(transcript, String.valueOf(screen.canPrint(character) ? character : '?'));
        }
    }

    /**
     * [zm 7.1.1.1] The player's command goes to the transcript, which has no
     * other way of seeing it, since the keyboard echoes to the screen alone.
     * In Version 6 input goes only to the screen, and writing it to the
     * transcript is the game's responsibility.
     */
    public void echoInput(List<Integer> text, int terminator) {
        Objects.requireNonNull(text, "text");
        if (transcript == null || !transcriptSelected || header.version() == 6) {
            return;
        }
        for (int code : text) {
            writeToTranscript(code);
        }
        if (terminator == Zscii.NEWLINE) {
            write(transcript, String.valueOf(LINE_FEED));
        }
    }

    /** [zm 7.1.2.3] Writes a finished command to stream 4, in the format {@link CommandFile} reads back. */
    public void recordCommand(List<Integer> text, int terminator, MouseClick click) {
        if (record != null) {
            write(record, CommandFile.format(text, terminator, click) + LINE_FEED);
        }
    }

    /** [zm 7.1.2.3] Writes a keypress read by read_char to stream 4. */
    public void recordKey(int key, MouseClick click) {
        if (record != null) {
            write(record, CommandFile.formatKey(key, click) + LINE_FEED);
        }
    }

    /** [zm op:restart] Back to the screen alone, with no tables open. */
    public void reset() {
        memory.clear();
        screenSelected = true;
    }

    /** Shows and writes whatever is waiting. */
    public void flush() {
        screen.flush();
        if (transcript != null) {
            flush(transcript);
        }
        if (record != null) {
            flush(record);
        }
    }

    private boolean selectTranscript() {
        // [zm 7.1.1.2] A Mind Forever Voyaging turns the transcript off and on
        // again several times in quick succession, so the frontend is asked for
        // a file once per session and the answer is kept, whether it was a file
        // or a refusal.
        if (transcript == null && !transcriptDeclined) {
            transcript = files.openTranscript();
            transcriptDeclined = transcript == null;
        }
        transcriptSelected = transcript != null;
        setTranscriptBit(transcriptSelected);
        return transcriptSelected;
    }

    private void deselectTranscript() {
        if (transcript != null) {
            flush(transcript);
        }
        transcriptSelected = false;
        setTranscriptBit(false);
    }

    // [zm 7.4] The bit must hold the current status of stream 2 whichever way
    // it was changed.
    private void setTranscriptBit(boolean on) {
        header.setFlags2(on ? header.flags2() | TRANSCRIPTING : header.flags2() & ~TRANSCRIPTING);
    }

    private void writeToTranscript(int zscii) {
        if (zscii == Zscii.NEWLINE) {
            write(transcript, String.valueOf(LINE_FEED));
            return;
        }
        int unicode = Zscii.toUnicode(zscii, header.version(), extraCharacters);
        if (unicode != Zscii.NONE) {
            write(transcript, String.valueOf((char) unicode));
        }
    }

    private static void write(Writer writer, String text) {
        try {
            writer.write(text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void flush(Writer writer) {
        try {
            writer.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // [zm 7.1.2.1] When the stream is deselected, the first word of the table
    // holds the number of characters printed, and in Version 6 the header word
    // at $30 holds the width of the text in units, which is how a game measures
    // a string before placing it.
    private void closeMemory() {
        MemoryStream stream = memory.pop();
        stream.close(state);
        if (header.version() == 6) {
            header.setOutputStream3Width(Math.min(stream.width, 0xFFFF));
        }
    }

    // [zm 7.1.2.1] A table being written by stream 3: a word that will hold the
    // count, then the characters, and the interpreter does no overflow checking,
    // since making the table large enough is the game's job. With a line width,
    // [zm op:output_stream] the text is wrapped to it a word at a time and
    // stored as formatted lines instead.
    private static final class MemoryStream {
        private final int table;
        private final int lineWidth;
        private final List<Integer> line = new ArrayList<>();
        private final List<Integer> word = new ArrayList<>();
        private int lineUnits;
        private int wordUnits;
        private int at;
        private int count;

        // The width of the text in units, for Version 6: all of it, or the
        // last line's when wrapping.
        int width;

        MemoryStream(int table, int lineWidth) {
            this.table = table;
            this.lineWidth = lineWidth;
            at = table;
        }

        void write(GameState state, int zscii, int characterWidth) {
            if (lineWidth == NO_LINE_WIDTH) {
                state.writeByte(table + 2 + count, zscii);
                count++;
                if (zscii != Zscii.NEWLINE) {
                    width += characterWidth;
                }
                return;
            }
            if (zscii == Zscii.NEWLINE) {
                placeWord(state);
                emitLine(state);
            } else if (zscii == ' ') {
                placeWord(state);
                if (lineUnits + characterWidth <= lineWidth) {
                    line.add(zscii);
                    lineUnits += characterWidth;
                }
            } else {
                word.add(zscii);
                wordUnits += characterWidth;
            }
        }

        // [zm 7.1.2.1] Deselected: the first word holds the character count,
        // or for formatted text the last line goes out and a zero word ends
        // the table.
        void close(GameState state) {
            if (lineWidth == NO_LINE_WIDTH) {
                state.writeWord(table, count);
                return;
            }
            placeWord(state);
            if (!line.isEmpty() || at == table) {
                emitLine(state);
            }
            state.writeWord(at, 0);
        }

        // A word goes on the current line if it fits, and otherwise starts the
        // next, as a wrapping window would have it.
        private void placeWord(GameState state) {
            if (word.isEmpty()) {
                return;
            }
            if (!line.isEmpty() && lineUnits + wordUnits > lineWidth) {
                while (!line.isEmpty() && line.getLast() == ' ') {
                    line.removeLast();
                }
                emitLine(state);
            }
            line.addAll(word);
            lineUnits += wordUnits;
            word.clear();
            wordUnits = 0;
        }

        private void emitLine(GameState state) {
            state.writeWord(at, line.size());
            at += 2;
            for (int zscii : line) {
                state.writeByte(at++, zscii);
            }
            width = lineUnits;
            line.clear();
            lineUnits = 0;
        }
    }
}
