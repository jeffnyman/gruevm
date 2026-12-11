package io.github.jeffnyman.gruevm.zmachine;

import java.util.Objects;

/**
 * A view of the 64-byte header at the start of a story's memory.
 *
 * <p>[zm 11.1] The header records the version, the memory map, the addresses of
 * the tables the rest of the machine needs, and fields the interpreter fills in
 * to describe itself. This class reads those fields from memory as it stands,
 * rather than caching them, because some of them change during play.
 *
 * <p>Bytes and words are returned unsigned, as {@code int}s.
 */
public final class StoryHeader {
    private static final int VERSION = 0x00;
    private static final int FLAGS_1 = 0x01;
    private static final int RELEASE = 0x02;
    private static final int HIGH_MEMORY_BASE = 0x04;
    private static final int INITIAL_PROGRAM_COUNTER = 0x06;
    private static final int DICTIONARY = 0x08;
    private static final int OBJECT_TABLE = 0x0A;
    private static final int GLOBAL_VARIABLES = 0x0C;
    private static final int STATIC_MEMORY_BASE = 0x0E;
    private static final int FLAGS_2 = 0x10;
    private static final int SERIAL_CODE = 0x12;
    private static final int SERIAL_CODE_LENGTH = 6;
    private static final int ABBREVIATIONS_TABLE = 0x18;
    private static final int FILE_LENGTH = 0x1A;
    private static final int CHECKSUM = 0x1C;
    private static final int INTERPRETER_NUMBER = 0x1E;
    private static final int INTERPRETER_VERSION = 0x1F;
    private static final int SCREEN_HEIGHT_LINES = 0x20;
    private static final int SCREEN_WIDTH_CHARACTERS = 0x21;
    private static final int SCREEN_WIDTH_UNITS = 0x22;
    private static final int SCREEN_HEIGHT_UNITS = 0x24;
    private static final int FONT_BYTE_26 = 0x26;
    private static final int FONT_BYTE_27 = 0x27;
    private static final int ROUTINES_OFFSET = 0x28;
    private static final int STATIC_STRINGS_OFFSET = 0x2A;
    private static final int DEFAULT_BACKGROUND_COLOR = 0x2C;
    private static final int DEFAULT_FOREGROUND_COLOR = 0x2D;
    private static final int TERMINATING_CHARACTERS_TABLE = 0x2E;
    private static final int OUTPUT_STREAM_3_WIDTH = 0x30;
    private static final int STANDARD_REVISION_MAJOR = 0x32;
    private static final int STANDARD_REVISION_MINOR = 0x33;
    private static final int ALPHABET_TABLE = 0x34;
    private static final int HEADER_EXTENSION_TABLE = 0x36;
    private static final int USER_NAME = 0x38;
    private static final int USER_NAME_LENGTH = 8;
    private static final int INFORM_VERSION = 0x3C;
    private static final int INFORM_VERSION_LENGTH = 4;

    private final ZMemory memory;

    /**
     * A header view over {@code memory}, checking the handful of things that
     * must hold for the rest of the header to be trusted at all.
     *
     * @throws StoryFormatException if the version byte is outside 1 to 8, or
     *     the memory layout the header describes can't fit in the bytes there
     */
    public StoryHeader(ZMemory memory) {
        this.memory = Objects.requireNonNull(memory, "memory");

        // [zm 11.1] The version number is 1 to 8. Everything else in this class
        // switches on it, so an unknown version has to stop here.
        int version = memory.readByte(VERSION);
        if (version < 1 || version > 8) {
            throw new StoryFormatException(
                    "Byte $00 holds the version number, which must be 1 to 8, but it is " + version + ".");
        }

        // [zm 1.1] Dynamic memory runs from 0 up to the byte before the static
        // memory base, and must contain at least 64 bytes. Static memory must
        // end by the last byte of the file, so its base can't be past the end
        // of the file either.
        int staticBase = memory.readWord(STATIC_MEMORY_BASE);
        if (staticBase < ZMemory.HEADER_LENGTH) {
            throw new StoryFormatException(
                    "The static memory base at $0E is %04X, but dynamic memory must hold at least the %d byte header."
                            .formatted(staticBase, ZMemory.HEADER_LENGTH));
        }
        if (staticBase > memory.length()) {
            throw new StoryFormatException("The static memory base at $0E is %04X, past the end of a %d byte file."
                    .formatted(staticBase, memory.length()));
        }

        // [zm 1.1] High memory may overlap the top of static memory but not
        // dynamic memory, so it can't begin below the static base.
        int highBase = memory.readWord(HIGH_MEMORY_BASE);
        if (highBase < staticBase) {
            throw new StoryFormatException(
                    "The high memory base at $04 is %04X, which overlaps dynamic memory below the static base at %04X."
                            .formatted(highBase, staticBase));
        }

        // [zm op:verify] A file may be longer than the length its header
        // declares, but never shorter. A shorter file has been truncated.
        int fileLength = fileLength();
        if (fileLength > memory.length()) {
            throw new StoryFormatException("The header declares a file length of %d bytes, but only %d were provided."
                    .formatted(fileLength, memory.length()));
        }
    }

