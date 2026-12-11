package io.github.jeffnyman.gruevm.core.blorb;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Any chunk of a Blorb file, by id, offset, and contents.
 *
 * @param id the chunk's four-character id
 * @param offset where the chunk begins in the file
 * @param data its contents, read-only
 */
public record BlorbChunk(String id, int offset, ByteBuffer data) {
    /** A chunk, holding its contents read-only. */
    public BlorbChunk {
        Objects.requireNonNull(id, "id");
        data = Objects.requireNonNull(data, "data").asReadOnlyBuffer();
    }

    @Override
    public ByteBuffer data() {
        return data.duplicate();
    }
}
