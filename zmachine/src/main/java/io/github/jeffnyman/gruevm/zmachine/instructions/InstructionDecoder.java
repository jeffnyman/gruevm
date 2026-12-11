package io.github.jeffnyman.gruevm.zmachine.instructions;

import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads one instruction from memory.
 *
 * <p>[zm 4.1] The table of an instruction's parts, read top to bottom, is the
 * decoding procedure, and each step depends on the one before. The first byte
 * gives the form, the form gives the operand count and where the types come
 * from, the types give the operands' sizes, and only then is it known where the
 * store byte, branch data, and text begin. There's no length field and no way
 * to skip an instruction without decoding it.
 */
public final class InstructionDecoder {
    // [zm 4.3] The byte that introduces an extended opcode.
    private static final int EXTENDED_MARKER = 0xBE;

    private final ZMemory memory;
    private final int version;
    private final ZTextDecoder text;

    /** A decoder for the story in {@code memory}, finding the end of inline text with {@code text}. */
    public InstructionDecoder(ZMemory memory, StoryHeader header, ZTextDecoder text) {
        this.memory = Objects.requireNonNull(memory, "memory");
        this.version = Objects.requireNonNull(header, "header").version();
        this.text = Objects.requireNonNull(text, "text");
    }

    /**
     * Decodes the instruction at {@code address}.
     *
     * @throws StoryFormatException if the bytes name an opcode that doesn't exist
     *     in this version
     */
    public Instruction decode(int address) {
        int at = address;
        int first = memory.readByte(at++);
        List<OperandType> types = new ArrayList<>(8);

        InstructionForm form;
        OperandCount count;
        int number;

        // [zm 4.3] The order of these tests matters: $BE has top bits $$10, so
        // the extended check has to come before the short-form check or every
        // extended opcode in a Version 5 game decodes as a 0OP instruction.
        if (version >= 5 && first == EXTENDED_MARKER) {
            // [zm 4.3.4] The opcode number is the next byte, the count is VAR,
            // and [zm 4.4.3] a types byte follows.
            form = InstructionForm.EXTENDED;
            count = OperandCount.VAR;
            number = memory.readByte(at++);
            at = readTypes(at, types);
        } else if ((first & 0xC0) == 0xC0) {
            // [zm 4.3.3] Bit 5 picks 2OP or VAR, the bottom five bits are the
            // number, and [zm 4.4.3] a types byte follows.
            form = InstructionForm.VARIABLE;
            count = (first & 0x20) != 0 ? OperandCount.VAR : OperandCount.TWO_OP;
            number = first & 0x1F;
            at = readTypes(at, types);

            // [zm 4.4.3.1] call_vs2 and call_vn2 take a second types byte for
            // operands five to eight.
            if (OpcodeTable.hasSecondTypesByte(count, number)) {
                at = readTypes(at, types);
            }
        } else if ((first & 0xC0) == 0x80) {
            // [zm 4.3.1] Bits 4 and 5 are the one operand's type, and if they
            // say omitted the count is 0OP. [zm 4.4.1] The number is the bottom
            // four bits.
            form = InstructionForm.SHORT;
            number = first & 0x0F;
            OperandType type = OperandType.ofCode(first >>> 4);
            if (type == OperandType.OMITTED) {
                count = OperandCount.ZERO_OP;
            } else {
                count = OperandCount.ONE_OP;
                types.add(type);
            }
        } else {
            // [zm 4.3.2] Always 2OP, with the number in the bottom five bits.
            // [zm 4.4.2] Bits 6 and 5 type the two operands, and the only choice
            // is small constant or variable, which is why a 2OP needing a large
            // constant is assembled in variable form instead.
            form = InstructionForm.LONG;
            count = OperandCount.TWO_OP;
            number = first & 0x1F;
            types.add((first & 0x40) != 0 ? OperandType.VARIABLE : OperandType.SMALL_CONSTANT);
            types.add((first & 0x20) != 0 ? OperandType.VARIABLE : OperandType.SMALL_CONSTANT);
        }

        // [zm 14.2] An opcode the version doesn't have is illegal, and there's
        // no way to decode past it since its layout is unknown.
        OpcodeInfo info = OpcodeTable.resolve(form, count, number, version);
        if (info == null) {
            throw new StoryFormatException("The instruction at %04X uses %s, which does not exist in Version %d."
                    .formatted(address, describe(form, count, number), version));
        }

        // [zm 4.5] The operands, each sized by its type.
        List<Operand> operands = new ArrayList<>(types.size());
        for (OperandType type : types) {
            if (type == OperandType.LARGE_CONSTANT) {
                // [zm 4.2.1] Most significant byte first.
                operands.add(new Operand(type, memory.readWord(at)));
                at += 2;
            } else {
                operands.add(new Operand(type, memory.readByte(at++)));
            }
        }

        // [zm 4.6] One byte naming the variable to store into.
        int store = Instruction.NONE;
        if (info.store()) {
            store = memory.readByte(at++);
        }

        // [zm 4.7]
        Branch branch = null;
        if (info.branch()) {
            int branchStart = at;
            branch = readBranch(memory, branchStart);
            at += branchLength(memory, branchStart);
        }

        // [zm 4.8] Execution continues after the last word of the text.
        int textAddress = Instruction.NONE;
        if (info.text()) {
            textAddress = at;
            at = text.skipString(at);
        }

        return new Instruction(address, form, count, number, info, operands, store, branch, textAddress, at);
    }

    /**
     * The branch data at {@code at}.
     *
     * <p>[zm 4.7] Bit 7 is the sense of the test. Bit 6 set means one byte with
     * an unsigned offset in the bottom six bits; clear means two bytes holding a
     * signed 14-bit offset. The sign extension is the part to get wrong: the
     * short form can only go forward, so every loop uses the long one.
     */
    public static Branch readBranch(ZMemory memory, int at) {
        int first = memory.readByte(at);
        boolean onTrue = (first & 0x80) != 0;

        if ((first & 0x40) != 0) {
            return new Branch(onTrue, first & 0x3F);
        }

        int offset = ((first & 0x3F) << 8) | memory.readByte(at + 1);
        if ((offset & 0x2000) != 0) {
            offset -= 0x4000;
        }
        return new Branch(onTrue, offset);
    }

    /** [zm 4.7] How long the branch data at {@code at} is: one byte when bit 6 is set, two otherwise. */
    public static int branchLength(ZMemory memory, int at) {
        return (memory.readByte(at) & 0x40) != 0 ? 1 : 2;
    }

    // [zm 4.4.3] Four two-bit fields from the top of the byte down, and once one
    // says omitted the rest must too, so reading stops there. Returns the
    // address after the types byte.
    private int readTypes(int at, List<OperandType> types) {
        int b = memory.readByte(at);
        for (int shift = 6; shift >= 0; shift -= 2) {
            OperandType type = OperandType.ofCode(b >>> shift);
            if (type == OperandType.OMITTED) {
                break;
            }
            types.add(type);
        }
        return at + 1;
    }

    private static String describe(InstructionForm form, OperandCount count, int number) {
        if (form == InstructionForm.EXTENDED) {
            return "EXT:" + number;
        }
        return switch (count) {
            case TWO_OP -> "2OP:" + number;
            case ONE_OP -> "1OP:" + (number + 128);
            case ZERO_OP -> "0OP:" + (number + 176);
            case VAR -> "VAR:" + (number + 224);
        };
    }
}
