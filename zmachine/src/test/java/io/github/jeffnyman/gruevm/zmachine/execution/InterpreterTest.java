package io.github.jeffnyman.gruevm.zmachine.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Hand-assembled programs, each ending in quit ($BA). Store bytes name the
 * variable to store to: $00 is the stack and $10 the first global, G00.
 */
class InterpreterTest {
    private static final int QUIT = 0xBA;

    // print_char 'n', then print_char 'y', then quit: a branch that jumps 5
    // bytes ahead from just before these lands on the 'y'.
    private static final int[] NO_YES = {0xE5, 0x7F, 'n', 0xE5, 0x7F, 'y', QUIT};

    private static int[] then(int[] first, int[] rest) {
        int[] all = new int[first.length + rest.length];
        System.arraycopy(first, 0, all, 0, first.length);
        System.arraycopy(rest, 0, all, first.length, rest.length);
        return all;
    }

    @Nested
    class Arithmetic {
        @Test
        void wrapsAt16Bits() {
            // add #7FFF #01 -> G00
            var machine = Machine.of(3, 0xD4, 0x1F, 0x7F, 0xFF, 0x01, 0x10, QUIT).run();

            assertEquals(0x8000, machine.global(0));
        }

        @Test
        void dividesAndTakesRemaindersWithSigns() {
            var machine = Machine.of(3,
                    0xD7, 0x0F, 0xFF, 0xF5, 0x00, 0x02, 0x10, // div #FFF5 #0002 -> G00: -11 / 2
                    0xD8, 0x0F, 0xFF, 0xF3, 0x00, 0x05, 0x11, // mod #FFF3 #0005 -> G01: -13 % 5
                    0xD8, 0x0F, 0x00, 0x0D, 0xFF, 0xFB, 0x12, // mod #000D #FFFB -> G02: 13 % -5
                    QUIT).run();

            assertEquals(-5 & 0xFFFF, machine.global(0));
            assertEquals(-3 & 0xFFFF, machine.global(1));
            assertEquals(3, machine.global(2));
        }

        @Test
        void haltsOnDivisionByZero() {
            var machine = Machine.of(3, 0x17, 0x05, 0x00, 0x10);

            var thrown = assertThrows(HaltException.class, machine::run);

            assertEquals("At 0500, div #05 #00 -> G00: Division by zero.", thrown.getMessage());
        }

        @Test
        void shiftsLogicallyAndArithmetically() {
            var machine = Machine.of(5,
                    0xBE, 0x02, 0x0F, 0x80, 0x00, 0xFF, 0xFC, 0x10, // log_shift #8000 #FFFC -> G00
                    0xBE, 0x03, 0x0F, 0x80, 0x00, 0xFF, 0xFC, 0x11, // art_shift #8000 #FFFC -> G01
                    0xBE, 0x02, 0x0F, 0x00, 0x01, 0x00, 0x03, 0x12, // log_shift #0001 #0003 -> G02
                    QUIT).run();

            assertEquals(0x0800, machine.global(0));
            assertEquals(0xF800, machine.global(1));
            assertEquals(8, machine.global(2));
        }
    }

    @Nested
    class Branches {
        @Test
        void comparesAgainstEveryLaterOperandOfJe() {
            // je #05 #01 #02 #05 ?5
            var machine = Machine.of(3, then(new int[] {0xC1, 0x55, 0x05, 0x01, 0x02, 0x05, 0xC5}, NO_YES)).run();

            assertEquals("y", machine.printed());
        }

        @Test
        void fallsThroughWhenTheConditionFails() {
            // je #05 #01 ?5
            var machine = Machine.of(3, then(new int[] {0x01, 0x05, 0x01, 0xC5}, NO_YES)).run();

            assertEquals("ny", machine.printed());
        }

        @Test
        void comparesSigned() {
            // jl #FFFF #01 ?5: -1 is less than 1.
            var machine = Machine.of(3, then(new int[] {0xC2, 0x1F, 0xFF, 0xFF, 0x01, 0xC5}, NO_YES)).run();

            assertEquals("y", machine.printed());
        }

        @Test
        void branchesOnTheOppositeSense() {
            // jz #01 ?~5
            var machine = Machine.of(3, then(new int[] {0x90, 0x01, 0x45}, NO_YES)).run();

            assertEquals("y", machine.printed());
        }

