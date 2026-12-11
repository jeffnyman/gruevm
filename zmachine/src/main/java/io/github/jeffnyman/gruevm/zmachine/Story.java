package io.github.jeffnyman.gruevm.zmachine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * A Z-Machine story loaded into memory, with its header checked.
 *
 * <p>The story keeps a copy of dynamic memory as it was loaded, which is what
 * [zm op:verify] the checksum and [zm op:restart] a restart need once the game
 * has started writing to memory.
 */
public final class Story {
    private final ZMemory memory;
    private final StoryHeader header;
    private final byte[] originalDynamicMemory;

    private Story(byte[] bytes) {
        memory = new ZMemory(bytes);
        header = new StoryHeader(memory);
        originalDynamicMemory = memory.copyOf(0, header.staticMemoryBase());
    }

    /**
     * The story in {@code bytes}, which become its live memory.
     *
     * @throws StoryFormatException if the bytes can't be a Z-Machine story
     */
    public static Story of(byte[] bytes) {
        return new Story(Objects.requireNonNull(bytes, "bytes"));
    }

    /**
     * The story in the file at {@code path}.
     *
     * @throws IOException if the file can't be read
     * @throws StoryFormatException if the file can't be a Z-Machine story
     */
    public static Story load(Path path) throws IOException {
        return new Story(Files.readAllBytes(path));
    }

    /** The story's live memory. */
    public ZMemory memory() {
        return memory;
    }

    /** The story's header. */
    public StoryHeader header() {
        return header;
    }

    /** A copy of dynamic memory as it was when the story was loaded. */
    public byte[] originalDynamicMemory() {
        return originalDynamicMemory.clone();
    }

    /** [zm op:verify] Whether the story file's bytes add up to the checksum in its header. */
    public boolean verify() {
        return header.hasFileLength() && header.verifyChecksum(originalDynamicMemory);
    }
}
