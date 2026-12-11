package io.github.jeffnyman.gruevm.zmachine.objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ObjectTableTest {
    private static final int TABLE = 0x100;

    private static ObjectTable table(StoryBuilder builder) {
        var memory = new ZMemory(builder.build());
        var header = new StoryHeader(memory);
        return new ObjectTable(memory, header, new ZTextDecoder(memory, header));
    }

    /** A story with its object table at {@link #TABLE} and room for property tables above it. */
    private static StoryBuilder story(int version) {
        return StoryBuilder.version(version, 8192).memoryMap(0x1800, 0x1800).word(0x0A, TABLE);
    }

    @Nested
    class Versions1To3 {
        // 31 default words, then 9-byte entries.
        private static final int FIRST = TABLE + 62;

        private static int entry(int object) {
            return FIRST + ((object - 1) * 9);
        }

        // Three objects with property tables at 0x400, 0x420, and 0x440.
        private StoryBuilder threeObjects() {
            var builder = story(3);
            for (int object = 1; object <= 3; object++) {
                builder.word(entry(object) + 7, 0x400 + ((object - 1) * 0x20));
            }
            return builder;
        }

        @Test
        void hasTheEarlyLayout() {
            var table = table(threeObjects());
            assertEquals(255, table.maxObjects());
            assertEquals(32, table.attributeCount());
            assertEquals(31, table.maxPropertyNumber());
            assertEquals(FIRST, table.firstObjectAddress());
            assertEquals(entry(2), table.objectAddress(2));
        }

        @Test
        void deducesTheCountFromTheFirstPropertyTable() {
            // The entries end where the lowest property table begins, which
            // here is object 1's, placed where a fourth entry would start.
            var builder = threeObjects();
            for (int object = 1; object <= 3; object++) {
                builder.word(entry(object) + 7, entry(4) + ((object - 1) * 0x10));
            }
            assertEquals(3, table(builder).count());
        }

        @Test
        void readsPropertyDefaults() {
            var table = table(threeObjects().word(TABLE, 0x1111).word(TABLE + 60, 0x3131));
            assertEquals(0x1111, table.propertyDefault(1));
            assertEquals(0x3131, table.propertyDefault(31));
            assertThrows(IllegalArgumentException.class, () -> table.propertyDefault(0));
            assertThrows(IllegalArgumentException.class, () -> table.propertyDefault(32));
        }

        @Test
        void storesAttributesTopmostBitFirst() {
            var table = table(threeObjects().set(entry(1), 0x80).set(entry(1) + 3, 0x01));
            assertTrue(table.hasAttribute(1, 0));
            assertFalse(table.hasAttribute(1, 1));
            assertTrue(table.hasAttribute(1, 31));
            assertFalse(table.hasAttribute(1, 30));
        }

        @Test
        void setsAndClearsAttributes() {
            var table = table(threeObjects());
            table.setAttribute(2, 10);
            assertTrue(table.hasAttribute(2, 10));
            assertFalse(table.hasAttribute(2, 11));
            table.clearAttribute(2, 10);
            assertFalse(table.hasAttribute(2, 10));
        }

        @Test
        void refusesAnAttributeOutOfRange() {
            var table = table(threeObjects());
            assertThrows(IllegalArgumentException.class, () -> table.hasAttribute(1, 32));
            assertThrows(IllegalArgumentException.class, () -> table.setAttribute(1, -1));
        }

        @Test
        void readsAndWritesTreeLinksAsBytes() {
            var table = table(threeObjects().set(entry(2) + 4, 1).set(entry(2) + 5, 3).set(entry(1) + 6, 2));
            assertEquals(1, table.parent(2));
            assertEquals(3, table.sibling(2));
            assertEquals(2, table.child(1));

            table.setChild(3, 1);
            assertEquals(1, table.child(3));
            assertThrows(IllegalArgumentException.class, () -> table.setParent(1, 256));
        }

        @Test
        void refusesObjectZero() {
            var table = table(threeObjects());
            assertThrows(IllegalArgumentException.class, () -> table.parent(0));
        }

        @Test
        void decodesTheShortName() {
            // Length 2 words, "lamp" then the properties end.
            var table = table(threeObjects().set(0x400, 2).zText(0x401, 17, 6, 18, 21));
            assertEquals("lamp", table.shortName(1));
            assertEquals(0x405, table.firstPropertyAddress(1));
        }

        @Test
        void givesAnEmptyNameForALengthOfZero() {
            assertEquals("", table(threeObjects()).shortName(2));
        }

        @Test
        void readsPropertiesFromTheirSizeBytes() {
            // [zm 12.4.1] 32 * (length - 1) + number: property 18 of 2 bytes
            // is 0x32, property 5 of 1 byte is 0x05, property 3 of 8 is 0xE3.
            var table = table(threeObjects()
                    .set(0x401, 0x32).set(0x404, 0x05).set(0x406, 0xE3).set(0x40F, 0));
            assertEquals(List.of(
                    new PropertyBlock(18, 0x402, 2),
                    new PropertyBlock(5, 0x405, 1),
                    new PropertyBlock(3, 0x407, 8)), table.properties(1));
            assertEquals(2, table.propertyLength(0x402));
            assertEquals(1, table.propertyLength(0x405));
            assertEquals(8, table.propertyLength(0x407));
        }

        @Test
        void findsAProperty() {
            var table = table(threeObjects().set(0x401, 0x32).set(0x404, 0x05).set(0x406, 0));
            assertEquals(Optional.of(new PropertyBlock(5, 0x405, 1)), table.findProperty(1, 5));
            assertEquals(Optional.empty(), table.findProperty(1, 7));
            assertEquals(Optional.empty(), table.findProperty(1, 1));
        }

        @Test
        void stopsLookingOnceTheNumbersDropBelowTheOneWanted() {
            // Property 5 is followed by an illegal size byte. Reading the whole
            // list fails there, but looking for 7 stops at 5 and never reaches it.
            var table = table(threeObjects().set(0x401, 0x05).set(0x403, 0x20));
            assertEquals(Optional.empty(), table.findProperty(1, 7));
            var e = assertThrows(StoryFormatException.class, () -> table.properties(1));
            assertEquals("The property size byte $20 at 0403 is a multiple of 32, which is not allowed.",
                    e.getMessage());
        }

        @Test
        void findsTheFirstOfARepeatedProperty() {
            var table = table(threeObjects().set(0x401, 0x05).set(0x403, 0x05).set(0x405, 0));
            assertEquals(0x402, table.findProperty(1, 5).orElseThrow().dataAddress());
        }
    }

    @Nested
    class FromVersion4 {
        // 63 default words, then 14-byte entries.
        private static final int FIRST = TABLE + 126;

        private static int entry(int object) {
            return FIRST + ((object - 1) * 14);
        }

        private StoryBuilder twoObjects() {
            return story(5).word(entry(1) + 12, 0x400).word(entry(2) + 12, 0x440);
        }

        @Test
        void hasTheLaterLayout() {
            var table = table(twoObjects());
            assertEquals(65535, table.maxObjects());
            assertEquals(48, table.attributeCount());
            assertEquals(63, table.maxPropertyNumber());
            assertEquals(FIRST, table.firstObjectAddress());
        }

        @Test
        void hasFortyEightAttributes() {
            var table = table(twoObjects().set(entry(1) + 5, 0x01));
            assertTrue(table.hasAttribute(1, 47));
            assertThrows(IllegalArgumentException.class, () -> table.hasAttribute(1, 48));
        }

        @Test
        void readsAndWritesTreeLinksAsWords() {
            var table = table(twoObjects().word(entry(1) + 6, 300).word(entry(1) + 8, 301).word(entry(1) + 10, 302));
            assertEquals(300, table.parent(1));
            assertEquals(301, table.sibling(1));
            assertEquals(302, table.child(1));
        }

        @Test
        void wrapsObjectAddressesAt16Bits() {
            var table = table(twoObjects());
            assertEquals((FIRST + (4699 * 14)) & 0xFFFF, table.objectAddress(4700));
        }

        @Test
        void readsOneAndTwoByteSizes() {
            // Property 20 with bit 6 clear is 1 byte; property 19 with bit 6
            // set is 2; property 9 with two size bytes is 5; property 4 with a
            // second size byte of length 0 is 64. Bit 6 of the second size
            // byte is ignored.
            var table = table(twoObjects()
                    .set(0x401, 0x14)
                    .set(0x403, 0x53)
                    .set(0x406, 0x89).set(0x407, 0xC5)
                    .set(0x40D, 0x84).set(0x40E, 0x80)
                    .set(0x44F, 0));
            assertEquals(List.of(
                    new PropertyBlock(20, 0x402, 1),
                    new PropertyBlock(19, 0x404, 2),
                    new PropertyBlock(9, 0x408, 5),
                    new PropertyBlock(4, 0x40F, 64)), table.properties(1));
            assertEquals(1, table.propertyLength(0x402));
            assertEquals(2, table.propertyLength(0x404));
            assertEquals(5, table.propertyLength(0x408));
            assertEquals(64, table.propertyLength(0x40F));
        }
    }

    @Nested
    class Tree {
        private static final int FIRST = TABLE + 62;

        private static int entry(int object) {
            return FIRST + ((object - 1) * 9);
        }

        // Object 1 holds 2, 3, and 4 in that order; 2 holds 5; 6 is loose.
        private ObjectTable tree() {
            var builder = story(3);
            for (int object = 1; object <= 6; object++) {
                builder.word(entry(object) + 7, 0x400);
            }
            builder.set(entry(1) + 6, 2);
            builder.set(entry(2) + 4, 1).set(entry(2) + 5, 3).set(entry(2) + 6, 5);
            builder.set(entry(3) + 4, 1).set(entry(3) + 5, 4);
            builder.set(entry(4) + 4, 1);
            builder.set(entry(5) + 4, 2);
            return table(builder);
        }

        private static void assertLinks(ObjectTable table, int object, int parent, int sibling, int child) {
            assertEquals(parent, table.parent(object), "parent of " + object);
            assertEquals(sibling, table.sibling(object), "sibling of " + object);
            assertEquals(child, table.child(object), "child of " + object);
        }

        @Test
        void removesAFirstChild() {
            var table = tree();
            table.remove(2);
            assertLinks(table, 1, 0, 0, 3);
            assertLinks(table, 2, 0, 0, 5);
            assertLinks(table, 5, 2, 0, 0);
        }

        @Test
        void removesAMiddleChild() {
            var table = tree();
            table.remove(3);
            assertLinks(table, 2, 1, 4, 5);
            assertLinks(table, 3, 0, 0, 0);
        }

        @Test
        void removesALastChild() {
            var table = tree();
            table.remove(4);
            assertLinks(table, 3, 1, 0, 0);
            assertLinks(table, 4, 0, 0, 0);
        }

        @Test
        void removingAnObjectWithNoParentDoesNothing() {
            var table = tree();
            table.remove(6);
            assertLinks(table, 6, 0, 0, 0);
        }

        @Test
        void insertsAsTheFirstChildTakingItsChildrenAlong() {
            var table = tree();
            table.insert(2, 6);
            assertLinks(table, 6, 0, 0, 2);
            assertLinks(table, 2, 6, 0, 5);
            assertLinks(table, 1, 0, 0, 3);
        }

        @Test
        void insertsALooseObjectAheadOfExistingChildren() {
            var table = tree();
            table.insert(6, 1);
            assertLinks(table, 1, 0, 0, 6);
            assertLinks(table, 6, 1, 2, 0);
        }

        @Test
        void reinsertingIntoTheSameParentMovesToTheFront() {
            var table = tree();
            table.insert(4, 1);
            assertLinks(table, 1, 0, 0, 4);
            assertLinks(table, 4, 1, 2, 0);
            assertLinks(table, 3, 1, 0, 0);
        }

        @Test
        void refusesToInsertIntoNothing() {
            var table = tree();
            assertThrows(IllegalArgumentException.class, () -> table.insert(2, 0));
        }
    }

    @Test
    void refusesAPropertyTableAddressWiderThan16Bits() {
        var table = table(story(3).word(TABLE + 62 + 7, 0x400));
        table.setPropertyTableAddress(1, 0x500);
        assertEquals(0x500, table.propertyTableAddress(1));
        assertThrows(IllegalArgumentException.class, () -> table.setPropertyTableAddress(1, 0x10000));
    }
}