        @Test
        void returnsInsteadOfJumpingForOffsetsZeroAndOne() {
            var machine = Machine.of(TestStory.story(3,
                    0xE0, 0x3F, 0x03, 0x00, 0x10, // call #0300 -> G00
                    0xE0, 0x3F, 0x03, 0x02, 0x11, // call #0302 -> G01
                    QUIT)
                    .set(0x600, 0).set(0x601, 0x90).set(0x602, 0x00).set(0x603, 0xC1) // jz #00 ?rtrue
                    .set(0x604, 0).set(0x605, 0x90).set(0x606, 0x00).set(0x607, 0xC0)) // jz #00 ?rfalse
                    .run();

            assertEquals(1, machine.global(0));
            assertEquals(0, machine.global(1));
        }

        @Test
        void verifiesTheChecksum() {
            // verify ?5
            var machine = Machine.of(3, then(new int[] {0xBD, 0xC5}, NO_YES)).run();

            assertEquals("y", machine.printed());
        }
    }

    @Nested
    class Routines {
        @Test
        void passesArgumentsOverTheInitialValuesOfLocals() {
            // call #0300 #05 -> G00, to a routine with locals $1111 and $2222
            // that returns the sum of the two.
            var machine = Machine.of(TestStory.story(3, 0xE0, 0x1F, 0x03, 0x00, 0x05, 0x10, QUIT)
                    .set(0x600, 2).word(0x601, 0x1111).word(0x603, 0x2222)
                    .set(0x605, 0x74).set(0x606, 0x01).set(0x607, 0x02).set(0x608, 0x00) // add L00 L01 -> sp
                    .set(0x609, 0xB8)) // ret_popped
                    .run();

            assertEquals(0x2227, machine.global(0));
        }

        @Test
        void throwsBackToTheCaughtFrame() {
            var machine = Machine.of(TestStory.story(5, 0xE0, 0x3F, 0x01, 0x80, 0x10, QUIT) // call_vs #0180 -> G00
                    .set(0x600, 1).set(0x601, 0xB9).set(0x602, 0x01) // catch -> L00
                    .set(0x603, 0xE0).set(0x604, 0x2F).word(0x605, 0x01A0).set(0x607, 0x01).set(0x608, 0x00)
                    .set(0x609, 0xB1) // call_vs #01A0 L00 -> sp, then rfalse
                    .set(0x680, 1).set(0x681, 0x3C).set(0x682, 0x07).set(0x683, 0x01)) // throw #07 L00
                    .run();

            assertEquals(7, machine.global(0));
        }

        @Test
        void countsTheArgumentsSupplied() {
            // call_vn #0180 #09, to a routine of two locals that prints 'y' if
            // argument 1 was supplied and 'n' if argument 2 was.
            var machine = Machine.of(TestStory.story(5, 0xF9, 0x1F, 0x01, 0x80, 0x09, QUIT)
                    .set(0x600, 2)
                    .set(0x601, 0xFF).set(0x602, 0x7F).set(0x603, 0x01).set(0x604, 0xC3) // check_arg_count #01 ?3
                    .set(0x605, 0xB0) // rtrue
                    .set(0x606, 0xE5).set(0x607, 0x7F).set(0x608, 'y') // print_char 'y'
                    .set(0x609, 0xFF).set(0x60A, 0x7F).set(0x60B, 0x02).set(0x60C, 0xC1) // check_arg_count #02 ?rtrue
                    .set(0x60D, 0xE5).set(0x60E, 0x7F).set(0x60F, 'n') // print_char 'n'
                    .set(0x610, 0xB0)) // rtrue
                    .run();

            assertEquals("yn", machine.printed());
        }

        @Test
        void callingAddressZeroReturnsFalse() {
            var machine = Machine.of(3,
                    0x0D, 0x10, 0x09, // store G00 #09
                    0xE0, 0x3F, 0x00, 0x00, 0x10, // call #0000 -> G00
                    QUIT).run();

            assertEquals(0, machine.global(0));
        }
    }

    @Nested
    class Variables {
        @Test
        void incrementsTheTopOfTheStackInPlace() {
            var machine = Machine.of(3,
                    0xE8, 0x7F, 0x05, // push #05
                    0x95, 0x00, // inc sp
                    0xE9, 0x7F, 0x10, // pull G00
                    QUIT).run();

            assertEquals(6, machine.global(0));
            assertEquals(0, machine.interpreter.state().stackDepth());
        }

