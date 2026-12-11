package io.github.jeffnyman.gruevm.core.story;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoryLoaderTest {
    @TempDir
    Path dir;

    private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

    private LoadedStory load(String name, String blorb) throws IOException {
        return StoryLoader.load(dir.resolve(name), blorb == null ? null : dir.resolve(blorb),
                new PrintStream(errors, true, StandardCharsets.UTF_8));
    }

    private String errors() {
        return errors.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    // A Version 5 story header and nothing else.
    private static byte[] zcode() {
        byte[] story = new byte[64];
        story[0] = 5;
        return story;
    }

    // A Blorb file holding one resource, as a chunk of id and data.
    private static byte[] blorb(String usage, String id, byte[] data) {
        var body = new ByteArrayOutputStream();
        body.writeBytes(ascii("IFRS"));
        chunk(body, "RIdx", ints(1, 0, 0, 12 + 8 + 16)); // usage, number 0, at the chunk after the index
        byte[] index = body.toByteArray();
        System.arraycopy(ascii(usage), 0, index, 4 + 8 + 4, 4);
        body.reset();
        body.writeBytes(index);
        chunk(body, id, data);
        var file = new ByteArrayOutputStream();
        chunk(file, "FORM", body.toByteArray());
        return file.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] ints(int... values) {
        var output = new ByteArrayOutputStream();
        for (int value : values) {
            output.write(value >>> 24);
            output.write(value >>> 16);
            output.write(value >>> 8);
            output.write(value);
        }
        return output.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream output, String id, byte[] data) {
        output.writeBytes(ascii(id));
        output.writeBytes(ints(data.length));
        output.writeBytes(data);
        if ((data.length & 1) != 0) {
            output.write(0);
        }
    }

    @Test
    void tellsTheFormatsApartByTheirFirstBytes() {
        assertEquals(StoryFormat.Z_MACHINE, StoryFormat.detect(zcode()));
        assertEquals(StoryFormat.GLULX, StoryFormat.detect(ascii("Glul\0\3\1\3")));
        assertEquals(StoryFormat.BLORB, StoryFormat.detect(ascii("FORM\0\0\0\4IFRS")));
        assertEquals(StoryFormat.AA_MACHINE, StoryFormat.detect(ascii("FORM\0\0\0\4AAVM")));
        assertEquals(StoryFormat.UNKNOWN, StoryFormat.detect(new byte[100]));
        assertEquals("ZMachine", StoryFormat.Z_MACHINE.toString());
    }

    @Test
    void loadsAStoryAlone() throws IOException {
        Files.write(dir.resolve("game.z5"), zcode());

        var story = load("game.z5", null);

        assertArrayEquals(zcode(), story.bytes());
        assertEquals(StoryFormat.Z_MACHINE, story.format());
        assertTrue(story.resourceFile().isEmpty());
        assertEquals("", errors());
    }

    @Test
    void findsTheResourcesBesideTheStory() throws IOException {
        Files.write(dir.resolve("game.z5"), zcode());
        Files.write(dir.resolve("game.blb"), blorb("Snd ", "OGGV", new byte[2]));

        var story = load("game.z5", null);

        assertEquals(1, story.resourceFile().orElseThrow().resources().size());
    }

    @Test
    void takesTheResourcesNamedInstead() throws IOException {
        Files.write(dir.resolve("game.z5"), zcode());
        Files.write(dir.resolve("game.blb"), blorb("Snd ", "OGGV", new byte[2]));
        Files.write(dir.resolve("other.blorb"), blorb("Pict", "PNG ", new byte[2]));

        var story = load("game.z5", "other.blorb");

        assertEquals("PNG ", story.resourceFile().orElseThrow().resources().getFirst().chunkType());
    }

    @Test
    void carriesOnWithoutResourcesThatAreMissingOrBroken() throws IOException {
        Files.write(dir.resolve("game.z5"), zcode());
        Files.write(dir.resolve("broken.blb"), ascii("FORM\0\0\0\4IFRS"));

        assertTrue(load("game.z5", "none.blb").resourceFile().isEmpty());
        assertTrue(load("game.z5", "broken.blb").resourceFile().isEmpty());
        assertEquals("gruevm: no such file: " + dir.resolve("none.blb") + "\n"
                + "gruevm: broken.blb: A Blorb file must begin with a resource index.\n", errors());
    }

    @Test
    void unwrapsAGamePackagedInBlorb() throws IOException {
        Files.write(dir.resolve("game.zblorb"), blorb("Exec", "ZCOD", zcode()));

        var story = load("game.zblorb", null);

        assertEquals(StoryFormat.Z_MACHINE, story.format());
        assertArrayEquals(zcode(), story.bytes());
        assertTrue(story.resourceFile().isPresent());
    }

    @Test
    void saysWhyThereIsNoStory() throws IOException {
        Files.write(dir.resolve("pictures.blb"), blorb("Pict", "PNG ", new byte[2]));
        Files.write(dir.resolve("notes.txt"), ascii("Nothing to play here at all, just some notes about a game."));

        assertNull(load("none.z5", null));
        assertNull(load("pictures.blb", null));
        assertNull(load("notes.txt", null));
        assertEquals("gruevm: no such file: " + dir.resolve("none.z5") + "\n"
                + "gruevm: pictures.blb has no game in it\n"
                + "gruevm: notes.txt is not a story file GrueVM recognizes\n", errors());
    }
}
