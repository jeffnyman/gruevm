package io.github.jeffnyman.gruevm.zmachine.instructions;

/**
 * The four ways an instruction can be laid out.
 *
 * <p>[zm 4.3] The form is read from the first byte: top two bits $$11 is
 * variable form, $$10 is short form, the byte $BE in Version 5 or later is
 * extended form, and anything else is long form. The form decides where the
 * operand count and the operand types come from.
 */
public enum InstructionForm {
    /** [zm 4.3.2] Always 2OP, with two small constants or variables. */
    LONG,
    /** [zm 4.3.1] 0OP or 1OP. */
    SHORT,
    /** [zm 4.3.4] Version 5 and later, after the byte $BE. */
    EXTENDED,
    /** [zm 4.3.3] 2OP or VAR, with a types byte. */
    VARIABLE
}
