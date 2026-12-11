package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.instructions.Branch;
import io.github.jeffnyman.gruevm.zmachine.instructions.Instruction;
import io.github.jeffnyman.gruevm.zmachine.instructions.InstructionDecoder;
import io.github.jeffnyman.gruevm.zmachine.instructions.Operand;
import io.github.jeffnyman.gruevm.zmachine.instructions.OperandType;
import io.github.jeffnyman.gruevm.zmachine.lexing.DictionaryTable;
import io.github.jeffnyman.gruevm.zmachine.lexing.Lexer;
import io.github.jeffnyman.gruevm.zmachine.lexing.Token;
import io.github.jeffnyman.gruevm.zmachine.objects.ObjectTable;
import io.github.jeffnyman.gruevm.zmachine.objects.PropertyBlock;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextEncoder;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Runs a story one instruction at a time.
 *
 * <p>Each step decodes the instruction at the program counter, moves the
 * program counter past it, evaluates the operands, and carries the opcode out.
 * The screen, the keyboard, sound, and saved games aren't here yet: an opcode
 * that needs one of them stops the run with an
 * {@link UnsupportedOperationException} that names it, rather than guessing.
 */
public final class Interpreter {
    private final ZMemory memory;
    private final StoryHeader header;
    private final Output output;
    private final ZMachineRandom random;
    private final ZTextDecoder text;
    private final ZTextEncoder encoder;
    private final ObjectTable objects;
    private final DictionaryTable dictionary;
    private final InstructionDecoder decoder;
    private final GameState state;
    private final List<String> runtimeErrors = new ArrayList<>();
    private final Set<String> reportedKinds = new HashSet<>();
    private ErrorLevel errorLevel = ErrorLevel.REPORT_ONCE;
    private boolean quit;
    private long instructionsExecuted;

    /**
     * An interpreter for the story in {@code memory}, printing to {@code output}
     * and drawing random numbers from {@code random}.
     */
    public Interpreter(ZMemory memory, Output output, ZMachineRandom random) {
        this.memory = Objects.requireNonNull(memory, "memory");
        this.output = Objects.requireNonNull(output, "output");
        this.random = Objects.requireNonNull(random, "random");
        header = new StoryHeader(memory);
        text = new ZTextDecoder(memory, header);
        encoder = ZTextEncoder.forStory(header, memory);
        objects = new ObjectTable(memory, header, text);
        dictionary = DictionaryTable.standard(memory, header, text, encoder);
        decoder = new InstructionDecoder(memory, header, text);
        state = new GameState(memory, header);
    }

    /** The story's header. */
    public StoryHeader header() {
        return header;
    }

    /** The program counter, stack, and call frames. */
    public GameState state() {
        return state;
    }

    /** The decoder the interpreter reads instructions with. */
    public InstructionDecoder decoder() {
        return decoder;
    }

    /** Whether the game has quit. */
    public boolean hasQuit() {
        return quit;
    }

    /** How many instructions have been carried out. */
    public long instructionsExecuted() {
        return instructionsExecuted;
    }

    /** [zm A] How the game's runtime errors are treated. */
    public ErrorLevel errorLevel() {
        return errorLevel;
    }

    /** Sets how the game's runtime errors are treated. */
    public void setErrorLevel(ErrorLevel level) {
        errorLevel = Objects.requireNonNull(level, "level");
    }

    /** The runtime errors reported so far, each naming the instruction that made it. */
    public List<String> runtimeErrors() {
        return List.copyOf(runtimeErrors);
    }

    /**
     * Carries out the next instruction and returns it.
     *
     * @throws IllegalStateException if the game has quit
     * @throws HaltException if the game did something that stops the machine
     * @throws UnsupportedOperationException if the instruction needs a part of
     *     the machine that isn't here yet
     */
    public Instruction step() {
        if (quit) {
            throw new IllegalStateException("The game has quit.");
        }

        Instruction instruction = decoder.decode(state.programCounter());
        state.setProgramCounter(instruction.nextAddress());

        // [zm 4.5.2] Operands are evaluated first to last, which matters when
        // more than one of them is the stack.
        List<Operand> operands = instruction.operands();
        int[] arguments = new int[operands.size()];
        for (int i = 0; i < arguments.length; i++) {
            arguments[i] = evaluate(instruction, operands.get(i));
        }

        try {
            execute(instruction, arguments);
        } catch (IllegalArgumentException e) {
            // The tables reject an illegal object, property, or attribute
            // number with an argument exception. Reported that way it says
            // nothing about where the game was, so it becomes a halt naming
            // the instruction.
            throw fail(instruction, e.getMessage());
        }

        instructionsExecuted++;
        return instruction;
    }

