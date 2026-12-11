package io.github.jeffnyman.gruevm.zmachine.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.input.InputEndedException;
import io.github.jeffnyman.gruevm.zmachine.input.InputTimer;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.input.LineInputRequest;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The opcodes for saved games and undo: save, restore, save_undo, and restore_undo. */
class SaveOpcodesTest {
    private static final int QUIT = 0xBA;

    /**
     * Files kept in memory: one saved game, handed back for as many restores as
     * allowed, and auxiliary files by name.
     */
    private static final class MemoryFiles implements FileChooser {
        final Map<String, ByteArrayOutputStream> auxiliary = new HashMap<>();
        final List<String> asked = new ArrayList<>();
        ByteArrayOutputStream saved;
        byte[] restoreFrom;
        int restoresLeft = Integer.MAX_VALUE;

        @Override
        public Writer openTranscript() {
            return null;
        }

        @Override
        public Writer openCommandRecord() {
            return null;
        }

        @Override
        public Reader openCommandFile() {
            return null;
        }

        @Override
        public OutputStream openSaveFile() {
            saved = new ByteArrayOutputStream();
            return saved;
        }

        @Override
        public InputStream openRestoreFile() {
            byte[] file = restoreFrom != null ? restoreFrom : saved == null ? null : saved.toByteArray();
            if (file == null || restoresLeft == 0) {
                return null;
            }
            restoresLeft--;
            return new ByteArrayInputStream(file);
        }

        @Override
        public OutputStream openAuxiliaryFileToWrite(String name, boolean prompt) {
            asked.add("write " + name + (prompt ? ", asking" : ""));
            var file = new ByteArrayOutputStream();
            auxiliary.put(name, file);
            return file;
        }

        @Override
        public InputStream openAuxiliaryFileToRead(String name, boolean prompt) {
            asked.add("read " + name + (prompt ? ", asking" : ""));
            var file = auxiliary.get(name);
            return file == null ? null : new ByteArrayInputStream(file.toByteArray());
        }
    }

