package io.github.jeffnyman.gruevm.zmachine.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.input.InputEndedException;
import io.github.jeffnyman.gruevm.zmachine.input.InputTimer;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.input.LineInputRequest;
import io.github.jeffnyman.gruevm.zmachine.input.TextReaderInput;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The input opcodes: read, read_char, and input_stream, from the keyboard and from a file. */
class InputOpcodesTest {
    private static final int QUIT = 0xBA;
    private static final int TEXT = 0x300;
    private static final int PARSE = 0x380;

    // sread #0300 #0380, or in Version 5 aread #0300 #0380 -> G00.
    private static final int[] SREAD = {0xE4, 0x0F, 0x03, 0x00, 0x03, 0x80};
    private static final int[] AREAD_NO_PARSE = {0xE4, 0x0F, 0x03, 0x00, 0x00, 0x00, 0x10};

    private static Input keyboard(String typed) {
        return new TextReaderInput(new StringReader(typed), UnicodeTranslationTable.DEFAULT);
    }

    private static int[] code(int[]... parts) {
        int length = 0;
        for (int[] part : parts) {
            length += part.length;
        }
        int[] code = new int[length];
        int at = 0;
        for (int[] part : parts) {
            System.arraycopy(part, 0, code, at, part.length);
            at += part.length;
        }
        return code;
    }

    private static String text(Machine machine, int from, int length) {
        var text = new StringBuilder();
        for (int i = 0; i < length; i++) {
            text.append((char) machine.memory.readByte(from + i));
        }
        return text.toString();
    }

    @Nested
    class Read {
        // A Version 3 story whose status line has object 1 to show.
        private StoryBuilder version3(int... code) {
            return TestStory.story(3, code).word(TestStory.GLOBALS, 1).set(TEXT, 20).set(PARSE, 4);
        }

        @Test
        void storesTheCommandInLowerCaseWithATerminatorAndParsesIt() {
            var machine = Machine.of(version3(code(SREAD, new int[] {QUIT})), keyboard("Open Mailbox\n"),
                    FileChooser.NONE).run();

            assertEquals("open mailbox", text(machine, TEXT + 1, 12));
            assertEquals(0, machine.memory.readByte(TEXT + 13));
            // Two words, neither in the dictionary: "open" at 1 and "mailbox" at 6.
            assertEquals(2, machine.memory.readByte(PARSE + 1));
            assertEquals(List.of(0, 4, 1), List.of(machine.memory.readWord(PARSE + 2),
                    machine.memory.readByte(PARSE + 4), machine.memory.readByte(PARSE + 5)));
            assertEquals(List.of(7, 6), List.of(machine.memory.readByte(PARSE + 8), machine.memory.readByte(PARSE + 9)));
        }

        @Test
        void cutsTheCommandToTheBuffer() {
            var machine = Machine.of(version3(code(SREAD, new int[] {QUIT})).set(TEXT, 5), keyboard("inventory\n"),
                    FileChooser.NONE).run();

            // Five bytes hold four letters and the terminator.
            assertEquals("inve", text(machine, TEXT + 1, 4));
            assertEquals(0, machine.memory.readByte(TEXT + 5));
        }

        @Test
        void continuesFromCharactersLeftInTheBufferInVersion5() {
            var commands = new StringReader("cd\n");
            var machine = Machine.of(TestStory.story(5, code(AREAD_NO_PARSE, new int[] {QUIT}))
                    .set(TEXT, 20).set(TEXT + 1, 2).set(TEXT + 2, 'a').set(TEXT + 3, 'b'), Input.NONE,
                    FileChooser.NONE);
            machine.interpreter.playCommands(commands);

            machine.run();

            assertEquals(4, machine.memory.readByte(TEXT + 1));
            assertEquals("abcd", text(machine, TEXT + 2, 4));
            assertEquals(13, machine.global(0));
            // Only what the file said is echoed: the game shows its own leftovers.
            assertEquals("cd\n", machine.printed());
        }

        @Test
        void haltsOnATextBufferTooSmallToBeReal() {
            var machine = Machine.of(version3(SREAD).set(TEXT, 1), keyboard("look\n"), FileChooser.NONE);

            var thrown = assertThrows(HaltException.class, machine::run);

            assertEquals("At 0500, sread #0300 #0380: The text buffer at 0300 cannot hold a single character, "
                    + "which usually means an array before it was overrun.", thrown.getMessage());
        }

