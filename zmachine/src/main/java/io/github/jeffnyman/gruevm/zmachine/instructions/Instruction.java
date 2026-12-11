package io.github.jeffnyman.gruevm.zmachine.instructions;

import java.util.List;

/**
 * One decoded instruction: what it is, its operands as encoded, and whatever
 * store, branch, or text trails them.
 *
 * <p>[zm 4.1] The sections of an instruction, in order. Nothing here has been
 * evaluated: variable operands are still variable numbers, and the text is an
 * address rather than a string. Executing is a separate step that reads these.
 *
 * @param address where the instruction begins
 * @param form [zm 4.3] the layout the first byte selected
 * @param operandCount [zm 4.3] the operand count the form gave
 * @param opcodeNumber the number within that operand count
 * @param info the opcode the count and number resolve to
 * @param operands [zm 4.5] the operands, first to last
 * @param storeVariable [zm 4.6] the variable to store to, or {@link #NONE}
 * @param branch [zm 4.7] the branch data, or null
 * @param textAddress [zm 4.8] where the inline text begins, or {@link #NONE}
 * @param nextAddress the first byte after the instruction, which is where
 *     execution continues unless the instruction says otherwise
 */
public record Instruction(
        int address,
        InstructionForm form,
        OperandCount operandCount,
        int opcodeNumber,
        OpcodeInfo info,
        List<Operand> operands,
        int storeVariable,
        Branch branch,
        int textAddress,
        int nextAddress) {

    /** The value of {@link #storeVariable} or {@link #textAddress} when there's none. */
    public static final int NONE = -1;

    /** Keeps the operand list from changing. */
    public Instruction {
        operands = List.copyOf(operands);
    }

    /** Which opcode this is. */
    public Opcode opcode() {
        return info.opcode();
    }

    /** The opcode's Inform name. */
    public String name() {
        return info.name();
    }

    /** Whether a store variable follows the operands. */
    public boolean hasStore() {
        return storeVariable != NONE;
    }

    /** Whether branch data follows the operands. */
    public boolean hasBranch() {
        return branch != null;
    }

    /** Whether inline text follows the operands. */
    public boolean hasText() {
        return textAddress != NONE;
    }

    /** The instruction's size in bytes, inline text included. */
    public int length() {
        return nextAddress - address;
    }

    /**
     * The instruction in a form close to what a disassembler prints: the name,
     * the operands, then any store, branch, and text.
     */
    @Override
    public String toString() {
        var text = new StringBuilder(name());
        for (Operand operand : operands) {
            text.append(' ').append(operand);
        }
        if (hasStore()) {
            text.append(" -> ").append(Operand.variableName(storeVariable));
        }
        if (hasBranch()) {
            text.append(' ').append(branch);
        }
        if (hasText()) {
            text.append(" text@%04X".formatted(textAddress));
        }
        return text.toString();
    }
}
