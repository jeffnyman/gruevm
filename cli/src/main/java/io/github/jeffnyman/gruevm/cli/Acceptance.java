package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.accept.AcceptanceDifference;
import io.github.jeffnyman.gruevm.accept.AcceptanceResult;
import io.github.jeffnyman.gruevm.accept.AcceptanceRun;
import io.github.jeffnyman.gruevm.accept.AcceptanceScript;
import io.github.jeffnyman.gruevm.accept.AcceptanceScriptException;
import io.github.jeffnyman.gruevm.zmachine.input.Input;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.function.Function;

/**
 * The {@code --accept} command: plays a script and checks the play against the
 * recording beside it.
 *
 * <p>The play is shown as it happens, so that someone building a script up
 * sees where a command went wrong, and the verdict comes at the end. The first
 * run of a script has nothing to check against, so it records what happened
 * and says so; every run after compares, and reports the first line that
 * differs. When the difference is a deliberate change, {@code --update}
 * records afresh. While a script is being written, {@code --resume} plays it
 * and then leaves the game running at the console, so the next commands can be
 * tried before they go into the file; nothing is checked or recorded.
 */
final class Acceptance {
    /** What the command does with a script once it has played it. */
    enum Mode {
        /** Compare with the recording, making one if there's none. */
        CHECK,
        /** Record afresh. */
        UPDATE,
        /** Hand the game to the player where the script ends. */
        RESUME,
    }

    private Acceptance() {}

    /**
     * Runs the script and returns the program's exit status: 0 when the play
     * matched or was recorded, or the resumed game ended, and 1 when the play
     * differed or the script couldn't be run at all.
     *
     * @param console the keyboard a resumed game goes on with, made for the
     *     story once it's known
     * @param display where the play is shown as it happens, over {@code out}
     */
    static int run(Path scriptPath, Mode mode, Function<AcceptanceScript, Input> console, Writer display,
            PrintStream out, PrintStream err) throws IOException {
        AcceptanceScript script;
        try {
            script = AcceptanceScript.load(scriptPath);
        } catch (NoSuchFileException e) {
            err.println("gruevm: no such file: " + scriptPath);
            return 1;
        } catch (AcceptanceScriptException e) {
            err.println("gruevm: " + e.getMessage());
            return 1;
        }

        AcceptanceResult result = AcceptanceRun.play(script, err, display,
                mode == Mode.RESUME ? console.apply(script) : null);
        display.flush();
        if (result == null) {
            return 1;
        }

        // The rest of the record: what the interpreter noticed, which the play
        // itself doesn't show.
        String text = result.text();
        out.print(text.substring(result.output().length()));
        if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') {
            out.println();
        }

        if (mode == Mode.RESUME) {
            return 0;
        }

        // A gap before the verdict.
        out.println();

        String name = script.scriptPath().getFileName().toString();
        Path expectedPath = script.expectedPath();
        String expectedName = expectedPath.getFileName().toString();

        if (mode == Mode.UPDATE || !Files.exists(expectedPath)) {
            Files.writeString(expectedPath, text, StandardCharsets.UTF_8);
            out.println(mode == Mode.UPDATE
                    ? "gruevm: " + name + ": updated " + expectedName
                    : "gruevm: " + name + ": recorded " + expectedName + ", which later runs will be checked against");
            return 0;
        }

        String expected = Files.readString(expectedPath, StandardCharsets.UTF_8);
        AcceptanceDifference difference = AcceptanceRun.firstDifference(expected, text);
        if (difference != null) {
            err.println(difference.recordingEnded()
                    ? "gruevm: " + name + ": the recording ends before the script does"
                    : "gruevm: " + name + ": the play differs from what was recorded");
            err.println(AcceptanceRun.describe(difference, result, script));
            err.println(difference.recordingEnded()
                    ? "If the script has grown, run again with --update to record the rest."
                    : "If the change is meant, run again with --update.");
            return 1;
        }

        out.println("gruevm: " + name + ": passed");
        return 0;
    }
}
