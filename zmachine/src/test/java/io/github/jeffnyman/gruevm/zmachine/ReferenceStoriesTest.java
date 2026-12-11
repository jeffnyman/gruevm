package io.github.jeffnyman.gruevm.zmachine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Reads real story files from the entharion reference repository, skipping any
 * that aren't there. The expected values are what Rezrov reports for the same
 * files.
 */
class ReferenceStoriesTest {
    private static Path entharion() {
        String location = System.getProperty("gruevm.entharion");
        return location == null ? Path.of("..", "..", "entharion") : Path.of(location);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            zcode-infocom/zork1-r2-sAS000C.z1     | 1 |   2 | AS000C | 2C29 | 5DEC |      0 | -1
            zcode-infocom/zork1-r15-sUG3AU5.z2    | 2 |  15 | UG3AU5 | 2CDC | 476C |      0 | -1
            zcode-infocom/zork1-r88-s840726.z3    | 3 |  88 | 840726 | 2E53 | 4E37 |  84876 | A129
            zcode-infocom/amfv-r77-s850814.z4     | 4 |  77 | 850814 | 7BCB | CAF3 | 262016 | 5031
            zcode-infocom/beyondzork-r57-s871221.z5 | 5 | 57 | 871221 | 7D7C | D327 | 261388 | C5AD
            zcode-infocom/zork0-r393-s890714.z6   | 6 | 393 | 890714 | 74C0 | CA92 | 299968 | 791C
            zcode-inform/custard-r1-s000314.z7    | 7 |   1 | 000314 | 5D36 | 7220 | 290104 | 8B26
            zcode-inform/anchorhead-r5-s990206.z8 | 8 |   5 | 990206 | A00D | FE18 | 519912 | 6B48
            """)
    void readsTheHeader(String file, int version, int release, String serial, String staticBase,
            String highBase, int fileLength, String checksum) throws IOException {
        Path path = entharion().resolve(file);
        assumeTrue(Files.isRegularFile(path), () -> "not present: " + path);

        var story = Story.load(path);
        var header = story.header();

        assertEquals(version, header.version());
        assertEquals(release, header.release());
        assertEquals(serial, header.serialCode());
        assertEquals(Integer.parseInt(staticBase, 16), header.staticMemoryBase());
        assertEquals(Integer.parseInt(highBase, 16), header.highMemoryBase());
        assertEquals(fileLength, header.fileLength());
        if (fileLength != 0) {
            assertEquals(Integer.parseInt(checksum, 16), header.checksum());
            assertEquals(header.checksum(), header.computeChecksum());
        }
        assertEquals(fileLength != 0, story.verify());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            zcode-inform/dejavu-r1-s930921.z3 | 22500
            """)
    void reportsADeclaredLengthWithAZeroChecksumAsUnverified(String file, int fileLength) throws IOException {
        Path path = entharion().resolve(file);
        assumeTrue(Files.isRegularFile(path), () -> "not present: " + path);

        var story = Story.load(path);

        assertEquals(fileLength, story.header().fileLength());
        assertEquals(0, story.header().checksum());
        assertEquals(false, story.verify());
    }
}
