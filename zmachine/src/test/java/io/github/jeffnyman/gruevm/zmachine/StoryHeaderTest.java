package io.github.jeffnyman.gruevm.zmachine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class StoryHeaderTest {
    private static StoryHeader header(StoryBuilder builder) {
        return new StoryHeader(new ZMemory(builder.build()));
    }

    private static String rejection(StoryBuilder builder) {
        return assertThrows(StoryFormatException.class, () -> header(builder)).getMessage();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
    void acceptsEveryVersion(int version) {
        assertEquals(version, header(StoryBuilder.version(version)).version());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 9, 255})
    void refusesAnUnknownVersion(int version) {
        assertEquals("Byte $00 holds the version number, which must be 1 to 8, but it is " + version + ".",
                rejection(StoryBuilder.version(3).set(0, version)));
    }

    @Test
    void refusesDynamicMemorySmallerThanTheHeader() {
        assertEquals("The static memory base at $0E is 003F, but dynamic memory must hold at least the 64 byte header.",
                rejection(StoryBuilder.version(3).memoryMap(0x3F, 0x100)));
    }

    @Test
    void refusesStaticMemoryBeyondTheFile() {
        assertEquals("The static memory base at $0E is 0401, past the end of a 1024 byte file.",
                rejection(StoryBuilder.version(3).memoryMap(0x401, 0x401)));
    }

    @Test
    void refusesHighMemoryOverlappingDynamicMemory() {
        assertEquals("The high memory base at $04 is 00FF, which overlaps dynamic memory below the static base at 0100.",
                rejection(StoryBuilder.version(3).memoryMap(0x100, 0xFF)));
    }

    @Test
    void refusesATruncatedFile() {
        assertEquals("The header declares a file length of 1026 bytes, but only 1024 were provided.",
                rejection(StoryBuilder.version(3).withoutLength().word(0x1A, 513)));
    }

    @Test
    void acceptsAFileLongerThanItsDeclaredLength() {
        var header = header(StoryBuilder.version(3).withoutLength().word(0x1A, 500));
        assertEquals(1000, header.fileLength());
    }

    @ParameterizedTest
    @CsvSource({"1, 2", "2, 2", "3, 2", "4, 4", "5, 4", "6, 8", "7, 8", "8, 8"})
    void scalesTheFileLengthByVersion(int version, int scale) {
        var header = header(StoryBuilder.version(version).withoutLength().word(0x1A, 100));
        assertEquals(100 * scale, header.fileLength());
    }

    @Test
    void readsTheIdentifyingFields() {
        var header = header(StoryBuilder.version(3).release(88).serial("840726"));
        assertEquals(88, header.release());
        assertEquals("840726", header.serialCode());
    }

    @Test
    void readsNonAsciiSerialBytesAsQuestionMarks() {
        var header = header(StoryBuilder.version(3).serial("ABCDEF").set(0x14, 0xC9));
        assertEquals("AB?DEF", header.serialCode());
    }

    @Test
    void verifiesTheChecksum() {
        var header = header(StoryBuilder.version(3).set(0x200, 0x7F).set(0x3FF, 0x80));
        assertTrue(header.hasFileLength());
        assertEquals(0xFF, header.computeChecksum());
        assertEquals(0xFF, header.checksum());
        assertTrue(header.verifyChecksum());
    }

    @Test
    void detectsAChecksumThatDoesNotMatch() {
        var header = header(StoryBuilder.version(3).set(0x200, 1).checksum(0));
        assertFalse(header.verifyChecksum());
    }

    @Test
    void sumsOnlyUpToTheDeclaredLength() {
        // Many Infocom files have non-zero padding past the declared length.
        var bytes = StoryBuilder.version(3, 1024).withoutLength().set(0x1FD, 5).set(0x1FE, 9).build();
        bytes[0x1A] = 0;
        bytes[0x1B] = (byte) 0xFF; // 510 bytes: 0x1FD is the last byte counted, 0x1FE is padding
        bytes[0x1D] = 5;
        var header = new StoryHeader(new ZMemory(bytes));
        assertEquals(5, header.computeChecksum());
        assertTrue(header.verifyChecksum());
    }

    @Test
    void sumsModulo10000() {
        var builder = StoryBuilder.version(3);
        for (int address = 0x40; address < 0x400; address++) {
            builder.set(address, 0xFF);
        }
        var header = header(builder);
        assertEquals((0x3C0 * 0xFF) & 0xFFFF, header.computeChecksum());
        assertTrue(header.verifyChecksum());
    }

    @Test
    void cannotSumAFileWithNoLength() {
        var header = header(StoryBuilder.version(3).withoutLength());
        assertFalse(header.hasFileLength());
        assertThrows(IllegalStateException.class, header::computeChecksum);
    }

    @Test
    void sumsDynamicMemoryAsLoadedWhenGivenTheOriginal() {
        var memory = new ZMemory(StoryBuilder.version(3).set(0x80, 3).build());
        var header = new StoryHeader(memory);
        byte[] original = memory.copyOf(0, header.staticMemoryBase());

        memory.writeByte(0x80, 200);

        assertFalse(header.verifyChecksum());
        assertTrue(header.verifyChecksum(original));
    }

    @Test
    void readsMissingExtensionWordsAsZeroAndIgnoresWritesToThem() {
        var header = header(StoryBuilder.version(5));
        assertEquals(0, header.headerExtensionTableAddress());
        assertEquals(0, header.readExtensionWord(3));
        header.writeExtensionWord(3, 0x1234);
        assertEquals(0, header.readExtensionWord(3));
    }

    @Test
    void readsAndWritesExtensionWordsWithinTheTable() {
        var memory = new ZMemory(StoryBuilder.version(5)
                .word(0x36, 0x80)
                .word(0x80, 3)
                .word(0x86, 0x0300)
                .build());
        var header = new StoryHeader(memory);

        assertEquals(3, header.readExtensionWord(0));
        assertEquals(0x0300, header.unicodeTranslationTableAddress());
        assertEquals(0, header.flags3(), "word 4 is beyond a three-word table");

        header.writeExtensionWord(1, 17);
        assertEquals(17, header.mouseX());

        header.writeExtensionWord(4, 0xFFFF);
        assertEquals(0, header.flags3());
        assertEquals(0, memory.readWord(0x88), "nothing was written past the table");
    }

    @Test
    void fontBytesSwapInVersion6() {
        var v5 = header(StoryBuilder.version(5).set(0x26, 1).set(0x27, 2));
        assertEquals(1, v5.fontWidthUnits());
        assertEquals(2, v5.fontHeightUnits());

        var v6 = header(StoryBuilder.version(6).set(0x26, 1).set(0x27, 2));
        assertEquals(2, v6.fontWidthUnits());
        assertEquals(1, v6.fontHeightUnits());
    }

    @ParameterizedTest
    @CsvSource({"1, 2", "2, 2", "3, 2", "4, 4", "5, 4", "8, 8"})
    void unpacksAddressesByVersion(int version, int scale) {
        var header = header(StoryBuilder.version(version).word(0x28, 0x10).word(0x2A, 0x20));
        assertEquals(0x1A2B * scale, header.unpackRoutineAddress(0x1A2B));
        assertEquals(0x1A2B * scale, header.unpackStringAddress(0x1A2B));
    }

    @Test
    void unpacksTheStandardsVersion5Example() {
        // [zm 1.2.3] Version 5, packed $1a2b is byte address $68ac.
        assertEquals(0x68AC, header(StoryBuilder.version(5)).unpackRoutineAddress(0x1A2B));
    }

    @ParameterizedTest
    @ValueSource(ints = {6, 7})
    void unpacksRoutinesAndStringsWithTheirOwnOffsetsInVersions6And7(int version) {
        var header = header(StoryBuilder.version(version).word(0x28, 0x10).word(0x2A, 0x20));
        assertEquals((0x100 * 4) + (0x10 * 8), header.unpackRoutineAddress(0x100));
        assertEquals((0x100 * 4) + (0x20 * 8), header.unpackStringAddress(0x100));
    }

    @Test
    void writesTheInterpreterFields() {
        var header = header(StoryBuilder.version(5));
        header.setInterpreterNumber(6);
        header.setInterpreterVersion('A');
        header.setScreenHeightLines(255);
        header.setScreenWidthCharacters(80);
        header.setStandardRevision(1, 1);

        assertEquals(6, header.interpreterNumber());
        assertEquals('A', header.interpreterVersion());
        assertEquals(255, header.screenHeightLines());
        assertEquals(80, header.screenWidthCharacters());
        assertEquals(1, header.standardRevisionMajor());
        assertEquals(1, header.standardRevisionMinor());
    }
}