    /** Runs until the game quits or {@code limit} instructions have been carried out. */
    public StopReason run(long limit) {
        for (long i = 0; i < limit && !quit; i++) {
            step();
        }
        return quit ? StopReason.QUIT : StopReason.LIMIT;
    }

    /** Runs until the game quits. */
    public void run() {
        run(Long.MAX_VALUE);
    }

    // [zm 4.2.3] A variable operand means the variable's value, and [zm 6.3]
    // reading variable 0 pops the stack.
    private int evaluate(Instruction instruction, Operand operand) {
        if (operand.type() != OperandType.VARIABLE) {
            return operand.value();
        }
        return operand.value() == 0 ? pop(instruction) : state.readVariable(operand.value());
    }

    private int pop(Instruction instruction) {
        if (state.hasStackValue()) {
            return state.pop();
        }
        reportRuntimeError(instruction, "the stack is empty for the current routine");
        return 0;
    }

    // [zm 6.3.4] A variable reference by number, where 0 means the top of the
    // stack in place rather than a pop, with the same leniency as pop when
    // there's no top.
    private int readInPlace(Instruction instruction, int variable) {
        if (variable != 0) {
            return state.readVariable(variable);
        }
        if (state.hasStackValue()) {
            return state.peek();
        }
        reportRuntimeError(instruction, "the stack is empty for the current routine");
        return 0;
    }

