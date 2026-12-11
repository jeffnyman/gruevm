package io.github.jeffnyman.gruevm.zmachine.text;

/**
 * The three alphabets a Z-character can be read against.
 *
 * <p>[zm 3.2.1] A0 is lower case, A1 upper case, and A2 punctuation, and one
 * of them is current at any moment during decoding. The order matters: [zm
 * 3.2.2] the Version 1 and 2 shift rules move between alphabets by stepping
 * forward and wrapping around.
 */
public enum Alphabet {
    /** Lower case. */
    A0,
    /** Upper case. */
    A1,
    /** Punctuation and digits. */
    A2;

    private static final Alphabet[] ALL = values();

    /** [zm 3.2.2] The alphabet {@code steps} forward from this one, wrapping from A2 to A0. */
    Alphabet forward(int steps) {
        return ALL[(ordinal() + steps) % ALL.length];
    }
}