    /** [zm 11.1] The version number, 1 to 8. */
    public int version() {
        return memory.readByte(VERSION);
    }

    /** [zm 11.1.4] Flags 1, whose bits mean different things before and from Version 4. */
    public int flags1() {
        return memory.readByte(FLAGS_1);
    }

    /** Sets Flags 1, for the bits [zm 11.1.4] the interpreter sets. */
    public void setFlags1(int value) {
        memory.writeByte(FLAGS_1, value);
    }

    /** The release number. */
    public int release() {
        return memory.readWord(RELEASE);
    }

    /** [zm 1.1] The byte address where high memory begins. */
    public int highMemoryBase() {
        return memory.readWord(HIGH_MEMORY_BASE);
    }

    /**
     * The header word at $06: the byte address of the first instruction, or in
     * Version 6 the packed address of the main routine.
     */
    public int initialProgramCounter() {
        return memory.readWord(INITIAL_PROGRAM_COUNTER);
    }

    /** The byte address of the dictionary. */
    public int dictionaryAddress() {
        return memory.readWord(DICTIONARY);
    }

    /** The byte address of the object table. */
    public int objectTableAddress() {
        return memory.readWord(OBJECT_TABLE);
    }

    /** The byte address of the global variables table. */
    public int globalVariablesAddress() {
        return memory.readWord(GLOBAL_VARIABLES);
    }

    /** [zm 1.1] The byte address where static memory begins, one past the end of dynamic memory. */
    public int staticMemoryBase() {
        return memory.readWord(STATIC_MEMORY_BASE);
    }

    /** [zm 11.1.2] Flags 2, which both the game and the interpreter may change. */
    public int flags2() {
        return memory.readWord(FLAGS_2);
    }

    /** Sets Flags 2. */
    public void setFlags2(int value) {
        memory.writeWord(FLAGS_2, value);
    }

    /** The serial code: six ASCII characters, conventionally the compilation date as YYMMDD. */
    public String serialCode() {
        return ascii(SERIAL_CODE, SERIAL_CODE_LENGTH);
    }

    /** The byte address of the abbreviations table. */
    public int abbreviationsTableAddress() {
        return memory.readWord(ABBREVIATIONS_TABLE);
    }

    /**
     * The length of the story file in bytes, or 0 if the file doesn't record
     * it.
     *
     * <p>[zm 11.1.6] The header word holds the length divided by a constant so
     * that it fits in 16 bits: 2 for Versions 1 to 3, 4 for Versions 4 and 5,
     * and 8 for Version 6 and later. This multiplies it back out. [zm 11.1]
     * Some early Version 3 files carry neither a length nor a checksum, and
     * read as 0 here.
     */
    public int fileLength() {
        int scale = switch (version()) {
            case 1, 2, 3 -> 2;
            case 4, 5 -> 4;
            default -> 8;
        };
        return memory.readWord(FILE_LENGTH) * scale;
    }

    /**
     * Whether this file declares its own length, which is what makes a checksum
     * verifiable at all.
     *
     * <p>[zm 11.1] Some early Version 3 files record neither a length nor a
     * checksum, and with no length there's nothing to sum to. A length with a
     * zero checksum is a different case: at least one 1993 Inform file,
     * dejavu-r1-s930921.z3, declares a length but leaves the checksum as 0. That
     * file can be verified and simply fails, which is also what the verify
     * opcode would report for it.
     */
    public boolean hasFileLength() {
        return fileLength() != 0;
    }

    /** The checksum recorded in the header. Compare it with {@link #computeChecksum()}. */
    public int checksum() {
        return memory.readWord(CHECKSUM);
    }