    private void execute(Instruction instruction, int[] a) {
        switch (instruction.opcode()) {
            // Arithmetic. [zm 2.2.1] Addition, subtraction, multiplication,
            // division, and remainder are signed, and [zm 2.3.2] results out
            // of range are reduced modulo $10000.
            case ADD -> store(instruction, signed(a[0]) + signed(a[1]));
            case SUB -> store(instruction, signed(a[0]) - signed(a[1]));
            case MUL -> store(instruction, signed(a[0]) * signed(a[1]));
            case DIV -> {
                // [zm 2.3.1] Division by zero halts the interpreter. The
                // remarks give the signed cases: -11 / 2 is -5, and -11 / -2
                // is 5, which truncation toward zero produces.
                requireNonZeroDivisor(instruction, a[1]);
                store(instruction, signed(a[0]) / signed(a[1]));
            }
            case MOD -> {
                // [zm 2] The remarks: -13 % 5 is -3 and 13 % -5 is 3, so the
                // remainder takes the sign of the dividend.
                requireNonZeroDivisor(instruction, a[1]);
                store(instruction, signed(a[0]) % signed(a[1]));
            }

            // Bitwise. [zm 2.2.1] These are unsigned.
            case AND -> store(instruction, a[0] & a[1]);
            case OR -> store(instruction, a[0] | a[1]);
            // [zm op:not] All 16 bits reversed.
            case NOT -> store(instruction, ~a[0]);
            // [zm op:log_shift] Left for positive places; right with zeros
            // shifted in for negative.
            case LOG_SHIFT -> store(instruction,
                    signed(a[1]) >= 0 ? a[0] << signed(a[1]) : a[0] >>> -signed(a[1]));
            // [zm op:art_shift] The same, except a right shift keeps the sign
            // bit and shifts it on down.
            case ART_SHIFT -> store(instruction,
                    signed(a[1]) >= 0 ? a[0] << signed(a[1]) : signed(a[0]) >> -signed(a[1]));

            // Variables. [zm 4.2.3] The first operand of these is a variable
            // number, and [zm 6.3.4] a reference to the stack pointer reads or
            // writes the top of the stack in place. [zm op:inc] Signed, so -1
            // goes to 0.
            case INC -> state.writeVariableInPlace(a[0], signed(readInPlace(instruction, a[0])) + 1);
            case DEC -> state.writeVariableInPlace(a[0], signed(readInPlace(instruction, a[0])) - 1);
            case INC_CHK -> {
                // [zm op:inc_chk] Increment, then branch if now greater.
                int value = (signed(readInPlace(instruction, a[0])) + 1) & 0xFFFF;
                state.writeVariableInPlace(a[0], value);
                branch(instruction, signed(value) > signed(a[1]));
            }
            case DEC_CHK -> {
                // [zm op:dec_chk] Decrement, then branch if now less.
                int value = (signed(readInPlace(instruction, a[0])) - 1) & 0xFFFF;
                state.writeVariableInPlace(a[0], value);
                branch(instruction, signed(value) < signed(a[1]));
            }
            // [zm op:store]
            case STORE -> state.writeVariableInPlace(a[0], a[1]);
            // [zm op:load]
            case LOAD -> store(instruction, readInPlace(instruction, a[0]));
            // [zm op:push]
            case PUSH -> state.push(a[0]);
            case PULL -> {
                if (header.version() == 6) {
                    // [zm op:pull] In Version 6 the value is stored, and the
                    // stack may be a user stack named by the operand.
                    store(instruction, a.length > 0 && a[0] != 0 ? UserStack.pull(memory, a[0]) : pop(instruction));
                } else {
                    // [zm op:pull] Elsewhere the operand names the variable to
                    // pull into, in place if it's the stack pointer.
                    int value = pop(instruction);
                    state.writeVariableInPlace(a[0], value);
                }
            }
            // [zm op:pop] Throw away the top of the stack.
            case POP -> pop(instruction);
            case POP_STACK -> {
                // [zm op:pop_stack] From a user stack if one is named,
                // otherwise from the game stack.
                if (a.length > 1 && a[1] != 0) {
                    UserStack.pop(memory, a[1], a[0]);
                } else {
                    for (int i = 0; i < a[0]; i++) {
                        pop(instruction);
                    }
                }
            }
            // [zm op:push_stack] Branch if it fit.
            case PUSH_STACK -> branch(instruction, UserStack.tryPush(memory, a[1], a[0]));

            // Comparisons and branches.
            case JE -> {
                // [zm op:je] Equal to any of the later operands, and one
                // operand alone isn't permitted.
                if (a.length < 2) {
                    throw fail(instruction, "je with just one operand is not permitted.");
                }
                boolean equal = false;
                for (int i = 1; i < a.length; i++) {
                    equal |= a[i] == a[0];
                }
                branch(instruction, equal);
            }
            // [zm op:jl] Signed.
            case JL -> branch(instruction, signed(a[0]) < signed(a[1]));
            case JG -> branch(instruction, signed(a[0]) > signed(a[1]));
            // [zm op:jz]
            case JZ -> branch(instruction, a[0] == 0);
            // [zm op:test] All the flags in the bitmap are set.
            case TEST -> branch(instruction, (a[0] & a[1]) == a[1]);
            // [zm op:jin] The parent of the first is the second. The second may
            // be 0, which asks whether the first has no parent at all.
            //
            // [zm 12.3 deviates] Object 0 as the first is an error to report,
            // and the standard says nothing about what to branch on afterward.
            // Nothing has no parent, and get_parent answers 0 for it, so the
            // question of whether its parent is the second is the question of
            // whether the second is nothing too. Frotz reaches the same answer.
            case JIN -> branch(instruction,
                    objectExists(instruction, a[0]) ? objects.parent(a[0]) == a[1] : a[1] == 0);
            // [zm op:test_attr]
            case TEST_ATTR -> branch(instruction, objectExists(instruction, a[0])
                    && attributeExists(instruction, a[1]) && objects.hasAttribute(a[0], a[1]));
            // [zm op:check_arg_count]
            case CHECK_ARG_COUNT -> branch(instruction, state.argumentWasSupplied(a[0]));
            // [zm op:verify] Branch if the checksum agrees. A file with no
            // length recorded has nothing to agree with. The sum is of the
            // file, so dynamic memory is taken as it was loaded, not as the
            // game has since written it.
            case VERIFY -> branch(instruction,
                    header.hasFileLength() && header.verifyChecksum(state.originalDynamicMemory()));
            // [zm op:piracy] Interpreters are asked to be gullible.
            case PIRACY -> branch(instruction, true);
            // [zm op:jump] Not a branch: a signed offset applied to the program
            // counter, less 2, like the branch formula.
            case JUMP -> state.setProgramCounter(instruction.nextAddress() + signed(a[0]) - 2);

            // Routine calls and returns. [zm 6.4] The state does the work; what
            // differs between these is whether the result is kept.
            case CALL, CALL_VS, CALL_VS2, CALL1S, CALL2S -> call(instruction, a, true);
            // [zm op:call_vn] Like call, but the result is thrown away.
            case CALL_VN, CALL_VN2, CALL1N, CALL2N -> call(instruction, a, false);
            // [zm op:ret]
            case RET -> state.returnValue(a[0]);
            // [zm op:rtrue]
            case RTRUE -> state.returnValue(1);
            // [zm op:rfalse]
            case RFALSE -> state.returnValue(0);
            // [zm op:ret_popped] Equivalent to ret sp.
            case RET_POPPED -> state.returnValue(pop(instruction));
            // [zm op:catch]
            case CATCH -> store(instruction, state.frameNumber());
            // [zm op:throw] Back to the caught frame, then return.
            case THROW -> state.throwTo(a[1], a[0]);

            // Memory. [zm op:loadw] and [zm op:loadb] address array plus twice
            // or once the index, in either dynamic or static memory;
            // [zm op:storew] and [zm op:storeb] the same, but the address must
            // be in dynamic memory, which the state enforces. The addition
            // wraps at 16 bits, so a negative index works.
            case LOADW -> store(instruction, memory.readWord((a[0] + 2 * a[1]) & 0xFFFF));
            case LOADB -> store(instruction, memory.readByte((a[0] + a[1]) & 0xFFFF));
            case STOREW -> state.writeWord((a[0] + 2 * a[1]) & 0xFFFF, a[2]);
            case STOREB -> state.writeByte((a[0] + a[1]) & 0xFFFF, a[2]);
            case COPY_TABLE -> copyTable(a[0], a[1], a[2]);
            case SCAN_TABLE -> scanTable(instruction, a);

            // Objects. Every one of these checks its object operand first,
            // because [zm A] operating on object 0 is the most common bug in
            // released games, and what happens then depends on the error level
            // rather than being a crash.
            // [zm op:get_parent] No branch, unlike its two siblings.
            case GET_PARENT -> store(instruction, objectExists(instruction, a[0]) ? objects.parent(a[0]) : 0);
            case GET_SIBLING -> {
                // [zm op:get_sibling] Store it, and branch if it exists.
                int sibling = objectExists(instruction, a[0]) ? objects.sibling(a[0]) : 0;
                store(instruction, sibling);
                branch(instruction, sibling != 0);
            }
            case GET_CHILD -> {
                // [zm op:get_child]
                int child = objectExists(instruction, a[0]) ? objects.child(a[0]) : 0;
                store(instruction, child);
                branch(instruction, child != 0);
            }
            case INSERT_OBJ -> {
                // [zm op:insert_obj] Both the object and its destination have
                // to exist.
                if (objectExists(instruction, a[0]) && objectExists(instruction, a[1])) {
                    objects.insert(a[0], a[1]);
                }
            }
            case REMOVE_OBJ -> {
                // [zm op:remove_obj]
                if (objectExists(instruction, a[0])) {
                    objects.remove(a[0]);
                }
            }
            case SET_ATTR -> {
                // [zm op:set_attr]
                if (objectExists(instruction, a[0]) && attributeExists(instruction, a[1])) {
                    objects.setAttribute(a[0], a[1]);
                }
            }
            case CLEAR_ATTR -> {
                // [zm op:clear_attr]
                if (objectExists(instruction, a[0]) && attributeExists(instruction, a[1])) {
                    objects.clearAttribute(a[0], a[1]);
                }
            }
            case GET_PROP -> store(instruction, objectExists(instruction, a[0]) ? getProperty(a[0], a[1]) : 0);
            case PUT_PROP -> {
                if (objectExists(instruction, a[0])) {
                    putProperty(instruction, a[0], a[1], a[2]);
                }
            }
            // [zm op:get_prop_addr] The data's address, or 0 if the object
            // doesn't have the property. A property number above the range is
            // answered with 0 as well, without complaint: [zm 15.3] leaves it
            // undefined, and Inform 6's own library depends on it, since its
            // individual properties are numbered from 64 and it asks here first
            // before looking in its own table.
            case GET_PROP_ADDR -> store(instruction, objectExists(instruction, a[0])
                    && a[1] >= 1 && a[1] <= objects.maxPropertyNumber()
                    ? objects.findProperty(a[0], a[1]).map(PropertyBlock::dataAddress).orElse(0)
                    : 0);
            // [zm op:get_prop_len] Address 0 must give 0, which some Infocom
            // games and old Inform output rely on.
            case GET_PROP_LEN -> store(instruction, a[0] == 0 ? 0 : objects.propertyLength(a[0]));
            case GET_NEXT_PROP -> store(instruction,
                    objectExists(instruction, a[0]) ? nextProperty(instruction, a[0], a[1]) : 0);

            // Text. Each of these produces ZSCII and hands it to the output,
            // which decides what it looks like.
            // [zm op:print] The string is inline after the opcode.
            case PRINT -> printString(instruction.textAddress());
            case PRINT_RET -> {
                // [zm op:print_ret] Print, then a newline, then return true.
                printString(instruction.textAddress());
                output.print(Zscii.NEWLINE);
                state.returnValue(1);
            }
            // [zm op:print_addr] A byte address.
            case PRINT_ADDR -> printString(a[0]);
            // [zm op:print_paddr] A packed address in high memory.
            case PRINT_PADDR -> printString(header.unpackStringAddress(a[0]));
            case PRINT_OBJ -> printObjectName(instruction, a[0]);
            // [zm op:print_char] One ZSCII code.
            case PRINT_CHAR -> output.print(a[0]);
            // [zm op:print_num] Signed, in decimal.
            case PRINT_NUM -> Integer.toString(signed(a[0])).chars().forEach(output::print);
            // [zm op:new_line]
            case NEW_LINE -> output.print(Zscii.NEWLINE);
            case ENCODE_TEXT -> encodeText(a[0], a[1], a[2], a[3]);
            case TOKENISE -> tokenise(a);

            // Miscellany.
            case RANDOM -> randomNumber(instruction, a[0]);
            // [zm op:quit] The only legal way to stop, since the starting
            // routine can't return.
            case QUIT -> quit = true;
            // [zm op:restart] Everything back to the start except the
            // transcript and fixed-pitch bits of Flags 2, which the state
            // preserves.
            case RESTART -> state.restart();
            // [zm op:nop] Never used by any Infocom game, apparently.
            case NOP -> { }
            // [zm 14.2.1] Extended opcodes from 30 up are ignored.
            case UNKNOWN -> { }

            // The screen, the keyboard, sound, and saved games.
            default -> throw new UnsupportedOperationException("At %04X, %s: %s is not implemented yet"
                    .formatted(instruction.address(), instruction, instruction.name()));
        }
    }

