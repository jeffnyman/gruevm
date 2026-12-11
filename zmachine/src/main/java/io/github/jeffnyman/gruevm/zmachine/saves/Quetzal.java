package io.github.jeffnyman.gruevm.zmachine.saves;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Reads and writes saved games in Quetzal, Martin Frost's common format for
 * Z-machine saved games.
 *
 * <p>[zm 6.1.1.1] The standard doesn't specify the format of a saved game, and
 * attaches Quetzal as a highly recommended optional extra, which is what every
 * interpreter of the last thirty years has used. [quetzal 2] A file is an IFF
 * FORM of type IFZS holding three required chunks: [quetzal 5.4] IFhd, which
 * names the story the game was saved from; [quetzal 3.7] CMem or
 * [quetzal 3.8] UMem, the dynamic memory, either compressed against the
 * original story file or dumped; and [quetzal 4.10] Stks, the stack and call
 * chain. Anything else is skipped, as [quetzal 8.9] says it should be.
 */
public final class Quetzal {
    private static final int FORM = 0x464F524D;
    private static final int IFZS = 0x49465A53;
    private static final int IFHD = 0x49466864;
    private static final int CMEM = 0x434D656D;
    private static final int UMEM = 0x554D656D;
    private static final int STKS = 0x53746B73;

    private Quetzal() {}

    /**
     * Writes a saved state as a Quetzal file.
     *
     * @param header the story's header, for the release, serial, and checksum
     *     that [quetzal 5.3] identify it
     * @param originalDynamicMemory dynamic memory as it was in the story file,
     *     which [quetzal 3.2] the compression works against
     */
    public static void write(SavedState state, StoryHeader header, byte[] originalDynamicMemory, OutputStream output)
            throws IOException {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(header, "header");
        Objects.requireNonNull(output, "output");

        var body = new ByteArrayOutputStream();
        writeInt(body, IFZS);

        // [quetzal 5.4] IFhd: release, serial, checksum, and a 3-byte program
        // counter. [quetzal 5.7] Thirteen bytes, so a pad byte follows.
        byte[] ifhd = new byte[13];
        ifhd[0] = (byte) (header.release() >> 8);
        ifhd[1] = (byte) header.release();
        byte[] serial = (header.serialCode() + "      ").substring(0, 6).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(serial, 0, ifhd, 2, 6);
        ifhd[8] = (byte) (header.checksum() >> 8);
        ifhd[9] = (byte) header.checksum();
        ifhd[10] = (byte) (state.programCounter() >> 16);
        ifhd[11] = (byte) (state.programCounter() >> 8);
        ifhd[12] = (byte) state.programCounter();
        writeChunk(body, IFHD, ifhd);

        // [quetzal 3.7] CMem.
        writeChunk(body, CMEM, compress(state.dynamicMemory(), originalDynamicMemory));

        // [quetzal 4.10] Stks.
        writeChunk(body, STKS, encodeStacks(state, header.version()));

        // [quetzal 8.5] A single FORM chunk wraps it all.
        var file = new ByteArrayOutputStream();
        writeInt(file, FORM);
        writeInt(file, body.size());
        body.writeTo(file);
        file.writeTo(output);
        output.flush();
    }

    /**
     * Reads a Quetzal file into a saved state.
     *
     * @param header the story now playing, which [quetzal 5.3] the file must
     *     have been saved from
     * @param originalDynamicMemory dynamic memory as it was in the story file,
     *     which [quetzal 3.2] decompression works against
     * @throws SavedGameException if the file isn't a Quetzal saved game, was
     *     saved from another story, or is missing or mangled in one of its
     *     chunks
     */
    public static SavedState read(InputStream input, StoryHeader header, byte[] originalDynamicMemory)
            throws IOException {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(header, "header");

        byte[] file = input.readAllBytes();
        if (file.length < 12 || readInt(file, 0) != FORM || readInt(file, 8) != IFZS) {
            throw new SavedGameException("This is not a Quetzal saved game.");
        }

        int end = (int) Math.min(file.length, 8 + Integer.toUnsignedLong(readInt(file, 4)));
        Integer programCounter = null;
        byte[] memory = null;
        SavedState stacks = null;

        // [quetzal 8.6] A concatenation of chunks after the sub-ID.
        // [quetzal 8.8] A second chunk of a kind expected once is ignored, and
        // [quetzal 8.9] an unknown kind is skipped.
        int at = 12;
        while (at + 8 <= end) {
            int id = readInt(file, at);
            long length = Integer.toUnsignedLong(readInt(file, at + 4));
            int start = at + 8;
            if (length > end - start) {
                throw new SavedGameException("A chunk of the saved game runs past the end of the file.");
            }

            byte[] data = Arrays.copyOfRange(file, start, start + (int) length);
            if (id == IFHD && programCounter == null) {
                programCounter = readHeaderChunk(data, header);
            } else if (id == CMEM && memory == null) {
                memory = decompress(data, originalDynamicMemory);
            } else if (id == UMEM && memory == null) {
                // [quetzal 3.6] A dump must be exactly as long as dynamic
                // memory.
                if (data.length != originalDynamicMemory.length) {
                    throw new SavedGameException("The saved game's memory dump is %d bytes, but dynamic memory is %d."
                            .formatted(data.length, originalDynamicMemory.length));
                }
                memory = data;
            } else if (id == STKS && stacks == null) {
                stacks = decodeStacks(data, header.version());
            }

            // [quetzal 8.4.1] An odd length is followed by a pad byte.
            at = start + (int) length + (int) (length & 1);
        }

        // [quetzal 7.18] IFhd, one of the memory chunks, and Stks are required.
        if (programCounter == null || memory == null || stacks == null) {
            throw new SavedGameException("The saved game is missing one of its required chunks.");
        }

        return stacks.withDynamicMemory(memory).withProgramCounter(programCounter);
    }

