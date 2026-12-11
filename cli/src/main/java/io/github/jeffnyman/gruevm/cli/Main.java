package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.zmachine.Story;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.instructions.InstructionDecoder;
import io.github.jeffnyman.gruevm.zmachine.instructions.RoutineHeader;
import io.github.jeffnyman.gruevm.zmachine.lexing.DictionaryTable;
import io.github.jeffnyman.gruevm.zmachine.objects.ObjectTable;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextEncoder;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;

/** The console program. Given a story file, it says what the file is. */
public final class Main {
    private static final String PROGRAM = "gruevm";

    private Main() {}

    /** Runs the console program and exits with its status. */
    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    /**
     * Runs the console program, writing to {@code out} and {@code err}.
     *
     * @return the exit status: 0 for success, 1 for a file that can't be read
     *     or isn't a story, 2 for a usage error
     */
    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length != 1) {
            err.println("usage: " + PROGRAM + " <story-file>");
            return 2;
        }

        Path path = Path.of(args[0]);
        Story story;
        try {
            story = Story.load(path);
        } catch (IOException e) {
            err.println(PROGRAM + ": cannot read " + path + ": " + e.getMessage());
            return 1;
        } catch (StoryFormatException e) {
            err.println(PROGRAM + ": " + e.getMessage());
            return 1;
        }

        try {
            describe(path, story, out);
        } catch (StoryFormatException e) {
            // The header was sound but something it points at isn't. What was
            // described before the problem stands.
            err.println(PROGRAM + ": " + e.getMessage());
            return 1;
        }
        return 0;
    }

    private static void describe(Path path, Story story, PrintStream out) {
        StoryHeader header = story.header();

        out.println(path.getFileName() + ": ZMachine");
        out.println("  version %d, release %d, serial %s".formatted(
                header.version(), header.release(), header.serialCode()));

        if (!header.informVersion().replace("\0", "").isEmpty()) {
            out.println("  compiled by Inform " + header.informVersion());
        }

        out.println("  dynamic memory to %04X, high memory from %04X, %d bytes on disk".formatted(
                header.staticMemoryBase(), header.highMemoryBase(), story.memory().length()));

        if (header.hasFileLength()) {
            String verdict = header.verifyChecksum() ? "matches" : "does not match";
            out.println("  declared length %d, checksum %04X %s".formatted(
                    header.fileLength(), header.checksum(), verdict));
        } else {
            out.println("  no length or checksum recorded");
        }

        var text = new ZTextDecoder(story.memory(), header);
        var objects = new ObjectTable(story.memory(), header, text);
        if (objects.count() > 0) {
            out.println("  %d objects, the first named \"%s\"".formatted(objects.count(), objects.shortName(1)));
        }

        var dictionary = DictionaryTable.standard(story.memory(), header, text,
                ZTextEncoder.forStory(header, story.memory()));
        var separators = new StringBuilder();
        for (byte separator : dictionary.wordSeparators()) {
            separators.append((char) (separator & 0xFF));
        }
        out.println("  %d dictionary words, separators %s".formatted(dictionary.count(), separators));

        // [zm 5.4] and [zm 5.5] The first instruction the machine would
        // execute: inside the main routine in Version 6, and at the initial
        // program counter everywhere else.
        int start = header.version() == 6
                ? RoutineHeader.read(story.memory(), 6, header.unpackRoutineAddress(header.initialProgramCounter()))
                        .codeAddress()
                : header.initialProgramCounter();
        var first = new InstructionDecoder(story.memory(), header, text).decode(start);
        out.println("  first instruction at %04X: %s".formatted(start, first));
    }
}
