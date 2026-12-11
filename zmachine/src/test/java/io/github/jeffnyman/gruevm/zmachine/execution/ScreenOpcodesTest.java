package io.github.jeffnyman.gruevm.zmachine.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.zmachine.InterpreterNumber;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.screen.TextWriterScreen;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import java.io.Reader;
import java.io.StringWriter;
import java.io.Writer;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The screen and stream opcodes, and what the interpreter tells the game about itself. */
class ScreenOpcodesTest {
    private static final int QUIT = 0xBA;
    private static final int TABLE = 0x300;

    @Nested
    class Header {
        @Test
        void describesTheScreenFromVersion4() {
            var memory = Machine.of(5, QUIT).memory;

            assertEquals(6, memory.readByte(0x1E)); // the IBM PC
            assertEquals('R', memory.readByte(0x1F));
            assertEquals(255, memory.readByte(0x20));
            assertEquals(80, memory.readByte(0x21));
            assertEquals(80, memory.readWord(0x22));
            assertEquals(255, memory.readWord(0x24));
            assertEquals(List.of(1, 1), List.of(memory.readByte(0x26), memory.readByte(0x27)));
            assertEquals(List.of(2, 9), List.of(memory.readByte(0x2C), memory.readByte(0x2D)));
            assertEquals(List.of(1, 1), List.of(memory.readByte(0x32), memory.readByte(0x33)));
            // [zm 11.1] Fixed pitch is available, and timed input isn't.
            assertEquals(0x10, memory.readByte(0x01));
        }

        @Test
        void saysAStreamOfTextHasNoStatusLineOrUpperWindow() {
            var memory = Machine.of(TestStory.story(3, QUIT).set(0x01, 0x20)).memory;

            assertEquals(0x10, memory.readByte(0x01));
        }

        @Test
        void clearsTheFlags2BitsForWhatItCannotGive() {
            // The game asks for pictures, undo, the mouse, sound, and menus.
            var memory = Machine.of(TestStory.story(5, QUIT).word(0x10, 0x01B8)).memory;

            // The character graphics font (bit 3) and undo (bit 4) stay.
            assertEquals(0x0018, memory.readWord(0x10));
        }

        @Test
        void saysWhatMachineItWasAskedToBe() {
            var memory = new ZMemory(TestStory.story(5, QUIT).build());
            var interpreter = new Interpreter(memory, new TextWriterScreen(new StringWriter()), Input.NONE, new ZMachineRandom(1),
                    FileChooser.NONE, InterpreterNumber.AMIGA, false);

            assertEquals(InterpreterNumber.AMIGA, interpreter.interpreterNumber());
            assertEquals(4, memory.readByte(0x1E));
        }

        @Test
        void setsTheTandyBitWhenAsked() {
            var memory = new ZMemory(TestStory.story(3, QUIT).build());
            new Interpreter(memory, new TextWriterScreen(new StringWriter()), Input.NONE, new ZMachineRandom(1),
                    FileChooser.NONE, null, true);

            assertEquals(0x18, memory.readByte(0x01));
        }
    }

    @Nested
    class Streams {
        @Test
        void writesStream3IntoATableAndNowhereElse() {
            var machine = Machine.of(5,
                    0xF3, 0x4F, 0x03, 0x03, 0x00, // output_stream #03 #0300
                    0xE5, 0x7F, 'h', 0xE5, 0x7F, 'i', // print_char 'h', print_char 'i'
                    0xF3, 0x3F, 0xFF, 0xFD, // output_stream #FFFD
                    QUIT).run();

            assertEquals(2, machine.memory.readWord(TABLE));
            assertEquals(List.of((int) 'h', (int) 'i'),
                    List.of(machine.memory.readByte(TABLE + 2), machine.memory.readByte(TABLE + 3)));
            assertEquals("", machine.printed());
        }

        @Test
        void haltsWhenStream3IsNestedTooDeep() {
            int[] code = new int[17 * 5];
            for (int i = 0; i < 17; i++) {
                System.arraycopy(new int[] {0xF3, 0x4F, 0x03, 0x03, 0x00}, 0, code, i * 5, 5);
            }
            var machine = Machine.of(5, code);

            var thrown = assertThrows(HaltException.class, machine::run);

            assertEquals("At 0550, output_stream #03 #0300: Output stream 3 is already nested 16 deep.",
                    thrown.getMessage());
        }

