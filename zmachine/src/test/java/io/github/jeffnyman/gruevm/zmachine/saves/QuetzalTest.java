package io.github.jeffnyman.gruevm.zmachine.saves;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class QuetzalTest {
    private static final int DYNAMIC = 0x100;

    private static StoryHeader header(int version, int release, String serial, int checksum) {
        return new StoryHeader(new ZMemory(StoryBuilder.version(version, 1024).memoryMap(DYNAMIC, DYNAMIC)
                .release(release).serial(serial).checksum(checksum).build()));
    }

    private static final StoryHeader HEADER = header(5, 88, "840726", 0xA129);

    private static byte[] original() {
        byte[] original = new byte[DYNAMIC];
        for (int i = 0; i < original.length; i++) {
            original[i] = (byte) (i * 7);
        }
        return original;
    }

    // A game partway through: memory changed in two places, a routine called
    // from the starting frame with two locals and one argument, a value on each
    // frame's stack, and a second routine whose result is thrown away.
    private static SavedState game() {
        byte[] memory = original();
        memory[0x40] ^= 0x11;
        memory[0x41] ^= 0x22;
        memory[0xF0] ^= 0x33;
        return new SavedState(memory, 0x12345, List.of(
                new SavedFrame(0, SavedFrame.DISCARD, new int[0], 0, 0),
                new SavedFrame(0x601, 0x10, new int[] {0xAAAA, 0xBBBB}, 1, 1),
                new SavedFrame(0x702, SavedFrame.DISCARD, new int[] {0xCCCC}, 3, 2)),
                new int[] {0x1111, 0x2222, 0x3333, 0x4444});
    }

    private static byte[] written(SavedState state, StoryHeader header) throws IOException {
        var file = new ByteArrayOutputStream();
        Quetzal.write(state, header, original(), file);
        return file.toByteArray();
    }

    private static SavedState read(byte[] file, StoryHeader header) throws IOException {
        return Quetzal.read(new ByteArrayInputStream(file), header, original());
    }

    private static void assertSame(SavedState expected, SavedState actual) {
        assertArrayEquals(expected.dynamicMemory(), actual.dynamicMemory());
        assertEquals(expected.programCounter(), actual.programCounter());
        assertArrayEquals(expected.stack(), actual.stack());
        assertEquals(expected.frames().size(), actual.frames().size());
        for (int i = 0; i < expected.frames().size(); i++) {
            SavedFrame want = expected.frames().get(i);
            SavedFrame got = actual.frames().get(i);
            assertEquals(want.returnAddress(), got.returnAddress(), "frame " + i);
            assertEquals(want.storeVariable(), got.storeVariable(), "frame " + i);
            assertArrayEquals(want.locals(), got.locals(), "frame " + i);
            assertEquals(want.argumentCount(), got.argumentCount(), "frame " + i);
            assertEquals(want.stackBase(), got.stackBase(), "frame " + i);
        }
    }

    // An IFF chunk, padded.
    private static byte[] chunk(String id, byte[] data) {
        byte[] chunk = new byte[8 + data.length + (data.length & 1)];
        System.arraycopy(id.getBytes(), 0, chunk, 0, 4);
        chunk[4] = (byte) (data.length >>> 24);
        chunk[5] = (byte) (data.length >>> 16);
        chunk[6] = (byte) (data.length >>> 8);
        chunk[7] = (byte) data.length;
        System.arraycopy(data, 0, chunk, 8, data.length);
        return chunk;
    }

    private static byte[] form(byte[]... chunks) {
        var body = new ByteArrayOutputStream();
        body.writeBytes("IFZS".getBytes());
        for (byte[] chunk : chunks) {
            body.writeBytes(chunk);
        }
        return chunk("FORM", body.toByteArray());
    }

    // The chunk called id in a written file.
    private static byte[] chunkOf(byte[] file, String id) {
        int at = 12;
        while (at + 8 <= file.length) {
            int length = (file[at + 4] & 0xFF) << 24 | (file[at + 5] & 0xFF) << 16 | (file[at + 6] & 0xFF) << 8
                    | file[at + 7] & 0xFF;
            if (new String(file, at, 4).equals(id)) {
                return Arrays.copyOfRange(file, at + 8, at + 8 + length);
            }
            at += 8 + length + (length & 1);
        }
        throw new AssertionError("no " + id);
    }

    @Nested
    class Compression {
        @Test
        void keepsChangedBytesAndCountsRunsOfUnchangedOnes() {
            byte[] original = {1, 2, 3, 4, 5, 6, 7, 8};
            byte[] current = {1, 2, 3, 9, 5, 6, 7, 8};

            // Three unchanged, then 4 ^ 9, and the unchanged tail left off.
            assertArrayEquals(new byte[] {0, 2, 13}, Quetzal.compress(current, original));
            assertArrayEquals(new byte[0], Quetzal.compress(original, original));
        }

        @Test
        void splitsARunLongerThan256() throws SavedGameException {
            byte[] original = new byte[600];
            byte[] current = original.clone();
            current[599] = 5;

            assertArrayEquals(new byte[] {0, (byte) 255, 0, (byte) 255, 0, 86, 5}, Quetzal.compress(current, original));
            assertArrayEquals(current, Quetzal.decompress(Quetzal.compress(current, original), original));
        }

        @Test
        void refusesDataThatOverrunsDynamicMemoryOrStopsMidRun() {
            byte[] original = new byte[4];

            assertEquals("The saved game's memory is longer than dynamic memory.", assertThrows(
                    SavedGameException.class, () -> Quetzal.decompress(new byte[] {0, 3, 1}, original)).getMessage());
            assertEquals("The saved game's memory is longer than dynamic memory.", assertThrows(
                    SavedGameException.class, () -> Quetzal.decompress(new byte[] {0, 4}, original)).getMessage());
            assertEquals("The saved game's memory ends in an incomplete run.", assertThrows(
                    SavedGameException.class, () -> Quetzal.decompress(new byte[] {1, 0}, original)).getMessage());
        }
    }

    @Nested
    class Files {
        @Test
        void comeBackAsTheyWereSaved() throws IOException {
            assertSame(game(), read(written(game(), HEADER), HEADER));
        }

        @Test
        void areLaidOutAsQuetzalSays() throws IOException {
            byte[] file = written(game(), HEADER);

            assertEquals("FORM", new String(file, 0, 4));
            assertEquals(file.length - 8, (file[4] & 0xFF) << 24 | (file[5] & 0xFF) << 16 | (file[6] & 0xFF) << 8
                    | file[7] & 0xFF);
            assertEquals("IFZS", new String(file, 8, 4));
            assertEquals("IFhd", new String(file, 12, 4));

            // [quetzal 5.4] Release 88, serial 840726, checksum A129, and the
            // program counter in three bytes.
            assertEquals("0058383430373236a129012345", HexFormat.of().formatHex(chunkOf(file, "IFhd")));
            assertEquals("003f" + "1122" + "00ad" + "33", HexFormat.of().formatHex(chunkOf(file, "CMem")));

            // [quetzal 4.11.1] The dummy frame, then each frame: return
            // address, flags (p and the count of locals), store variable,
            // arguments as bits, stack words, locals, and stack.
            assertEquals("000000000000" + "0001" + "1111"
                    + "000601" + "02" + "10" + "01" + "0001" + "aaaabbbb" + "2222"
                    + "000702" + "11" + "00" + "07" + "0002" + "cccc" + "33334444",
                    HexFormat.of().formatHex(chunkOf(file, "Stks")));
        }

        @Test
        void haveNoDummyFrameInVersion6() throws IOException {
            var header = header(6, 1, "890706", 0x1234);
            var game = new SavedState(original(), 0x800, List.of(
                    new SavedFrame(0, SavedFrame.DISCARD, new int[] {5}, 0, 0)), new int[] {6});

            byte[] file = written(game, header);

            assertEquals("000000" + "11" + "00" + "00" + "0001" + "0005" + "0006",
                    HexFormat.of().formatHex(chunkOf(file, "Stks")));
            assertSame(game, read(file, header));
        }

        @Test
        void mustComeFromTheStoryBeingPlayed() throws IOException {
            byte[] file = written(game(), HEADER);

            var thrown = assertThrows(SavedGameException.class, () -> read(file, header(5, 88, "840726", 0xA12A)));
            assertEquals("The game was saved from release 88 serial 840726, not from release 88 serial 840726.",
                    thrown.getMessage());
            assertThrows(SavedGameException.class, () -> read(file, header(5, 89, "840726", 0xA129)));
            assertThrows(SavedGameException.class, () -> read(file, header(5, 88, "840727", 0xA129)));
        }

        @Test
        void acceptAMemoryDumpOfTheRightSize() throws IOException {
            byte[] ifhd = chunkOf(written(game(), HEADER), "IFhd");
            byte[] stks = chunkOf(written(game(), HEADER), "Stks");

            var dumped = read(form(chunk("IFhd", ifhd), chunk("UMem", game().dynamicMemory()), chunk("Stks", stks)),
                    HEADER);

            assertSame(game(), dumped);
            var thrown = assertThrows(SavedGameException.class, () -> read(form(chunk("IFhd", ifhd),
                    chunk("UMem", new byte[10]), chunk("Stks", stks)), HEADER));
            assertEquals("The saved game's memory dump is 10 bytes, but dynamic memory is 256.", thrown.getMessage());
        }

        @Test
        void skipChunksTheyDoNotKnowAndRepeatsOfOnesTheyDo() throws IOException {
            byte[] file = written(game(), HEADER);
            byte[] ifhd = chunkOf(file, "IFhd");
            byte[] cmem = chunkOf(file, "CMem");
            byte[] stks = chunkOf(file, "Stks");

            var read = read(form(chunk("AUTH", "Someone".getBytes()), chunk("IFhd", ifhd), chunk("CMem", cmem),
                    chunk("CMem", new byte[] {9}), chunk("Stks", stks), chunk("ANNO", new byte[3])), HEADER);

            assertSame(game(), read);
        }

        @Test
        void countTheArgumentBitsHoweverTheyAreSet() throws IOException {
            byte[] file = written(game(), HEADER);
            byte[] stks = chunkOf(file, "Stks");
            stks[8 + 2 + 5] = 0x05; // the second frame's arguments: bits 0 and 2

            var read = read(form(chunk("IFhd", chunkOf(file, "IFhd")), chunk("CMem", chunkOf(file, "CMem")),
                    chunk("Stks", stks)), HEADER);

            assertEquals(2, read.frames().get(1).argumentCount());
        }

        @Test
        void areRefusedWhenTheyAreNotSavedGamesOrAreIncomplete() throws IOException {
            byte[] file = written(game(), HEADER);
            byte[] ifhd = chunkOf(file, "IFhd");
            byte[] cmem = chunkOf(file, "CMem");
            byte[] stks = chunkOf(file, "Stks");

            assertEquals("This is not a Quetzal saved game.", assertThrows(SavedGameException.class,
                    () -> read("FORM\0\0\0\4IFRS".getBytes(), HEADER)).getMessage());
            assertEquals("The saved game is missing one of its required chunks.", assertThrows(
                    SavedGameException.class, () -> read(form(chunk("IFhd", ifhd), chunk("CMem", cmem)), HEADER))
                    .getMessage());
            assertEquals("The saved game's IFhd chunk is too short.", assertThrows(SavedGameException.class,
                    () -> read(form(chunk("IFhd", new byte[12])), HEADER)).getMessage());
            assertEquals("The saved game's stack chunk ends in the middle of a frame.", assertThrows(
                    SavedGameException.class, () -> read(form(chunk("IFhd", ifhd), chunk("CMem", cmem),
                            chunk("Stks", Arrays.copyOf(stks, stks.length - 2))), HEADER)).getMessage());
            assertEquals("The saved game has no stack frames at all.", assertThrows(SavedGameException.class,
                    () -> read(form(chunk("IFhd", ifhd), chunk("CMem", cmem), chunk("Stks", new byte[0])), HEADER))
                    .getMessage());

            byte[] truncated = Arrays.copyOf(file, file.length - 4);
            truncated[7] = file[7]; // the FORM still claims its full length
            assertEquals("A chunk of the saved game runs past the end of the file.", assertThrows(
                    SavedGameException.class, () -> read(truncated, HEADER)).getMessage());
        }
    }
}
