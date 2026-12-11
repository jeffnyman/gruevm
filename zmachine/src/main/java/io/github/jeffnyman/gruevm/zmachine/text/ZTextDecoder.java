package io.github.jeffnyman.gruevm.zmachine.text;

import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Turns Z-encoded text in memory into ZSCII, and from there into ordinary
 * strings.
 *
 * <p>[zm 3.1] Text is stored as Z-characters, five-bit values packed three to
 * a word, and those have to be turned into ZSCII codes before they mean
 * anything. {@link #decodeZscii} produces ZSCII and nothing else, and
 * {@link #decode} runs the result through {@link Zscii#toUnicode}.
 *
 * <p>Every version-dependent rule in section 3 is applied by the version byte
 * in the header, because the same bytes decode to different text in different
 * versions, and the failure mode for getting that wrong is nonsense rather than
 * an error.
 */
public final class ZTextDecoder {
    // [zm 3.2] The top bit of a word is set only on the last word of a string.
    private static final int END_OF_TEXT_BIT = 0x8000;

    private final ZMemory memory;
    private final int version;
    private final int abbreviationsTableAddress;
    private final AlphabetTable alphabets;
    private final UnicodeTranslationTable extraCharacters;

    /** A decoder for the story in {@code memory}, using the tables its header names. */
    public ZTextDecoder(ZMemory memory, StoryHeader header) {
        this.memory = Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(header, "header");
        version = header.version();
        abbreviationsTableAddress = header.abbreviationsTableAddress();
        alphabets = AlphabetTable.forStory(header, memory);
        extraCharacters = UnicodeTranslationTable.forStory(header, memory);
    }

    /** Decoded text and the address of the first byte after the string it came from. */
    public record Decoded(String text, int endAddress) {}

    /** The alphabet table this story decodes with. */
    public AlphabetTable alphabets() {
        return alphabets;
    }

    /** The extra character translations this story decodes with. */
    public UnicodeTranslationTable extraCharacters() {
        return extraCharacters;
    }

    /** Decodes the string at {@code address} into text. */
    public String decode(int address) {
        return decodeWithEnd(address).text();
    }

    /**
     * Decodes the string at {@code address} into text, and reports the address
     * of the first byte after it. The print opcode keeps its string inline and
     * has to continue executing from wherever the string stops, so the end
     * address matters as much as the text.
     */
    public Decoded decodeWithEnd(int address) {
        var text = new StringBuilder();
        int end = decodeZscii(address, zscii -> {
            int unicode = Zscii.toUnicode(zscii, version, extraCharacters);
            if (unicode != Zscii.NONE) {
                text.append((char) unicode);
            }
        });
        return new Decoded(text.toString(), end);
    }

    /**
     * Finds where the string at {@code address} ends without decoding it,
     * returning the address of the first byte after it.
     *
     * <p>[zm 3.2] The top bit of a word is set only on the last word of a
     * string, so the end can be found by scanning words for that bit. [zm 4.8]
     * The print and print_ret opcodes keep their text inline, and the
     * instruction decoder needs the end to know where the next instruction is,
     * whether or not the text is ever printed.
     */
    public int skipString(int address) {
        while ((memory.readWord(address) & END_OF_TEXT_BIT) == 0) {
            address += 2;
        }
        return address + 2;
    }

    /**
     * Decodes the string at {@code address} into ZSCII codes, giving each to
     * {@code output}, and returns the address of the first byte after the
     * string.
     *
     * @throws StoryFormatException if the string uses an abbreviation the story
     *     can't supply
     */
    public int decodeZscii(int address, IntConsumer output) {
        Objects.requireNonNull(output, "output");
        return new Run(output, false).decode(address);
    }

    // [zm 3.3] Abbreviation n is the nth word of the abbreviations table. That
    // word is a word address, [zm 1.2.2] the only place in the machine that
    // uses one, so it's doubled to get the byte address of the string to print.
    private void decodeAbbreviation(int number, IntConsumer output) {
        // Nothing in the standard says the table address can be zero, but
        // several Infocom files have it that way, including both releases of
        // "generic" and every "ziptest", because they use no abbreviations at
        // all. In such a file an abbreviation Z-character has nothing to refer
        // to, and reading the header as if it were the table would produce
        // garbage, so it's an error.
        if (abbreviationsTableAddress == 0) {
            throw new StoryFormatException(
                    "The text uses an abbreviation, but the story file has no abbreviations table.");
        }

        int wordAddress = memory.readWord(abbreviationsTableAddress + (number * 2));
        new Run(output, true).decode(wordAddress * 2);
    }

    /**
     * The state of one string being decoded. Abbreviations get a fresh one,
     * since they start from A0 with nothing pending, exactly as a top-level
     * string does.
     */
    private final class Run {
        private final IntConsumer output;
        private final boolean insideAbbreviation;

        // [zm 3.2.1] The alphabet the next Z-character is read against.
        private Alphabet current = Alphabet.A0;

        // [zm 3.2.2] In Versions 1 and 2, the alphabet to fall back to after a
        // temporary shift, which a shift lock changes. From Version 3 there are
        // no locks, so this stays A0 for good.
        private Alphabet locked = Alphabet.A0;

        // When non-zero, the previous Z-character introduced an abbreviation and
        // this is which of the three banks it named.
        private int abbreviationBank;

        // [zm 3.4] Progress through a ZSCII escape: 0 when none is in flight, 1
        // when the next Z-character is the top five bits, 2 when it's the
        // bottom five.
        private int escapeStage;
        private int escapeTop;

        Run(IntConsumer output, boolean insideAbbreviation) {
            this.output = output;
            this.insideAbbreviation = insideAbbreviation;
        }

        int decode(int address) {
            while (true) {
                // [zm 3.2] Three five-bit Z-characters in each word, most
                // significant first, with the top bit marking the last word of
                // the string.
                int word = memory.readWord(address);
                address += 2;

                feed((word >>> 10) & 0x1F);
                feed((word >>> 5) & 0x1F);
                feed(word & 0x1F);

                if ((word & END_OF_TEXT_BIT) != 0) {
                    break;
                }
            }

            // [zm 3.6.1] The string may end in the middle of an escape or an
            // abbreviation, and the partial construction is simply ignored.
            return address;
        }

        private void feed(int z) {
            // A construction already under way takes the next Z-character
            // whatever its value, before any of the rules below apply.
            if (escapeStage == 1) {
                escapeTop = z;
                escapeStage = 2;
                return;
            }
            if (escapeStage == 2) {
                // [zm 3.4] Top five bits, then bottom five, of a ten-bit ZSCII
                // code.
                output.accept((escapeTop << 5) | z);
                escapeStage = 0;
                current = locked;
                return;
            }
            if (abbreviationBank != 0) {
                // [zm 3.3] Entry 32(z-1)+x, with z the introducing Z-character
                // and x this one.
                int bank = abbreviationBank;
                abbreviationBank = 0;
                decodeAbbreviation((32 * (bank - 1)) + z, output);
                current = locked;
                return;
            }

            switch (z) {
                case 0 -> {
                    // [zm 3.5.1] Always a space, in every alphabet and every
                    // version.
                    output.accept(Zscii.SPACE);
                    current = locked;
                }
                case 1 -> {
                    if (version == 1) {
                        // [zm 3.5.2] Version 1 has no abbreviations, and uses
                        // this Z-character for a newline instead.
                        output.accept(Zscii.NEWLINE);
                        current = locked;
                    } else {
                        // [zm 3.3] From Version 2, the first abbreviation bank.
                        beginAbbreviation(1);
                    }
                }
                case 2, 3 -> {
                    if (version <= 2) {
                        // [zm 3.2.2] A temporary shift, for one character only,
                        // moving one alphabet forward for 2 and two forward for
                        // 3. The standard says the new alphabet depends on the
                        // current one without saying what happens when shifts
                        // pile up, so this follows Frotz and measures from the
                        // locked alphabet, not from a shift already in effect.
                        current = locked.forward(z - 1);
                    } else {
                        // [zm 3.3] From Version 3, the second and third
                        // abbreviation banks.
                        beginAbbreviation(z);
                    }
                }
                case 4, 5 -> {
                    if (version <= 2) {
                        // [zm 3.2.2] A shift lock, using the same table as the
                        // temporary shifts but staying in force.
                        locked = locked.forward(z - 3);
                        current = locked;
                    } else {
                        // [zm 3.2.3] From Version 3, a shift for the next
                        // character only, and absolute: 4 selects A1 and 5
                        // selects A2. There are no locks.
                        current = z == 4 ? Alphabet.A1 : Alphabet.A2;
                    }
                }
                default -> {
                    if (current == Alphabet.A2 && z == 6) {
                        // [zm 3.4] The ZSCII escape, which is Z-character 6 read
                        // in A2 and not the value 6 on its own.
                        escapeStage = 1;
                    } else {
                        // [zm 3.5] Everything else goes through the alphabet
                        // table, including the newline at Z-character 7 of A2.
                        output.accept(alphabets.zscii(current, z));
                        current = locked;
                    }
                }
            }
        }

        private void beginAbbreviation(int bank) {
            // [zm 3.3.1] An abbreviation must not itself use abbreviations. A
            // story file that does this is broken, and following it would risk
            // unbounded recursion, so it's an error rather than something to
            // work around.
            if (insideAbbreviation) {
                throw new StoryFormatException(
                        "An abbreviation string uses an abbreviation, which the standard does not allow.");
            }
            abbreviationBank = bank;
        }
    }
}