    /**
     * Sums the file the way the verify opcode does, so the result can be
     * compared with {@link #checksum()}.
     *
     * <p>[zm op:verify] The checksum is the sum of every byte from $0040 up to
     * the length declared in the header, modulo $10000. The calculation must
     * stop at that declared length: files are often padded past it, and many
     * Infocom files have non-zero bytes in the padding, so summing the whole
     * file gives the wrong answer.
     *
     * @throws IllegalStateException if the file records no length
     */
    public int computeChecksum() {
        requireFileLength();
        int sum = 0;
        int end = fileLength();
        for (int address = ZMemory.HEADER_LENGTH; address < end; address++) {
            sum += memory.readByte(address);
        }
        return sum & 0xFFFF;
    }

    /**
     * Sums the file as the verify opcode must during play, when the game has
     * been writing to dynamic memory: those bytes are taken from
     * {@code originalDynamicMemory}, the copy made when the story was loaded,
     * and the rest from memory as it stands, since nothing above the static
     * memory base is ever written.
     *
     * <p>[zm op:verify] The checksum is of the story file, not of memory, and
     * Czech's verify test comes after four hundred tests that have stored into
     * globals and arrays. Summing live memory then reports a sound file as
     * corrupt.
     *
     * @throws IllegalStateException if the file records no length
     */
    public int computeChecksum(byte[] originalDynamicMemory) {
        requireFileLength();
        int sum = 0;
        int end = fileLength();
        int dynamicEnd = Math.min(originalDynamicMemory.length, end);
        for (int address = ZMemory.HEADER_LENGTH; address < dynamicEnd; address++) {
            sum += originalDynamicMemory[address] & 0xFF;
        }
        for (int address = Math.max(dynamicEnd, ZMemory.HEADER_LENGTH); address < end; address++) {
            sum += memory.readByte(address);
        }
        return sum & 0xFFFF;
    }

    /**
     * Whether the file's bytes add up to the checksum in its header.
     *
     * @throws IllegalStateException if the file records no length
     */
    public boolean verifyChecksum() {
        return computeChecksum() == checksum();
    }

    /**
     * Whether the file's bytes add up to the checksum in its header, as judged
     * during play from the original dynamic memory.
     *
     * @throws IllegalStateException if the file records no length
     */
    public boolean verifyChecksum(byte[] originalDynamicMemory) {
        return computeChecksum(originalDynamicMemory) == checksum();
    }

    /** [zm 11.1.3] The interpreter number. Version 4 and later. Set by the interpreter. */
    public int interpreterNumber() {
        return memory.readByte(INTERPRETER_NUMBER);
    }

    /** Sets the interpreter number. */
    public void setInterpreterNumber(int value) {
        memory.writeByte(INTERPRETER_NUMBER, value);
    }

    /** [zm 11.1.3.1] The interpreter version. Version 4 and later. Set by the interpreter. */
    public int interpreterVersion() {
        return memory.readByte(INTERPRETER_VERSION);
    }

    /** Sets the interpreter version. */
    public void setInterpreterVersion(int value) {
        memory.writeByte(INTERPRETER_VERSION, value);
    }

    /** Screen height in lines, 255 meaning infinite. Version 4 and later. Set by the interpreter. */
    public int screenHeightLines() {
        return memory.readByte(SCREEN_HEIGHT_LINES);
    }

    /** Sets the screen height in lines. */
    public void setScreenHeightLines(int value) {
        memory.writeByte(SCREEN_HEIGHT_LINES, value);
    }

    /** Screen width in characters. Version 4 and later. Set by the interpreter. */
    public int screenWidthCharacters() {
        return memory.readByte(SCREEN_WIDTH_CHARACTERS);
    }

    /** Sets the screen width in characters. */
    public void setScreenWidthCharacters(int value) {
        memory.writeByte(SCREEN_WIDTH_CHARACTERS, value);
    }

    /** Screen width in units. Version 5 and later. Set by the interpreter. */
    public int screenWidthUnits() {
        return memory.readWord(SCREEN_WIDTH_UNITS);
    }

    /** Sets the screen width in units. */
    public void setScreenWidthUnits(int value) {
        memory.writeWord(SCREEN_WIDTH_UNITS, value);
    }

    /** Screen height in units. Version 5 and later. Set by the interpreter. */
    public int screenHeightUnits() {
        return memory.readWord(SCREEN_HEIGHT_UNITS);
    }

