package io.github.jeffnyman.gruevm.accept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AcceptanceRunTest {
    private static final Path SCRIPT = Path.of("scripts", "test.accept").toAbsolutePath();

    @Nested
    class Records {
        @Test
        void addHowAnAbnormalRunEndedToTheText() {
            var quit = new AcceptanceResult("Bye.\n", AcceptanceEnding.QUIT, null, List.of(), List.of());
            var ended = new AcceptanceResult(">", AcceptanceEnding.SCRIPT_ENDED, null, List.of(), List.of());
            var stopped = new AcceptanceResult(">", AcceptanceEnding.NOT_SUPPORTED, "no Version 6 yet", List.of(),
                    List.of());
            var failed = new AcceptanceResult(">", AcceptanceEnding.FAILED, "Division by zero.", List.of(), List.of());
            var errors = new AcceptanceResult("Bye.\n", AcceptanceEnding.QUIT, null,
                    List.of("At 1234, get_prop: object 0"), List.of());

            assertEquals("Bye.\n", quit.text());
            assertEquals(">", ended.text());
            assertEquals(">\n[gruevm: stopped: no Version 6 yet]\n", stopped.text());
            assertEquals(">\n[gruevm: error: Division by zero.]\n", failed.text());
            assertEquals("Bye.\n[gruevm: At 1234, get_prop: object 0]\n", errors.text());
        }
    }

    @Nested
    class Differences {
        @Test
        void areFoundByLine() {
            assertNull(AcceptanceRun.firstDifference("a\nb\n", "a\r\nb\r\n"));
            assertEquals(2, AcceptanceRun.firstDifference("a\nb\n", "a\nc\n").line());
            assertTrue(AcceptanceRun.firstDifference("a\nb\nc\n", "a\nb\n").description()
                    .contains("1 more were expected"));
            assertTrue(AcceptanceRun.firstDifference("a\nb\n", "a\nb\nc\n").description()
                    .contains("goes on for 1 more lines"));
        }

        @Test
        void readRezrovsMarkAsGrueVms() {
            assertNull(AcceptanceRun.firstDifference("Bye.\n[rezrov: At 0909, remove_obj L00: object 0]\n",
                    "Bye.\n[gruevm: At 0909, remove_obj L00: object 0]\n"));
            assertNotEquals(null, AcceptanceRun.firstDifference("Bye.\n[rezrov: At 0909, remove_obj L00: object 0]\n",
                    "Bye.\n[gruevm: At 0909, remove_obj L00: object 1]\n"));
            // Only as the mark at the start of a line, not as the game's text.
            assertNotEquals(null, AcceptanceRun.firstDifference("say [rezrov: hi]\n", "say [gruevm: hi]\n"));
        }

        @Test
        void tellARecordingFromAShorterScriptFromAChangedPlay() {
            // The recording of a shorter script ends with a bare prompt; the
            // same script grown has a command after that prompt. That's the
            // recording running out, not a change in the play.
            var grown = AcceptanceRun.firstDifference("Living Room\n>",
                    "Living Room\n>x toys\nThey are everywhere.\n>");
            var changed = AcceptanceRun.firstDifference("Living Room\n>", "Kitchen\n>x toys\n");

            assertTrue(grown.recordingEnded());
            assertEquals(2, grown.line());
            assertTrue(grown.description().contains("goes on for 2 more lines"));
            assertFalse(changed.recordingEnded());
            assertTrue(AcceptanceRun.firstDifference("a\nb\n", "a\nb\nc\n").recordingEnded());
        }

        @Test
        void arePlacedInBothFiles() {
            // A banner, then two commands and their replies. The offsets are
            // where the output stood when each command was read, just after its
            // prompt.
            String play = "West of House\n>look\nYou see a house.\n>north\nNorth of House\n";
            var script = AcceptanceScript.parse("! SEED=1\n! GAME=zork1.z3\n\nlook\n\nnorth\n", SCRIPT);
            var result = new AcceptanceResult(play, AcceptanceEnding.SCRIPT_ENDED, null, List.of(),
                    List.of(play.indexOf(">look") + 1, play.indexOf(">north") + 1));

            String banner = AcceptanceRun.describe(new AcceptanceDifference(1, "x", false), result, script);
            String reply = AcceptanceRun.describe(new AcceptanceDifference(3, "x", false), result, script);
            String echo = AcceptanceRun.describe(new AcceptanceDifference(4, "x", false), result, script);
            String ended = AcceptanceRun.describe(new AcceptanceDifference(4, "x", true), result, script);

            assertTrue(banner.startsWith("line 1 of test.expected differs, before the first command"), banner);
            assertTrue(reply.startsWith("line 3 of test.expected differs, while playing line 4 of the script, \"look\""),
                    reply);
            assertTrue(echo.startsWith("line 4 of test.expected differs, while playing line 6 of the script, \"north\""),
                    echo);
            assertTrue(ended.startsWith("line 4 of test.expected is its last, while playing line 6 of the script, "
                    + "\"north\""), ended);
        }
    }

    @Nested
    class Stories {
        @Test
        void areToldApartByTheirFirstBytes() {
            assertEquals(AcceptanceRun.StoryKind.Z_MACHINE, AcceptanceRun.kindOf(StoryBuilder.version(5).build()));
            assertEquals(AcceptanceRun.StoryKind.GLULX, AcceptanceRun.kindOf("Glul\0\3\1\3".getBytes(
                    StandardCharsets.ISO_8859_1)));
            assertEquals(AcceptanceRun.StoryKind.BLORB, AcceptanceRun.kindOf("FORM\0\0\0\4IFRS".getBytes(
                    StandardCharsets.ISO_8859_1)));
            assertEquals(AcceptanceRun.StoryKind.AA_MACHINE, AcceptanceRun.kindOf("FORM\0\0\0\4AAVM".getBytes(
                    StandardCharsets.ISO_8859_1)));
            assertEquals(AcceptanceRun.StoryKind.UNKNOWN, AcceptanceRun.kindOf(new byte[100]));
        }
    }

    @Nested
    class Plays {
        @TempDir
        Path dir;

        private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

        /**
         * A Version 5 game that prompts, reads a command, prints its first
         * letter and a roll of 1 to 100, and goes round again until the script
         * runs out.
         */
        private void writeGame() throws IOException {
            int[] code = {
                0xE5, 0x7F, '>', // $500 print_char '>'
                0xE4, 0x0F, 0x03, 0x00, 0x00, 0x00, 0x00, // aread #0300 #0000 -> sp
                0xD0, 0x1F, 0x03, 0x02, 0x00, 0x00, // loadb #0302 #00 -> sp
                0xE5, 0xBF, 0x00, // print_char sp
                0xE7, 0x7F, 0x64, 0x00, // random #64 -> sp
                0xE6, 0xBF, 0x00, // print_num sp
                0xBB, // new_line
                0xE2, 0x17, 0x03, 0x00, 0x01, 0x00, // storeb #0300 #01 #00
                0x8C, 0xFF, 0xDE, // jump back to $500
            };
            var story = StoryBuilder.version(5, 2048).memoryMap(0x500, 0x500)
                    .word(0x06, 0x500).word(0x0A, 0x80).word(0x0C, 0x200).word(0x08, 0x1F0)
                    .set(0x1F0, 0).set(0x1F1, 7).word(0xFE + 12, 0x10C)
                    .set(0x300, 20);
            for (int i = 0; i < code.length; i++) {
                story.set(0x500 + i, code[i]);
            }
            Files.write(dir.resolve("game.z5"), story.build());
        }

        private AcceptanceResult play(String script) throws IOException {
            writeGame();
            Path path = dir.resolve("test.accept");
            Files.writeString(path, script);
            return AcceptanceRun.play(AcceptanceScript.load(path),
                    new PrintStream(errors, true, StandardCharsets.UTF_8), null, null);
        }

        // The rolls in a play, in order.
        private static List<String> rolls(AcceptanceResult result) {
            return result.output().lines().filter(line -> line.matches(">?[a-z]\\d+")).map(line -> line.replaceAll(
                    "\\D", "")).toList();
        }

        @Test
        void playsTheCommandsEchoedAndEndsWithTheScript() throws IOException {
            var result = play("! SEED=5\n! GAME=game.z5\nlook\ntake lamp\n");

            assertEquals(AcceptanceEnding.SCRIPT_ENDED, result.ending());
            assertTrue(result.output().matches(">look\nl\\d+\n>take lamp\nt\\d+\n>"), result.output());
            assertEquals(List.of(1, result.output().indexOf("take lamp")), result.commandOffsets());
            assertEquals(List.of(), result.runtimeErrors());
            assertEquals("", errors.toString(StandardCharsets.UTF_8));
        }

        @Test
        void rollsTheSameDiceForTheSameSeed() throws IOException {
            var five = play("! SEED=5\n! GAME=game.z5\nlook\ntake lamp\n");

            assertEquals(five.output(), play("! SEED=5\n! GAME=game.z5\nlook\ntake lamp\n").output());
            assertNotEquals(five.output(), play("! SEED=6\n! GAME=game.z5\nlook\ntake lamp\n").output());
        }

        @Test
        void changesTheSeedJustBeforeTheCommandItPrecedes() throws IOException {
            var changed = play("! SEED=5\n! GAME=game.z5\nlook\n! SEED=7\ntake lamp\n");
            var five = play("! SEED=5\n! GAME=game.z5\nlook\n");
            var seven = play("! SEED=7\n! GAME=game.z5\ntake lamp\n");

            assertEquals(List.of(rolls(five).get(0), rolls(seven).get(0)), rolls(changed));
        }

        @Test
        void showsThePlayAsItHappens() throws IOException {
            writeGame();
            Path path = dir.resolve("shown.accept");
            Files.writeString(path, "! SEED=5\n! GAME=game.z5\nlook\n");
            var display = new StringWriter();

            var result = AcceptanceRun.play(AcceptanceScript.load(path),
                    new PrintStream(errors, true, StandardCharsets.UTF_8), display, null);

            assertEquals(result.output(), display.toString());
        }

        @Test
        void saysWhenTheGameIsMissingOrNotAZMachineStory() throws IOException {
            assertNull(play("! SEED=1\n! GAME=missing.z5\n"));
            assertTrue(errors.toString(StandardCharsets.UTF_8).startsWith("gruevm: no such file: "));

            errors.reset();
            Files.write(dir.resolve("game.ulx"), "Glul\0\3\1\3".getBytes(StandardCharsets.ISO_8859_1));
            assertNull(play("! SEED=1\n! GAME=game.ulx\n"));
            assertEquals("gruevm: test.accept: acceptance scripts play Z-machine games so far, and this game is "
                    + "Glulx", errors.toString(StandardCharsets.UTF_8).strip());
        }

        @Test
        void keepsASavedGameToRestore() throws IOException {
            // save -> G00, print_num G00, je G00 #2 ?quit, restore -> G01,
            // quit: "1" and then "2" when the game comes back.
            int[] code = {0xBE, 0x00, 0xFF, 0x10, 0xE6, 0xBF, 0x10, 0x41, 0x10, 0x02, 0xC6, 0xBE, 0x01, 0xFF, 0x11,
                0xBA};
            var story = StoryBuilder.version(5, 2048).memoryMap(0x500, 0x500)
                    .word(0x06, 0x500).word(0x0A, 0x80).word(0x0C, 0x200).word(0x08, 0x1F0)
                    .set(0x1F0, 0).set(0x1F1, 7).word(0xFE + 12, 0x10C);
            for (int i = 0; i < code.length; i++) {
                story.set(0x500 + i, code[i]);
            }
            Files.write(dir.resolve("saving.z5"), story.build());
            Path path = dir.resolve("saving.accept");
            Files.writeString(path, "! SEED=1\n! GAME=saving.z5\n");

            var result = AcceptanceRun.play(AcceptanceScript.load(path),
                    new PrintStream(errors, true, StandardCharsets.UTF_8), null, null);

            assertEquals("12", result.output());
            assertEquals(AcceptanceEnding.QUIT, result.ending());
        }

        @Test
        void refusesAnInterpreterThatDoesNotExist() throws IOException {
            assertNull(play("! SEED=1\n! GAME=game.z5\n! INTERPRETER=vax\n"));
            assertTrue(errors.toString(StandardCharsets.UTF_8).startsWith(
                    "gruevm: test.accept: there is no interpreter called vax; the machines are dec20, "));
        }
    }
}
