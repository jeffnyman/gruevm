package io.github.jeffnyman.gruevm.zmachine.instructions;

/**
 * The four kinds of operand, in the order of the two-bit codes the instruction
 * encoding uses for them.
 *
 * <p>[zm 4.2] A large constant is two bytes, a small constant one, and a
 * variable one byte holding a variable number. Omitted means no operand at all,
 * and [zm 4.4.3] once an operand is omitted so are all the ones after it.
 */
public enum OperandType {
    /** Code $$00: two bytes. */
    LARGE_CONSTANT,
    /** Code $$01: one byte. */
    SMALL_CONSTANT,
    /** Code $$10: one byte naming a variable. */
    VARIABLE,
    /** Code $$11: no operand. */
    OMITTED;

    private static final OperandType[] BY_CODE = values();

    /** The type for a two-bit code. */
    static OperandType ofCode(int code) {
        return BY_CODE[code & 0x03];
    }
}