    /** Sets the screen height in units. */
    public void setScreenHeightUnits(int value) {
        memory.writeWord(SCREEN_HEIGHT_UNITS, value);
    }

    /**
     * Font width in units, defined as the width of a '0'. Version 5 and later.
     * Set by the interpreter.
     *
     * <p>[zm 11.1] Bytes $26 and $27 swap meaning between Version 5 and Version
     * 6: in Version 5 the width is at $26 and the height at $27, and Version 6
     * has them the other way round. This and {@link #fontHeightUnits()} resolve
     * that, so callers never need to know which byte is which.
     */
    public int fontWidthUnits() {
        return memory.readByte(fontWidthByte());
    }

    /** Sets the font width in units. */
    public void setFontWidthUnits(int value) {
        memory.writeByte(fontWidthByte(), value);
    }

    /** Font height in units. Version 5 and later. Set by the interpreter. See {@link #fontWidthUnits()}. */
    public int fontHeightUnits() {
        return memory.readByte(fontHeightByte());
    }

    /** Sets the font height in units. */
    public void setFontHeightUnits(int value) {
        memory.writeByte(fontHeightByte(), value);
    }

    /**
     * The routines offset, already divided by 8 as stored. Versions 6 and 7.
     * [zm 1.2.3] This is R_O in the packed address formula; use
     * {@link #unpackRoutineAddress(int)} rather than applying it by hand.
     */
    public int routinesOffset() {
        return memory.readWord(ROUTINES_OFFSET);
    }

    /**
     * The static strings offset, already divided by 8 as stored. Versions 6 and
     * 7. [zm 1.2.3] This is S_O in the packed address formula; use
     * {@link #unpackStringAddress(int)} rather than applying it by hand.
     */
    public int staticStringsOffset() {
        return memory.readWord(STATIC_STRINGS_OFFSET);
    }

    /** The default background color. Version 5 and later. Set by the interpreter. */
    public int defaultBackgroundColor() {
        return memory.readByte(DEFAULT_BACKGROUND_COLOR);
    }

    /** Sets the default background color. */
    public void setDefaultBackgroundColor(int value) {
        memory.writeByte(DEFAULT_BACKGROUND_COLOR, value);
    }

    /** The default foreground color. Version 5 and later. Set by the interpreter. */
    public int defaultForegroundColor() {
        return memory.readByte(DEFAULT_FOREGROUND_COLOR);
    }

    /** Sets the default foreground color. */
    public void setDefaultForegroundColor(int value) {
        memory.writeByte(DEFAULT_FOREGROUND_COLOR, value);
    }

    /** The byte address of the terminating characters table, or 0. Version 5 and later. */
    public int terminatingCharactersTableAddress() {
        return memory.readWord(TERMINATING_CHARACTERS_TABLE);
    }

    /** Total width in pixels of text sent to output stream 3. Version 6. */
    public int outputStream3Width() {
        return memory.readWord(OUTPUT_STREAM_3_WIDTH);
    }

    /** Sets the width of text sent to output stream 3. */
    public void setOutputStream3Width(int value) {
        memory.writeWord(OUTPUT_STREAM_3_WIDTH, value);
    }

    /** [zm 11.1.5] The major part of the Standard revision the interpreter obeys, or 0. */
    public int standardRevisionMajor() {
        return memory.readByte(STANDARD_REVISION_MAJOR);
    }

    /** [zm 11.1.5] The minor part of the Standard revision the interpreter obeys, or 0. */
    public int standardRevisionMinor() {
        return memory.readByte(STANDARD_REVISION_MINOR);
    }

    /** [zm 11.1.5] Records that the interpreter obeys Revision {@code major}.{@code minor}. */
    public void setStandardRevision(int major, int minor) {
        memory.writeByte(STANDARD_REVISION_MAJOR, major);
        memory.writeByte(STANDARD_REVISION_MINOR, minor);
    }

    /** The byte address of the alphabet table, or 0 for the default. Version 5 and later. */
    public int alphabetTableAddress() {
        return memory.readWord(ALPHABET_TABLE);
    }

    /** [zm 11.1.7] The byte address of the header extension table, or 0. Version 5 and later. */
    public int headerExtensionTableAddress() {
        return memory.readWord(HEADER_EXTENSION_TABLE);
    }

    /** The eight bytes Infocom used for the player's user name, which are all 0 in shipped files. */
    public String userName() {
        return ascii(USER_NAME, USER_NAME_LENGTH);
    }