        @Test
        void incrementsAndChecksSigned() {
            // inc_chk G00 #00 ?5, with G00 at -1: it becomes 0, which isn't
            // greater than 0.
            var machine = Machine.of(TestStory.story(3, then(new int[] {0x05, 0x10, 0x00, 0xC5}, NO_YES))
                    .word(TestStory.GLOBALS, 0xFFFF)).run();

            assertEquals(0, machine.global(0));
            assertEquals("ny", machine.printed());
        }

        @Test
        void loadsWithANegativeIndex() {
            // loadw #0210 #FFFF -> G00 reads the word before $210, which is G07.
            var machine = Machine.of(TestStory.story(3, 0xCF, 0x0F, 0x02, 0x10, 0xFF, 0xFF, 0x10, QUIT)
                    .word(TestStory.GLOBALS + 14, 0xBEEF)).run();

            assertEquals(0xBEEF, machine.global(0));
        }

        @Test
        void refusesToWriteStaticMemory() {
            // storew #0500 #00 #01
            var machine = Machine.of(3, 0xE1, 0x17, 0x05, 0x00, 0x00, 0x01);

            var thrown = assertThrows(HaltException.class, machine::run);

            assertEquals("Address 0500 is in static memory, which a game may not write; dynamic memory ends at 0500.",
                    thrown.getMessage());
        }

        @Test
        void copiesOverlappingTablesSafelyUnlessTheSizeIsNegative() {
            var safe = Machine.of(TestStory.story(5, 0xFD, 0x03, 0x03, 0x00, 0x03, 0x01, 0x00, 0x04, QUIT)
                    .set(0x300, 1).set(0x301, 2).set(0x302, 3).set(0x303, 4)).run();
            var forward = Machine.of(TestStory.story(5, 0xFD, 0x03, 0x03, 0x00, 0x03, 0x01, 0xFF, 0xFC, QUIT)
                    .set(0x300, 1).set(0x301, 2).set(0x302, 3).set(0x303, 4)).run();

            assertEquals(List.of(1, 1, 2, 3, 4), bytes(safe, 0x300, 5));
            assertEquals(List.of(1, 1, 1, 1, 1), bytes(forward, 0x300, 5));
        }

        private List<Integer> bytes(Machine machine, int address, int count) {
            return java.util.stream.IntStream.range(address, address + count)
                    .map(machine.memory::readByte).boxed().toList();
        }
    }

    @Nested
    class Objects {
        @Test
        void readsAndWritesProperties() {
            var machine = Machine.of(TestStory.story(3,
                    0x11, 0x01, 0x05, 0x10, // get_prop #01 #05 -> G00
                    0x11, 0x01, 0x03, 0x11, // get_prop #01 #03 -> G01
                    0x11, 0x01, 0x07, 0x12, // get_prop #01 #07 -> G02, the default
                    0xE3, 0x53, 0x01, 0x05, 0xFF, 0xFF, // put_prop #01 #05 #FFFF
                    0x11, 0x01, 0x05, 0x13, // get_prop #01 #05 -> G03
                    0x13, 0x01, 0x00, 0x14, // get_next_prop #01 #00 -> G04
                    0x13, 0x01, 0x05, 0x15, // get_next_prop #01 #05 -> G05
                    0x13, 0x01, 0x03, 0x16, // get_next_prop #01 #03 -> G06
                    QUIT).word(TestStory.OBJECTS + 12, 0x0777)).run();

            assertEquals(0x2A, machine.global(0));
            assertEquals(0x1234, machine.global(1));
            assertEquals(0x0777, machine.global(2));
            assertEquals(0xFF, machine.global(3));
            assertEquals(List.of(5, 3, 0), List.of(machine.global(4), machine.global(5), machine.global(6)));
        }

        @Test
        void movesObjectsInTheTree() {
            var machine = Machine.of(3,
                    0x0E, 0x02, 0x01, // insert_obj #02 #01
                    0x92, 0x01, 0x10, 0x40, // get_child #01 -> G00 ?~rfalse
                    0x93, 0x02, 0x11, // get_parent #02 -> G01
                    0x0B, 0x02, 0x07, // set_attr #02 #07
                    QUIT).run();

            assertEquals(2, machine.global(0));
            assertEquals(1, machine.global(1));
            assertEquals(0x01, machine.memory.readByte(0xC7)); // attribute 7 is the lowest bit of the first byte
        }

