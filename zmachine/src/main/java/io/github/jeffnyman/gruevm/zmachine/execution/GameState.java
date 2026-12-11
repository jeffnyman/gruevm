package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.instructions.Instruction;
import io.github.jeffnyman.gruevm.zmachine.instructions.RoutineHeader;
import io.github.jeffnyman.gruevm.zmachine.saves.SavedFrame;
import io.github.jeffnyman.gruevm.zmachine.saves.SavedState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Everything about a running game that isn't in its memory: the program
 * counter, the value stack, and the chain of call frames.
 *
 * <p>[zm 6] Values are words, held here as ints from 0 to $FFFF. Writes to
 * memory go through here so that [zm 1.1.1] a game can't write to static
 * memory.
 */
public final class GameState {
    /** The most words the value stack may hold before it counts as overflowed. */
    public static final int MAX_STACK_WORDS = 65536;

    private static final int FLAGS_2 = 0x10;

    private final ZMemory memory;
    private final StoryHeader header;
    private final byte[] originalDynamicMemory;
    private final List<CallFrame> frames = new ArrayList<>();
    private int[] stack = new int[1024];
    private int stackSize;
    private int programCounter;

    /** The state at the start of the story in {@code memory}. */
    public GameState(ZMemory memory, StoryHeader header) {
        this.memory = Objects.requireNonNull(memory, "memory");
        this.header = Objects.requireNonNull(header, "header");

        // [zm 6.1.3] A restart restores dynamic memory from the original story
        // file, so a copy is kept from before anything ran.
        originalDynamicMemory = memory.copyOf(0, header.staticMemoryBase());
        start();
    }

    /** The story's memory. */
    public ZMemory memory() {
        return memory;
    }

    /** Dynamic memory as it was before the game ran. */
    public byte[] originalDynamicMemory() {
        return originalDynamicMemory.clone();
    }

    /** The address of the next instruction. */
    public int programCounter() {
        return programCounter;
    }

    /** Moves the program counter. */
    public void setProgramCounter(int address) {
        programCounter = address;
    }

    /** The routine running now. */
    public CallFrame currentFrame() {
        return frames.getLast();
    }

    /** The call chain, outermost first. */
    public List<CallFrame> frames() {
        return List.copyOf(frames);
    }

    /** How deep the call chain is, counting the starting frame as 1, which is also what catch stores. */
    public int frameNumber() {
        return frames.size();
    }

    /** The whole value stack, bottom first. */
    public int[] stack() {
        return Arrays.copyOf(stack, stackSize);
    }

    /** How many values the current routine has on the stack. */
    public int stackDepth() {
        return stackSize - currentFrame().stackBase();
    }

    /**
     * [zm 4.2.2] Reads a variable: 0 pops the stack, 1 to 15 are the current
     * routine's locals, and 16 to 255 are the globals.
     */
    public int readVariable(int number) {
        if (number == 0) {
            return pop();
        }
        return number < 16 ? readLocal(number) : readGlobal(number);
    }

    /** [zm 4.2.2] Writes a variable, where 0 pushes onto the stack. */
    public void writeVariable(int number, int value) {
        if (number == 0) {
            push(value);
        } else if (number < 16) {
            writeLocal(number, value);
        } else {
            writeGlobal(number, value);
        }
    }

    /** [zm 6.3.4] Reads a variable by reference, where 0 is the top of the stack, left in place. */
    public int readVariableInPlace(int number) {
        return number == 0 ? peek() : readVariable(number);
    }

    /** [zm 6.3.4] Writes a variable by reference, where 0 replaces the top of the stack. */
    public void writeVariableInPlace(int number, int value) {
        if (number == 0) {
            requireStackValue();
            stack[stackSize - 1] = value & 0xFFFF;
        } else {
            writeVariable(number, value);
        }
    }

    /** Pushes a value onto the stack. */
    public void push(int value) {
        if (stackSize >= MAX_STACK_WORDS) {
            throw new HaltException("The stack has overflowed its " + MAX_STACK_WORDS + " words.");
        }
        if (stackSize == stack.length) {
            stack = Arrays.copyOf(stack, stack.length * 2);
        }
        stack[stackSize++] = value & 0xFFFF;
    }

    /**
     * Pops the top of the stack.
     *
     * @throws HaltException if the current routine has nothing on the stack
     */
    public int pop() {
        requireStackValue();
        return stack[--stackSize];
    }