    // [zm 4.6] The result goes into the variable the store byte names.
    private void store(Instruction instruction, int value) {
        if (!instruction.hasStore()) {
            throw fail(instruction, "has no store variable");
        }
        state.writeVariable(instruction.storeVariable(), value & 0xFFFF);
    }

    // [zm 4.7] Branch when the condition matches the sense in the branch data.
    // [zm 4.7.1] Offsets 0 and 1 return false or true instead of jumping, and
    // otherwise [zm 4.7.2] the target is the address after the branch data,
    // plus the offset, minus 2.
    private void branch(Instruction instruction, boolean condition) {
        Branch branch = instruction.branch();
        if (branch == null) {
            throw fail(instruction, "has no branch data");
        }
        if (condition != branch.onTrue()) {
            return;
        }
        if (branch.returnsFalse()) {
            state.returnValue(0);
        } else if (branch.returnsTrue()) {
            state.returnValue(1);
        } else {
            state.setProgramCounter(branch.target(instruction.nextAddress()));
        }
    }

    // [zm op:call] The first operand is the routine's packed address and the
    // rest are its arguments. [zm 6.4.3] Address 0 does nothing and returns
    // false, which the state handles.
    private void call(Instruction instruction, int[] a, boolean storesResult) {
        if (a.length == 0) {
            throw fail(instruction, "A call needs at least the routine to call.");
        }
        state.callRoutine(a[0], Arrays.copyOfRange(a, 1, a.length),
                storesResult ? instruction.storeVariable() : Instruction.NONE, instruction.nextAddress());
    }