    /** The four bytes Inform 6 uses for the version of Inform that compiled the file, such as "6.11". */
    public String informVersion() {
        return ascii(INFORM_VERSION, INFORM_VERSION_LENGTH);
    }

    /**
     * Word {@code index} of the header extension table, where word 0 is the
     * count of words that follow it.
     *
     * <p>[zm 11.1.7.1] A word beyond the table's length, or any word when there
     * is no table, reads as 0. That rule is what lets the rest of the
     * interpreter ask for extension fields without checking first.
     */
    public int readExtensionWord(int index) {
        int table = extensionTableHolding(index);
        return table == 0 ? 0 : memory.readWord(table + (index * 2));
    }

    /**
     * Writes word {@code index} of the header extension table.
     *
     * <p>[zm 11.1.7.2] Writing beyond the table's length, or when there is no
     * table, does nothing at all.
     */
    public void writeExtensionWord(int index, int value) {
        int table = extensionTableHolding(index);
        if (table != 0) {
            memory.writeWord(table + (index * 2), value);
        }
    }

    // [zm 11.1.7.3] The words allocated so far in the extension table.

    /** X coordinate of the mouse after a click. Extension word 1. Set by the interpreter. */
    public int mouseX() {
        return readExtensionWord(1);
    }

    /** Y coordinate of the mouse after a click. Extension word 2. Set by the interpreter. */
    public int mouseY() {
        return readExtensionWord(2);
    }

    /** The byte address of the Unicode translation table, or 0. Extension word 3. */
    public int unicodeTranslationTableAddress() {
        return readExtensionWord(3);
    }

    /** [zm 11.1.7.4] Flags 3. Extension word 4. */
    public int flags3() {
        return readExtensionWord(4);
    }

    /** True default foreground color. Extension word 5. Set by the interpreter. */
    public int trueDefaultForegroundColor() {
        return readExtensionWord(5);
    }

    /** True default background color. Extension word 6. Set by the interpreter. */
    public int trueDefaultBackgroundColor() {
        return readExtensionWord(6);
    }

    /**
     * Converts a packed routine address into a byte address.
     *
     * <p>[zm 1.2.3] A packed address is scaled so that a routine anywhere in a
     * large file can be named in 16 bits: doubled in Versions 1 to 3,
     * quadrupled in Versions 4 and 5, and multiplied by 8 in Version 8.
     * Versions 6 and 7 quadruple and then add 8 times the routines offset from
     * the header, which is what lets them reach 512K while still scaling by 4.
     *
     * <p>Routines and strings unpack differently in Versions 6 and 7, so there
     * are two methods. A single shared unpacking helper works until the first
     * Version 6 file, at which point every string prints garbage while routines
     * still call fine.
     */
    public int unpackRoutineAddress(int packed) {
        return unpack(packed, routinesOffset());
    }

    /**
     * Converts a packed string address into a byte address. See
     * {@link #unpackRoutineAddress(int)} for the formula and for why this is a
     * separate method.
     */
    public int unpackStringAddress(int packed) {
        return unpack(packed, staticStringsOffset());
    }

    private int unpack(int packed, int offset) {
        return switch (version()) {
            case 1, 2, 3 -> packed * 2;
            case 4, 5 -> packed * 4;
            case 6, 7 -> (packed * 4) + (offset * 8);
            default -> packed * 8;
        };
    }

    private int fontWidthByte() {
        return version() == 6 ? FONT_BYTE_27 : FONT_BYTE_26;
    }

    private int fontHeightByte() {
        return version() == 6 ? FONT_BYTE_26 : FONT_BYTE_27;
    }

    // The extension table's address if it exists and holds word index, else 0.
    private int extensionTableHolding(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("extension word index must not be negative: " + index);
        }
        int table = headerExtensionTableAddress();
        if (table == 0 || index > memory.readWord(table)) {
            return 0;
        }
        return table;
    }

    private void requireFileLength() {
        if (!hasFileLength()) {
            throw new IllegalStateException("This story file records no length, so there is nothing to sum to.");
        }
    }

    // ASCII as .NET decodes it: a byte outside 7-bit ASCII becomes '?'.
    private String ascii(int address, int length) {
        var text = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            int b = memory.readByte(address + i);
            text.append(b < 0x80 ? (char) b : '?');
        }
        return text.toString();
    }
}
