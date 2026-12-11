package io.github.jeffnyman.gruevm.accept;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * An acceptance script: a game, a seed, and the commands to play, in a small
 * text file that a run can be repeated from exactly.
 *
 * <p>A line beginning with {@code !} is a directive, written
 * {@code ! NAME=value}. GAME names the story file and SEED gives the session
 * seed, and both are required. BLORB names a resource file, INTERPRETER the
 * machine the game takes itself to be on, TANDY set to yes gives the game the
 * Tandy bit, UPPER set to yes puts the upper window into the play, HEIGHT names
 * the screen height in lines the game is told, PICTURES set to yes tells a
 * Version 6 game the screen can show pictures, and GRAPHICS set to yes lets a
 * Glulx game draw. Paths are relative to the script. A SEED line after some
 * commands is a change of seed that takes effect when the play reaches it.
 *
 * <p>A line beginning with {@code #} is a comment and a blank line is nothing.
 * A line of three backticks opens a fenced section, with a label after the
 * backticks if one helps, and nothing inside it is read until a bare line of
 * three backticks closes it, or the file ends. Every other line is a command,
 * in the format the Z-Machine's command files use, or a key by name:
 * {@code <up>}, {@code <down>}, {@code <left>}, {@code <right>},
 * {@code <escape>}, and {@code <space>}, or a pointer, {@code <click column,row>}
 * or {@code <link value>}. A command may be written with the prompt in front,
 * as {@code > look}, which is how a command that itself begins with {@code #},
 * {@code !}, or {@code <} is given.
 *
 * <p>The script's recorded play lives beside it in a file of the same name
 * with the extension {@code .expected}.
 */
public final class AcceptanceScript {
    private static final String FENCE = "```";

    // The keys a script may name instead of numbering, as their ZSCII codes.
    private static final Map<String, Integer> KEY_NAMES = keyNames();

    private final Path scriptPath;
    private final Path gamePath;
    private final Path blorbPath;
    private final String interpreter;
    private final boolean tandy;
    private final boolean upper;
    private final Integer height;
    private final boolean graphics;
    private final boolean pictures;
    private final int seed;
    private final List<String> commands;
    private final List<Integer> commandLines;
    private final Map<Integer, Integer> seedChanges;

    private AcceptanceScript(Path scriptPath, Path gamePath, Path blorbPath, String interpreter, boolean tandy,
            boolean upper, Integer height, boolean graphics, boolean pictures, int seed, List<String> commands,
            List<Integer> commandLines, Map<Integer, Integer> seedChanges) {
        this.scriptPath = scriptPath;
        this.gamePath = gamePath;
        this.blorbPath = blorbPath;
        this.interpreter = interpreter;
        this.tandy = tandy;
        this.upper = upper;
        this.height = height;
        this.graphics = graphics;
        this.pictures = pictures;
        this.seed = seed;
        this.commands = List.copyOf(commands);
        this.commandLines = List.copyOf(commandLines);
        this.seedChanges = Map.copyOf(seedChanges);
    }

    /** The script file itself, as a full path. */
    public Path scriptPath() {
        return scriptPath;
    }

    /** The story file to play, as a full path. */
    public Path gamePath() {
        return gamePath;
    }

    /** The resource file to use, as a full path, or null. */
    public Path blorbPath() {
        return blorbPath;
    }

    /** The machine the game should take itself to be on, as written, or null for the interpreter's choice. */
    public String interpreter() {
        return interpreter;
    }

    /** Whether the game is told the Tandy bit is set. */
    public boolean tandy() {
        return tandy;
    }

    /** Whether the upper window is put into the play whenever the game pauses for input and has changed it. */
    public boolean upper() {
        return upper;
    }

    /** [zm 8.4.1] The screen height in lines the game is told, from 1 to 255, or null for the stream's own 255. */
    public Integer height() {
        return height;
    }

    /** [glk #graphics_testing] Whether a Glulx game is told it may draw. */
    public boolean graphics() {
        return graphics;
    }

    /** [zm 8.8.6] Whether a Version 6 game is told the screen can show pictures. */
    public boolean pictures() {
        return pictures;
    }

    /** The seed for the game's random numbers at the start. */
    public int seed() {
        return seed;
    }

    /**
     * Seeds to change to partway through, by the index of the command they come
     * before. An index equal to the number of commands is a change after the
     * last of them.
     */
    public Map<Integer, Integer> seedChanges() {
        return seedChanges;
    }

    /** The commands to play, in order. */
    public List<String> commands() {
        return commands;
    }

    /** The line of the script each command came from, counting from 1. */
    public List<Integer> commandLines() {
        return commandLines;
    }

    /** Where the recorded play lives, beside the script. */
    public Path expectedPath() {
        String name = scriptPath.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return scriptPath.resolveSibling((dot < 0 ? name : name.substring(0, dot)) + ".expected");
    }

    /**
     * Reads a script from a file.
     *
     * @throws AcceptanceScriptException if the script can't be used
     */
    public static AcceptanceScript load(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        return parse(Files.readString(path, StandardCharsets.UTF_8), path);
    }

    /**
     * Parses a script's text, resolving its paths against the directory the
     * script is in.
     *
     * @throws AcceptanceScriptException if the script can't be used
     */
    public static AcceptanceScript parse(String text, Path path) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(path, "path");

        Path fullPath = path.toAbsolutePath().normalize();
        Path directory = fullPath.getParent();
        String name = path.getFileName().toString();

        Path game = null;
        Path blorb = null;
        String interpreter = null;
        boolean tandy = false;
        boolean upper = false;
        Integer height = null;
        boolean graphics = false;
        boolean pictures = false;
        Integer seed = null;
        var commands = new ArrayList<String>();
        var commandLines = new ArrayList<Integer>();
        var seedChanges = new LinkedHashMap<Integer, Integer>();
        Integer fencedFrom = null;

        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = stripCarriageReturns(lines[i]);
            String trimmed = line.strip();
            int number = i + 1;

            if (trimmed.startsWith(FENCE)) {
                String label = trimmed.substring(FENCE.length()).strip();
                if (fencedFrom == null) {
                    fencedFrom = number;
                } else if (label.isEmpty()) {
                    fencedFrom = null;
                } else {
                    throw failure(name, number, "a fenced section is still open from line " + fencedFrom
                            + "; close it with a bare " + FENCE + " first");
                }
                continue;
            }

            if (fencedFrom != null || trimmed.isEmpty() || trimmed.charAt(0) == '#') {
                continue;
            }

            if (trimmed.charAt(0) == '>') {
                commands.add(trimmed.substring(1).stripLeading());
                commandLines.add(number);
                continue;
            }

            // A named key is written as its code, which is what the command
            // file format takes; a name that isn't a key is more likely a typo
            // than a command, and is refused so that its letters aren't typed.
            if (trimmed.charAt(0) == '<' && trimmed.charAt(trimmed.length() - 1) == '>') {
                String pointer = pointer(trimmed);
                if (pointer != null) {
                    commands.add(pointer);
                    commandLines.add(number);
                    continue;
                }
                Integer code = KEY_NAMES.get(trimmed.toLowerCase(Locale.ROOT));
                if (code == null) {
                    throw failure(name, number, trimmed + " is not a key; the keys are "
                            + String.join(", ", KEY_NAMES.keySet()) + ", or <click column,row> and <link value>, "
                            + "and a command that begins with < is written with the prompt in front");
                }
                commands.add("[" + code + "]");
                commandLines.add(number);
                continue;
            }

            if (trimmed.charAt(0) != '!') {
                commands.add(line);
                commandLines.add(number);
                continue;
            }

            String directive = trimmed.substring(1).strip();
            int equals = directive.indexOf('=');
            if (equals < 0) {
                throw failure(name, number, "a directive is written ! NAME=value");
            }
            String key = directive.substring(0, equals).strip();
            String value = directive.substring(equals + 1).strip();

            switch (key.toUpperCase(Locale.ROOT)) {
                case "GAME" -> game = directory.resolve(value).normalize();
                case "BLORB" -> blorb = directory.resolve(value).normalize();
                case "INTERPRETER" -> interpreter = value;
                case "TANDY" -> tandy = yesOrNo(value, name, number, "TANDY");
                case "UPPER" -> upper = yesOrNo(value, name, number, "UPPER");
                case "GRAPHICS" -> graphics = yesOrNo(value, name, number, "GRAPHICS");
                case "PICTURES" -> pictures = yesOrNo(value, name, number, "PICTURES");
                case "HEIGHT" -> {
                    Integer rows = parseInt(value);
                    if (rows == null || rows < 1 || rows > 255) {
                        throw failure(name, number, "HEIGHT must be a whole number of 1 to 255");
                    }
                    height = rows;
                }
                case "SEED" -> {
                    Integer parsed = parseInt(value);
                    if (parsed == null || parsed < 1) {
                        throw failure(name, number, "SEED must be a whole number of 1 or more");
                    }
                    if (commands.isEmpty()) {
                        seed = parsed;
                    } else if (seed == null) {
                        throw failure(name, number, "the first SEED directive must come before the first command");
                    } else {
                        seedChanges.put(commands.size(), parsed);
                    }
                }
                default -> throw failure(name, number, "there is no " + key + " directive; the directives are GAME, "
                        + "SEED, BLORB, INTERPRETER, TANDY, UPPER, HEIGHT, PICTURES, and GRAPHICS");
            }
        }

        if (game == null) {
            throw new AcceptanceScriptException(name + ": no GAME directive names the story file");
        }
        if (seed == null) {
            throw new AcceptanceScriptException(name + ": no SEED directive gives the random number seed");
        }
        return new AcceptanceScript(fullPath, game, blorb, interpreter, tandy, upper, height, graphics, pictures, seed,
                commands, commandLines, seedChanges);
    }

    // [glk #mouse_events] and [glk #link_events] A touch of a window or a link,
    // as the command form a display understands, or null for anything else.
    private static String pointer(String line) {
        String inside = line.substring(1, line.length() - 1).strip();
        String lower = inside.toLowerCase(Locale.ROOT);

        if (lower.startsWith("click ")) {
            String[] at = inside.substring(6).split(",", -1);
            Long column = at.length == 2 ? parseUnsigned(at[0].strip()) : null;
            Long row = at.length == 2 ? parseUnsigned(at[1].strip()) : null;
            if (column == null || row == null) {
                throw new AcceptanceScriptException(line + " is not a click; a click is written <click column,row>, "
                        + "counting from zero at the window's top left corner");
            }
            return "[click " + column + "," + row + "]";
        }

        if (lower.startsWith("link ")) {
            Long value = parseUnsigned(inside.substring(5).strip());
            if (value == null || value == 0) {
                throw new AcceptanceScriptException(line + " is not a link; a link is written <link value>, "
                        + "and a link value is never zero");
            }
            return "[link " + value + "]";
        }

        return null;
    }

    private static boolean yesOrNo(String value, String name, int line, String directive) {
        return switch (value.toUpperCase(Locale.ROOT)) {
            case "1", "YES", "ON", "TRUE" -> true;
            case "0", "NO", "OFF", "FALSE" -> false;
            default -> throw failure(name, line, directive + " must be yes or no");
        };
    }

    private static AcceptanceScriptException failure(String name, int line, String message) {
        return new AcceptanceScriptException(name + ", line " + line + ": " + message);
    }

    // .NET's int.TryParse: optional surrounding whitespace and sign, digits.
    private static Integer parseInt(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // .NET's uint.TryParse.
    private static Long parseUnsigned(String text) {
        try {
            long value = Long.parseLong(text.strip());
            return value >= 0 && value <= 0xFFFF_FFFFL ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String stripCarriageReturns(String line) {
        int end = line.length();
        while (end > 0 && line.charAt(end - 1) == '\r') {
            end--;
        }
        return line.substring(0, end);
    }

    private static Map<String, Integer> keyNames() {
        var names = new LinkedHashMap<String, Integer>();
        names.put("<up>", 129);
        names.put("<down>", 130);
        names.put("<left>", 131);
        names.put("<right>", 132);
        names.put("<escape>", 27);
        names.put("<space>", 32);
        return names;
    }
}