    private int getProperty(int object, int property) {
        // [zm op:get_prop] The default value if the object doesn't have the
        // property. A one-byte property is that byte; otherwise the first two
        // bytes as a word. The standard says the result is unspecified for
        // longer properties rather than illegal, and reading the first word is
        // what Frotz does, so that's what happens here.
        Optional<PropertyBlock> found = objects.findProperty(object, property);
        if (found.isEmpty()) {
            return objects.propertyDefault(property);
        }
        PropertyBlock block = found.get();
        return block.length() == 1 ? memory.readByte(block.dataAddress()) : memory.readWord(block.dataAddress());
    }

    private void putProperty(Instruction instruction, int object, int property, int value) {
        // [zm op:put_prop] The object must have the property. Only the least
        // significant byte is stored into a one-byte property, so -1 becomes
        // 255.
        PropertyBlock block = objects.findProperty(object, property).orElseThrow(
                () -> fail(instruction, "Object %d does not have property %d.".formatted(object, property)));
        if (block.length() == 1) {
            state.writeByte(block.dataAddress(), value);
        } else {
            state.writeWord(block.dataAddress(), value);
        }
    }

    private int nextProperty(Instruction instruction, int object, int property) {
        // [zm op:get_next_prop] Property 0 asks for the first; otherwise the
        // one after the given property, which must exist, and 0 at the end of
        // the list.
        List<PropertyBlock> properties = objects.properties(object);
        if (property == 0) {
            return properties.isEmpty() ? 0 : properties.getFirst().number();
        }
        for (int i = 0; i < properties.size(); i++) {
            if (properties.get(i).number() == property) {
                return i + 1 < properties.size() ? properties.get(i + 1).number() : 0;
            }
        }
        throw fail(instruction, "Object %d does not have property %d, so it has no next property."
                .formatted(object, property));
    }

