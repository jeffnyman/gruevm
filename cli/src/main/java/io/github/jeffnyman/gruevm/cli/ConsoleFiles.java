package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.zmachine.saves.AuxiliaryFileName;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Chooses files by asking on the console, unless the command line already
 * named them.
 *
 * <p>[zm 7.6] The simplest of the methods the standard allows: a prompt on
 * standard error, so that it never lands in a transcript of standard output,
 * and a path typed back. A name given up front with {@code --transcript},
 * {@code --record}, or {@code --save} is used without asking, which is what a
 * scripted run wants; the remarks on section 7 note how useful it is to save
 * partway through a long test script. Otherwise a saved game is asked for every
 * time, since a player saves under many names, and an auxiliary file is asked
 * about only when the game wants confirmation.
 */
final class ConsoleFiles implements FileChooser {
    private final String transcript;
    private final String record;
    private final String save;
    private final BufferedReader console;
    private final PrintStream err;

    ConsoleFiles(String transcript, String record, String save, BufferedReader console, PrintStream err) {
        this.transcript = transcript;
        this.record = record;
        this.save = save;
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

    @Override
    public OutputStream openSaveFile() {
        String path = save != null ? save : ask("Save to: ");
        return path == null ? null : (OutputStream) openStream(path, true);
    }

    @Override
    public InputStream openRestoreFile() {
        String path = save != null ? save : ask("Restore from: ");
        return path == null ? null : (InputStream) openStream(path, false);
    }

    @Override
    public OutputStream openAuxiliaryFileToWrite(String name, boolean prompt) {
        String path = auxiliaryPath(name, prompt);
        return path == null ? null : (OutputStream) openStream(path, true);
    }

    @Override
    public InputStream openAuxiliaryFileToRead(String name, boolean prompt) {
        String path = auxiliaryPath(name, prompt);
        return path == null ? null : (InputStream) openStream(path, false);
    }

    // [zm 7.6.1.1] The older text's ".AUX" extension, which is as good as any
    // and tells a glance what the file is.
    private String auxiliaryPath(String name, boolean prompt) {
        String path = name + ".AUX";
        if (prompt) {
            err.print("File name [" + path + "]: ");
            err.flush();
            String typed;
            try {
                typed = console.readLine();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            if (typed == null) {
                return null;
            }
            if (!typed.isBlank()) {
                path = AuxiliaryFileName.sanitize(typed.strip()) + ".AUX";
            }
        }
        return path;
    }

    // [zm 7.6.4] File errors are reported to the player directly, except that a
    // file not found on reading is only a failure. A saved game replaces
    // whatever was there.
    private Closeable openStream(String path, boolean forWriting) {
        try {
            return forWriting ? Files.newOutputStream(Path.of(path)) : Files.newInputStream(Path.of(path));
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException | InvalidPathException e) {
            err.println("gruevm: cannot open " + path + ": " + e.getMessage());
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