        @Test
        void reportsAStatusLineWithNoObjectBeforeReading() {
            var machine = Machine.of(TestStory.story(3, code(SREAD, new int[] {QUIT})).set(TEXT, 20).set(PARSE, 4),
                    keyboard("look\n"), FileChooser.NONE).run();

            assertEquals(List.of("At 0500, sread #0300 #0380: the status line needs an object in global 0, not 0"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void endsWhenTheInputDoes() {
            var machine = Machine.of(version3(SREAD), Input.NONE, FileChooser.NONE);

            assertThrows(InputEndedException.class, machine::run);
        }
    }

    @Nested
    class CommandFiles {
        @Test
        void playsCommandsAndThenGoesBackToTheKeyboard() {
            // storeb #0300 #01 #00 between the reads, so the second starts afresh.
            int[] clear = {0xE2, 0x17, 0x03, 0x00, 0x01, 0x00};
            var machine = Machine.of(TestStory.story(5, code(AREAD_NO_PARSE, clear, AREAD_NO_PARSE, new int[] {QUIT}))
                    .set(TEXT, 20), keyboard("north\n"), FileChooser.NONE);
            machine.interpreter.playCommands(new StringReader("look\n"));

            machine.interpreter.run(1);
            assertEquals(1, machine.interpreter.inputStream());
            machine.run();

            assertEquals(0, machine.interpreter.inputStream());
            assertEquals("north", text(machine, TEXT + 2, 5));
            assertEquals("look\n", machine.printed());
        }

        @Test
        void endsACommandWithATerminatorFromTheTable() {
            // The terminating characters table at $2F0 names keypad 9.
            var machine = Machine.of(TestStory.story(5, code(AREAD_NO_PARSE, new int[] {QUIT}))
                    .set(TEXT, 20).word(0x2E, 0x2F0).set(0x2F0, 154), Input.NONE, FileChooser.NONE);
            machine.interpreter.playCommands(new StringReader("turn it on.[154]\n"));

            machine.run();

            assertEquals(154, machine.global(0));
            assertEquals("turn it on.", text(machine, TEXT + 2, 11));
            assertEquals("turn it on.", machine.printed());
        }

        @Test
        void givesAReadCharTheKeysOfALineOneAtATime() {
            int[] readChar = {0xF6, 0x7F, 0x01, 0x10, 0xF6, 0x7F, 0x01, 0x11, 0xF6, 0x7F, 0x01, 0x12};
            var machine = Machine.of(TestStory.story(5, code(readChar, new int[] {QUIT})), Input.NONE,
                    FileChooser.NONE);
            machine.interpreter.playCommands(new StringReader("xy\n\n"));

            machine.run();

            assertEquals(List.of((int) 'x', (int) 'y', 13), List.of(machine.global(0), machine.global(1),
                    machine.global(2)));
        }

        @Test
        void opensAFileWhenTheGameSelectsStream1() {
            int[] inputStream1 = {0xF4, 0x7F, 0x01};
            var machine = Machine.of(TestStory.story(5, code(inputStream1, AREAD_NO_PARSE, new int[] {QUIT}))
                    .set(TEXT, 20), Input.NONE, new Files(new StringReader("look\n"), null, null)).run();

            assertEquals("look", text(machine, TEXT + 2, 4));
        }

        @Test
        void reportsAnInputStreamThatIsNotThere() {
            var machine = Machine.of(5, 0xF4, 0x7F, 0x02, QUIT).run(); // input_stream #02

            assertEquals(List.of("At 0500, input_stream #02: there is no input stream 2"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void letsATimerEndAReplayedReadAndTakesTheRecordedTimeout() {
            // aread #0300 #0000 #000A #0180 -> G00, whose routine at $600
            // returns true at once, then an aread with no timer -> G01.
            int[] timedRead = {0xE4, 0x00, 0x03, 0x00, 0x00, 0x00, 0x00, 0x0A, 0x01, 0x80, 0x10};
            int[] read = {0xE4, 0x0F, 0x03, 0x00, 0x00, 0x00, 0x11};
            var machine = Machine.of(TestStory.story(5, code(timedRead, read, new int[] {QUIT}))
                    .set(TEXT, 20).set(0x600, 0).set(0x601, 0xB0), Input.NONE, FileChooser.NONE);
            machine.interpreter.playCommands(new StringReader("[0]\nlook\n"));

            machine.run();

            assertEquals(List.of(0, 13), List.of(machine.global(0), machine.global(1)));
            assertEquals("look", text(machine, TEXT + 2, 4));
        }
    }

    @Nested
    class ReadChar {
        @Test
        void reportsAnInputDeviceOtherThan1() {
            var machine = Machine.of(TestStory.story(5, 0xF6, 0x7F, 0x02, 0x10, QUIT), keyboard("x\n"),
                    FileChooser.NONE).run();

            assertEquals(List.of("At 0500, read_char #02 -> G00: the input device must be 1, not 2"),
                    machine.interpreter.runtimeErrors());
            assertEquals('x', machine.global(0));
        }
    }

    @Nested
    class Streams {
        @Test
        void recordsWhatThePlayerTypedAndKeepsItInTheTranscript() {
            var record = new StringWriter();
            var transcript = new StringWriter();
            int[] streams = {0xF3, 0x7F, 0x04, 0xF3, 0x7F, 0x02}; // output_stream #04, output_stream #02
            int[] readChar = {0xF6, 0x7F, 0x01, 0x11};
            var machine = Machine.of(TestStory.story(5, code(streams, AREAD_NO_PARSE, readChar, new int[] {QUIT}))
                    .set(TEXT, 20), keyboard("Look Around\nq\n"), new Files(null, transcript, record)).run();

            assertEquals("Look Around\nq\n", record.toString());
            assertEquals("look around".length(), machine.memory.readByte(TEXT + 1));
            assertEquals("Look Around\n", transcript.toString());
        }

        @Test
        void tellsTheGameWhenTimedInputIsAvailable() {
            var timed = new Input() {
                @Override
                public boolean supportsTimedInput() {
                    return true;
                }

                @Override
                public LineInput readLine(LineInputRequest request) {
                    throw new InputEndedException();
                }

                @Override
                public int readKey(InputTimer timer) {
                    throw new InputEndedException();
                }
            };

            var machine = Machine.of(TestStory.story(5, QUIT), timed, FileChooser.NONE);

            assertEquals(0x80, machine.memory.readByte(0x01) & 0x80);
        }
    }

    private record Files(Reader commands, Writer transcript, Writer record) implements FileChooser {
        @Override
        public Writer openTranscript() {
            return transcript;
        }

        @Override
        public Writer openCommandRecord() {
            return record;
        }

        @Override
        public Reader openCommandFile() {
            return commands;
        }
    }
}
