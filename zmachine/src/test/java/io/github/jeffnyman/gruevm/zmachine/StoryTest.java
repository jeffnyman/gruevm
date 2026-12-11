package io.github.jeffnyman.gruevm.zmachine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoryTest {
    @Test
    void loadsAStoryFromAFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("test.z3");
        Files.write(file, StoryBuilder.version(3).release(7).build());

        var story = Story.load(file);

        assertEquals(3, story.header().version());
        assertEquals(7, story.header().release());
        assertEquals(1024, story.memory().length());
    }

    @Test
    void refusesBytesThatAreNotAStory() {
        assertThrows(StoryFormatException.class, () -> Story.of(new byte[10]));
        assertThrows(StoryFormatException.class, () -> Story.of(new byte[1024]));
    }

    @Test
    void keepsDynamicMemoryAsLoaded() {
        var story = Story.of(StoryBuilder.version(3).set(0x80, 3).build());

        story.memory().writeByte(0x80, 99);

        assertEquals(3, story.originalDynamicMemory()[0x80]);
        assertEquals(0x100, story.originalDynamicMemory().length);
    }

    @Test
    void verifiesAgainstTheFileEvenAfterTheGameWritesToMemory() {
        var story = Story.of(StoryBuilder.version(3).set(0x80, 3).build());
        story.memory().writeByte(0x80, 99);
        assertTrue(story.verify());
    }

    @Test
    void failsToVerifyAFileWithNoLength() {
        assertFalse(Story.of(StoryBuilder.version(3).withoutLength().build()).verify());
    }

    @Test
    void failsToVerifyAFileWithTheWrongChecksum() {
        assertFalse(Story.of(StoryBuilder.version(3).set(0x200, 1).checksum(0).build()).verify());
    }
}
