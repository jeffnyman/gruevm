package io.github.jeffnyman.gruevm.zmachine.instructions;

/**
 * One operand as it appears in the instruction: a constant, or the number of a
 * variable whose value is to be read when the instruction runs.
 *
 * <p>[zm 4.2.3] A variable operand means "variable by value", and nothing is
 * looked up at decode time. [zm 4.5.2] Values are read first to last when the
 * instruction executes, which matters because reading the stack changes it.
 *
 * @param type how the operand was encoded
 * @param value the constant, or for a variable operand the variable number
 */
public record Operand(OperandType type, int value) {
    /**
     * The conventional name for a variable number.
     *
     * <p>[zm 4.2.2] $00 is the top of the stack, $01 to $0F are the current
     * routine's locals, and $10 to $FF are the globals. Following the remarks on
     * section 4, locals and globals are both numbered from 0, the way the txd
     * disassembler prints them.
     */
    public static String variableName(int number) {
        if (number == 0) {
            return "sp";
        }
        return number < 16 ? "L%02X".formatted(number - 1) : "G%02X".formatted(number - 16);
    }

    @Override
    public String toString() {
        return switch (type) {
            case LARGE_CONSTANT -> "#%04X".formatted(value);
            case SMALL_CONSTANT -> "#%02X".formatted(value);
            case VARIABLE -> variableName(value);
            case OMITTED -> "omitted";
        };
    }
}
