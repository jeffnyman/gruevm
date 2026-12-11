package io.github.jeffnyman.gruevm.zmachine.instructions;

/**
 * The operand count an instruction belongs to, which together with the opcode
 * number identifies the opcode.
 *
 * <p>[zm 4.3] The standard writes these as 0OP, 1OP, 2OP, and VAR. They aren't
 * literally how many operands an instruction has: a 2OP opcode assembled in
 * variable form can carry up to four, which is how je compares one value
 * against several.
 */
public enum OperandCount {
    /** 0OP. */
    ZERO_OP,
    /** 1OP. */
    ONE_OP,
    /** 2OP. */
    TWO_OP,
    /** VAR. */
    VAR
}
