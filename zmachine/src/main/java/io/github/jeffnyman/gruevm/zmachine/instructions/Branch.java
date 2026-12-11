package io.github.jeffnyman.gruevm.zmachine.instructions;

/**
 * What a branch instruction does with the result of its test.
 *
 * <p>[zm 4.7] The branch data says which outcome causes the branch and where it
 * goes. Two offsets are special: [zm 4.7.1] 0 returns false from the current
 * routine and 1 returns true, so the arithmetic in [zm 4.7.2] subtracts 2 to
 * keep those values free. A useful consequence: an offset of 2 goes nowhere at
 * all.
 *
 * @param onTrue true if the branch is taken when the condition holds, false if
 *     it's taken when the condition fails
 * @param offset the offset as stored: 0 to 63 from the one-byte form, or a
 *     signed 14-bit value from the two-byte form
 */
public record Branch(boolean onTrue, int offset) {
    /** [zm 4.7.1] The branch returns false rather than jumping. */
    public boolean returnsFalse() {
        return offset == 0;
    }

    /** [zm 4.7.1] The branch returns true rather than jumping. */
    public boolean returnsTrue() {
        return offset == 1;
    }

    /**
     * The address the branch jumps to, given the address of the byte after the
     * branch data. [zm 4.7.2] Address after branch data, plus the offset, minus
     * 2. Not meaningful when the branch returns instead.
     */
    public int target(int addressAfterBranchData) {
        return addressAfterBranchData + offset - 2;
    }

    @Override
    public String toString() {
        String sense = onTrue ? "?" : "?~";
        return switch (offset) {
            case 0 -> sense + "rfalse";
            case 1 -> sense + "rtrue";
            default -> sense + offset;
        };
    }
}
