package io.github.jeffnyman.gruevm.core.blorb;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A Blorb resource file: the pictures, sounds, data, and possibly the game
 * itself, packaged as one IFF file.
 *
 * <p>[blorb 0] The file is an IFF FORM of type IFRS whose first chunk is the
 * resource index, followed by the resource chunks and any optional chunks. This
 * reads the whole thing up front, since a resource file is a few megabytes at
 * most and the interpreter wants random access by resource number.
 */
public final class BlorbFile {
    private final List<BlorbResource> resources;
    private final Map<ResourceUsage, Map<Integer, BlorbResource>> byNumber = new HashMap<>();
    private final List<BlorbChunk> chunks;
    private GameIdentifier gameIdentifier;
    private int releaseNumber;
    private Integer frontispiece;
    private Map<Integer, Boolean> loopingSounds = Map.of();
    private String metadata;
    private String author;
    private String copyright;

    private BlorbFile(List<BlorbResource> resources, List<BlorbChunk> chunks) {
        this.resources = List.copyOf(resources);
        for (BlorbResource resource : resources) {
            byNumber.computeIfAbsent(resource.usage(), usage -> new HashMap<>())
                    .putIfAbsent(resource.number(), resource);
        }
        this.chunks = List.copyOf(chunks);

        for (BlorbChunk chunk : chunks) {
            ByteBuffer data = chunk.data();
            int length = data.remaining();
            switch (chunk.id()) {
                case "IFhd" -> {
                    // [blorb 6] For Z-code, the contents are those of the
                    // Quetzal IFhd chunk: release, serial, checksum, and a
                    // program counter that means nothing here.
                    if (gameIdentifier == null && length >= 10) {
                        gameIdentifier = new GameIdentifier(data.getShort(0) & 0xFFFF, ascii(data, 2, 6),
                                data.getShort(8) & 0xFFFF);
                    }
                }
                // [blorb 11.1]
                case "RelN" -> {
                    if (length >= 2) {
                        releaseNumber = data.getShort(0) & 0xFFFF;
                    }
                }
                // [blorb 8]
                case "Fspc" -> {
                    if (length >= 4) {
                        frontispiece = data.getInt(0);
                    }
                }
                case "Loop" -> {
                    // [blorb 11.4] Pairs of sound number and a flag: 1 to play
                    // once, 0 to repeat until stopped.
                    var loops = new HashMap<Integer, Boolean>();
                    for (int at = 0; at + 8 <= length; at += 8) {
                        loops.put(data.getInt(at), data.getInt(at + 4) == 0);
                    }
                    loopingSounds = Map.copyOf(loops);
                }
                // [blorb 10] XML, in UTF-8.
                case "IFmd" -> metadata = text(data, StandardCharsets.UTF_8);
                // [blorb 12]
                case "AUTH" -> author = text(data, StandardCharsets.US_ASCII);
                case "(c) " -> copyright = text(data, StandardCharsets.US_ASCII);
                default -> { }
            }
        }
    }

    /**
     * Reads a Blorb file from its bytes, which it keeps rather than copies.
     *
     * @throws BlorbFormatException if the bytes aren't an IFRS form, the index
     *     is missing or not first, or an index entry points where no chunk
     *     begins
     */
    public static BlorbFile read(byte[] file) throws BlorbFormatException {
        Objects.requireNonNull(file, "file");
        ByteBuffer bytes = ByteBuffer.wrap(file);

        // [blorb 15] FORM, a length, and IFRS.
        if (file.length < 12 || !ascii(bytes, 0, 4).equals("FORM") || !ascii(bytes, 8, 4).equals("IFRS")) {
            throw new BlorbFormatException("This is not a Blorb resource file.");
        }

        long end = Math.min(file.length, 8 + Integer.toUnsignedLong(bytes.getInt(4)));
        var chunks = new ArrayList<BlorbChunk>();
        int at = 12;
        while (at + 8 <= end) {
            String id = ascii(bytes, at, 4);
            long length = Integer.toUnsignedLong(bytes.getInt(at + 4));
            if (length > end - at - 8) {
                throw new BlorbFormatException("The " + id + " chunk runs past the end of the file.");
            }
            chunks.add(new BlorbChunk(id, at, bytes.slice(at + 8, (int) length)));

            // [blorb 15] An odd length is followed by a pad byte.
            at += 8 + (int) length + (int) (length & 1);
        }

        // [blorb 0] The first chunk must be the resource index.
        if (chunks.isEmpty() || !chunks.getFirst().id().equals("RIdx")) {
            throw new BlorbFormatException("A Blorb file must begin with a resource index.");
        }

        return new BlorbFile(readIndex(bytes, chunks), chunks.subList(1, chunks.size()));
    }

