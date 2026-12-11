package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.core.blorb.BlorbFile;
import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.core.story.LoadedStory;
import io.github.jeffnyman.gruevm.core.story.StoryFormat;
import io.github.jeffnyman.gruevm.core.story.StoryLoader;
import io.github.jeffnyman.gruevm.zmachine.InterpreterNumber;
import io.github.jeffnyman.gruevm.zmachine.Story;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.execution.HaltException;
import io.github.jeffnyman.gruevm.zmachine.execution.Interpreter;
import io.github.jeffnyman.gruevm.zmachine.input.InputEndedException;
import io.github.jeffnyman.gruevm.zmachine.instructions.Instruction;
import io.github.jeffnyman.gruevm.zmachine.instructions.InstructionDecoder;
import io.github.jeffnyman.gruevm.zmachine.instructions.RoutineHeader;
import io.github.jeffnyman.gruevm.zmachine.lexing.DictionaryTable;
import io.github.jeffnyman.gruevm.zmachine.objects.ObjectTable;
import io.github.jeffnyman.gruevm.zmachine.screen.TextWriterScreen;
import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextEncoder;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The console program. Given a story file alone, it says what the file is;
 * with {@code --run} it plays the game as a plain stream of text.
 */
public final class Main {
    private static final String PROGRAM = "gruevm";

    private static final String USAGE = """
            usage: gruevm <story-file> [options]
                   gruevm --accept <script> [--update | --resume]

            Given a story file alone, gruevm describes it. With --run it plays the
            game on the console, as a plain stream of text.

            options:
              --run                    play the game
              --trace                  play, listing every instruction on standard error
              --commands <file>        take commands from a file before the console
              --transcript <file>      write the transcript the game keeps to a file
              --record <file>          write the commands typed to a file
              --save <file>            save to and restore from this file, unasked
              --blorb <file>           take sounds from this resource file
              --seed <number>          seed the game's random numbers, so a play repeats
              --interpreter <machine>  tell the game which machine it is running on
              --tandy                  set the Tandy bit for a Version 1 to 3 game

            machines: %s,
                      %s, or a number from 1 to 11

            The acceptance command plays a script and checks the play against the
            recording beside it: --update records the play afresh, and --resume
            hands the game over at the console where the script ends.
            """;

    private Main() {}

    /** Runs the console program and exits with its status. */
    public static void main(String[] args) {
        // A person at a terminal sees what they type; a pipe or a file shows
        // nothing, so the commands it gives are echoed.
        var console = System.console();
        boolean terminal = console != null && console.isTerminal();
        Charset typed = terminal
                ? Charset.forName(System.getProperty("stdin.encoding"), Charset.defaultCharset())
                : StandardCharsets.UTF_8;
        System.exit(run(args, new InputStreamReader(System.in, typed), !terminal, System.out, System.err));
    }

