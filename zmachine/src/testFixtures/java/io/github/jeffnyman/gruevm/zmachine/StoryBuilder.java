package io.github.jeffnyman.gruevm.zmachine;

import java.nio.charset.StandardCharsets;

/**
 * Builds story file bytes for tests: a header that passes validation, over
 * memory that is otherwise zero, with any field changed as a test needs.
 */
public final class StoryBuilder {
    private final byte[] bytes;
    private boolean recordLength = true;
    private Integer checksum;

    private StoryBuilder(int version, int size) {
        bytes = new byte[size];
        bytes[0x00] = (byte) version;
        word(0x02, 1);
        word(0x04, 0x0100);
        word(0x0E, 0x0100);
        serial("260101");
    }

    /** A story of the given version, 1024 bytes long. */
    public static StoryBuilder version(int version) {
        return new StoryBuilder(version, 1024);
    }

    /** A story of the given version and size in bytes, which the file length scale must divide. */
    public static StoryBuilder version(int version, int size) {
        return new StoryBuilder(version, size);
    }

    /** Sets the byte at {@code address}. */
    public StoryBuilder set(int address, int value) {
        bytes[address] = (byte) value;
        return this;
    }

    /** Sets the word at {@code address}, most significant byte first. */
    public StoryBuilder word(int address, int value) {
        bytes[address] = (byte) (value >>> 8);
        bytes[address + 1] = (byte) value;
        return this;
    }

    /**
     * Packs {@code zCharacters} three to a word at {@code address}, padding the
     * last word with 5s and setting the end bit on it, as [zm 3.2] and [zm
     * 3.7] describe.
     */
    public StoryBuilder zText(int address, int... zCharacters) {
        int words = Math.max(1, (zCharacters.length + 2) / 3);
        for (int w = 0; w < words; w++) {
            int word = 0;
            for (int i = 0; i < 3; i++) {
                int index = (w * 3) + i;
                word = (word << 5) | (index < zCharacters.length ? zCharacters[index] : 5);
            }
            if (w == words - 1) {
                word |= 0x8000;
            }
            word(address + (w * 2), word);
        }
        return this;
    }

    /** Sets the release number. */
    public StoryBuilder release(int release) {
        return word(0x02, release);
    }

    /** Sets the six-character serial code. */
    public StoryBuilder serial(String serial) {
        byte[] ascii = serial.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(ascii, 0, bytes, 0x12, 6);
        return this;
    }

    /** Sets the static and high memory bases. */
    public StoryBuilder memoryMap(int staticBase, int highBase) {
        return word(0x0E, staticBase).word(0x04, highBase);
    }

    /** Leaves the file length and checksum as 0, as some early Version 3 files do. */
    public StoryBuilder withoutLength() {
        recordLength = false;
        return this;
    }

    /** Records {@code checksum} in place of the correct one. */
    public StoryBuilder checksum(int checksum) {
        this.checksum = checksum;
        return this;
    }

    /** The finished bytes, with the file length and checksum filled in unless told otherwise. */
    public byte[] build() {
        byte[] result = bytes.clone();
        if (recordLength) {
            int scale = switch (result[0]) {
                case 1, 2, 3 -> 2;
                case 4, 5 -> 4;
                default -> 8;
            };
            result[0x1A] = (byte) ((result.length / scale) >>> 8);
            result[0x1B] = (byte) (result.length / scale);
            int sum = 0;
            for (int i = 0x40; i < result.length; i++) {
                sum += result[i] & 0xFF;
            }
            int recorded = checksum != null ? checksum : sum & 0xFFFF;
            result[0x1C] = (byte) (recorded >>> 8);
            result[0x1D] = (byte) recorded;
        }
        return result;
    }
}
