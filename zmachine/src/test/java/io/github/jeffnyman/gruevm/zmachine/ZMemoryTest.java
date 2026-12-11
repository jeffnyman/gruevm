package io.github.jeffnyman.gruevm.zmachine;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ZMemoryTest {
    @Test
    void refusesFewerBytesThanAHeader() {
        var e = assertThrows(StoryFormatException.class, () -> new ZMemory(new byte[63]));
        assertEquals("A story file must be at least 64 bytes long, but this one is 63.", e.getMessage());
    }

    @Test
    void readsBytesUnsigned() {
        var memory = new ZMemory(new byte[64]);
        memory.writeByte(10, 0xFF);
        assertEquals(255, memory.readByte(10));
    }

    @Test
    void wordsAreMostSignificantByteFirst() {
        var memory = new ZMemory(new byte[64]);
        memory.writeWord(4, 0xABCD);
        assertEquals(0xAB, memory.readByte(4));
        assertEquals(0xCD, memory.readByte(5));
        assertEquals(0xABCD, memory.readWord(4));
    }

    @Test
    void writesKeepOnlyTheLowBits() {
        var memory = new ZMemory(new byte[64]);
        memory.writeByte(0, 0x1FF);
        memory.writeWord(2, 0x12345);
        assertEquals(0xFF, memory.readByte(0));
        assertEquals(0x2345, memory.readWord(2));
    }

    @Test
    void usesTheArrayInPlace() {
        byte[] bytes = new byte[64];
        var memory = new ZMemory(bytes);
        memory.writeByte(7, 42);
        assertEquals(42, bytes[7]);
    }

    @Test
    void copiesARange() {
        var memory = new ZMemory(new byte[64]);
        memory.writeWord(8, 0x0102);
        assertArrayEquals(new byte[] {0, 1, 2, 0}, memory.copyOf(7, 4));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.copyOf(60, 5));
    }
}
