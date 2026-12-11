package io.github.jeffnyman.gruevm.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
    @TempDir
    Path dir;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        return Main.run(args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private int play(String typed, boolean echo, String... args) {
        return Main.run(args, new StringReader(typed), echo,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private String err() {
        return err.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    // The object table at 0x200, with its defaults and then the first entry.
    private static final int OBJECTS = 0x200;

    /**
     * A story with one object and no name for it. The object's property table
     * starts where a second entry would, which is how the count is deduced,
     * and holds a zero-length name and no properties.
     */
    private static StoryBuilder story(int version) {
        int first = OBJECTS + (version <= 3 ? 62 : 126);
        int entrySize = version <= 3 ? 9 : 14;
        int pointer = first + (version <= 3 ? 7 : 12);
        return StoryBuilder.version(version).memoryMap(0x0300, 0x0300)
                .word(0x0A, OBJECTS).word(pointer, first + entrySize)
                // An empty dictionary at 0x2E0: the separators . , and ", 9-byte
                // entries, and none of them.
                .word(0x08, DICTIONARY).set(DICTIONARY, 3)
                .set(DICTIONARY + 1, '.').set(DICTIONARY + 2, ',').set(DICTIONARY + 3, '"')
                .set(DICTIONARY + 4, 9)
                // Execution starts with a quit at 0x380.
                .word(0x06, START).set(START, 0xBA);
    }

    private static final int DICTIONARY = 0x2E0;
    private static final int START = 0x380;

    private Path story(String name, byte[] bytes) throws IOException {
        Path file = dir.resolve(name);
        Files.write(file, bytes);
        return file;
    }

    @Test
    void describesAStory() throws IOException {
        Path file = story("test.z3", story(3).release(88).serial("840726").set(0x300, 0x42).build());

        assertEquals(0, run(file.toString()));
        assertEquals("""
                test.z3: ZMachine
                  version 3, release 88, serial 840726
                  dynamic memory to 0300, high memory from 0300, 1024 bytes on disk
                  declared length 1024, checksum 01CD matches
                  1 objects, the first named ""
                  0 dictionary words, separators .,"
                  first instruction at 0380: quit
                """, out());
        assertEquals("", err());
    }

    @Test
    void countsTheObjectsAndNamesTheFirst() throws IOException {
        // One object, whose property table starts where a second entry would:
        // a two-word name, "lamp", then the end of its properties.
        int first = OBJECTS + 62;
        int properties = first + 9;
        Path file = story("lamp.z3", story(3)
                .word(first + 7, properties)
                .set(properties, 2).zText(properties + 1, 17, 6, 18, 21)
                .build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().contains("\n  1 objects, the first named \"lamp\"\n"), out());
    }

    @Test
    void reportsAnObjectTableItCannotRead() throws IOException {
        // The header is sound, but the first object's name uses an
        // abbreviation in a story with no abbreviations table.
        int first = OBJECTS + 62;
        int properties = first + 9;
        Path file = story("broken.z3", story(3)
                .word(first + 7, properties)
                .set(properties, 1).zText(properties + 1, 1, 0, 0)
                .build());

        assertEquals(1, run(file.toString()));
        assertTrue(out().contains("  declared length 1024"), out());
        assertEquals("gruevm: The text uses an abbreviation, but the story file has no abbreviations table.\n", err());
    }

    @Test
    void startsInsideTheMainRoutineInVersion6() throws IOException {
        // The packed address $D0 is the routine at 0x340, which has two locals
        // and no initial values, so its code begins at 0x341.
        Path file = story("arthur.z6", story(6)
                .word(0x06, 0xD0).set(0x340, 2).set(0x341, 0xBB)
                .build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().endsWith("\n  first instruction at 0341: new_line\n"), out());
    }

    @Test
    void reportsAFirstInstructionItCannotDecode() throws IOException {
        Path file = story("illegal.z3", story(3).set(START, 0xBE).build());

        assertEquals(1, run(file.toString()));
        assertTrue(out().contains("\n  0 dictionary words"), out());
        assertEquals("gruevm: The instruction at 0380 uses 0OP:190, which does not exist in Version 3.\n", err());
    }

    @Test
    void saysWhenNoLengthIsRecorded() throws IOException {
        Path file = story("old.z3", story(3).withoutLength().build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().contains("\n  no length or checksum recorded\n"), out());
    }

    @Test
    void saysWhenTheChecksumDoesNotMatch() throws IOException {
        Path file = story("bad.z5", story(5).set(0x300, 1).checksum(0x1234).build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().contains("\n  declared length 1024, checksum 1234 does not match\n"), out());
    }

    @Test
    void namesTheCompilerForAnInformStory() throws IOException {
        Path file = story("inform.z5", story(5)
                .set(0x3C, '6').set(0x3D, '.').set(0x3E, '3').set(0x3F, '1').build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().contains("\n  compiled by Inform 6.31\n"), out());
    }

    @Test
    void reportsAFileThatIsNotAStory() throws IOException {
        Path file = story("junk.z5", new byte[100]);

        assertEquals(1, run(file.toString()));
        assertEquals("gruevm: Byte $00 holds the version number, which must be 1 to 8, but it is 0.\n", err());
        assertEquals("", out());
    }

    @Test
    void reportsAFileThatCannotBeRead() {
        assertEquals(1, run(dir.resolve("missing.z3").toString()));
        assertTrue(err().startsWith("gruevm: cannot read "), err());
    }

    @Test
    void explainsItsUsage() {
        assertEquals(2, run());
        assertTrue(err().startsWith("usage: gruevm <story-file> [options]\n"), err());
        assertTrue(err().contains("--commands <file>"), err());
        assertTrue(err().contains("machines: dec20, apple2e, macintosh, amiga, atarist, ibmpc,\n"), err());
    }

    @Test
    void refusesOptionsItCannotUse() throws IOException {
        String file = story("test.z5", story(5).build()).toString();

        assertEquals(2, run(file, "--seed", "0"));
        assertEquals(2, run(file, "--interpreter", "vax"));
        assertEquals(2, run(file, "--commands"));
        assertEquals(2, run(file, "--loud"));
    }

    // The text buffer, clear of the objects and the dictionary.
    private static final int TEXT = 0x2C0;

    /**
     * A Version 5 game that prints a prompt, reads a command, prints its first
     * letter as the game stored it, and quits.
     */
    private Path game() throws IOException {
        int[] code = {
            0xE5, 0x7F, '>', // print_char '>'
            0xE4, 0x0F, 0x02, 0xC0, 0x00, 0x00, 0x00, // aread #02C0 #0000 -> sp
            0xD0, 0x1F, 0x02, 0xC2, 0x00, 0x00, // loadb #02C2 #00 -> sp
            0xE5, 0xBF, 0x00, // print_char sp
            0xBB, 0xBA, // new_line, quit
        };
        var builder = story(5).set(TEXT, 20);
        for (int i = 0; i < code.length; i++) {
            builder.set(START + i, code[i]);
        }
        return story("game.z5", builder.build());
    }

    @Test
    void playsAGameFromTheConsoleAndShowsWhatWasPipedIn() throws IOException {
        assertEquals(0, play("Look\n", true, game().toString(), "--run"));
        assertEquals(">Look\nl\n", out());
        assertEquals("", err());
    }

    @Test
    void leavesTheEchoToATerminal() throws IOException {
        assertEquals(0, play("Look\n", false, game().toString(), "--run"));
        assertEquals(">l\n", out());
    }

    @Test
    void playsCommandsFromAFileFirst() throws IOException {
        Path commands = dir.resolve("commands.txt");
        Files.writeString(commands, "Look\n");

        assertEquals(0, play("", true, game().toString(), "--commands", commands.toString()));
        assertEquals(">Look\nl\n", out());
    }

    @Test
    void reportsACommandFileThatIsNotThere() throws IOException {
        assertEquals(1, run(game().toString(), "--commands", dir.resolve("none.txt").toString()));
        assertTrue(err().startsWith("gruevm: no such file: "), err());
    }

    @Test
    void endsQuietlyWhenTheInputRunsOut() throws IOException {
        assertEquals(0, play("", true, game().toString(), "--run"));
        assertEquals(">", out());
        assertEquals("\ngruevm: input ended after 1 instructions\n", err());
    }

    @Test
    void stopsAtWhatIsNotImplementedYet() throws IOException {
        // [zm 5.4] The main routine at $380, with no locals, whose first
        // instruction is mouse_window #01, which belongs to the Version 6
        // screen.
        Path file = story("mouse.z6", story(6).word(0x06, START / 4).set(START, 0).set(START + 1, 0xBE)
                .set(START + 2, 0x17).set(START + 3, 0x7F).set(START + 4, 0x01).build());

        assertEquals(3, play("", true, file.toString(), "--run"));
        assertEquals("\ngruevm: stopped after 0 instructions: At 0381, mouse_window #01: mouse_window is not "
                + "implemented yet\n", err());
    }

    @Test
    void reportsTheGamesRuntimeErrors() throws IOException {
        // set_window #02, then quit.
        Path file = story("window.z5", story(5).set(START, 0xEB).set(START + 1, 0x7F).set(START + 2, 0x02)
                .set(START + 3, 0xBA).build());

        assertEquals(0, play("", true, file.toString(), "--run"));
        assertEquals("gruevm: At 0380, set_window #02: there is no window 2\n", err());
    }

    @Test
    void tracesEveryInstruction() throws IOException {
        assertEquals(0, play("Look\n", true, game().toString(), "--trace"));
        assertTrue(err().startsWith("00380  print_char #3E\n00383  aread #02C0 #0000 -> sp\n"), err());
    }

    private Path script(String commands) throws IOException {
        game();
        Path script = dir.resolve("test.accept");
        Files.writeString(script, "! SEED=1\n! GAME=game.z5\n" + commands);
        return script;
    }

    @Test
    void recordsAScriptsFirstPlayAndChecksTheNext() throws IOException {
        Path script = script("look\n");

        assertEquals(0, run("--accept", script.toString()));
        assertEquals(">look\nl\n\ngruevm: test.accept: recorded test.expected, which later runs will be checked "
                + "against\n", out());
        assertEquals(">look\nl\n", Files.readString(dir.resolve("test.expected")));

        out.reset();
        assertEquals(0, run("--accept", script.toString()));
        assertEquals(">look\nl\n\ngruevm: test.accept: passed\n", out());
        assertEquals("", err());
    }

    @Test
    void saysWhereAPlayDiffersFromItsRecording() throws IOException {
        Path script = script("look\n");
        Files.writeString(dir.resolve("test.expected"), ">look\nk\n");

        assertEquals(1, run("--accept", script.toString()));
        assertEquals("""
                gruevm: test.accept: the play differs from what was recorded
                line 2 of test.expected differs, while playing line 3 of the script, "look"
                  expected: k
                  actual:   l
                If the change is meant, run again with --update.
                """, err());
    }

    @Test
    void recordsAfreshWhenAsked() throws IOException {
        Path script = script("look\n");
        Files.writeString(dir.resolve("test.expected"), ">look\nk\n");

        assertEquals(0, run("--accept", script.toString(), "--update"));
        assertTrue(out().endsWith("\ngruevm: test.accept: updated test.expected\n"), out());
        assertEquals(">look\nl\n", Files.readString(dir.resolve("test.expected")));
    }

    @Test
    void handsTheGameOverWhereTheScriptEnds() throws IOException {
        Path script = script("");

        assertEquals(0, play("Look\n", true, "--accept", script.toString(), "--resume"));
        assertEquals(">Look\nl\n", out());
        assertEquals("\ngruevm: the script has ended; the game is yours from here\n", err());
        assertTrue(Files.notExists(dir.resolve("test.expected")));
    }

    @Test
    void reportsAScriptItCannotUse() throws IOException {
        assertEquals(1, run("--accept", dir.resolve("none.accept").toString()));
        assertTrue(err().startsWith("gruevm: no such file: "), err());

        err.reset();
        Path broken = dir.resolve("broken.accept");
        Files.writeString(broken, "! SEED=1\n");
        assertEquals(1, run("--accept", broken.toString()));
        assertEquals("gruevm: broken.accept: no GAME directive names the story file\n", err());
    }

    @Test
    void explainsTheAcceptCommandsUsage() {
        assertEquals(2, run("--accept"));
        assertEquals(2, run("--accept", "test.accept", "--loud"));
        assertTrue(err().contains("gruevm --accept <script> [--update | --resume]"), err());
    }

    // Restores if it can and prints the result, then saves and prints that:
    // "01" on a first play, and "2" once there's a game to come back to.
    private Path savingGame() throws IOException {
        int[] code = {
            0xBE, 0x01, 0xFF, 0x00, // restore -> sp
            0xE6, 0xBF, 0x00, // print_num sp
            0xBE, 0x00, 0xFF, 0x00, // save -> sp
            0xE6, 0xBF, 0x00, // print_num sp
            0xBA, // quit
        };
        var builder = story(5);
        for (int i = 0; i < code.length; i++) {
            builder.set(START + i, code[i]);
        }
        return story("saving.z5", builder.build());
    }

    @Test
    void savesToAndRestoresFromTheFileNamedWithoutAsking() throws IOException {
        Path game = savingGame();
        Path saved = dir.resolve("game.sav");

        assertEquals(0, play("", false, game.toString(), "--save", saved.toString()));
        assertEquals("01", out());
        assertEquals("FORM", new String(Files.readAllBytes(saved), 0, 4, StandardCharsets.US_ASCII));

        out.reset();
        assertEquals(0, play("", false, game.toString(), "--save", saved.toString()));
        assertEquals("2", out());
        assertEquals("", err());
    }

    @Test
    void asksWhereToSaveAndRestoreOtherwise() throws IOException {
        Path saved = dir.resolve("asked.sav");

        // A restore from a file that isn't there only fails.
        assertEquals(0, play(dir.resolve("none.sav") + "\n" + saved + "\n", false, savingGame().toString(),
                "--run"));
        assertEquals("01", out());
        assertEquals("Restore from: Save to: ", err());
        assertTrue(Files.exists(saved));
    }

    // A Blorb file packaging the bytes as a Z-code game.
    private static byte[] packaged(byte[] game) {
        var body = new ByteArrayOutputStream();
        body.writeBytes("IFRS".getBytes(StandardCharsets.US_ASCII));
        blorbChunk(body, "RIdx", new byte[] {0, 0, 0, 1, 'E', 'x', 'e', 'c', 0, 0, 0, 0, 0, 0, 0, 36});
        blorbChunk(body, "ZCOD", game);
        var file = new ByteArrayOutputStream();
        blorbChunk(file, "FORM", body.toByteArray());
        return file.toByteArray();
    }

    private static void blorbChunk(ByteArrayOutputStream output, String id, byte[] data) {
        output.writeBytes(id.getBytes(StandardCharsets.US_ASCII));
        output.write(data.length >>> 24);
        output.write(data.length >>> 16);
        output.write(data.length >>> 8);
        output.write(data.length);
        output.writeBytes(data);
        if ((data.length & 1) != 0) {
            output.write(0);
        }
    }

    @Test
    void bleepsWithTheTerminalsBell() throws IOException {
        // sound_effect #01, then quit.
        Path file = story("bleep.z5", story(5).set(START, 0xF5).set(START + 1, 0x7F).set(START + 2, 0x01)
                .set(START + 3, 0xBA).build());

        assertEquals(0, play("", true, file.toString(), "--run"));
        assertEquals("\u0007", out());
    }

    @Test
    void playsAGamePackagedWithItsResources() throws IOException {
        Path file = story("game.zblorb", packaged(Files.readAllBytes(game())));

        assertEquals(0, play("Look\n", true, file.toString(), "--run"));
        assertEquals(">Look\nl\n", out());
        assertEquals("", err());
    }

    @Test
    void saysWhenTheResourceFileNamedIsMissingAndPlaysOn() throws IOException {
        assertEquals(0, play("Look\n", true, game().toString(), "--blorb", dir.resolve("none.blb").toString()));
        assertEquals(">Look\nl\n", out());
        assertEquals("gruevm: no such file: " + dir.resolve("none.blb") + "\n", err());
    }

    @Test
    void refusesToPlayAGlulxGame() throws IOException {
        Path file = story("game.ulx", "Glul\0\3\1\3".getBytes(StandardCharsets.US_ASCII));

        assertEquals(1, play("", true, file.toString(), "--run"));
        assertEquals("gruevm: game.ulx is a Glulx game, and GrueVM plays only the Z-Machine so far\n", err());
    }
}
