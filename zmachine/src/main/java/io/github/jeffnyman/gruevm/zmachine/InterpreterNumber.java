package io.github.jeffnyman.gruevm.zmachine;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * [zm 11.1.3] The machines an interpreter can say it's running on, which a few
 * games read to adjust what they do.
 */
public enum InterpreterNumber {
    /** 1. */
    DEC_SYSTEM_20(1, "dec20"),
    /** 2. */
    APPLE_IIE(2, "apple2e"),
    /** 3. */
    MACINTOSH(3, "macintosh"),
    /** 4. */
    AMIGA(4, "amiga"),
    /** 5. */
    ATARI_ST(5, "atarist"),
    /** 6, the one for anything modern. */
    IBM_PC(6, "ibmpc"),
    /** 7. */
    COMMODORE_128(7, "c128"),
    /** 8. */
    COMMODORE_64(8, "c64"),
    /** 9. */
    APPLE_IIC(9, "apple2c"),
    /** 10. */
    APPLE_IIGS(10, "apple2gs"),
    /** 11. */
    TANDY_COLOR(11, "tandy");

    private final int number;
    private final String shortName;

    InterpreterNumber(int number, String shortName) {
        this.number = number;
        this.shortName = shortName;
    }

    /** The number written to the header. */
    public int number() {
        return number;
    }

    /** The name a script or the command line uses for it, such as {@code ibmpc}. */
    public String shortName() {
        return shortName;
    }

    /** Every short name, in number order. */
    public static List<String> shortNames() {
        return Arrays.stream(values()).map(InterpreterNumber::shortName).toList();
    }

    /** The machine a number from 1 to 11, or a short name in any case, names. */
    public static Optional<InterpreterNumber> parse(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String wanted = text.strip();
        if (wanted.chars().allMatch(c -> c >= '0' && c <= '9')) {
            try {
                int value = Integer.parseInt(wanted);
                return Arrays.stream(values()).filter(n -> n.number == value).findFirst();
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }
        String lower = wanted.toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(n -> n.shortName.equals(lower)).findFirst();
    }
}
