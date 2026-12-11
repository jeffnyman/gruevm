package io.github.jeffnyman.gruevm.accept;

import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.zmachine.InterpreterNumber;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.execution.HaltException;
import io.github.jeffnyman.gruevm.zmachine.execution.Interpreter;
import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.input.InputEndedException;
import io.github.jeffnyman.gruevm.zmachine.input.InputTimer;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.input.LineInputRequest;
import io.github.jeffnyman.gruevm.zmachine.screen.TextWriterScreen;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.Reader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Plays an acceptance script through the interpreter and compares what came
 * out with what was recorded.
 *
 * <p>The run uses the plainest frontend there is, the same text stream the
 * console program prints, with the script's commands played as [zm 10.2] the
 * file of commands and nothing behind it, so that a script that runs out ends
 * the game rather than waiting. The random numbers come from the script's
 * seed, [zm 2.4.2] so the play is the same every time, which is the point.
 *
 * <p>The lines the interpreter adds are marked {@code [gruevm: }, and a
 * recording made by Rezrov, whose lines are marked {@code [rezrov: }, compares
 * as if it had been made here.
 */
public final class AcceptanceRun {
    private static final String REZROV_MARK = "[rezrov: ";

    private AcceptanceRun() {}

    /** The kinds of story file a script might name. */
    public enum StoryKind {
        /** A Z-Machine story, which is what GrueVM plays so far. */
        Z_MACHINE("ZMachine"),
        /** A Glulx story. */
        GLULX("Glulx"),
        /** [blorb] A Blorb resource file, which may hold a game. */
        BLORB("Blorb"),
        /** An Aa-machine story. */
        AA_MACHINE("AaMachine"),
        /** None of these. */
        UNKNOWN("Unknown");

        private final String displayName;

        StoryKind(String displayName) {
            this.displayName = displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    /**
     * What kind of story {@code bytes} hold, from their leading bytes. A Blorb
     * file is an IFF FORM of type IFRS, an Aa-machine story one of type AAVM,
     * a Glulx story starts with "Glul", and [zm 11.1] a Z-Machine story's first
     * byte is its version, 1 to 8.
     */
    public static StoryKind kindOf(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length >= 12 && startsWith(bytes, 0, "FORM") && startsWith(bytes, 8, "IFRS")) {
            return StoryKind.BLORB;
        }
        if (bytes.length >= 12 && startsWith(bytes, 0, "FORM") && startsWith(bytes, 8, "AAVM")) {
            return StoryKind.AA_MACHINE;
        }
        if (bytes.length >= 4 && startsWith(bytes, 0, "Glul")) {
            return StoryKind.GLULX;
        }
        if (bytes.length >= 64 && bytes[0] >= 1 && bytes[0] <= 8) {
            return StoryKind.Z_MACHINE;
        }
        return StoryKind.UNKNOWN;
    }

    /**
     * Plays the script and returns what happened, or null after saying on
     * {@code errors} why the game couldn't be played.
     *
     * @param display where to show the play as it happens, or null
     * @param resume the keyboard the game goes on with when the script ends,
     *     or null to end the run there
     */
    public static AcceptanceResult play(AcceptanceScript script, PrintStream errors, Writer display, Input resume)
            throws IOException {
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(errors, "errors");
        String name = script.scriptPath().getFileName().toString();

        Path game = script.gamePath();
        if (!Files.isRegularFile(game)) {
            errors.println("gruevm: no such file: " + game);
            return null;
        }
        byte[] bytes = Files.readAllBytes(game);
        StoryKind kind = kindOf(bytes);
        if (kind == StoryKind.UNKNOWN) {
            errors.println("gruevm: " + game.getFileName() + " is not a story file GrueVM recognizes");
            return null;
        }
        if (kind != StoryKind.Z_MACHINE) {
            errors.println("gruevm: " + name + ": acceptance scripts play Z-machine games so far, and this game is "
                    + kind);
            return null;
        }

        InterpreterNumber machine = null;
        if (script.interpreter() != null) {
            machine = InterpreterNumber.parse(script.interpreter()).orElse(null);
            if (machine == null) {
                errors.println("gruevm: " + name + ": there is no interpreter called " + script.interpreter()
                        + "; the machines are " + String.join(", ", InterpreterNumber.shortNames()));
                return null;
            }
        }

        // [zm 8.8.6] A screen that shows pictures is Version 6's, which isn't
        // here yet, and a recording made with one can't be played without it.
        if (script.pictures()) {
            return new AcceptanceResult("", AcceptanceEnding.NOT_SUPPORTED, "showing pictures is not implemented yet",
                    List.of(), List.of());
        }

        ZMemory memory;
        try {
            memory = new ZMemory(bytes);
        } catch (StoryFormatException e) {
            errors.println("gruevm: " + game.getFileName() + ": " + e.getMessage());
            return null;
        }

        var output = new StringWriter();
        Writer screenWriter = display == null ? output : new TeeWriter(output, display);
        var random = new ZMachineRandom(script.seed());

        // [zm 8.4.1] A HEIGHT directive names the screen's height in lines;
        // without one the play is a stream with no bottom, told as 255.
        var screen = new TextWriterScreen(screenWriter, 80, script.height() != null ? script.height() : 255,
                script.upper());

        // [zm 10.2] With nothing behind the file of commands, the run ends when
        // the script does; with the console behind it, the player carries on
        // from there and is told so.
        Input input = resume == null ? Input.NONE : new AnnouncedInput(resume, errors);
        var interpreter = new Interpreter(memory, screen, input, random, new MemoryFiles(), machine, script.tandy());

        var commands = new MarkedCommands(script, output, random);
        interpreter.playCommands(commands);

        AcceptanceEnding ending = AcceptanceEnding.QUIT;
        String message = null;
        try {
            interpreter.run();
        } catch (UnsupportedOperationException e) {
            ending = AcceptanceEnding.NOT_SUPPORTED;
            message = e.getMessage();
        } catch (InputEndedException e) {
            ending = AcceptanceEnding.SCRIPT_ENDED;
        } catch (HaltException | StoryFormatException e) {
            ending = AcceptanceEnding.FAILED;
            message = e.getMessage();
        } finally {
            interpreter.streams().flush();
            screenWriter.flush();
        }

        return new AcceptanceResult(output.toString(), ending, message, interpreter.runtimeErrors(),
                commands.offsets());
    }

    /**
     * Where a recording and a play first part company, line by line, or null
     * when they don't. Line endings don't count, and neither does which
     * interpreter's mark is on the lines it added.
     */
    public static AcceptanceDifference firstDifference(String expected, String actual) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(actual, "actual");
        String[] expectedLines = lines(expected);
        String[] actualLines = lines(actual);
        int common = Math.min(expectedLines.length, actualLines.length);

        for (int i = 0; i < common; i++) {
            if (expectedLines[i].equals(actualLines[i])) {
                continue;
            }

            // A recording made from a shorter script ends with a bare prompt,
            // and the longer play has a command after that prompt on the same
            // line. That's the recording running out, not the play going
            // wrong, and it's said so.
            if (i == expectedLines.length - 1 && actualLines[i].startsWith(expectedLines[i])) {
                return new AcceptanceDifference(i + 1, "the recording ends there, and the play goes on for "
                        + (actualLines.length - expectedLines.length) + " more lines\n  recorded: " + expectedLines[i]
                        + "\n  played:   " + actualLines[i], true);
            }
            return new AcceptanceDifference(i + 1,
                    "  expected: " + expectedLines[i] + "\n  actual:   " + actualLines[i], false);
        }

        if (expectedLines.length > actualLines.length) {
            return new AcceptanceDifference(common + 1, "the play ends after line " + actualLines.length + ", but "
                    + (expectedLines.length - actualLines.length) + " more were expected, the first being\n  expected: "
                    + expectedLines[common], false);
        }
        if (actualLines.length > expectedLines.length) {
            return new AcceptanceDifference(common + 1, "the recording ends there, and the play goes on for "
                    + (actualLines.length - expectedLines.length) + " more lines, starting with\n  played:   "
                    + actualLines[common], true);
        }
        return null;
    }

    /**
     * Says where a difference is in both files: the line of the recording, and
     * the line of the script whose command the play was answering at that
     * point.
     */
    public static String describe(AcceptanceDifference difference, AcceptanceResult result, AcceptanceScript script) {
        Objects.requireNonNull(difference, "difference");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(script, "script");

        String expectedName = script.expectedPath().getFileName().toString();
        var where = new StringBuilder(difference.recordingEnded()
                ? "line " + difference.line() + " of " + expectedName + " is its last"
                : "line " + difference.line() + " of " + expectedName + " differs");

        // The end of the differing line in the play, and the last command read
        // before that point. The echo of a command follows the prompt on the
        // same line, so the end of the line is what places it.
        String[] lines = lines(result.text());
        int end = 0;
        for (int i = 0; i < Math.min(difference.line(), lines.length); i++) {
            end += lines[i].length() + 1;
        }
        int command = -1;
        List<Integer> offsets = result.commandOffsets();
        for (int i = 0; i < offsets.size() && offsets.get(i) <= end; i++) {
            command = i;
        }

        if (command >= 0 && command < script.commandLines().size()) {
            where.append(", while playing line ").append(script.commandLines().get(command)).append(" of the script, \"")
                    .append(script.commands().get(command)).append('"');
        } else if (command < 0) {
            where.append(", before the first command");
        }
        return where + "\n" + difference.description();
    }

    // The lines of a text, not counting the end of the last one as the start
    // of an empty line after it, with Rezrov's mark read as GrueVM's.
    private static String[] lines(String text) {
        String normalized = text.replace("\r\n", "\n");
        if (normalized.endsWith("\n")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return Arrays.stream(normalized.split("\n", -1))
                .map(line -> line.startsWith(REZROV_MARK)
                        ? AcceptanceResult.MARK + line.substring(REZROV_MARK.length())
                        : line)
                .toArray(String[]::new);
    }

    private static boolean startsWith(byte[] bytes, int offset, String ascii) {
        byte[] wanted = ascii.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < wanted.length; i++) {
            if (bytes[offset + i] != wanted[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * The script's commands as the file of commands, noting how much output
     * there was when each one was read, and changing the seed where the script
     * says to, just before the command it comes before is handed over.
     */
    private static final class MarkedCommands extends BufferedReader {
        private final AcceptanceScript script;
        private final StringWriter output;
        private final ZMachineRandom random;
        private final List<Integer> offsets = new ArrayList<>();
        private int next;

        MarkedCommands(AcceptanceScript script, StringWriter output, ZMachineRandom random) {
            super(Reader.nullReader());
            this.script = script;
            this.output = output;
            this.random = random;
        }

        List<Integer> offsets() {
            return offsets;
        }

        @Override
        public String readLine() {
            // Reseeding as the next command is read means the game's rolls for
            // that command onward come from the new stream, and nothing before
            // it is touched. It's the session's kind of seed, not [zm 2.4.2] the
            // predictable state.
            int count = script.commands().size();
            Integer seed = next <= count ? script.seedChanges().get(next) : null;
            if (seed != null) {
                random.reseed(seed);
            }
            if (next >= count) {
                // Past the end for good, so a change after the last command is
                // applied once and not on every later read.
                next = count + 1;
                return null;
            }
            offsets.add(output.getBuffer().length());
            return script.commands().get(next++);
        }

        @Override
        public void close() {
            // Nothing to close: the commands are the script's.
        }
    }

    /**
     * [zm 7.6] Files for a run, none of which touch the disk. A transcript or
     * command record the game turns on goes nowhere, since the run's own output
     * is the transcript, and there's no file of commands to offer, since the
     * script is one. A script has to be able to save and restore, since the
     * remarks on section 7 single that out as the thing a long test wants, so a
     * saved game is kept in memory and handed back on the next restore.
     * Auxiliary files are kept by name for the length of the run. Nothing is
     * ever asked, because there's nobody to ask.
     */
    private static final class MemoryFiles implements FileChooser {
        private final Map<String, ByteArrayOutputStream> auxiliary = new HashMap<>();
        private ByteArrayOutputStream saved;

        @Override
        public Writer openTranscript() {
            return Writer.nullWriter();
        }

        @Override
        public Writer openCommandRecord() {
            return Writer.nullWriter();
        }

        @Override
        public Reader openCommandFile() {
            return null;
        }

        @Override
        public OutputStream openSaveFile() {
            saved = new ByteArrayOutputStream();
            return saved;
        }

        @Override
        public InputStream openRestoreFile() {
            return saved == null || saved.size() == 0 ? null : new ByteArrayInputStream(saved.toByteArray());
        }

        @Override
        public OutputStream openAuxiliaryFileToWrite(String name, boolean prompt) {
            var file = new ByteArrayOutputStream();
            auxiliary.put(name, file);
            return file;
        }

        @Override
        public InputStream openAuxiliaryFileToRead(String name, boolean prompt) {
            ByteArrayOutputStream written = auxiliary.get(name);
            return written == null ? null : new ByteArrayInputStream(written.toByteArray());
        }
    }

    /**
     * The keyboard the game falls back on when the script ends, which says so
     * the first time it's asked, so the player knows where the script stopped
     * and they began.
     */
    private static final class AnnouncedInput implements Input {
        private final Input inner;
        private final PrintStream errors;
        private boolean announced;

        AnnouncedInput(Input inner, PrintStream errors) {
            this.inner = inner;
            this.errors = errors;
        }

        @Override
        public boolean supportsTimedInput() {
            return inner.supportsTimedInput();
        }

        @Override
        public LineInput readLine(LineInputRequest request) {
            announce();
            return inner.readLine(request);
        }

        @Override
        public int readKey(InputTimer timer) {
            announce();
            return inner.readKey(timer);
        }

        private void announce() {
            if (!announced) {
                announced = true;
                errors.println();
                errors.println("gruevm: the script has ended; the game is yours from here");
            }
        }
    }

    /** A writer that writes to two others, so that a play is kept and shown at once. */
    private static final class TeeWriter extends Writer {
        private final Writer first;
        private final Writer second;

        TeeWriter(Writer first, Writer second) {
            this.first = first;
            this.second = second;
        }

        @Override
        public void write(char[] buffer, int offset, int length) {
            try {
                first.write(buffer, offset, length);
                second.write(buffer, offset, length);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void flush() {
            try {
                first.flush();
                second.flush();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void close() {
            flush();
        }
    }
}
