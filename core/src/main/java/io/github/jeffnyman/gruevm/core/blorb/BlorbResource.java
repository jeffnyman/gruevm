package io.github.jeffnyman.gruevm.core.blorb;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * One resource: what it's for, its number, the chunk type that says its
 * format, and its bytes.
 *
 * @param usage [blorb 1] picture, sound, data, or executable
 * @param number [blorb 1] the number the game refers to it by; an executable
 *     is 0
 * @param chunkType the format: PNG or JPEG for pictures, AIFF, OGGV, MOD, or
 *     SONG for sounds, TEXT or BINA for data, ZCOD or GLUL for executables
 * @param data the resource's bytes, read-only: a complete file for an AIFF, the
 *     chunk's contents for everything else
 */
public record BlorbResource(ResourceUsage usage, int number, String chunkType, ByteBuffer data) {
    /** A resource, holding its bytes read-only. */
    public BlorbResource {
        Objects.requireNonNull(usage, "usage");
        Objects.requireNonNull(chunkType, "chunkType");
        data = Objects.requireNonNull(data, "data").asReadOnlyBuffer();
    }

    @Override
    public ByteBuffer data() {
        return data.duplicate();
    }

    /** The resource's bytes as a copy. */
    public byte[] bytes() {
        byte[] bytes = new byte[data.remaining()];
        data.duplicate().get(bytes);
        return bytes;
    }

    /**
     * [blorb 3] and [blorb 14.3] Whether this sound is music, which plays in its
     * own channel, rather than a sample: MOD and SONG are music, AIFF and OGGV
     * are samples.
     */
    public boolean isMusic() {
        return chunkType.equals("MOD ") || chunkType.equals("SONG");
    }
}
