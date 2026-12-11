package io.github.jeffnyman.gruevm.accept;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.jeffnyman.gruevm.core.story.LoadedStory;
import io.github.jeffnyman.gruevm.core.story.StoryFormat;
import io.github.jeffnyman.gruevm.core.story.StoryLoader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every one of Rezrov's acceptance scripts that GrueVM can play still plays as
 * Rezrov recorded it.
 *
 * <p>The scripts and their recordings are read in place from the rezrov
 * repository beside this one, named by the {@code gruevm.acceptance} system
 * property, and their games from its entharion checkout. Neither is in CI, so
 * the test skips itself when nothing can be played. A script is passed over
 * when its game is absent or isn't a Z-Machine story, and when the play stops
 * at something GrueVM hasn't implemented yet; those are listed rather than
 * failed, and become checks as the machine grows. Any other difference fails.
 */
class RezrovScriptsTest {
    @Test
    void everyScriptGrueVmCanPlayPlaysAsRecorded() throws IOException {
        String location = System.getProperty("gruevm.acceptance");
        assumeTrue(location != null && Files.isDirectory(Path.of(location)), "Rezrov's acceptance scripts are absent.");

        List<Path> scripts;
        try (Stream<Path> files = Files.list(Path.of(location))) {
            scripts = files.filter(path -> path.getFileName().toString().endsWith(".accept")).sorted().toList();
        }

        var failures = new ArrayList<String>();
        var notYet = new ArrayList<String>();
        int passed = 0;

        for (Path path : scripts) {
            String name = path.getFileName().toString();
            AcceptanceScript script;
            try {
                script = AcceptanceScript.load(path);
            } catch (AcceptanceScriptException e) {
                failures.add(e.getMessage());
                continue;
            }

            // Passed over: a game that isn't there, or isn't for the Z-Machine
            // once it's out of any Blorb it came in.
            LoadedStory story = StoryLoader.load(script.gamePath(), script.blorbPath(),
                    new PrintStream(OutputStream.nullOutputStream()));
            if (story == null || story.format() != StoryFormat.Z_MACHINE) {
                continue;
            }
            if (!Files.isRegularFile(script.expectedPath())) {
                failures.add(name + ": nothing recorded yet");
                continue;
            }

            var errors = new ByteArrayOutputStream();
            AcceptanceResult result = AcceptanceRun.play(script, new PrintStream(errors, true, StandardCharsets.UTF_8),
                    null, null);
            if (result == null) {
                failures.add(name + ": " + errors.toString(StandardCharsets.UTF_8).strip());
                continue;
            }

            String expected = Files.readString(script.expectedPath(), StandardCharsets.UTF_8);
            AcceptanceDifference difference = AcceptanceRun.firstDifference(expected, result.text());
            if (difference == null) {
                passed++;
            } else if (result.ending() == AcceptanceEnding.NOT_SUPPORTED) {
                notYet.add(name + ": " + result.message());
            } else {
                failures.add(name + ": " + AcceptanceRun.describe(difference, result, script));
            }
        }

        System.out.println(passed + " scripts played as recorded; " + notYet.size()
                + " stopped at something not implemented yet:");
        notYet.forEach(line -> System.out.println("  " + line));

        assumeTrue(passed + notYet.size() + failures.size() > 0, "No acceptance script has its game available.");
        assertTrue(failures.isEmpty(), () -> String.join("\n\n", failures));
    }
}
