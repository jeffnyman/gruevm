package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.core.blorb.BlorbFile;
import io.github.jeffnyman.gruevm.core.blorb.BlorbFormatException;
import java.io.ByteArrayOutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Small Blorb files for tests. */
final class Blorbs {
    private Blorbs() {}

    /** A Blorb file with an empty index and one other chunk. */
    static BlorbFile withChunk(String id, byte[] data) {
        var body = new ByteArrayOutputStream();
        body.writeBytes("IFRS".getBytes(StandardCharsets.US_ASCII));
        chunk(body, "RIdx", new byte[4]);
        chunk(body, id, data);
        var file = new ByteArrayOutputStream();
        chunk(file, "FORM", body.toByteArray());
        try {
            return BlorbFile.read(file.toByteArray());
        } catch (BlorbFormatException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void chunk(ByteArrayOutputStream output, String id, byte[] data) {
        output.writeBytes(id.getBytes(StandardCharsets.US_ASCII));
        output.write(data.length >>> 24);
        output.write(data.length >>> 16);
        output.write(data.length >>> 8);
        output.write(data.length);
        output.writeBytes(data);
        if ((data.length & 1) != 0) {
            output.write(0);
        }
    }
}
