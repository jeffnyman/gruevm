package io.github.jeffnyman.gruevm.zmachine.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.zmachine.InterpreterNumber;
import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.input.InputEndedException;
import io.github.jeffnyman.gruevm.zmachine.input.InputTimer;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.input.LineInputRequest;
import io.github.jeffnyman.gruevm.zmachine.input.MouseClick;
import io.github.jeffnyman.gruevm.zmachine.screen.TextWriterScreen;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.io.StringWriter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** [zm 8.8] The opcodes of the Version 6 screen, as the interpreter carries them out. */
class WindowOpcodesTest {
    private static final int QUIT = 0xBA;
    private static final int TABLE = 0x300;
    private static final int EXT = 0xBE;

    // [zm 5.4] A Version 6 game starts in its main routine, here the one at
    // $500 with no locals, so the code proper starts at $501.
    private static StoryBuilder story(int... code) {
        int[] routine = new int[code.length + 1];
        System.arraycopy(code, 0, routine, 1, code.length);
        return TestStory.story(6, routine).word(0x06, 0x140);
    }

    private static Machine run(int... code) {
        return Machine.of(story(code)).run();
    }

    // print_char for each character of {@code text}.
    private static int[] printChars(String text) {
        int[] code = new int[text.length() * 3];
        for (int i = 0; i < text.length(); i++) {
            code[3 * i] = 0xE5;
            code[3 * i + 1] = 0x7F;
            code[3 * i + 2] = text.charAt(i);
        }
        return code;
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

    /** A keyboard that gives keys in turn, and a click behind each click key. */
    private static final class Clicks implements Input {
        private final Deque<Integer> keys = new ArrayDeque<>();
        private final Deque<MouseClick> clicks = new ArrayDeque<>();
        private MouseClick last;

        Clicks click(int x, int y) {
            keys.add(Zscii.SINGLE_CLICK);
            clicks.add(new MouseClick(x, y, 1));
            return this;
        }

        Clicks key(int key) {
            keys.add(key);
            return this;
        }

        @Override
        public boolean supportsMouse() {
            return true;
        }

        @Override
        public MouseClick lastClick() {
            return last;
        }

        @Override
        public LineInput readLine(LineInputRequest request) {
            throw new InputEndedException();
        }

        @Override
        public int readKey(InputTimer timer) {
            if (keys.isEmpty()) {
                throw new InputEndedException();
            }
            int key = keys.remove();
            if (Zscii.isClick(key)) {
                last = clicks.remove();
            }
            return key;
        }
    }

    @Nested
    class Header {
        @Test
        void describesTheScreenInUnits() {
            var memory = run(QUIT).memory;

            // The DEC-20, which has no pictures.
            assertEquals(1, memory.readByte(0x1E));
            // An 80 by 255 screen of characters 4 units wide and 1 high.
            assertEquals(List.of(255, 80), List.of(memory.readByte(0x20), memory.readByte(0x21)));
            assertEquals(List.of(320, 255), List.of(memory.readWord(0x22), memory.readWord(0x24)));
            assertEquals(List.of(1, 4), List.of(memory.readByte(0x26), memory.readByte(0x27)));
            // [zm 8.8.6] No pictures in Flags 1.
            assertEquals(0, memory.readByte(0x01) & 0x02);
        }

        @Test
        void saysNoPicturesInFlags2() {
            var memory = Machine.of(story(QUIT).word(0x10, 0x0008)).memory;

            assertEquals(0, memory.readWord(0x10));
        }

        @Test
        void sharesColorsUnderTheAmigaNumberForInfocomsGames() {
            assertTrue(amiga("890714").windows().sharedColors());
            assertFalse(amiga("260101").windows().sharedColors());
        }

        private static Interpreter amiga(String serial) {
            var memory = new ZMemory(story(QUIT).serial(serial).build());
            return new Interpreter(memory, new TextWriterScreen(new StringWriter()), Input.NONE,
                    new ZMachineRandom(1), FileChooser.NONE, InterpreterNumber.AMIGA, false);
        }

        @Test
        void hasOnlyTheOtherScreenModelOutsideVersion6() {
            var interpreter = Machine.of(5, QUIT).interpreter;

            assertNull(interpreter.windows());
            assertEquals(interpreter.screenModel(), interpreter.display());
        }
    }

    @Nested
    class Windows {
        @Test
        void selectAWindowAndReportOneThatDoesNotExist() {
            var machine = run(0xEB, 0x7F, 0x03, 0xEB, 0x7F, 0x09, QUIT); // set_window #03, set_window #09

            assertEquals(3, machine.interpreter.windows().currentWindow());
            assertEquals(List.of("At 0504, set_window #09: there is no window 9"), machine.interpreter.runtimeErrors());
        }

        @Test
        void splitInUnits() {
            var machine = run(0xEA, 0x7F, 0x0A, QUIT); // split_window #0A

            assertEquals(10, machine.interpreter.windows().window(1).height());
            assertEquals(11, machine.interpreter.windows().window(0).y());
        }

        @Test
        void readAndWriteProperties() {
            var machine = run(
                    EXT, 0x19, 0x57, 0x02, 0x06, 0x03, // put_wind_prop #02 #06 #03
                    EXT, 0x13, 0x5F, 0x02, 0x06, 0x10, // get_wind_prop #02 #06 -> G00
                    EXT, 0x13, 0x5F, 0x02, 0x12, 0x11, // get_wind_prop #02 #12 -> G01
                    EXT, 0x19, 0x57, 0x02, 0x10, 0x03, // put_wind_prop #02 #10 #03
                    QUIT);

            assertEquals(3, machine.global(0));
            assertEquals(0, machine.global(1));
            assertEquals(List.of("At 050D, get_wind_prop #02 #12 -> G01: window 2 has no property 18",
                    "At 0513, put_wind_prop #02 #10 #03: property 16 of window 2 cannot be written"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void moveResizeStyleAndScroll() {
            var machine = run(
                    EXT, 0x10, 0x57, 0x02, 0x03, 0x04, // move_window #02 #03 #04
                    EXT, 0x11, 0x57, 0x02, 0x05, 0x06, // window_size #02 #05 #06
                    EXT, 0x12, 0x57, 0x02, 0x01, 0x01, // window_style #02 #01 #01
                    EXT, 0x08, 0x57, 0x01, 0x02, 0x02, // set_margins #01 #02 #02
                    EXT, 0x14, 0x5F, 0x02, 0x01, // scroll_window #02 #01
                    EXT, 0x14, 0x5F, 0x09, 0x01, // scroll_window #09 #01
                    QUIT);

            var window = machine.interpreter.windows().window(2);
            assertEquals(List.of(3, 4, 5, 6), List.of(window.y(), window.x(), window.height(), window.width()));
            assertEquals(0x09, window.attributes());
            assertEquals(List.of(1, 2), List.of(window.property(6), window.property(7)));
            assertEquals(List.of("At 051E, scroll_window #09 #01: there is no window 9"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void setColorsAndFontsForAGivenWindow() {
            var machine = run(
                    0xDB, 0x57, 0x03, 0x04, 0x02, // set_colour #03 #04 #02
                    EXT, 0x04, 0x5F, 0x04, 0x02, 0x10, // set_font #04 #02 -> G00
                    0xDB, 0x5F, 0x03, 0x63, // set_colour #03 #63
                    QUIT);

            var window = machine.interpreter.windows().window(2);
            // Green behind red.
            assertEquals(0x0403, window.property(11));
            assertEquals(4, window.font());
            assertEquals(1, machine.global(0));
            assertEquals(List.of("At 050C, set_colour #03 #63: colors 3 and 99 cannot be set for window -3"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void putTheCursorWhereAsked() {
            var machine = run(
                    0xEF, 0x5F, 0x02, 0x05, // set_cursor #02 #05
                    0xF0, 0x3F, 0x03, 0x00, // get_cursor #0300
                    QUIT);

            assertEquals(List.of(2, 5), List.of(machine.memory.readWord(TABLE), machine.memory.readWord(TABLE + 2)));
        }

        @Test
        void callTheNewlineInterruptRoutine() {
            // The routine at $600, packed as $180, prints "!" and returns.
            var machine = Machine.of(story(
                    EXT, 0x19, 0x53, 0x00, 0x08, 0x01, 0x80, // put_wind_prop #00 #08 #0180
                    EXT, 0x19, 0x57, 0x00, 0x09, 0x01, // put_wind_prop #00 #09 #01
                    0xE5, 0x7F, 'a', 0xBB, // print_char 'a', new_line
                    QUIT).set(0x600, 0).set(0x601, 0xE5).set(0x602, 0x7F).set(0x603, '!').set(0x604, 0xB0)).run();

            // [zm 8.8.3.2.2] The routine runs before the newline moves the
            // cursor, but what it prints is buffered and lands on the new line.
            assertEquals("a\n!", machine.printed());
        }
    }

    @Nested
    class Streams {
        @Test
        void wrapStream3ToAWidthInUnits() {
            var machine = run(code(
                    new int[] {0xF3, 0x43, 0x03, 0x03, 0x00, 0xFF, 0xF4}, // output_stream #03 #0300 #FFF4
                    printChars("ab cd ef"),
                    new int[] {0xF3, 0x3F, 0xFF, 0xFD, QUIT})); // output_stream #FFFD

            // Three characters of 4 units fit in 12: each word on its own line.
            int[] expected = {2, 'a', 'b', 2, 'c', 'd', 2, 'e', 'f'};
            for (int i = 0, at = TABLE; i < expected.length; i++) {
                int value = expected[i] < 3 ? machine.memory.readWord(at) : machine.memory.readByte(at);
                assertEquals(expected[i], value, "at " + Integer.toHexString(at));
                at += expected[i] < 3 ? 2 : 1;
            }
            assertEquals(0, machine.memory.readWord(TABLE + 12));
            // [zm 7.1.2.1] The last line's width in units.
            assertEquals(8, machine.memory.readWord(0x30));
        }

        @Test
        void wrapStream3AsAWindowWould() {
            var machine = run(code(
                    // set_margins #00 #0138 #00: window 0 is 320 units wide, so
                    // 8 are left for text, two characters.
                    new int[] {EXT, 0x08, 0x47, 0x00, 0x01, 0x38, 0x00},
                    new int[] {0xF3, 0x47, 0x03, 0x03, 0x00, 0x00}, // output_stream #03 #0300 #00
                    printChars("ab cd"),
                    new int[] {0xF3, 0x3F, 0xFF, 0xFD, QUIT}));

            assertEquals(List.of(2, 'c' << 8 | 'd', 0),
                    List.of(machine.memory.readWord(TABLE + 4), machine.memory.readWord(TABLE + 6),
                            machine.memory.readWord(TABLE + 8)));
        }

        @Test
        void measureUnwrappedStream3InUnits() {
            var machine = run(code(
                    new int[] {0xF3, 0x4F, 0x03, 0x03, 0x00}, // output_stream #03 #0300
                    printChars("abc"),
                    new int[] {0xF3, 0x3F, 0xFF, 0xFD, QUIT}));

            assertEquals(3, machine.memory.readWord(TABLE));
            assertEquals(12, machine.memory.readWord(0x30));
        }

        @Test
        void printAForm() {
            var machine = Machine.of(story(EXT, 0x1A, 0x3F, 0x03, 0x00, QUIT) // print_form #0300
                    .word(TABLE, 2).set(TABLE + 2, 'h').set(TABLE + 3, 'i')
                    .word(TABLE + 4, 1).set(TABLE + 6, '!').word(TABLE + 7, 0)).run();

            assertEquals("hi\n!\n", machine.printed());
        }
    }

    @Nested
    class Pictures {
        @Test
        void sayThereAreNone() {
            var machine = Machine.of(story(
                    EXT, 0x06, 0x4F, 0x00, 0x03, 0x00, 0xC5, // picture_data #00 #0300 ?(+3)
                    0x0D, 0x10, 0x01, // store G00 #01
                    EXT, 0x06, 0x4F, 0x01, 0x03, 0x04, 0xC5, // picture_data #01 #0304 ?(+3)
                    0x0D, 0x11, 0x01, // store G01 #01
                    EXT, 0x05, 0x57, 0x01, 0x01, 0x01, // draw_picture #01 #01 #01
                    EXT, 0x07, 0x57, 0x01, 0x01, 0x01, // erase_picture #01 #01 #01
                    EXT, 0x1C, 0x3F, 0x03, 0x00, // picture_table #0300
                    QUIT).word(TABLE, 9).word(TABLE + 2, 9).word(TABLE + 4, 9)).run();

            assertEquals(List.of(1, 1), List.of(machine.global(0), machine.global(1)));
            assertEquals(List.of(0, 0, 9), List.of(machine.memory.readWord(TABLE), machine.memory.readWord(TABLE + 2),
                    machine.memory.readWord(TABLE + 4)));
            assertEquals(List.of(), machine.interpreter.runtimeErrors());
        }
    }

    @Nested
    class Mouse {
        @Test
        void ignoresAClickOutsideTheMouseWindow() {
            // read_char #01 -> G00. The mouse starts confined to window 1, which
            // has no height.
            var machine = Machine.of(story(0xF6, 0x7F, 0x01, 0x10, QUIT), new Clicks().click(5, 5).key('a'),
                    FileChooser.NONE).run();

            assertEquals('a', machine.global(0));
        }

        @Test
        void reportsAClickOnceTheMouseIsFree() {
            var machine = Machine.of(story(
                    EXT, 0x17, 0x3F, 0xFF, 0xFF, // mouse_window #FFFF
                    0xF6, 0x7F, 0x01, 0x10, // read_char #01 -> G00
                    EXT, 0x16, 0x3F, 0x03, 0x00, // read_mouse #0300
                    QUIT), new Clicks().click(5, 7), FileChooser.NONE).run();

            assertEquals(Zscii.SINGLE_CLICK, machine.global(0));
            assertEquals(List.of(7, 5, 1, 0), List.of(machine.memory.readWord(TABLE),
                    machine.memory.readWord(TABLE + 2), machine.memory.readWord(TABLE + 4),
                    machine.memory.readWord(TABLE + 6)));
        }

        @Test
        void countsAClickInsideTheMouseWindow() {
            var machine = Machine.of(story(
                    0xEA, 0x7F, 0x0A, // split_window #0A
                    0xF6, 0x7F, 0x01, 0x10, // read_char #01 -> G00
                    QUIT), new Clicks().click(5, 10).key('a'), FileChooser.NONE).run();

            assertEquals(Zscii.SINGLE_CLICK, machine.global(0));
        }
    }

    @Test
    void offersNoMenusAndNoScreenBuffering() {
        var machine = Machine.of(story(
                EXT, 0x1B, 0x5F, 0x02, 0x03, 0xC5, // make_menu #02 #03 ?(+3)
                0x0D, 0x10, 0x01, // store G00 #01
                EXT, 0x1D, 0x7F, 0x01, 0x11, // buffer_screen #01 -> G01
                QUIT).word(TestStory.GLOBALS + 2, 5)).run();

        assertEquals(List.of(1, 0), List.of(machine.global(0), machine.global(1)));
    }
}