    /**
     * [quetzal 3.2] Compresses dynamic memory against the original: the two are
     * exclusive-ored, and in the result a non-zero byte is itself while a zero
     * byte is followed by a count, the pair meaning count+1 zeros.
     *
     * <p>[quetzal 3.4] A run of zeros at the end is left off, which is allowed
     * and makes a barely played game's save tiny.
     */
    public static byte[] compress(byte[] current, byte[] original) {
        if (current.length != original.length) {
            throw new IllegalArgumentException("The current and original dynamic memory must be the same length.");
        }

        var output = new ByteArrayOutputStream();
        int zeros = 0;
        for (int i = 0; i < current.length; i++) {
            int b = (current[i] ^ original[i]) & 0xFF;
            if (b == 0) {
                zeros++;
                continue;
            }
            while (zeros > 0) {
                int run = Math.min(zeros, 256);
                output.write(0);
                output.write(run - 1);
                zeros -= run;
            }
            output.write(b);
        }
        return output.toByteArray();
    }

    /**
     * [quetzal 3.2] Decompresses a CMem chunk against the original dynamic
     * memory.
     *
     * @throws SavedGameException if [quetzal 3.5] the data decodes to more than
     *     dynamic memory, or ends with a zero byte and no count
     */
    public static byte[] decompress(byte[] compressed, byte[] original) throws SavedGameException {
        // [quetzal 3.4] Anything the data doesn't cover is a run of zeros, so
        // the original byte.
        byte[] memory = original.clone();
        int at = 0;

        for (int i = 0; i < compressed.length; i++) {
            if (compressed[i] != 0) {
                if (at >= memory.length) {
                    throw new SavedGameException("The saved game's memory is longer than dynamic memory.");
                }
                memory[at++] ^= compressed[i];
                continue;
            }

            if (i + 1 >= compressed.length) {
                throw new SavedGameException("The saved game's memory ends in an incomplete run.");
            }
            at += (compressed[++i] & 0xFF) + 1;
            if (at > memory.length) {
                throw new SavedGameException("The saved game's memory is longer than dynamic memory.");
            }
        }
        return memory;
    }

    private static int readHeaderChunk(byte[] data, StoryHeader header) throws SavedGameException {
        if (data.length < 13) {
            throw new SavedGameException("The saved game's IFhd chunk is too short.");
        }

        // [quetzal 5.3] Release, serial, and checksum must all agree with the
        // story now playing.
        int release = readWord(data, 0);
        String serial = new String(data, 2, 6, StandardCharsets.US_ASCII);
        int checksum = readWord(data, 8);
        if (release != header.release() || !serial.equals(header.serialCode()) || checksum != header.checksum()) {
            throw new SavedGameException("The game was saved from release %d serial %s, not from release %d serial %s."
                    .formatted(release, serial, header.release(), header.serialCode()));
        }

        return (data[10] & 0xFF) << 16 | (data[11] & 0xFF) << 8 | data[12] & 0xFF;
    }

