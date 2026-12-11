package io.github.jeffnyman.gruevm.zmachine;

import java.util.Arrays;
import java.util.Objects;

/**
 * The Z-Machine's memory: the story file loaded as one array of bytes,
 * addressed from zero.
 *
 * <p>[zm 1.1] Memory is a single array of bytes with byte addresses running
 * from 0 upward, divided into dynamic, static, and high regions. The boundaries
 * between those regions come from the header, and the rules about which region
 * a game may write to belong to the opcodes that do the writing, so they aren't
 * enforced here. This class only knows how to read and write a byte or a word
 * at an address.
 *
 * <p>[zm 2.1] Numbers are stored in two bytes, most significant byte first, so
 * every word access here is big-endian. Bytes and words are returned unsigned,
 * as {@code int}s from 0 to 255 and 0 to 65535.
 */
public final class ZMemory {
    /**
     * The size of the header, which is also the smallest possible story file.
     * [zm 1.1] Dynamic memory must contain at least 64 bytes, and [zm 1.1.1.1]
     * those first 64 bytes are the header by tradition.
     */
    public static final int HEADER_LENGTH = 64;

    private final byte[] bytes;

    /**
     * Wraps {@code bytes} as the machine's memory. The array is used in place
     * rather than copied, so it becomes the live memory of the machine and
     * shouldn't be touched by the caller afterward.
     *
     * @throws StoryFormatException if there are fewer bytes than a header needs
     */
    public ZMemory(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length < HEADER_LENGTH) {
            throw new StoryFormatException(
                    "A story file must be at least " + HEADER_LENGTH + " bytes long, but this one is "
                            + bytes.length + ".");
        }
        this.bytes = bytes;
    }

    /** The number of bytes of memory, which is the length of the story file. */
    public int length() {
        return bytes.length;
    }

    /** The byte at {@code address}, from 0 to 255. */
    public int readByte(int address) {
        return bytes[address] & 0xFF;
    }

    /** Stores the low 8 bits of {@code value} at {@code address}. */
    public void writeByte(int address, int value) {
        bytes[address] = (byte) value;
    }

    /** [zm 2.1] The word at {@code address}, most significant byte first. */
    public int readWord(int address) {
        return ((bytes[address] & 0xFF) << 8) | (bytes[address + 1] & 0xFF);
    }

    /** [zm 2.1] Stores the low 16 bits of {@code value} at {@code address}, most significant byte first. */
    public void writeWord(int address, int value) {
        bytes[address] = (byte) (value >>> 8);
        bytes[address + 1] = (byte) value;
    }

    /** A copy of {@code length} bytes starting at {@code address}. */
    public byte[] copyOf(int address, int length) {
        Objects.checkFromIndexSize(address, length, bytes.length);
        return Arrays.copyOfRange(bytes, address, address + length);
    }
}
