package io.github.jeffnyman.gruevm.zmachine.instructions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class InstructionDecoderTest {
    private static final int CODE = 0x200;

    private static Instruction decode(int version, int... bytes) {
        var builder = StoryBuilder.version(version);
        for (int i = 0; i < bytes.length; i++) {
            builder.set(CODE + i, bytes[i]);
        }
        var memory = new ZMemory(builder.build());
        var header = new StoryHeader(memory);
        return new InstructionDecoder(memory, header, new ZTextDecoder(memory, header)).decode(CODE);
    }

    private static Operand small(int value) {
        return new Operand(OperandType.SMALL_CONSTANT, value);
    }

    private static Operand large(int value) {
        return new Operand(OperandType.LARGE_CONSTANT, value);
    }

    private static Operand variable(int number) {
        return new Operand(OperandType.VARIABLE, number);
    }

    @Nested
    class Forms {
        @Test
        void readsLongFormWithSmallConstantsAndVariables() {
            // [zm 4.4.2] Bit 6 clear: first a small constant; bit 5 set: second a variable.
            var add = decode(3, 0x34, 0x05, 0x10, 0x00);

            assertEquals(InstructionForm.LONG, add.form());
            assertEquals(OperandCount.TWO_OP, add.operandCount());
            assertEquals(Opcode.ADD, add.opcode());
            assertEquals(List.of(small(5), variable(0x10)), add.operands());
            assertEquals(0, add.storeVariable());
            assertEquals(4, add.length());
            assertEquals("add #05 G00 -> sp", add.toString());
        }

        @Test
        void readsShortFormWithOneOperandOfEachSize() {
            assertEquals(List.of(large(0x1234)), decode(3, 0x8B, 0x12, 0x34).operands());
            assertEquals(List.of(small(7)), decode(3, 0x9B, 0x07).operands());
            assertEquals(List.of(variable(1)), decode(3, 0xAB, 0x01).operands());
            assertEquals("ret L00", decode(3, 0xAB, 0x01).toString());
        }

        @Test
        void readsShortFormWithTheOperandOmittedAsZeroOp() {
            var rtrue = decode(3, 0xB0);

            assertEquals(InstructionForm.SHORT, rtrue.form());
            assertEquals(OperandCount.ZERO_OP, rtrue.operandCount());
            assertEquals(Opcode.RTRUE, rtrue.opcode());
            assertEquals(List.of(), rtrue.operands());
            assertEquals(1, rtrue.length());
        }

        @Test
        void readsVariableFormTwoOpWithMoreThanTwoOperands() {
            // [zm 4.3.3] Bit 5 clear: je, comparing one value against three.
            var je = decode(3, 0xC1, 0x95, 0x10, 0x01, 0x02, 0x03, 0xC5);

            assertEquals(InstructionForm.VARIABLE, je.form());
            assertEquals(OperandCount.TWO_OP, je.operandCount());
            assertEquals(List.of(variable(0x10), small(1), small(2), small(3)), je.operands());
            assertEquals("je G00 #01 #02 #03 ?5", je.toString());
        }

        @Test
        void stopsReadingTypesAtTheFirstOmitted() {
            // [zm 4.4.3] $$00 $$11 $$01 $$01: one large constant, then nothing.
            var call = decode(3, 0xE0, 0x35, 0x12, 0x34, 0x00);

            assertEquals(List.of(large(0x1234)), call.operands());
            assertEquals("call #1234 -> sp", call.toString());
            assertEquals(5, call.length());
        }

        @Test
        void readsASecondTypesByteForCallVs2() {
            // [zm 4.4.3.1] Five operands: four from the first byte, one from the second.
            var call = decode(5, 0xEC, 0x15, 0x7F, 0x12, 0x34, 1, 2, 3, 4, 0x00);

            assertEquals(Opcode.CALL_VS2, call.opcode());
            assertEquals(List.of(large(0x1234), small(1), small(2), small(3), small(4)), call.operands());
            assertEquals(0, call.storeVariable());
            assertEquals(10, call.length());
        }

        @Test
        void readsExtendedFormFromVersion5() {
            var saveUndo = decode(5, 0xBE, 0x09, 0xFF, 0x00);

            assertEquals(InstructionForm.EXTENDED, saveUndo.form());
            assertEquals(OperandCount.VAR, saveUndo.operandCount());
            assertEquals(Opcode.SAVE_UNDO, saveUndo.opcode());
            assertEquals("save_undo -> sp", saveUndo.toString());
            assertEquals(4, saveUndo.length());
        }

        @Test
        void treatsBeAsShortFormBeforeVersion5() {
            // [zm 4.3] $BE is 0OP:14 before Version 5, which doesn't exist.
            var thrown = assertThrows(StoryFormatException.class, () -> decode(4, 0xBE, 0x09, 0xFF));

            assertEquals("The instruction at 0200 uses 0OP:190, which does not exist in Version 4.", thrown.getMessage());
        }
    }

    @Nested
    class Trailers {
        @Test
        void readsAShortForwardBranch() {
            // [zm 4.7] Bit 7 set: branch on true; bit 6 set: one byte, offset 10.
            var jz = decode(3, 0xA0, 0x01, 0xCA);

            assertEquals(new Branch(true, 10), jz.branch());
            assertEquals(3, jz.length());
            assertEquals(CODE + 3 + 10 - 2, jz.branch().target(jz.nextAddress()));
        }

        @Test
        void signExtendsALongBranch() {
            // [zm 4.7] Bit 6 clear: 14 bits, here $3FFE, which is -2.
            var jz = decode(3, 0xA0, 0x01, 0x3F, 0xFE);

            assertEquals(new Branch(false, -2), jz.branch());
            assertEquals(4, jz.length());
            assertEquals("jz L00 ?~-2", jz.toString());
        }

        @Test
        void readsTheBranchesThatReturn() {
            assertTrue(decode(3, 0xA0, 0x01, 0xC0).branch().returnsFalse());
            assertTrue(decode(3, 0xA0, 0x01, 0x41).branch().returnsTrue());
            assertEquals("jz L00 ?~rtrue", decode(3, 0xA0, 0x01, 0x41).toString());
        }

        @Test
        void readsAStoreBeforeTheBranch() {
            var getChild = decode(3, 0x92, 0x05, 0x03, 0xC4);

            assertEquals(3, getChild.storeVariable());
            assertEquals(new Branch(true, 4), getChild.branch());
            assertEquals("get_child #05 -> L02 ?4", getChild.toString());
        }

        @Test
        void skipsInlineText() {
            // [zm 4.8] Two words of text, the second with the end bit set.
            var print = decode(3, 0xB2, 0x11, 0xAA, 0x94, 0xA5);

            assertEquals(CODE + 1, print.textAddress());
            assertEquals(5, print.length());
            assertFalse(print.hasStore());
            assertNull(print.branch());
        }

        @Test
        void hasNoTrailersWhenTheOpcodeHasNone() {
            var jump = decode(3, 0x8C, 0xFF, 0xF0);

            assertFalse(jump.hasStore());
            assertFalse(jump.hasBranch());
            assertFalse(jump.hasText());
            assertEquals("jump #FFF0", jump.toString());
        }
    }

    @Nested
    class Versions {
        @Test
        void changesWhatAnOpcodeDoesByVersion() {
            // [zm 14] 1OP:15 is not through Version 4 and call_1n from Version 5.
            assertEquals("not L00 -> sp", decode(4, 0xAF, 0x01, 0x00).toString());
            assertEquals("call_1n L00", decode(5, 0xAF, 0x01).toString());

            // 0OP:5 branches in Version 3 and stores in Version 4.
            assertEquals("save ?rtrue", decode(3, 0xB5, 0xC1).toString());
            assertEquals("save -> sp", decode(4, 0xB5, 0x00).toString());
        }

        @Test
        void refusesAnOpcodeTheVersionDoesNotHave() {
            var thrown = assertThrows(StoryFormatException.class, () -> decode(3, 0xF9, 0xFF));

            assertEquals("The instruction at 0200 uses VAR:249, which does not exist in Version 3.", thrown.getMessage());
            assertThrows(StoryFormatException.class, () -> decode(5, 0xB5));
            assertThrows(StoryFormatException.class, () -> decode(3, 0x00, 0x01, 0x02));
        }

        @Test
        void acceptsUnknownExtendedOpcodesAsDoingNothing() {
            // [zm 14.2.1] EXT:30 and up are ignored rather than refused.
            var unknown = decode(5, 0xBE, 0x1E, 0xFF);

            assertEquals(Opcode.UNKNOWN, unknown.opcode());
            assertEquals("ext_30", unknown.name());
            assertEquals(3, unknown.length());
            assertThrows(StoryFormatException.class, () -> decode(5, 0xBE, 0x0E, 0xFF));
        }

        @Test
        void storesFromPullOnlyInVersion6() {
            assertEquals("pull #01", decode(5, 0xE9, 0x7F, 0x01).toString());
            assertEquals("pull -> sp", decode(6, 0xE9, 0xFF, 0x00).toString());
        }
    }
}