    private void copyTable(int first, int second, int sizeWord) {
        // [zm op:copy_table] A second address of 0 means zero the bytes of the
        // first. Otherwise copy: safely, so that overlapping tables come out
        // right, when the size is positive; forward even if that corrupts the
        // source when it's negative, which Beyond Zork uses to fill an array.
        // The remarks record that copying always backward broke Journey's
        // menus, so the direction matters.
        int size = signed(sizeWord);
        int length = Math.abs(size);

        if (second == 0) {
            for (int i = 0; i < length; i++) {
                state.writeByte(first + i, 0);
            }
            return;
        }

        boolean forward = size < 0 || second <= first || second >= first + length;
        if (forward) {
            for (int i = 0; i < length; i++) {
                state.writeByte(second + i, memory.readByte(first + i));
            }
        } else {
            for (int i = length - 1; i >= 0; i--) {
                state.writeByte(second + i, memory.readByte(first + i));
            }
        }
    }

    private void scanTable(Instruction instruction, int[] a) {
        // [zm op:scan_table] Look for x among len fields of the table, storing
        // the address of the first match and branching, or 0 and not. The form
        // byte's top bit chooses words over bytes and the rest is the field
        // length, with $82 the default.
        int form = a.length > 3 ? a[3] : 0x82;
        int fieldLength = form & 0x7F;
        boolean words = (form & 0x80) != 0;

        for (int i = 0; i < a[2]; i++) {
            int address = a[1] + i * fieldLength;
            int value = words ? memory.readWord(address) : memory.readByte(address);
            if (value == a[0]) {
                store(instruction, address);
                branch(instruction, true);
                return;
            }
        }
        store(instruction, 0);
        branch(instruction, false);
    }

    private void tokenise(int[] a) {
        int textBuffer = a[0];
        int parse = a[1];
        int dictionaryAddress = a.length > 2 ? a[2] : 0;
        boolean keepUnknownSlots = a.length > 3 && a[3] != 0;

        // [zm op:tokenise] Lexical analysis of a text buffer as the read opcode
        // lays it out, which is the Version 5 layout, since the opcode exists
        // only from Version 5: a count in byte 1 and the characters from byte 2.
        int length = memory.readByte(textBuffer + 1);
        byte[] characters = memory.copyOf(textBuffer + 2, length);

        // [zm op:tokenise] The game's own dictionary unless another is named. A
        // user dictionary is read afresh each time, since [zm 13.6] the point
        // of one is that the game can alter it in play, for instance when the
        // player names things.
        DictionaryTable table = dictionaryAddress == 0
                ? dictionary
                : new DictionaryTable(memory, dictionaryAddress, text, encoder);

        writeParseTable(parse, characters, 2, table, keepUnknownSlots);
    }