        @Test
        void reportsObjectZeroOnceAndCarriesOn() {
            var machine = Machine.of(3,
                    0x93, 0x00, 0x10, // get_parent #00 -> G00
                    0x93, 0x00, 0x10, // get_parent #00 -> G00
                    QUIT).run();

            assertEquals(List.of("At 0500, get_parent #00 -> G00: object 0 is not an object"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void reportsEveryInstanceWhenAskedTo() {
            var machine = Machine.of(3, 0x93, 0x00, 0x10, 0x93, 0x00, 0x10, QUIT);
            machine.interpreter.setErrorLevel(ErrorLevel.REPORT_ALL);

            machine.run();

            assertEquals(2, machine.interpreter.runtimeErrors().size());
        }

        @Test
        void haltsAtTheFatalLevel() {
            var machine = Machine.of(3, 0x93, 0x00, 0x10, QUIT);
            machine.interpreter.setErrorLevel(ErrorLevel.FATAL);

            var thrown = assertThrows(HaltException.class, machine::run);

            assertEquals("At 0500, get_parent #00 -> G00: object 0 is not an object", thrown.getMessage());
        }

        @Test
        void reportsAnAttributeOutOfRange() {
            var machine = Machine.of(5, 0x0B, 0x01, 0x30, QUIT).run(); // set_attr #01 #30

            assertEquals(List.of("At 0500, set_attr #01 #30: attribute 48 is outside 0 to 47"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void haltsWhenPuttingAPropertyTheObjectLacks() {
            var machine = Machine.of(3, 0xE3, 0x57, 0x02, 0x05, 0x01); // put_prop #02 #05 #01

            var thrown = assertThrows(HaltException.class, machine::run);

            assertEquals("At 0500, put_prop #02 #05 #01: Object 2 does not have property 5.", thrown.getMessage());
        }
    }

    @Nested
    class Text {
        @Test
        void printsInlineTextNumbersAndCharacters() {
            var machine = Machine.of(3,
                    0xB2, 0xB5, 0xC5, // print "hi"
                    0xBB, // new_line
                    0xE6, 0x3F, 0xFF, 0xFF, // print_num #FFFF
                    QUIT).run();

            assertEquals("hi\n-1", machine.printed());
        }

        @Test
        void printsAndReturnsTrue() {
            var machine = Machine.of(TestStory.story(3, 0xE0, 0x3F, 0x03, 0x00, 0x10, QUIT) // call #0300 -> G00
                    .set(0x600, 0).set(0x601, 0xB3).word(0x602, 0xB5C5)) // print_ret "hi"
                    .run();

            assertEquals("hi\n", machine.printed());
            assertEquals(1, machine.global(0));
        }
    }

    @Nested
    class Miscellany {
        @Test
        void drawsFromTheRandomNumberGenerator() {
            var machine = Machine.of(3,
                    0xE7, 0x7F, 0x01, 0x10, // random #01 -> G00
                    0xE7, 0x3F, 0xFF, 0xFB, 0x11, // random #FFFB -> G01, which seeds
                    QUIT).run();

            assertEquals(1, machine.global(0));
            assertEquals(0, machine.global(1));
        }

        @Test
        void stopsAtAnOpcodeNotImplementedYet() {
            // [zm 5.4] A Version 6 game starts in its main routine, here the one
            // at $500 with no locals, whose first instruction is mouse_window
            // #01, which belongs to the Version 6 screen.
            var machine = Machine.of(TestStory.story(6).word(0x06, 0x140)
                    .set(0x500, 0).set(0x501, 0xBE).set(0x502, 0x17).set(0x503, 0x7F).set(0x504, 0x01));

            var thrown = assertThrows(UnsupportedOperationException.class, machine::run);

            assertEquals("At 0501, mouse_window #01: mouse_window is not implemented yet", thrown.getMessage());
        }

        @Test
        void countsInstructionsAndRefusesToStepAfterQuitting() {
            var machine = Machine.of(3, 0xB4, QUIT).run(); // nop

            assertEquals(2, machine.interpreter.instructionsExecuted());
            assertEquals(StopReason.QUIT, machine.interpreter.run(10));
            assertThrows(IllegalStateException.class, machine.interpreter::step);
        }
    }
}
