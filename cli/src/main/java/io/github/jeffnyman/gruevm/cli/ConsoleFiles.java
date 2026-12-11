package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Chooses files by asking on the console, unless the command line already
 * named them.
 *
 * <p>[zm 7.6] The simplest of the methods the standard allows: a prompt on
 * standard error, so that it never lands in a transcript of standard output,
 * and a path typed back. A name given up front with {@code --transcript} or
 * {@code --record} is used without asking, which is what a scripted run
 * wants.
 */
final class ConsoleFiles implements FileChooser {
    private final String transcript;
    private final String record;
    private final BufferedReader console;
    private final PrintStream err;

    ConsoleFiles(String transcript, String record, BufferedReader console, PrintStream err) {
        this.transcript = transcript;
        this.record = record;
        this.console = console;
        this.err = err;
    }

    @Override
    public Writer openTranscript() {
        return openForWriting(transcript != null ? transcript : ask("Transcript file: "));
    }

    @Override
    public Writer openCommandRecord() {
        return openForWriting(record != null ? record : ask("Record commands to: "));
    }

    @Override
    public Reader openCommandFile() {
        String path = ask("Command file: ");
        if (path == null) {
            return null;
        }
        try {
            return Files.newBufferedReader(Path.of(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            err.println("gruevm: no such file: " + path);
            return null;
        }
    }

    private String ask(String prompt) {
        err.print(prompt);
        err.flush();
        try {
            String path = console.readLine();
            return path == null || path.isBlank() ? null : path.strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // [zm 7.6.4] File errors are reported to the player directly. A file
    // already there is added to rather than replaced.
    private Writer openForWriting(String path) {
        if (path == null) {
            return null;
        }
        try {
            return Files.newBufferedWriter(Path.of(path), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            err.println("gruevm: cannot write " + path + ": " + e.getMessage());
            return null;
        }
    }
}