    /**
     * The top of the stack, left there.
     *
     * @throws HaltException if the current routine has nothing on the stack
     */
    public int peek() {
        requireStackValue();
        return stack[stackSize - 1];
    }

    /** Whether the current routine has anything on the stack to pop. */
    public boolean hasStackValue() {
        return stackSize > currentFrame().stackBase();
    }

    /** [zm 6.2] Reads global variable {@code number}, from 16 to 255. */
    public int readGlobal(int number) {
        return memory.readWord(globalAddress(number));
    }

    /** [zm 6.2] Writes global variable {@code number}, from 16 to 255. */
    public void writeGlobal(int number, int value) {
        memory.writeWord(globalAddress(number), value);
    }

    /**
     * [zm 6.4] Calls the routine at {@code packedAddress} with {@code arguments},
     * returning to {@code returnAddress} and storing the result in
     * {@code storeVariable}, or nowhere if that's {@link Instruction#NONE}.
     *
     * <p>[zm 6.4.3] A call to address 0 does nothing and returns false.
     */
    public void callRoutine(int packedAddress, int[] arguments, int storeVariable, int returnAddress) {
        if (packedAddress == 0) {
            if (storeVariable != Instruction.NONE) {
                writeVariable(storeVariable, 0);
            }
            programCounter = returnAddress;
            return;
        }

        if (frames.size() >= MAX_STACK_WORDS / 4) {
            throw new HaltException("The call stack has overflowed.");
        }

        int address = header.unpackRoutineAddress(packedAddress);
        RoutineHeader routine = RoutineHeader.read(memory, header.version(), address);

        // [zm 6.4.4] The locals start from the header, and the arguments
        // overwrite as many of them as there are both of.
        int[] locals = new int[routine.localCount()];
        for (int i = 0; i < locals.length; i++) {
            locals[i] = i < arguments.length ? arguments[i] & 0xFFFF : routine.initialLocals().get(i);
        }

        // [zm 6.3.1] The stack is empty as far as the new routine is concerned,
        // which the frame records as its base.
        frames.add(new CallFrame(returnAddress, storeVariable, locals, arguments.length, stackSize));
        programCounter = routine.codeAddress();
    }

    /**
     * [zm 6.4] Returns {@code value} from the current routine.
     *
     * @throws HaltException if the current routine is the one the game started
     *     in, which has nowhere to return to
     */
    public void returnValue(int value) {
        if (frames.size() == 1) {
            throw new HaltException("The game's starting routine cannot return.");
        }

        CallFrame frame = frames.removeLast();
        stackSize = frame.stackBase();
        programCounter = frame.returnAddress();

        // Stored after the frame is gone, so that a store to the stack pushes
        // onto the caller's stack rather than the discarded one.
        if (frame.storeVariable() != Instruction.NONE) {
            writeVariable(frame.storeVariable(), value);
        }
    }

    /**
     * [zm op:throw] Discards frames down to {@code frameNumber}, as catch gave
     * it, and returns {@code value} from that one.
     */
    public void throwTo(int frameNumber, int value) {
        if (frameNumber < 1 || frameNumber > frames.size()) {
            throw new HaltException("There is no stack frame %d to throw to; the chain is %d deep."
                    .formatted(frameNumber, frames.size()));
        }
        while (frames.size() > frameNumber) {
            stackSize = frames.removeLast().stackBase();
        }
        returnValue(value);
    }

    /** [zm op:check_arg_count] Whether the caller supplied argument {@code number}, counting from 1. */
    public boolean argumentWasSupplied(int number) {
        return number >= 1 && number <= currentFrame().argumentCount();
    }

    /**
     * Writes a byte of dynamic memory.
     *
     * @throws HaltException if the address is in static memory
     */
    public void writeByte(int address, int value) {
        requireDynamic(address);
        memory.writeByte(address, value);
    }

    /**
     * Writes a word of dynamic memory.
     *
     * @throws HaltException if either byte is in static memory
     */
    public void writeWord(int address, int value) {
        requireDynamic(address);
        requireDynamic(address + 1);
        memory.writeWord(address, value);
    }

    /**
     * [zm op:restart] Dynamic memory back as it was loaded, except for the
     * transcript and fixed-pitch bits of Flags 2, and the game started again.
     */
    public void restart() {
        int flags2 = memory.readWord(FLAGS_2);
        for (int address = 0; address < originalDynamicMemory.length; address++) {
            memory.writeByte(address, originalDynamicMemory[address]);
        }
        memory.writeWord(FLAGS_2, flags2);
        start();
    }