    /** [blorb 1] Every resource the index lists, in its order. */
    public List<BlorbResource> resources() {
        return resources;
    }

    /** Every chunk after the index, the resources included, in file order. */
    public List<BlorbChunk> chunks() {
        return chunks;
    }

    /** The resource of a usage and number, if there's one. */
    public Optional<BlorbResource> find(ResourceUsage usage, int number) {
        return Optional.ofNullable(byNumber.getOrDefault(usage, Map.of()).get(number));
    }

    /**
     * [blorb 5] The game itself, if the file carries one: resource 0 of usage
     * Exec, whose chunk type says which machine runs it.
     */
    public Optional<BlorbResource> executable() {
        return find(ResourceUsage.EXECUTABLE, 0);
    }

    /** [blorb 6] Which game the resources belong to, if the file says. */
    public Optional<GameIdentifier> gameIdentifier() {
        return Optional.ofNullable(gameIdentifier);
    }

    /** [blorb 11.1] The release number of the resource file, 0 if none is given. */
    public int releaseNumber() {
        return releaseNumber;
    }

    /** [blorb 8] The picture number of the cover art, if any. */
    public Optional<Integer> frontispiece() {
        return Optional.ofNullable(frontispiece);
    }

    /**
     * [blorb 11.4] For a Version 3 game, which sounds repeat until stopped: true
     * means forever, false means once, and an absent sound plays once.
     */
    public Map<Integer, Boolean> loopingSounds() {
        return loopingSounds;
    }

    /** [blorb 10] The metadata document, if any. */
    public Optional<String> metadata() {
        return Optional.ofNullable(metadata);
    }

    /** [blorb 12] The AUTH chunk's text, if any. */
    public Optional<String> author() {
        return Optional.ofNullable(author);
    }

    /** [blorb 12] The copyright chunk's text, if any. */
    public Optional<String> copyright() {
        return Optional.ofNullable(copyright);
    }

    // [blorb 1] A count, then twelve bytes per resource: usage, number, and the
    // offset of its chunk from the start of the file.
    private static List<BlorbResource> readIndex(ByteBuffer file, List<BlorbChunk> chunks)
            throws BlorbFormatException {
        ByteBuffer index = chunks.getFirst().data();
        if (index.remaining() < 4) {
            throw new BlorbFormatException("The resource index is too short.");
        }

        long count = Integer.toUnsignedLong(index.getInt(0));
        if (count > (index.remaining() - 4) / 12) {
            throw new BlorbFormatException("The resource index claims more entries than it holds.");
        }

        var byOffset = new HashMap<Integer, BlorbChunk>();
        for (BlorbChunk chunk : chunks) {
            byOffset.put(chunk.offset(), chunk);
        }

        var resources = new ArrayList<BlorbResource>((int) count);
        for (int i = 0; i < count; i++) {
            int entry = 4 + i * 12;
            String usage = ascii(index, entry, 4);
            int number = index.getInt(entry + 4);
            int start = index.getInt(entry + 8);

            BlorbChunk chunk = byOffset.get(start);
            if (chunk == null) {
                throw new BlorbFormatException("The index points %s resource %d at offset %d, where no chunk begins."
                        .formatted(usage.strip(), number, start));
            }

            // [blorb 16] An AIFF sound is itself an IFF form, and the whole
            // form, header included, is the sound file; every other kind of
            // resource is the chunk's contents alone.
            String type = chunk.id();
            ByteBuffer data = chunk.data();
            if (type.equals("FORM")) {
                type = data.remaining() >= 4 ? ascii(data, 0, 4) : "FORM";
                data = file.slice(chunk.offset(), data.remaining() + 8);
            }

            resources.add(new BlorbResource(ResourceUsage.of(usage), number, type, data));
        }
        return resources;
    }

    // The bytes as ASCII, with anything else as a question mark.
    private static String ascii(ByteBuffer data, int at, int length) {
        var text = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            int b = data.get(at + i) & 0xFF;
            text.append(b < 0x80 ? (char) b : '?');
        }
        return text.toString();
    }

    private static String text(ByteBuffer data, Charset charset) {
        byte[] bytes = new byte[data.remaining()];
        data.duplicate().get(bytes);
        return new String(bytes, charset);
    }
}