    /** Runs the console program with no input, writing to {@code out} and {@code err}. */
    static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, Reader.nullReader(), true, out, err);
    }

    /**
     * Runs the console program, reading the player's commands from {@code in}
     * and writing to {@code out} and {@code err}.
     *
     * @param echoInput whether to show the commands read, which a terminal
     *     does by itself
     * @return the exit status: 0 for success, 1 for a file that can't be read
     *     or isn't a story or a game that stops with an error, 2 for a usage
     *     error, and 3 for a game that reaches something not implemented yet
     */
    static int run(String[] args, Reader in, boolean echoInput, PrintStream out, PrintStream err) {
        if (args.length > 0 && args[0].equals("--accept")) {
            return accept(args, in, echoInput, out, err);
        }

        Options options = Options.parse(args);
        if (options == null) {
            return usage(err);
        }

        if (options.commands != null && !Files.isRegularFile(Path.of(options.commands))) {
            err.println(PROGRAM + ": no such file: " + options.commands);
            return 1;
        }

        Path path = Path.of(options.story);
        Story story;
        BlorbFile resources = null;
        try {
            if (options.run) {
                // [blorb 5] A game to play may come packaged with its resources,
                // or have them beside it.
                LoadedStory loaded = StoryLoader.load(path, options.blorb == null ? null : Path.of(options.blorb),
                        err);
                if (loaded == null) {
                    return 1;
                }
                if (loaded.format() != StoryFormat.Z_MACHINE) {
                    err.println(PROGRAM + ": " + path.getFileName() + " is a " + loaded.format()
                            + " game, and GrueVM plays only the Z-Machine so far");
                    return 1;
                }
                story = Story.of(loaded.bytes());
                resources = loaded.resources();
            } else {
                story = Story.load(path);
            }
        } catch (IOException e) {
            err.println(PROGRAM + ": cannot read " + path + ": " + e.getMessage());
            return 1;
        } catch (StoryFormatException e) {
            err.println(PROGRAM + ": " + e.getMessage());
            return 1;
        }

        if (options.run) {
            return play(story, resources, options, in, echoInput, out, err);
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

    private static int usage(PrintStream err) {
        var names = InterpreterNumber.shortNames();
        err.print(USAGE.formatted(String.join(", ", names.subList(0, 6)),
                String.join(", ", names.subList(6, names.size()))));
        return 2;
    }

    private static int accept(String[] args, Reader in, boolean echoInput, PrintStream out, PrintStream err) {
        Acceptance.Mode mode;
        if (args.length == 2) {
            mode = Acceptance.Mode.CHECK;
        } else if (args.length == 3 && args[2].equals("--update")) {
            mode = Acceptance.Mode.UPDATE;
        } else if (args.length == 3 && args[2].equals("--resume")) {
            mode = Acceptance.Mode.RESUME;
        } else {
            return usage(err);
        }

        // A resumed game goes on at the console, which reads the story's extra
        // characters once the script has named the story.
        var console = in instanceof BufferedReader buffered ? buffered : new BufferedReader(in);
        Writer screen = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        try {
            return Acceptance.run(Path.of(args[1]), mode, script -> {
                try {
                    LoadedStory loaded = StoryLoader.load(script.gamePath(), script.blorbPath(),
                            new PrintStream(OutputStream.nullOutputStream()));
                    if (loaded != null) {
                        var story = Story.of(loaded.bytes());
                        return new ConsoleInput(console, echoInput ? screen : null, story.header().version(),
                                UnicodeTranslationTable.forStory(story.header(), story.memory()));
                    }
                } catch (IOException | StoryFormatException e) {
                    // The run itself will say what's wrong with the story.
                }
                return new ConsoleInput(console, echoInput ? screen : null, 5, UnicodeTranslationTable.DEFAULT);
            }, screen, out, err);
        } catch (IOException e) {
            err.println(PROGRAM + ": " + e.getMessage());
            return 1;
        }
    }

    private static int play(Story story, BlorbFile resources, Options options, Reader in, boolean echoInput,
            PrintStream out, PrintStream err) {
        // [zm 16] and [zm 3.8.5] The font 3 characters and the accented ones
        // are Unicode, which goes out as UTF-8.
        Writer screen = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        var console = in instanceof BufferedReader buffered ? buffered : new BufferedReader(in);
        var header = story.header();
        var extraCharacters = UnicodeTranslationTable.forStory(header, story.memory());

        // [zm 2.4.2] A seed makes the game's random numbers predictable, so a
        // scripted run plays the same way every time.
        var interpreter = new Interpreter(story.memory(), new TextWriterScreen(screen),
                new ConsoleInput(console, echoInput ? screen : null, header.version(), extraCharacters),
                options.seed > 0 ? new ZMachineRandom(options.seed) : new ZMachineRandom(),
                new ConsoleFiles(options.transcript, options.record, options.save, console, err),
                new ConsoleSound(screen), options.machine, options.tandy);
        if (resources != null) {
            try {
                interpreter.useResources(resources);
            } catch (IllegalArgumentException e) {
                // [blorb 6] Complain righteously, then carry on without.
                err.println(PROGRAM + ": ignoring the resource file: " + e.getMessage());
            }
        }

        try {
            if (options.commands != null) {
                interpreter.playCommands(Files.newBufferedReader(Path.of(options.commands), StandardCharsets.UTF_8));
            }
            if (options.trace) {
                while (!interpreter.hasQuit()) {
                    Instruction next = interpreter.decoder().decode(interpreter.state().programCounter());
                    err.println("%05X  %s".formatted(next.address(), next));
                    interpreter.step();
                }
            } else {
                interpreter.run();
            }
        } catch (UnsupportedOperationException e) {
            return stopped(interpreter, screen, err, "stopped", e.getMessage(), 3);
        } catch (InputEndedException e) {
            // The console was a pipe or a file and it ran dry while the game
            // still wanted a command, which is a normal way for a scripted run
            // to end.
            return stopped(interpreter, screen, err, "input ended", null, 0);
        } catch (HaltException | StoryFormatException | IOException e) {
            return stopped(interpreter, screen, err, "error", e.getMessage(), 1);
        } finally {
            interpreter.streams().flush();
            flush(screen);

            // [zm A] Whatever the game did that it shouldn't have, at the level
            // the interpreter was asked to notice.
            for (String error : interpreter.runtimeErrors()) {
                err.println(PROGRAM + ": " + error);
            }
        }
        return 0;
    }

    private static int stopped(Interpreter interpreter, Writer screen, PrintStream err, String what, String message,
            int status) {
        interpreter.streams().flush();
        flush(screen);
        err.println();
        err.println("%s: %s after %d instructions%s".formatted(PROGRAM, what, interpreter.instructionsExecuted(),
                message == null ? "" : ": " + message));
        return status;
    }

    private static void flush(Writer writer) {
        try {
            writer.flush();
        } catch (IOException e) {
            // The console has gone, and there's nowhere left to say so.
        }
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

    // The command line: a story file, then options.
    private static final class Options {
        String story;
        boolean run;
        boolean trace;
        boolean tandy;
        String commands;
        String transcript;
        String record;
        String save;
        String blorb;
        int seed;
        InterpreterNumber machine;

        // The options, or null when they don't make sense.
        static Options parse(String[] args) {
            if (args.length < 1 || args[0].startsWith("--")) {
                return null;
            }
            var options = new Options();
            options.story = args[0];
            for (int i = 1; i < args.length; i++) {
                String value = i + 1 < args.length ? args[i + 1] : null;
                switch (args[i]) {
                    case "--run" -> options.run = true;
                    case "--trace" -> {
                        options.run = true;
                        options.trace = true;
                    }
                    case "--tandy" -> options.tandy = true;
                    case "--commands" -> options.commands = value;
                    case "--transcript" -> options.transcript = value;
                    case "--record" -> options.record = value;
                    case "--save" -> options.save = value;
                    case "--blorb" -> options.blorb = value;
                    case "--seed" -> options.seed = value == null ? 0 : parsePositive(value);
                    case "--interpreter" -> options.machine = value == null
                            ? null
                            : InterpreterNumber.parse(value).orElse(null);
                    default -> {
                        return null;
                    }
                }

                // Every option that takes a value needs a good one, and asks
                // for the game to be played.
                switch (args[i]) {
                    case "--commands", "--transcript", "--record", "--save", "--blorb", "--seed", "--interpreter" -> {
                        boolean good = switch (args[i]) {
                            case "--seed" -> options.seed > 0;
                            case "--interpreter" -> options.machine != null;
                            default -> value != null;
                        };
                        if (!good) {
                            return null;
                        }
                        options.run = true;
                        i++;
                    }
                    default -> { }
                }
            }
            return options;
        }

        private static int parsePositive(String text) {
            try {
                return Math.max(Integer.parseInt(text), 0);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }
}
