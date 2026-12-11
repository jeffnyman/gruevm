package io.github.jeffnyman.gruevm.core.blorb;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BlorbFileTest {
    /** Builds a Blorb file: chunks after the index, and index entries that point at them. */
    private static final class Builder {
        private record Entry(String usage, int number, int chunk) {}

        private final List<byte[]> chunks = new ArrayList<>();
        private final List<Entry> entries = new ArrayList<>();

        Builder resource(String usage, int number, String id, byte[] data) {
            entries.add(new Entry(usage, number, chunks.size()));
            return chunk(id, data);
        }

        Builder chunk(String id, byte[] data) {
            chunks.add(chunk(id.getBytes(StandardCharsets.US_ASCII), data));
            return this;
        }

        byte[] build() {
            int indexLength = 8 + 4 + entries.size() * 12;
            int[] offsets = new int[chunks.size()];
            int at = 12 + indexLength;
            for (int i = 0; i < chunks.size(); i++) {
                offsets[i] = at;
                at += chunks.get(i).length;
            }

            var index = new ByteArrayOutputStream();
            writeInt(index, entries.size());
            for (Entry entry : entries) {
                index.writeBytes(entry.usage().getBytes(StandardCharsets.US_ASCII));
                writeInt(index, entry.number());
                writeInt(index, offsets[entry.chunk()]);
            }

            var body = new ByteArrayOutputStream();
            body.writeBytes("IFRS".getBytes(StandardCharsets.US_ASCII));
            body.writeBytes(chunk("RIdx".getBytes(StandardCharsets.US_ASCII), index.toByteArray()));
            chunks.forEach(body::writeBytes);
            return chunk("FORM".getBytes(StandardCharsets.US_ASCII), body.toByteArray());
        }

        private static byte[] chunk(byte[] id, byte[] data) {
            var chunk = new ByteArrayOutputStream();
            chunk.writeBytes(id);
            writeInt(chunk, data.length);
            chunk.writeBytes(data);
            if ((data.length & 1) != 0) {
                chunk.write(0);
            }
            return chunk.toByteArray();
        }
    }

    private static void writeInt(ByteArrayOutputStream output, int value) {
        output.write(value >>> 24);
        output.write(value >>> 16);
        output.write(value >>> 8);
        output.write(value);
    }

    private static byte[] ints(int... values) {
        var output = new ByteArrayOutputStream();
        for (int value : values) {
            writeInt(output, value);
        }
        return output.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    @Test
    void findsEachResourceByUsageAndNumber() throws BlorbFormatException {
        var blorb = BlorbFile.read(new Builder()
                .resource("Pict", 1, "PNG ", new byte[] {1, 2, 3})
                .resource("Snd ", 3, "OGGV", new byte[] {4, 5})
                .resource("Snd ", 4, "MOD ", new byte[] {6})
                .resource("Data", 1, "BINA", new byte[] {7})
                .resource("Exec", 0, "ZCOD", new byte[] {8, 9})
                .build());

        assertEquals(5, blorb.resources().size());
        assertArrayEquals(new byte[] {1, 2, 3}, blorb.find(ResourceUsage.PICTURE, 1).orElseThrow().bytes());
        assertEquals("OGGV", blorb.find(ResourceUsage.SOUND, 3).orElseThrow().chunkType());
        assertFalse(blorb.find(ResourceUsage.SOUND, 3).orElseThrow().isMusic());
        assertTrue(blorb.find(ResourceUsage.SOUND, 4).orElseThrow().isMusic());
        assertEquals(ResourceUsage.DATA, blorb.find(ResourceUsage.DATA, 1).orElseThrow().usage());
        assertEquals("ZCOD", blorb.executable().orElseThrow().chunkType());
        assertArrayEquals(new byte[] {8, 9}, blorb.executable().orElseThrow().bytes());
        assertEquals(Optional.empty(), blorb.find(ResourceUsage.PICTURE, 2));
    }

    @Test
    void keepsAnAiffSoundAsTheWholeForm() throws BlorbFormatException {
        byte[] aiff = ascii("AIFFCOMM");
        var blorb = BlorbFile.read(new Builder().resource("Snd ", 3, "FORM", aiff).build());

        var sound = blorb.find(ResourceUsage.SOUND, 3).orElseThrow();
        assertEquals("AIFF", sound.chunkType());
        assertArrayEquals(ascii("FORM\0\0\0\10AIFFCOMM"), sound.bytes());
    }

    @Test
    void readsTheOptionalChunks() throws BlorbFormatException {
        byte[] ifhd = {0, 88, '8', '4', '0', '7', '2', '6', (byte) 0xA1, 0x29, 0, 0, 0};
        var blorb = BlorbFile.read(new Builder()
                .chunk("IFhd", ifhd)
                .chunk("RelN", new byte[] {0, 3})
                .chunk("Fspc", ints(7))
                .chunk("Loop", ints(3, 1, 4, 0))
                .chunk("AUTH", ascii("Someone"))
                .chunk("(c) ", ascii("2026"))
                .chunk("IFmd", "<ifindex>é</ifindex>".getBytes(StandardCharsets.UTF_8))
                .chunk("XTRA", new byte[5])
                .build());

        assertEquals(Optional.of(new GameIdentifier(88, "840726", 0xA129)), blorb.gameIdentifier());
        assertEquals(3, blorb.releaseNumber());
        assertEquals(Optional.of(7), blorb.frontispiece());
        assertEquals(Map.of(3, false, 4, true), blorb.loopingSounds());
        assertEquals(Optional.of("Someone"), blorb.author());
        assertEquals(Optional.of("2026"), blorb.copyright());
        assertEquals(Optional.of("<ifindex>é</ifindex>"), blorb.metadata());
        assertEquals(List.of("IFhd", "RelN", "Fspc", "Loop", "AUTH", "(c) ", "IFmd", "XTRA"),
                blorb.chunks().stream().map(BlorbChunk::id).toList());
        assertEquals(5, blorb.chunks().getLast().data().remaining());
    }

    @Test
    void leavesOutWhatTheFileDoesNotSay() throws BlorbFormatException {
        var blorb = BlorbFile.read(new Builder().build());

        assertEquals(List.of(), blorb.resources());
        assertEquals(Optional.empty(), blorb.executable());
        assertEquals(Optional.empty(), blorb.gameIdentifier());
        assertEquals(0, blorb.releaseNumber());
        assertEquals(Map.of(), blorb.loopingSounds());
    }

    @Test
    void refusesWhatIsNotABlorbFile() {
        assertEquals("This is not a Blorb resource file.", assertThrows(BlorbFormatException.class,
                () -> BlorbFile.read(ascii("FORM\0\0\0\4IFZS"))).getMessage());

        byte[] noIndex = new Builder().build();
        noIndex[12 + 1] = 'X'; // RIdx becomes RXdx
        assertEquals("A Blorb file must begin with a resource index.", assertThrows(BlorbFormatException.class,
                () -> BlorbFile.read(noIndex)).getMessage());

        byte[] overlong = new Builder().resource("Pict", 1, "PNG ", new byte[4]).build();
        overlong[overlong.length - 5] = 9; // the PNG chunk claims nine bytes
        assertEquals("The PNG  chunk runs past the end of the file.", assertThrows(BlorbFormatException.class,
                () -> BlorbFile.read(overlong)).getMessage());

        byte[] astray = new Builder().resource("Pict", 1, "PNG ", new byte[4]).build();
        astray[12 + 8 + 4 + 8 + 3] += 2; // the entry's offset, two bytes on
        assertEquals("The index points Pict resource 1 at offset 38, where no chunk begins.", assertThrows(
                BlorbFormatException.class, () -> BlorbFile.read(astray)).getMessage());

        byte[] overcounted = new Builder().build();
        overcounted[12 + 8 + 3] = 1; // one entry, and no room for it
        assertEquals("The resource index claims more entries than it holds.", assertThrows(
                BlorbFormatException.class, () -> BlorbFile.read(overcounted)).getMessage());
    }
}
