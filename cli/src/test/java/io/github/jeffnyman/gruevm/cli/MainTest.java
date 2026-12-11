package io.github.jeffnyman.gruevm.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
    @TempDir
    Path dir;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        return Main.run(args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private String err() {
        return err.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private Path story(String name, byte[] bytes) throws IOException {
        Path file = dir.resolve(name);
        Files.write(file, bytes);
        return file;
    }

    @Test
    void describesAStory() throws IOException {
        Path file = story("test.z3", StoryBuilder.version(3).release(88).serial("840726")
                .memoryMap(0x0200, 0x0300).set(0x300, 0x42).build());

        assertEquals(0, run(file.toString()));
        assertEquals("""
                test.z3: ZMachine
                  version 3, release 88, serial 840726
                  dynamic memory to 0200, high memory from 0300, 1024 bytes on disk
                  declared length 1024, checksum 0042 matches
                """, out());
        assertEquals("", err());
    }

    @Test
    void saysWhenNoLengthIsRecorded() throws IOException {
        Path file = story("old.z3", StoryBuilder.version(3).withoutLength().build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().endsWith("  no length or checksum recorded\n"), out());
    }

    @Test
    void saysWhenTheChecksumDoesNotMatch() throws IOException {
        Path file = story("bad.z5", StoryBuilder.version(5).set(0x300, 1).checksum(0x1234).build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().endsWith("  declared length 1024, checksum 1234 does not match\n"), out());
    }

    @Test
    void namesTheCompilerForAnInformStory() throws IOException {
        Path file = story("inform.z5", StoryBuilder.version(5)
                .set(0x3C, '6').set(0x3D, '.').set(0x3E, '3').set(0x3F, '1').build());

        assertEquals(0, run(file.toString()));
        assertTrue(out().contains("\n  compiled by Inform 6.31\n"), out());
    }

    @Test
    void reportsAFileThatIsNotAStory() throws IOException {
        Path file = story("junk.z5", new byte[100]);

        assertEquals(1, run(file.toString()));
        assertEquals("gruevm: Byte $00 holds the version number, which must be 1 to 8, but it is 0.\n", err());
        assertEquals("", out());
    }

    @Test
    void reportsAFileThatCannotBeRead() {
        assertEquals(1, run(dir.resolve("missing.z3").toString()));
        assertTrue(err().startsWith("gruevm: cannot read "), err());
    }

    @Test
    void explainsItsUsage() {
        assertEquals(2, run());
        assertEquals("usage: gruevm <story-file>\n", err());
    }
}