    /**
     * [zm 13.6.3] and [zm op:read] Writes the parse table for a text.
     *
     * <p>Byte 0 of the parse buffer holds the most words it can take. The count
     * found goes in byte 1, and then a 4-byte block for each word: the byte
     * address of its dictionary entry or 0, its length in letters, and its
     * position in the text buffer, which is where {@code textOffset} comes in.
     * Words past the maximum are dropped rather than written beyond the buffer.
     * [zm op:tokenise] A word whose slot is kept still counts, as Frotz has it,
     * so that the slots line up with the words.
     */
    private void writeParseTable(int parse, byte[] characters, int textOffset, DictionaryTable table,
            boolean keepUnknownSlots) {
        int maxWords = memory.readByte(parse);
        List<Token> tokens = Lexer.analyze(characters, table);
        int count = Math.min(tokens.size(), maxWords);

        for (int i = 0; i < count; i++) {
            Token token = tokens.get(i);
            if (token.dictionaryAddress() == 0 && keepUnknownSlots) {
                continue;
            }
            int block = parse + 2 + 4 * i;
            state.writeWord(block, token.dictionaryAddress());
            state.writeByte(block + 2, token.length());
            state.writeByte(block + 3, textOffset + token.start());
        }
        state.writeByte(parse + 1, count);
    }

    private void encodeText(int textBuffer, int length, int from, int codedText) {
        // [zm op:encode_text] Encode length characters of the buffer, starting
        // at from, as a dictionary word at coded-text.
        byte[] encoded = encoder.encodeWord(memory.copyOf(textBuffer + from, length));
        for (int i = 0; i < encoded.length; i++) {
            state.writeByte(codedText + i, encoded[i]);
        }
    }

    private void randomNumber(Instruction instruction, int rangeWord) {
        // [zm op:random] Positive: a value from 1 to range. Negative: seed with
        // that value and return 0. Zero: reseed as randomly as possible, and
        // return 0, which in a seeded session means a fresh point on the seeded
        // stream.
        int range = signed(rangeWord);
        if (range > 0) {
            store(instruction, random.next(range));
            return;
        }
        if (range < 0) {
            random.seed(-range);
        } else {
            random.seedRandomly();
        }
        store(instruction, 0);
    }

    private void printString(int address) {
        text.decodeZscii(address, output::print);
    }

    private void printObjectName(Instruction instruction, int object) {
        // [zm op:print_obj] The short name from the object's property table.
        // An invalid object should halt the interpreter, and does at the fatal
        // error level; below that, object 0 prints nothing.
        if (!objectExists(instruction, object)) {
            return;
        }

        // [zm 12.4] A length byte, then the name; no name at all if the length
        // is 0.
        int table = objects.propertyTableAddress(object);
        if (memory.readByte(table) != 0) {
            printString(table + 1);
        }
    }

    // [zm 15.3] An object operand of 0 is undefined behavior, and [zm A] the
    // most common bug in released games. Here it's an error at the current
    // level, and when that isn't fatal the operation is skipped and the caller
    // stores or branches as if the object had nothing: no parent, no children,
    // no attributes, no properties.
    private boolean objectExists(Instruction instruction, int object) {
        if (object != 0) {
            return true;
        }
        reportRuntimeError(instruction, "object 0 is not an object");
        return false;
    }

    private boolean attributeExists(Instruction instruction, int attribute) {
        if (attribute < objects.attributeCount()) {
            return true;
        }
        reportRuntimeError(instruction,
                "attribute %d is outside 0 to %d".formatted(attribute, objects.attributeCount() - 1));
        return false;
    }

    private void reportRuntimeError(Instruction instruction, String message) {
        switch (errorLevel) {
            case FATAL -> throw fail(instruction, message);
            case NEVER -> {
                return;
            }
            case REPORT_ONCE -> {
                if (!reportedKinds.add(instruction.name() + ": " + message)) {
                    return;
                }
            }
            case REPORT_ALL -> { }
        }
        runtimeErrors.add("At %04X, %s: %s".formatted(instruction.address(), instruction, message));
    }

    private static void requireNonZeroDivisor(Instruction instruction, int divisor) {
        if (divisor == 0) {
            throw fail(instruction, "Division by zero.");
        }
    }

    private static HaltException fail(Instruction instruction, String message) {
        return new HaltException("At %04X, %s: %s".formatted(instruction.address(), instruction, message));
    }

    // [zm 2.2] The top bit is the sign bit.
    private static int signed(int value) {
        return (short) value;
    }
}