    // A keyboard that runs the read's timer once and then types x.
    private static final Input INTERRUPTING = new Input() {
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
            if (timer != null) {
                timer.interrupt();
            }
            return 'x';
        }
    };

    private static Machine machine(int version, FileChooser files, int... code) {
        return Machine.of(TestStory.story(version, code), Input.NONE, files);
    }

    @Nested
    class Saves {
        // save -> G01, print_num G01, inc G03, je G01 #2 ?done, restore -> G02,
        // print_num G02, done: quit. G03 counts the passes after the save.
        private static final int[] VERSION_5 = {
            0xBE, 0x00, 0xFF, 0x11, // $500 save -> G01
            0xE6, 0xBF, 0x11, // $504 print_num G01
            0x95, 0x13, // $507 inc G03
            0x41, 0x11, 0x02, 0xCA, // $509 je G01 #2 ?$515
            0xBE, 0x01, 0xFF, 0x12, // $50D restore -> G02
            0xE6, 0xBF, 0x12, // $511 print_num G02
            QUIT, // $514
            QUIT, // $515
        };

        @Test
        void storeOneAndThenTwoWhenTheGameComesBackInVersion5() {
            var machine = machine(5, new MemoryFiles(), VERSION_5).run();

            assertEquals("12", machine.printed());
            assertEquals(1, machine.global(3)); // the second pass's increment
            assertEquals(List.of(), machine.interpreter.runtimeErrors());
        }

        @Test
        void storeZeroWhenThereIsNowhereToSave() {
            var machine = machine(5, FileChooser.NONE, VERSION_5).run();

            assertEquals("00", machine.printed());
            assertEquals(List.of(), machine.interpreter.runtimeErrors());
        }

        @Test
        void branchOnSuccessInVersion3AndAgainWhenTheGameComesBack() {
            // save ?saved, print_num #0, saved: print_num #5, inc G00,
            // je G00 #2 ?done, restore ?done, print_num #9, done: print_num
            // G00, quit. The game comes back once, and the second restore
            // fails, which doesn't branch.
            var files = new MemoryFiles();
            files.restoresLeft = 1;
            var machine = machine(3, files,
                    0xB5, 0xC5, // $500 save ?$505
                    0xE6, 0x7F, 0x00, // $502 print_num #0
                    0xE6, 0x7F, 0x05, // $505 print_num #5
                    0x95, 0x10, // $508 inc G00
                    0x41, 0x10, 0x02, 0xC7, // $50A je G00 #2 ?$513
                    0xB6, 0xC5, // $50E restore ?$513
                    0xE6, 0x7F, 0x09, // $510 print_num #9
                    0xE6, 0xBF, 0x10, // $513 print_num G00
                    QUIT).run();

            assertEquals("5591", machine.printed());
        }

        @Test
        void doNotBranchWhenTheyFailInVersion3() {
            var machine = machine(3, FileChooser.NONE,
                    0xB5, 0xC5, // $500 save ?$505
                    0xE6, 0x7F, 0x00, // $502 print_num #0
                    0xB6, 0xC5, // $505 restore ?$50A
                    0xE6, 0x7F, 0x09, // $507 print_num #9
                    QUIT).run();

            assertEquals("09", machine.printed());
        }

        @Test
        void refuseAFileThatIsNotASavedGame() {
            var files = new MemoryFiles();
            files.restoreFrom = "not a saved game".getBytes();
            var machine = machine(5, files,
                    0x0D, 0x10, 0x05, // $500 store G00 #05
                    0xBE, 0x01, 0xFF, 0x10, // $503 restore -> G00
                    QUIT).run();

            assertEquals(0, machine.global(0));
            assertEquals(List.of("At 0503, restore -> G00: the saved game could not be restored: "
                    + "This is not a Quetzal saved game."), machine.interpreter.runtimeErrors());
        }

        @Test
        void keepTheFixedPitchBitThePlayerHasNow() {
            // save -> G00, je G00 #2 ?done, the fixed-pitch bit set in Flags 2,
            // restore -> G01, done: quit. The bit was clear when the game was
            // saved.
            var files = new MemoryFiles();
            var machine = machine(5, files,
                    0xBE, 0x00, 0xFF, 0x10, // $500 save -> G00
                    0x41, 0x10, 0x02, 0xCC, // $504 je G00 #2 ?$512
                    0xE2, 0x17, 0x00, 0x00, 0x11, 0x02, // $508 storeb #0000 #11 #02
                    0xBE, 0x01, 0xFF, 0x11, // $50E restore -> G01
                    QUIT).run();

            assertEquals(2, machine.global(0));
            assertEquals(2, machine.memory.readByte(0x11) & 2);
        }
    }

    @Nested
    class Undo {
        // save_undo -> G00, print_num G00, inc G01, je G00 #2 ?done,
        // restore_undo -> G02, done: print_num G01, quit.
        private static final int[] CODE = {
            0xBE, 0x09, 0xFF, 0x10, // $500 save_undo -> G00
            0xE6, 0xBF, 0x10, // $504 print_num G00
            0x95, 0x11, // $507 inc G01
            0x41, 0x10, 0x02, 0xC6, // $509 je G00 #2 ?$511
            0xBE, 0x0A, 0xFF, 0x12, // $50D restore_undo -> G02
            0xE6, 0xBF, 0x11, // $511 print_num G01
            QUIT,
        };

        @Test
        void goesBackToTheStateSavedAndStoresTwo() {
            var machine = machine(5, FileChooser.NONE, CODE).run();

            assertEquals("121", machine.printed());
            assertEquals(0, machine.interpreter.undo().size());
        }

        @Test
        void storesZeroWhenThereIsNothingToGoBackTo() {
            var machine = machine(5, FileChooser.NONE,
                    0x0D, 0x10, 0x05, // $500 store G00 #05
                    0xBE, 0x0A, 0xFF, 0x10, // $503 restore_undo -> G00
                    QUIT).run();

            assertEquals(0, machine.global(0));
            assertEquals(List.of(), machine.interpreter.runtimeErrors());
        }

        @Test
        void isRefusedInsideAnInterruptRoutine() {
            // read_char #01 #0A #0180 -> G00, whose routine at $600 tries
            // save_undo -> G01 and returns false, so the read goes on.
            var story = TestStory.story(5, 0xF6, 0x53, 0x01, 0x0A, 0x01, 0x80, 0x10, QUIT)
                    .set(0x600, 0).set(0x601, 0xBE).set(0x602, 0x09).set(0x603, 0xFF).set(0x604, 0x11)
                    .set(0x605, 0xB1);
            var machine = Machine.of(story, INTERRUPTING, FileChooser.NONE).run();

            assertEquals('x', machine.global(0));
            assertEquals(0, machine.global(1));
            assertEquals(0, machine.interpreter.undo().size());
            assertEquals(List.of("At 0601, save_undo -> G01: the game cannot be saved inside an interrupt routine"),
                    machine.interpreter.runtimeErrors());
        }
    }

    @Nested
    class AuxiliaryFiles {
        @Test
        void holdARegionOfMemoryUnderTheGamesName() {
            // save #0300 #04 #0320 -> G00, restore #0340 #04 #0320 -> G01,
            // with "score.dat" at $320.
            var files = new MemoryFiles();
            var story = TestStory.story(5,
                    0xBE, 0x00, 0x13, 0x03, 0x00, 0x04, 0x03, 0x20, 0x10, // $500 save #0300 #04 #0320 -> G00
                    0xBE, 0x01, 0x13, 0x03, 0x40, 0x04, 0x03, 0x20, 0x11, // $509 restore #0340 #04 #0320 -> G01
                    QUIT).word(0x300, 0xCAFE).word(0x302, 0xF00D).set(0x320, 9);
            for (int i = 0; i < 9; i++) {
                story.set(0x321 + i, "score.dat".charAt(i));
            }

            var machine = Machine.of(story, Input.NONE, files).run();

            assertEquals(List.of(1, 4), List.of(machine.global(0), machine.global(1)));
            assertEquals(0xCAFE, machine.memory.readWord(0x340));
            assertEquals(0xF00D, machine.memory.readWord(0x342));
            assertEquals(List.of("write SCORE, asking", "read SCORE, asking"), files.asked);
        }

        @Test
        void loadOnlyWhatTheFileHolds() {
            // restore #0340 #08 #0320 #00 -> G01, from a file of three bytes,
            // without asking.
            var files = new MemoryFiles();
            var three = new ByteArrayOutputStream();
            three.writeBytes(new byte[] {1, 2, 3});
            files.auxiliary.put("NULL", three);
            var machine = machine(5, files,
                    0xBE, 0x01, 0x11, 0x03, 0x40, 0x08, 0x03, 0x20, 0x00, 0x11, // $500 restore -> G01
                    QUIT).run();

            assertEquals(3, machine.global(1));
            assertEquals(0x0102, machine.memory.readWord(0x340));
            assertEquals(List.of("read NULL"), files.asked);
        }

        @Test
        void reportARegionPastTheEndOfMemory() {
            var machine = machine(5, new MemoryFiles(),
                    0xBE, 0x00, 0x1F, 0x07, 0xF0, 0x20, 0x10, // $500 save #07F0 #20 -> G00
                    QUIT).run();

            assertEquals(0, machine.global(0));
            assertTrue(machine.interpreter.runtimeErrors().getFirst()
                    .endsWith("32 bytes from 07F0 run past the end of memory"), machine.interpreter.runtimeErrors()
                    .toString());
        }
    }
}