    /** [zm 6.1.1] Captures the entire state of play as a copy. */
    public SavedState snapshot() {
        var saved = new ArrayList<SavedFrame>(frames.size());
        for (CallFrame frame : frames) {
            saved.add(new SavedFrame(frame.returnAddress(),
                    frame.storeVariable() == Instruction.NONE ? SavedFrame.DISCARD : frame.storeVariable(),
                    frame.locals(), frame.argumentCount(), frame.stackBase()));
        }
        return new SavedState(memory.copyOf(0, originalDynamicMemory.length), programCounter, saved, stack());
    }

    /**
     * [zm 6.1.2] Writes a saved state of play back, except for Flags 2, which
     * stays as the player has it.
     *
     * @throws IllegalArgumentException if the state's dynamic memory isn't
     *     this story's size, or its call chain is empty or doesn't fit its
     *     stack
     */
    public void restore(SavedState saved) {
        Objects.requireNonNull(saved, "saved");
        byte[] dynamic = saved.dynamicMemory();
        int[] values = saved.stack();

        if (dynamic.length != originalDynamicMemory.length) {
            throw new IllegalArgumentException("The saved game has %d bytes of dynamic memory, but this story has %d."
                    .formatted(dynamic.length, originalDynamicMemory.length));
        }
        if (saved.frames().isEmpty()) {
            throw new IllegalArgumentException("The saved game has no call chain.");
        }
        for (SavedFrame frame : saved.frames()) {
            if (frame.stackBase() > values.length || frame.locals().length > 15) {
                throw new IllegalArgumentException("The saved game's call chain does not fit its stack.");
            }
        }

        int flags2 = memory.readWord(FLAGS_2);
        for (int address = 0; address < dynamic.length; address++) {
            memory.writeByte(address, dynamic[address]);
        }
        memory.writeWord(FLAGS_2, flags2);

        stack = Arrays.copyOf(values, Math.max(1024, values.length));
        stackSize = values.length;
        frames.clear();
        for (SavedFrame frame : saved.frames()) {
            frames.add(new CallFrame(frame.returnAddress(),
                    frame.storeVariable() == SavedFrame.DISCARD ? Instruction.NONE : frame.storeVariable(),
                    frame.locals(), frame.argumentCount(), frame.stackBase()));
        }
        programCounter = saved.programCounter();
    }

    // [zm 5.4] In Version 6 the game begins by calling the main routine.
    // [zm 5.5] Everywhere else it begins at the initial program counter, in an
    // environment with no locals. Either way, that first frame can never be
    // returned from.
    private void start() {
        stackSize = 0;
        frames.clear();
        frames.add(new CallFrame(0, Instruction.NONE, new int[0], 0, 0));
        if (header.version() == 6) {
            callRoutine(header.initialProgramCounter(), new int[0], Instruction.NONE, 0);
            frames.removeFirst();
        } else {
            programCounter = header.initialProgramCounter();
        }
    }

    private int readLocal(int number) {
        requireLocal(number);
        return currentFrame().locals()[number - 1];
    }

    private void writeLocal(int number, int value) {
        requireLocal(number);
        currentFrame().locals()[number - 1] = value & 0xFFFF;
    }

    // [zm 4.2.2] It's illegal to refer to a local the routine doesn't have,
    // and there may be none at all.
    private void requireLocal(int number) {
        int count = currentFrame().locals().length;
        if (number > count) {
            throw new HaltException(
                    "Local variable %d does not exist; the current routine has %d.".formatted(number, count));
        }
    }

    // [zm 6.2] Word n - 16 of the table, for variable n from $10 to $FF.
    private int globalAddress(int number) {
        if (number < 16 || number > 255) {
            throw new IllegalArgumentException("Global variables are numbered 16 to 255: " + number);
        }
        return header.globalVariablesAddress() + (number - 16) * 2;
    }

    private void requireStackValue() {
        if (!hasStackValue()) {
            throw new HaltException("The stack is empty for the current routine.");
        }
    }

    private void requireDynamic(int address) {
        if (address >= header.staticMemoryBase()) {
            throw new HaltException(
                    "Address %04X is in static memory, which a game may not write; dynamic memory ends at %04X."
                            .formatted(address, header.staticMemoryBase()));
        }
    }
}