    // [quetzal 4.3] and [quetzal 4.11] Frames oldest first, with a dummy frame
    // first in every version but 6, since execution there starts at an address
    // rather than in a routine.
    private static byte[] encodeStacks(SavedState state, int version) {
        var output = new ByteArrayOutputStream();
        List<SavedFrame> frames = state.frames();
        int[] stack = state.stack();

        for (int i = 0; i < frames.size(); i++) {
            SavedFrame frame = frames.get(i);
            int nextBase = i + 1 < frames.size() ? frames.get(i + 1).stackBase() : stack.length;
            int words = nextBase - frame.stackBase();
            boolean dummy = i == 0 && version != 6;

            if (dummy) {
                // [quetzal 4.11.1] All fields zero except the count.
                output.writeBytes(new byte[6]);
            } else {
                output.write(frame.returnAddress() >> 16);
                output.write(frame.returnAddress() >> 8);
                output.write(frame.returnAddress());

                // [quetzal 4.3.2] 000pvvvv: p for a discarded result, v the
                // number of locals.
                boolean discard = frame.storeVariable() == SavedFrame.DISCARD;
                int[] locals = frame.locals();
                output.write((discard ? 0x10 : 0) | locals.length & 0x0F);
                output.write(discard ? 0 : frame.storeVariable());

                // [quetzal 4.7] One bit per argument supplied.
                output.write((1 << Math.min(frame.argumentCount(), 7)) - 1);
            }

            writeWord(output, words);
            if (!dummy) {
                for (int local : frame.locals()) {
                    writeWord(output, local);
                }
            }
            for (int w = 0; w < words; w++) {
                writeWord(output, stack[frame.stackBase() + w]);
            }
        }
        return output.toByteArray();
    }

    private static SavedState decodeStacks(byte[] data, int version) throws SavedGameException {
        var frames = new ArrayList<SavedFrame>();
        var stack = new ArrayList<Integer>();
        int at = 0;

        while (at < data.length) {
            if (at + 8 > data.length) {
                throw new SavedGameException("The saved game's stack chunk ends in the middle of a frame.");
            }

            int returnAddress = (data[at] & 0xFF) << 16 | (data[at + 1] & 0xFF) << 8 | data[at + 2] & 0xFF;
            int flags = data[at + 3] & 0xFF;
            int storeVariable = data[at + 4] & 0xFF;
            int argumentBits = data[at + 5] & 0xFF;
            int words = readWord(data, at + 6);
            at += 8;

            int localCount = flags & 0x0F;
            boolean discard = (flags & 0x10) != 0;
            boolean dummy = frames.isEmpty() && version != 6;

            if (at + 2 * (localCount + words) > data.length) {
                throw new SavedGameException("The saved game's stack chunk ends in the middle of a frame.");
            }

            int[] locals = new int[localCount];
            for (int i = 0; i < localCount; i++) {
                locals[i] = readWord(data, at);
                at += 2;
            }

            // [quetzal 4.7] Any bit pattern is accepted, counting the bits set,
            // though Frotz insists on a contiguous run.
            int argumentCount = Integer.bitCount(argumentBits & 0x7F);

            frames.add(dummy
                    ? new SavedFrame(0, SavedFrame.DISCARD, new int[0], 0, stack.size())
                    : new SavedFrame(returnAddress, discard ? SavedFrame.DISCARD : storeVariable, locals,
                            argumentCount, stack.size()));

            for (int w = 0; w < words; w++) {
                stack.add(readWord(data, at));
                at += 2;
            }
        }

        if (frames.isEmpty()) {
            throw new SavedGameException("The saved game has no stack frames at all.");
        }
        return new SavedState(new byte[0], 0, frames, stack.stream().mapToInt(Integer::intValue).toArray());
    }

    private static void writeChunk(ByteArrayOutputStream output, int id, byte[] data) {
        writeInt(output, id);
        writeInt(output, data.length);
        output.writeBytes(data);

        // [quetzal 8.4.1] A pad byte after an odd length, not counted in the
        // length.
        if ((data.length & 1) != 0) {
            output.write(0);
        }
    }

    private static void writeInt(ByteArrayOutputStream output, int value) {
        output.write(value >>> 24);
        output.write(value >>> 16);
        output.write(value >>> 8);
        output.write(value);
    }

    private static void writeWord(ByteArrayOutputStream output, int value) {
        output.write(value >> 8);
        output.write(value);
    }

    private static int readInt(byte[] data, int at) {
        return (data[at] & 0xFF) << 24 | (data[at + 1] & 0xFF) << 16 | (data[at + 2] & 0xFF) << 8
                | data[at + 3] & 0xFF;
    }

    private static int readWord(byte[] data, int at) {
        return (data[at] & 0xFF) << 8 | data[at + 1] & 0xFF;
    }
}
