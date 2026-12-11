package io.github.jeffnyman.gruevm.zmachine.instructions;

/**
 * What the decoder needs to know about an opcode to read the rest of its
 * instruction: whether a store byte, branch data, or inline text follows the
 * operands.
 *
 * <p>[zm 14] These are the St and Br columns of the opcode table, plus the two
 * opcodes [zm 4.8] marks as carrying text. They matter to decoding and not only
 * to execution: there's no length field, so an instruction's size is only
 * known once its opcode says what trails the operands.
 *
 * @param opcode which opcode this is
 * @param name the Inform name from the table
 * @param store [zm 4.6] a store variable byte follows
 * @param branch [zm 4.7] branch data follows
 * @param text [zm 4.8] an encoded string follows
 */
public record OpcodeInfo(Opcode opcode, String name, boolean store, boolean branch, boolean text) {
    static OpcodeInfo plain(Opcode opcode, String name) {
        return new OpcodeInfo(opcode, name, false, false, false);
    }

    static OpcodeInfo storing(Opcode opcode, String name) {
        return new OpcodeInfo(opcode, name, true, false, false);
    }

    static OpcodeInfo branching(Opcode opcode, String name) {
        return new OpcodeInfo(opcode, name, false, true, false);
    }

    static OpcodeInfo storingAndBranching(Opcode opcode, String name) {
        return new OpcodeInfo(opcode, name, true, true, false);
    }

    static OpcodeInfo withText(Opcode opcode, String name) {
        return new OpcodeInfo(opcode, name, false, false, true);
    }
}