        @Test
        void reportsATranscriptItCannotOpenAndAStreamThatIsNotThere() {
            var machine = Machine.of(5,
                    0xF3, 0x7F, 0x02, // output_stream #02
                    0xF3, 0x7F, 0x05, // output_stream #05
                    QUIT).run();

            assertEquals(List.of(
                    "At 0500, output_stream #02: no transcript file is available",
                    "At 0503, output_stream #05: there is no output stream 5"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void writesTheTranscriptAndSetsItsBit() {
            var transcript = new StringWriter();
            var memory = new ZMemory(TestStory.story(5,
                    0xF3, 0x7F, 0x02, // output_stream #02
                    0xE5, 0x7F, 'h', 0xBB, // print_char 'h', new_line
                    QUIT).build());
            var interpreter = new Interpreter(memory, new TextWriterScreen(new StringWriter()), Input.NONE, new ZMachineRandom(1),
                    new OneTranscript(transcript), null, false);

            interpreter.run(100);

            assertEquals("h\n", transcript.toString());
            assertEquals(1, memory.readWord(0x10) & 1);
        }

        @Test
        void turnsTheScreenOff() {
            var machine = Machine.of(5,
                    0xF3, 0x3F, 0xFF, 0xFF, // output_stream #FFFF
                    0xE5, 0x7F, 'h', // print_char 'h'
                    QUIT).run();

            assertEquals("", machine.printed());
        }
    }

    @Nested
    class Screen {
        @Test
        void printsATableAsRows() {
            var machine = Machine.of(TestStory.story(5,
                    0xFE, 0x17, 0x03, 0x00, 0x02, 0x02, // print_table #0300 #02 #02
                    QUIT).set(TABLE, 'a').set(TABLE + 1, 'b').set(TABLE + 2, 'c').set(TABLE + 3, 'd')).run();

            assertEquals("ab\ncd", machine.printed());
        }

        @Test
        void showsTheStatusLineInVersion3() {
            var machine = Machine.of(TestStory.story(3, 0xBC, QUIT).word(TestStory.GLOBALS, 1)).run(); // show_status

            assertNotNull(machine.interpreter.display().statusLine());
        }

        @Test
        void reportsAStatusLineWithNoLocation() {
            var machine = Machine.of(3, 0xBC, QUIT).run();

            assertEquals(List.of("At 0500, show_status: the status line needs an object in global 0, not 0"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void reportsWindowsAndStylesThatDoNotExist() {
            var machine = Machine.of(5,
                    0xEB, 0x7F, 0x02, // set_window #02
                    0xF1, 0x7F, 0x10, // set_text_style #10
                    0x1B, 0x0A, 0x02, // set_colour #0A #02
                    QUIT).run();

            assertEquals(List.of(
                    "At 0500, set_window #02: there is no window 2",
                    "At 0503, set_text_style #10: 16 is not a text style",
                    "At 0506, set_colour #0A #02: colors 10 and 2 are not both available in this version"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void readsTheUpperWindowCursor() {
            var machine = Machine.of(5,
                    0xEA, 0x7F, 0x03, // split_window #03
                    0xEB, 0x7F, 0x01, // set_window #01
                    0xEF, 0x5F, 0x02, 0x05, // set_cursor #02 #05
                    0xF0, 0x3F, 0x03, 0x00, // get_cursor #0300
                    QUIT).run();

            assertEquals(List.of(2, 5), List.of(machine.memory.readWord(TABLE), machine.memory.readWord(TABLE + 2)));
        }

        @Test
        void leavesTheVersion6ScreenForLater() {
            // The routine the game starts in is at $500, with no locals.
            var machine = Machine.of(TestStory.story(6, 0x00, 0xEB, 0x7F, 0x01).word(0x06, 0x140)); // set_window #01

            var thrown = assertThrows(UnsupportedOperationException.class, machine::run);

            assertEquals("At 0501, set_window #01: set_window is not implemented yet", thrown.getMessage());
        }
    }

    private record OneTranscript(Writer transcript) implements FileChooser {
        @Override
        public Writer openTranscript() {
            return transcript;
        }

        @Override
        public Writer openCommandRecord() {
            return null;
        }

        @Override
        public Reader openCommandFile() {
            return null;
        }
    }
}
