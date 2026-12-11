package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.core.blorb.BlorbFile;
import io.github.jeffnyman.gruevm.core.blorb.GameIdentifier;
import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.zmachine.InterpreterNumber;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.instructions.Branch;
import io.github.jeffnyman.gruevm.zmachine.instructions.Instruction;
import io.github.jeffnyman.gruevm.zmachine.instructions.InstructionDecoder;
import io.github.jeffnyman.gruevm.zmachine.instructions.Operand;
import io.github.jeffnyman.gruevm.zmachine.instructions.OperandType;
import io.github.jeffnyman.gruevm.zmachine.input.CommandFile;
import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.input.InputTimer;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.input.LineInputRequest;
import io.github.jeffnyman.gruevm.zmachine.input.MouseClick;
import io.github.jeffnyman.gruevm.zmachine.input.TerminatingCharacters;
import io.github.jeffnyman.gruevm.zmachine.lexing.DictionaryTable;
import io.github.jeffnyman.gruevm.zmachine.lexing.Lexer;
import io.github.jeffnyman.gruevm.zmachine.lexing.Token;
import io.github.jeffnyman.gruevm.zmachine.objects.ObjectTable;
import io.github.jeffnyman.gruevm.zmachine.objects.PropertyBlock;
import io.github.jeffnyman.gruevm.zmachine.saves.AuxiliaryFileName;
import io.github.jeffnyman.gruevm.zmachine.saves.Quetzal;
import io.github.jeffnyman.gruevm.zmachine.saves.SavedGameException;
import io.github.jeffnyman.gruevm.zmachine.saves.SavedState;
import io.github.jeffnyman.gruevm.zmachine.saves.UndoHistory;
import io.github.jeffnyman.gruevm.zmachine.screen.Display;
import io.github.jeffnyman.gruevm.zmachine.screen.Screen;
import io.github.jeffnyman.gruevm.zmachine.screen.ScreenCapability;
import io.github.jeffnyman.gruevm.zmachine.screen.ScreenColor;
import io.github.jeffnyman.gruevm.zmachine.screen.ScreenModel;
import io.github.jeffnyman.gruevm.zmachine.screen.WindowedScreenModel;
import io.github.jeffnyman.gruevm.zmachine.screen.ZWindow;
import io.github.jeffnyman.gruevm.zmachine.sound.Sound;
import io.github.jeffnyman.gruevm.zmachine.sound.SoundModel;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import io.github.jeffnyman.gruevm.zmachine.streams.OutputStreams;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextEncoder;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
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
 * Pictures aren't here yet, so a Version 6 game is told there are none, and
 * Arcturus's picture band isn't either: draw_image stops the run with an
 * {@link UnsupportedOperationException} that names it, rather than guessing.
 */
public final class Interpreter {
    // [zm 11.1] Flags 1 in Versions 1 to 3.
    private static final int TIME_STATUS_LINE = 1 << 1;
    private static final int TANDY = 1 << 3;
    private static final int STATUS_LINE_UNAVAILABLE = 1 << 4;
    private static final int SCREEN_SPLITTING_AVAILABLE = 1 << 5;
    private static final int VARIABLE_PITCH_FONT_DEFAULT = 1 << 6;

    // [zm 11.1] Flags 1 from Version 4.
    private static final int COLORS_AVAILABLE = 1 << 0;
    private static final int PICTURES_AVAILABLE = 1 << 1;
    private static final int BOLDFACE_AVAILABLE = 1 << 2;
    private static final int ITALIC_AVAILABLE = 1 << 3;
    private static final int FIXED_SPACE_AVAILABLE = 1 << 4;
    private static final int SOUND_EFFECTS_AVAILABLE = 1 << 5;
    private static final int TIMED_INPUT_AVAILABLE = 1 << 7;

    // [zm 11.1] Flags 2.
    private static final int WANTS_PICTURES = 1 << 3;
    private static final int WANTS_MOUSE = 1 << 5;
    private static final int WANTS_SOUND_EFFECTS = 1 << 7;
    private static final int WANTS_MENUS = 1 << 8;

    // [zm 11.1.7.4] Flags 3.
    private static final int WANTS_TRANSPARENCY = 1;

    private final ZMemory memory;
    private final StoryHeader header;
    private final Display display;
    private final ScreenModel screenModel;
    private final WindowedScreenModel windows;
    private final OutputStreams streams;
    private final Output output;
    private final InterpreterNumber interpreterNumber;
    private final boolean tandy;
    private final ZMachineRandom random;
    private final Input input;
    private final FileChooser files;
    private final SoundModel sound;
    private final ZTextDecoder text;
    private final ZTextEncoder encoder;
    private final UnicodeTranslationTable extraCharacters;
    private final ObjectTable objects;
    private final DictionaryTable dictionary;
    private final InstructionDecoder decoder;
    private final GameState state;
    private final List<String> runtimeErrors = new ArrayList<>();
    private final Set<String> reportedKinds = new HashSet<>();
    private final UndoHistory undo = new UndoHistory();
    private ErrorLevel errorLevel = ErrorLevel.REPORT_ONCE;
    private boolean quit;
    private CommandFile commandFile;

    // The read_char whose timer last ended a replayed read, by address, or -1:
    // the game looping straight back to it gets the file's key without another
    // interval, the burned one having been the typing time.
    private int replayNimbleAt = -1;
    private MouseClick lastClick;
    private int mouseWindow;
    private long instructionsExecuted;

    // [zm 6.1.1.3] How many interrupt routines are running, inside which
    // saving is illegal.
    private int interruptDepth;

    /**
     * An interpreter for the story in {@code memory}, showing it on
     * {@code screen}, reading from {@code input}, and drawing random numbers
     * from {@code random}, with no files, as the IBM PC.
     */
    public Interpreter(ZMemory memory, Screen screen, Input input, ZMachineRandom random) {
        this(memory, screen, input, random, FileChooser.NONE, null, false);
    }

    /**
     * An interpreter for the story in {@code memory}.
     *
     * @param screen where the game is shown
     * @param input where the player's keypresses come from
     * @param random where random numbers come from
     * @param files where transcripts, records of commands, and files of
     *     commands to play are found
     * @param interpreterNumber [zm 11.1.3] the machine the game is told it's
     *     running on, or null for the usual one
     * @param tandy [zm 11.1] whether to set the Tandy bit, which a few early
     *     games read to change their banner or tone down their prose
     */
    public Interpreter(ZMemory memory, Screen screen, Input input, ZMachineRandom random, FileChooser files,
            InterpreterNumber interpreterNumber, boolean tandy) {
        this(memory, screen, input, random, files, Sound.NONE, interpreterNumber, tandy);
    }

    /**
     * An interpreter for the story in {@code memory}, making sound through
     * {@code sound}; the other parameters are as for the constructor without
     * it.
     */
    public Interpreter(ZMemory memory, Screen screen, Input input, ZMachineRandom random, FileChooser files,
            Sound sound, InterpreterNumber interpreterNumber, boolean tandy) {
        this.memory = Objects.requireNonNull(memory, "memory");
        this.input = Objects.requireNonNull(input, "input");
        this.random = Objects.requireNonNull(random, "random");
        this.files = Objects.requireNonNull(files, "files");
        this.interpreterNumber = interpreterNumber;
        this.tandy = tandy;
        header = new StoryHeader(memory);
        this.sound = new SoundModel(Objects.requireNonNull(sound, "sound"), header.version());
        // [zm 8.8] Version 6 has a screen model of its own; every other
        // version shares one.
        if (header.version() == 6) {
            windows = new WindowedScreenModel(screen, header, memory);
            // [zm 8.8.3.2.2.1] The interpreter number is 6, so the Zork Zero
            // rule applies to that one story.
            windows.setZorkZeroInterruptOrder(header.release() == 393 && header.serialCode().equals("890714"));
            windows.setNewlineInterrupt(routine -> callInterrupt(routine));
            screenModel = null;
            display = windows;
        } else {
            screenModel = new ScreenModel(screen, header, memory);
            windows = null;
            display = screenModel;
        }
        text = new ZTextDecoder(memory, header);
        encoder = ZTextEncoder.forStory(header, memory);
        extraCharacters = UnicodeTranslationTable.forStory(header, memory);
        objects = new ObjectTable(memory, header, text);
        dictionary = DictionaryTable.standard(memory, header, text, encoder);
        decoder = new InstructionDecoder(memory, header, text);
        state = new GameState(memory, header);
        streams = new OutputStreams(display, state, header, extraCharacters, files);
        output = streams;
        resetMouse();
        describeInterpreterInHeader();

        // [zm 8.3] A Version 6 interpreter going under the Amiga number must
        // give all windows one pair of colors when running Infocom's games, and
        // change every window's text when either color changes, as the Amiga's
        // palette did. Infocom's Version 6 games are the ones with serial
        // numbers from the 1980s.
        if (windows != null && interpreterNumber() == InterpreterNumber.AMIGA
                && header.serialCode().startsWith("8")) {
            windows.setSharedColors(true);
        }
    }

    /** The story's header. */
    public StoryHeader header() {
        return header;
    }

    /** [zm 10.2] Which input stream is current: 0 for the keyboard or 1 for a file of commands. */
    public int inputStream() {
        return commandFile == null ? 0 : 1;
    }

    /**
     * [zm 10.2.2] Plays commands from {@code commands} for as long as they
     * last, as if the game had selected input stream 1, which lets a whole
     * game be run from a script. The format is the one {@link CommandFile}
     * describes.
     */
    public void playCommands(Reader commands) {
        Objects.requireNonNull(commands, "commands");
        closeCommandFile();
        commandFile = new CommandFile(commands, extraCharacters);
    }

    /** The screen as the game sees it, whichever model the version uses. */
    public Display display() {
        return display;
    }

    /** [zm 8.7] The screen model of Versions 1 to 5, 7, and 8, or null in Version 6. */
    public ScreenModel screenModel() {
        return screenModel;
    }

    /** [zm 8.8] The screen model of Version 6, or null in the other versions. */
    public WindowedScreenModel windows() {
        return windows;
    }

    /** [zm 7] The output streams. */
    public OutputStreams streams() {
        return streams;
    }

    /**
     * [zm 11.1.3] The machine the game is told it's running on: the one asked
     * for, or else the IBM PC, or the DEC-20 for a Version 6 game on a screen
     * without pictures, which is every screen so far. Infocom's Version 6 games
     * take an IBM PC to have pictures.
     */
    public InterpreterNumber interpreterNumber() {
        if (interpreterNumber != null) {
            return interpreterNumber;
        }
        return header.version() == 6 ? InterpreterNumber.DEC_SYSTEM_20 : InterpreterNumber.IBM_PC;
    }

    /** The program counter, stack, and call frames. */
    public GameState state() {
        return state;
    }

    /** The decoder the interpreter reads instructions with. */
    public InstructionDecoder decoder() {
        return decoder;
    }

    /** [zm 9] The sound model. */
    public SoundModel sound() {
        return sound;
    }

    /**
     * [zm 9.1] Takes sounds from a resource file.
     *
     * @throws IllegalArgumentException if [blorb 6] the file names another
     *     game
     */
    public void useResources(BlorbFile blorb) {
        Objects.requireNonNull(blorb, "blorb");
        GameIdentifier id = blorb.gameIdentifier().orElse(null);
        if (id != null && (id.release() != header.release() || !id.serial().equals(header.serialCode())
                || id.checksum() != header.checksum())) {
            throw new IllegalArgumentException(
                    "The resource file belongs to release %d serial %s, not to release %d serial %s."
                            .formatted(id.release(), id.serial(), header.release(), header.serialCode()));
        }

        sound.loadResources(blorb);
        describeInterpreterInHeader();
    }

    /** [zm op:save_undo] The states the game has asked to be able to go back to. */
    public UndoHistory undo() {
        return undo;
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

        // [zm 9.4.4] A sound that ended by itself has a routine to call, which
        // happens between instructions, as an interrupt routine.
        if (sound.hasPendingEvents()) {
            for (int routine : sound.update()) {
                callInterrupt(routine);
            }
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
        // [zm 7.4] The game may have set or cleared the transcript bit directly
        // since the last instruction, and stream 2 must agree with it before
        // anything is printed.
        if (!streams.syncWithHeader()) {
            reportRuntimeError(instruction, "no transcript file is available");
        }

        // [zm 8.8] Version 6 has a screen model of its own, so its versions of
        // the screen opcodes come first.
        if (windows != null && executeWindowed(instruction, a)) {
            return;
        }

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
            case QUIT -> {
                // [zm op:quit] The only legal way to stop, since the starting
                // routine can't return. Whatever is still buffered is shown
                // and written first, and the screen gets its last look.
                streams.flush();
                display.finish();
                sound.stopAll();
                quit = true;
            }
            case RESTART -> {
                // [zm op:restart] Everything back to the start except the
                // transcript and fixed-pitch bits of Flags 2, which the state
                // preserves, and then [zm 6.1.3] the interpreter's own header
                // fields are set again and the screen is as at the start of a
                // game.
                state.restart();
                display.reset();
                streams.reset();
                sound.stopAll();
                resetMouse();
                describeInterpreterInHeader();
            }
            // [zm op:nop] Never used by any Infocom game, apparently.
            case NOP -> { }
            // [zm op:show_status] Redraws the Version 3 status line, and is to
            // be treated as a nop where it appears by accident in later
            // versions.
            case SHOW_STATUS -> showStatusLine(instruction);

            // Input.
            case SREAD, AREAD -> read(instruction, a);
            case READ_CHAR -> readChar(instruction, a);
            case INPUT_STREAM -> selectInputStream(instruction, a[0]);

            // The screen. [zm 8.7] Versions 1 to 5, 7, and 8.
            case SPLIT_WINDOW -> screenModel.splitWindow(a[0]);
            case SET_WINDOW -> {
                // [zm op:set_window] Only 0 and 1 exist before Version 6.
                if (a[0] > ScreenModel.UPPER) {
                    reportRuntimeError(instruction, "there is no window " + a[0]);
                } else {
                    screenModel.setWindow(a[0]);
                }
            }
            case ERASE_WINDOW -> {
                if (!screenModel.eraseWindow(signed(a[0]))) {
                    reportRuntimeError(instruction, "there is no window " + signed(a[0]));
                }
            }
            case ERASE_LINE -> {
                // [zm op:erase_line] Versions 4 and 5: only a value of 1 does
                // anything.
                if (a[0] == 1) {
                    screenModel.eraseLine();
                }
            }
            case SET_CURSOR -> {
                if (!screenModel.setCursor(signed(a[0]), signed(a[1]))) {
                    reportRuntimeError(instruction, "row %d, column %d is outside the upper window"
                            .formatted(signed(a[0]), signed(a[1])));
                }
            }
            case GET_CURSOR -> {
                // [zm op:get_cursor] Row into word 0, column into word 1.
                int[] cursor = screenModel.cursor();
                state.writeWord(a[0], cursor[0]);
                state.writeWord(a[0] + 2, cursor[1]);
            }
            case SET_TEXT_STYLE -> {
                if ((a[0] & ~0x0F) != 0) {
                    reportRuntimeError(instruction, a[0] + " is not a text style");
                }
                display.setTextStyle(a[0]);
            }
            // [zm op:buffer_mode] 1 is on, 0 is off, and anything else is taken
            // as on, as Frotz takes it.
            case BUFFER_MODE -> display.setBuffering(a[0] != 0);
            case SET_COLOUR -> {
                if (!screenModel.setColors(ScreenColor.of(signed(a[0])), ScreenColor.of(signed(a[1])))) {
                    reportRuntimeError(instruction, "colors %d and %d are not both available in this version"
                            .formatted(signed(a[0]), signed(a[1])));
                }
            }
            case SET_TRUE_COLOUR -> {
                if (!screenModel.setTrueColors(signed(a[0]), signed(a[1]))) {
                    reportRuntimeError(instruction, "true colors %d and %d are not both available in this version"
                            .formatted(signed(a[0]), signed(a[1])));
                }
            }
            case SET_FONT -> store(instruction, screenModel.setFont(a[0]));
            case PRINT_TABLE -> printTable(a);
            // [zm op:print_unicode] [zm 7.5] To every stream, each in its own
            // form.
            case PRINT_UNICODE -> streams.printUnicode((char) a[0]);
            case OUTPUT_STREAM -> selectOutputStream(instruction, a);
            case CHECK_UNICODE -> checkUnicode(instruction, a[0]);
            // [zm 14.2.1] Extended opcodes from 30 up are ignored.
            case UNKNOWN -> { }

            // Saved games and undo.
            case SAVE -> save(instruction, a);
            case RESTORE -> restore(instruction, a);
            case SAVE_UNDO -> saveUndo(instruction);
            case RESTORE_UNDO -> restoreUndo(instruction);

            case SOUND_EFFECT -> soundEffect(instruction, a);

            // [zm 8.8] The rest of the Version 6 screen. These opcodes exist
            // only in Version 6, so the windowed model is there.
            // [zm 8.8.6] The game was told there are no pictures. Zork Zero
            // draws them anyway, so the honest thing is to do nothing, as an
            // interpreter without graphics always has.
            case DRAW_PICTURE, ERASE_PICTURE -> { }
            case PICTURE_DATA -> pictureData(instruction, a);
            // [zm op:picture_table] Advance warning of pictures to come, which
            // an interpreter may use to cache them and this one has no need to.
            case PICTURE_TABLE -> { }
            case SET_MARGINS -> {
                if (!windows.setMargins(signed(a[0]), arg(a, 1), windowArg(a, 2))) {
                    reportRuntimeError(instruction, "there is no window " + windowArg(a, 2));
                }
            }
            case MOVE_WINDOW -> {
                if (!windows.moveWindow(signed(a[0]), arg(a, 1), arg(a, 2))) {
                    reportRuntimeError(instruction, "there is no window " + signed(a[0]));
                }
            }
            case WINDOW_SIZE -> {
                if (!windows.windowSize(signed(a[0]), arg(a, 1), arg(a, 2))) {
                    reportRuntimeError(instruction, "there is no window " + signed(a[0]));
                }
            }
            case WINDOW_STYLE -> {
                if (!windows.windowStyle(signed(a[0]), arg(a, 1), arg(a, 2))) {
                    reportRuntimeError(instruction, "there is no window " + signed(a[0]));
                }
            }
            case GET_WIND_PROP -> {
                Integer property = windows.property(signed(a[0]), signed(a[1]));
                if (property == null) {
                    reportRuntimeError(instruction,
                            "window %d has no property %d".formatted(signed(a[0]), signed(a[1])));
                }
                store(instruction, property == null ? 0 : property & 0xFFFF);
            }
            case PUT_WIND_PROP -> {
                if (!windows.putProperty(signed(a[0]), signed(a[1]), arg(a, 2))) {
                    reportRuntimeError(instruction,
                            "property %d of window %d cannot be written".formatted(signed(a[1]), signed(a[0])));
                }
            }
            case SCROLL_WINDOW -> {
                if (!windows.scrollWindow(signed(a[0]), arg(a, 1))) {
                    reportRuntimeError(instruction, "there is no window " + signed(a[0]));
                }
            }
            case READ_MOUSE -> {
                // [zm op:read_mouse] The last click's y, x, and buttons, and a
                // menu word that is always 0 since [zm 10.4] there are no menus.
                state.writeWord(a[0], lastClick == null ? 0 : lastClick.y());
                state.writeWord(a[0] + 2, lastClick == null ? 0 : lastClick.x());
                state.writeWord(a[0] + 4, lastClick == null ? 0 : lastClick.buttons());
                state.writeWord(a[0] + 6, 0);
            }
            // [zm op:mouse_window] Clicks outside this window are not
            // reported; -1 lifts the restriction.
            case MOUSE_WINDOW -> mouseWindow = signed(a[0]);
            // [zm 10.4.1.1] Menus are not offered, and the branch says the
            // menu was not made.
            case MAKE_MENU -> branch(instruction, false);
            case PRINT_FORM -> printForm(a[0]);
            // [zm 8.8.7] An interpreter is free to ignore this and act as if
            // buffering is always 0, which is the old state returned.
            case BUFFER_SCREEN -> store(instruction, 0);

            default -> throw notImplemented(instruction);
        }
    }

    // [zm 8.8] The screen opcodes as Version 6 has them, with a window operand
    // where the other versions have none.
    private boolean executeWindowed(Instruction instruction, int[] a) {
        switch (instruction.opcode()) {
            case SPLIT_WINDOW -> windows.splitWindow(signed(a[0]));
            case SET_WINDOW -> {
                if (!windows.setWindow(signed(a[0]))) {
                    reportRuntimeError(instruction, "there is no window " + signed(a[0]));
                }
            }
            case ERASE_WINDOW -> {
                if (!windows.eraseWindow(signed(a[0]))) {
                    reportRuntimeError(instruction, "there is no window " + signed(a[0]));
                }
            }
            case ERASE_LINE -> windows.eraseLine(signed(a[0]));
            case SET_CURSOR -> {
                if (!windows.setCursor(signed(a[0]), arg(a, 1), windowArg(a, 2))) {
                    reportRuntimeError(instruction, "there is no window " + arg(a, 2));
                }
            }
            case GET_CURSOR -> {
                // [zm op:get_cursor] y into word 0, x into word 1.
                int[] cursor = windows.cursor();
                state.writeWord(a[0], cursor[0] & 0xFFFF);
                state.writeWord(a[0] + 2, cursor[1] & 0xFFFF);
            }
            case SET_TEXT_STYLE -> {
                if ((a[0] & ~0x0F) != 0) {
                    reportRuntimeError(instruction, a[0] + " is not a text style");
                }
                windows.setTextStyle(a[0]);
            }
            case BUFFER_MODE -> windows.setBuffering(a[0] != 0);
            case SET_COLOUR -> {
                if (!windows.setColors(ScreenColor.of(signed(a[0])), ScreenColor.of(signed(a[1])), windowArg(a, 2))) {
                    reportRuntimeError(instruction, "colors %d and %d cannot be set for window %d"
                            .formatted(signed(a[0]), signed(a[1]), windowArg(a, 2)));
                }
            }
            case SET_TRUE_COLOUR -> {
                if (!windows.setTrueColors(signed(a[0]), signed(a[1]), windowArg(a, 2))) {
                    reportRuntimeError(instruction, "true colors %d and %d cannot be set for window %d"
                            .formatted(signed(a[0]), signed(a[1]), windowArg(a, 2)));
                }
            }
            case SET_FONT -> store(instruction, windows.setFont(signed(a[0]), windowArg(a, 1)) & 0xFFFF);
            default -> {
                return false;
            }
        }
        return true;
    }

    private static UnsupportedOperationException notImplemented(Instruction instruction) {
        return new UnsupportedOperationException("At %04X, %s: %s is not implemented yet"
                .formatted(instruction.address(), instruction, instruction.name()));
    }

    private void read(Instruction instruction, int[] a) {
        // Etude, Andrew Plotkin's interpreter test, calls aread with the text
        // buffer alone, which the operand table allows, and a parse buffer
        // that was never given is the same as one given as 0.
        int textBuffer = a[0];
        int parse = a.length > 1 ? a[1] : 0;
        boolean early = header.version() <= 4;

        // [zm op:read] Byte 0 of the text buffer holds the most letters that
        // may be typed, plus one for the zero terminator in Versions 1 to 4.
        // The standard asks for a halt with a message when either buffer is
        // too small to be real, since that usually means an array before it
        // was overrun.
        int maxLength = early ? memory.readByte(textBuffer) - 1 : memory.readByte(textBuffer);
        if (maxLength < 1) {
            throw fail(instruction, ("The text buffer at %04X cannot hold a single character, which usually "
                    + "means an array before it was overrun.").formatted(textBuffer));
        }

        // [zm op:read] In Versions 5 and later a parse buffer of 0 means no
        // lexical analysis at all.
        boolean lexing = early || parse != 0;
        if (lexing && memory.readByte(parse) < 1) {
            throw fail(instruction, ("The parse buffer at %04X cannot hold a single word, which usually "
                    + "means an array before it was overrun.").formatted(parse));
        }

        // [zm op:read] In Versions 5 and later, a positive byte 1 is a count of
        // characters left over from an interrupted read, which the new input
        // continues from. The game redisplays them itself.
        var initial = new ArrayList<Integer>();
        if (!early) {
            int leftover = Math.min(memory.readByte(textBuffer + 1), maxLength);
            for (int i = 0; i < leftover; i++) {
                initial.add(memory.readByte(textBuffer + 2 + i));
            }
        }

        // [zm 10.5.1] In Versions 1 to 3 the status line is redisplayed before
        // input is accepted.
        showStatusLine(instruction);
        display.prepareForInput(inputStream() == 1);
        sound.inputHappened();

        var request = new LineInputRequest(maxLength, initial, TerminatingCharacters.read(memory, header),
                timer(a.length > 2 ? a[2] : 0, a.length > 3 ? a[3] : 0));
        boolean[] replayed = new boolean[1];
        LineInput line = readLine(request, replayed);
        display.inputEnded(replayed[0] ? null : line);

        // [zm op:read] The text is reduced to lower case, and [zm 10.7.2] only
        // characters defined for both input and output can be stored, so
        // anything else a source let through is dropped. Nothing above 255 can
        // appear, since [zm 3.8.1] no input code does, so a byte holds each.
        var typed = new ByteArrayOutputStream(line.text().size());
        for (int code : line.text()) {
            if (typed.size() == maxLength) {
                break;
            }
            if (Zscii.isDefinedForInputAndOutput(code)) {
                typed.write(Zscii.toLower(code, extraCharacters));
            }
        }
        byte[] characters = typed.toByteArray();

        // [zm op:read] Versions 1 to 4 store the text from byte 1 with a zero
        // terminator. Versions 5 and later store the count in byte 1 and the
        // text from byte 2, with no terminator.
        int offset = early ? 1 : 2;
        for (int i = 0; i < characters.length; i++) {
            state.writeByte(textBuffer + offset + i, characters[i] & 0xFF);
        }
        if (early) {
            state.writeByte(textBuffer + 1 + characters.length, 0);
        } else {
            state.writeByte(textBuffer + 1, characters.length);
        }

        // [zm op:read deviates] The standard says an interrupt routine
        // returning true erases all input, but the remarks on section 7 show a
        // timed-out command being continued from what was typed, and Frotz
        // keeps the text, which Beyond Zork and Zork Zero rely on through the
        // leftover count in byte 1. So the text stays, and only the terminator
        // says the read was cut short.
        if (lexing) {
            writeParseTable(parse, characters, offset, dictionary, false);
        }

        // [zm op:read] In Version 5 and later this is a store instruction
        // whose result is the terminating character: 13 for the enter key,
        // whatever the keyboard called it, and 0 for a timeout.
        if (!early) {
            store(instruction, line.terminator());
        }
    }

    private void readChar(Instruction instruction, int[] a) {
        // [zm op:read_char] The first operand must be 1, presumably for input
        // devices that were never built. Anything else, including no operand
        // at all as strictz tries, is an error in the game, and there's still
        // only the keyboard to read.
        if (a.length == 0 || a[0] != 1) {
            reportRuntimeError(instruction,
                    "the input device must be 1, not " + (a.length == 0 ? "omitted" : String.valueOf(a[0])));
        }

        InputTimer timer = timer(a.length > 1 ? a[1] : 0, a.length > 2 ? a[2] : 0);
        display.prepareForInput(inputStream() == 1);
        sound.inputHappened();
        store(instruction, readKey(timer, instruction.address()));
    }

    /**
     * [zm op:read] The timer for a read or read_char: only in Version 4 and
     * later, and only when both the time and the routine are supplied and
     * non-zero.
     */
    private InputTimer timer(int time, int routine) {
        if (header.version() < 4 || time == 0 || routine == 0) {
            return null;
        }
        return new InputTimer(time, () -> callInterrupt(routine));
    }

    /**
     * [zm op:read] Calls the interrupt routine in the middle of an input and
     * reports whether it returned true, meaning stop reading.
     *
     * <p>The routine runs to completion here, inside the instruction that's
     * waiting, by stepping the machine until the call chain is back to where
     * it was. The return address is the instruction after the read, which the
     * program counter already holds, and the result is pushed onto the
     * caller's stack and popped straight off again, which leaves the state
     * exactly as the read found it. A routine that quits or restarts the game
     * ends the input too, since there's nothing to continue.
     */
    private boolean callInterrupt(int routine) {
        int depth = state.frameNumber();
        state.callRoutine(routine, new int[0], 0, state.programCounter());

        // [zm 6.1.1.3] Saving is illegal inside an interrupt routine, so the
        // save opcodes need to know they're inside one.
        interruptDepth++;
        try {
            while (!quit && state.frameNumber() > depth) {
                step();
            }
        } finally {
            interruptDepth--;
        }
        if (quit || state.frameNumber() < depth) {
            return true;
        }
        return state.pop() != 0;
    }

    // [zm 10.2] From the file of commands while there is one, and from the
    // keyboard when it runs out, so that a script can hand the game back to
    // the player. replayed[0] says which it was.
    private LineInput readLine(LineInputRequest request, boolean[] replayed) {
        LineInput line;

        // A line read is a fresh sitting, whatever a keypress before it
        // burned, so its timer has its interval first.
        replayNimbleAt = -1;
        if (commandFile != null && commandFile.hasMore() && timerEndsReplayedRead(request.timer())) {
            // [zm op:read] The routine ended the read, so nothing was typed and
            // the terminator is 0.
            replayed[0] = true;
            return new LineInput(request.initial(), 0);
        }

        LineInput fromFile = commandFile == null ? null : commandFile.readLine(request);
        if (fromFile != null) {
            // [zm 7.1.1.1] Input is echoed to the screen. The keyboard does
            // that as the player types, but nobody typed this, so the
            // interpreter shows what the file said. [zm op:read] Only what the
            // file said, though: characters a game left in the buffer for an
            // interrupted command are the game's to redisplay, and Beyond Zork,
            // Zork Zero, and Shogun all do.
            for (int code : fromFile.text().subList(request.initial().size(), fromFile.text().size())) {
                display.print(code);
            }
            if (fromFile.terminator() == Zscii.NEWLINE) {
                display.print(Zscii.NEWLINE);
            }
            line = fromFile;
            replayed[0] = true;
            if (Zscii.isClick(line.terminator())) {
                noteClick(commandFile.lastClick());
            }
        } else {
            closeCommandFile();
            line = input.readLine(request);

            // [zm 10.3.4] A click outside the mouse window isn't reported, so a
            // command it ended goes on being typed.
            while (Zscii.isClick(line.terminator()) && !clickCounts(input.lastClick())) {
                line = input.readLine(new LineInputRequest(request.maxLength(), line.text(),
                        request.terminators(), request.timer()));
            }
            if (Zscii.isClick(line.terminator())) {
                noteClick(input.lastClick());
            }

            // [zm 7.1.2.3] Stream 4 records what the player typed, and nothing
            // that was played back to them.
            streams.recordCommand(line.text(), line.terminator(), lastClick);
        }

        // [zm 7.1.1.1] The transcript gets the command either way.
        streams.echoInput(line.text(), line.terminator());
        return line;
    }

    private int readKey(InputTimer timer, int address) {
        if (commandFile != null && commandFile.hasMore()) {
            // Keys of a line still under the fingers beat the clock, and so
            // does the same question asked again straight after its timer ended
            // it: Custard's editor ends every timed read from its routine and
            // loops back, and would otherwise never get a key at all. A timed
            // read elsewhere is a different question and waits its own
            // interval, which keeps Arthur's paced sequences on their timeline.
            boolean nimble = commandFile.hasPendingKeys() || replayNimbleAt == address;
            replayNimbleAt = -1;
            if (!nimble && timerEndsReplayedRead(timer)) {
                replayNimbleAt = address;
                return 0;
            }

            int replayed = commandFile.readKey();
            if (Zscii.isClick(replayed)) {
                noteClick(commandFile.lastClick());
            }
            return replayed;
        }

        closeCommandFile();
        int key = input.readKey(timer);

        // [zm 10.3.4] A click outside the mouse window isn't reported.
        while (Zscii.isClick(key) && !clickCounts(input.lastClick())) {
            key = input.readKey(timer);
        }
        if (Zscii.isClick(key)) {
            noteClick(input.lastClick());
        }
        streams.recordKey(key, lastClick);
        return key;
    }

    /**
     * [zm 10.2 deviates] A replay can't wait, so for a timed read one interval
     * is taken to have passed before the file's input arrives: the interrupt
     * routine runs once, and if it ends the read, the read ends with nothing
     * typed and the file is left for the next one. A recorded timeout, a line
     * of [0], is the same event and is taken with it. Without this a title
     * screen that waits a while for any key, as Arthur's does, swallows a
     * script's first command.
     */
    private boolean timerEndsReplayedRead(InputTimer timer) {
        if (timer == null || !timer.interrupt()) {
            return false;
        }
        if (commandFile != null) {
            commandFile.takeTimeout();
        }
        return true;
    }

    // [zm 10.3.4] In Version 6 the mouse may be confined to a window, and a
    // click elsewhere is as if it hadn't happened.
    private boolean clickCounts(MouseClick click) {
        if (click == null || windows == null || mouseWindow < 0 || mouseWindow >= WindowedScreenModel.WINDOW_COUNT) {
            return true;
        }
        ZWindow window = windows.window(mouseWindow);
        return click.x() >= window.x() && click.x() < window.right()
                && click.y() >= window.y() && click.y() < window.bottom();
    }

    // [zm op:mouse_window] The mouse starts confined to window 1 in Version 6,
    // and free elsewhere.
    private void resetMouse() {
        mouseWindow = header.version() == 6 ? 1 : -1;
        lastClick = null;
    }

    // [zm 10.3.2] A click's position goes into the header extension, and stays
    // for read_mouse.
    private void noteClick(MouseClick click) {
        if (click == null) {
            return;
        }
        lastClick = click;
        header.writeExtensionWord(1, click.x());
        header.writeExtensionWord(2, click.y());
    }

    private void selectInputStream(Instruction instruction, int number) {
        // [zm op:input_stream] and [zm 10.2] There are two: 0 for the keyboard
        // and 1 for a file of commands.
        switch (number) {
            case 0 -> closeCommandFile();
            case 1 -> {
                // [zm 10.2.3] The frontend chooses the file however it likes,
                // and if it chooses none the keyboard stays.
                if (commandFile == null) {
                    Reader commands = files.openCommandFile();
                    if (commands != null) {
                        playCommands(commands);
                    }
                }
            }
            default -> reportRuntimeError(instruction, "there is no input stream " + number);
        }
    }

    private void closeCommandFile() {
        if (commandFile != null) {
            commandFile.close();
            commandFile = null;
        }
    }

    private void showStatusLine(Instruction instruction) {
        // [zm 8.2] Only Version 3 has a status line for the interpreter to
        // draw, and [zm op:show_status] the opcode is to be treated as a nop
        // where it appears by accident in later versions.
        if (header.version() > 3) {
            return;
        }

        // [zm 8.2.2] The location is the object in the first global, and the
        // score and moves, or hours and minutes, are the next two. [zm 6.2]
        // Globals are variables $10 upward.
        int object = state.readGlobal(0x10);
        String name = "";
        if (object >= 1 && object <= objects.count()) {
            name = objects.shortName(object);
        } else {
            reportRuntimeError(instruction, "the status line needs an object in global 0, not " + object);
        }
        boolean timeGame = header.version() == 3 && (header.flags1() & TIME_STATUS_LINE) != 0;
        screenModel.showStatusLine(name, timeGame, signed(state.readGlobal(0x11)), signed(state.readGlobal(0x12)));
    }

    private void pictureData(Instruction instruction, int[] a) {
        // [zm op:picture_data] For picture 0, how many pictures there are and
        // the picture file's release number, and a branch if there are any;
        // for another, its height and width and a branch if it exists. With no
        // pictures, there are none of either.
        int array = a.length > 1 ? a[1] : 0;
        if (a[0] == 0) {
            state.writeWord(array, 0);
            state.writeWord(array + 2, 0);
        }
        branch(instruction, false);
    }

    private void printForm(int table) {
        // [zm op:print_form] Lines, each a word holding a character count
        // followed by that many bytes of text, ended by a zero word.
        int at = table;
        while (true) {
            int length = memory.readWord(at);
            if (length == 0) {
                break;
            }
            at += 2;
            for (int i = 0; i < length; i++) {
                output.print(memory.readByte(at++));
            }
            output.print(Zscii.NEWLINE);
        }
    }

    private void printTable(int[] a) {
        // [zm op:print_table] A rectangle of ZSCII text, width by height
        // (height defaulting to 1), skipping skip characters between rows,
        // spreading right and down from the cursor.
        int address = a[0];
        int width = a[1];
        int height = a.length > 2 ? a[2] : 1;
        int skip = a.length > 3 ? a[3] : 0;
        int startColumn = display.tableColumn();

        for (int row = 0; row < height; row++) {
            if (row > 0) {
                display.nextTableRow(startColumn);
            }
            for (int column = 0; column < width; column++) {
                output.print(memory.readByte(address));
                address = (address + 1) & 0xFFFF;
            }
            address = (address + skip) & 0xFFFF;
        }
    }

    private void checkUnicode(Instruction instruction, int character) {
        // [zm op:check_unicode] Bit 0 if the screen can print it, bit 1 if the
        // keyboard can produce it. [zm 10.7] The keyboard only ever produces
        // ZSCII, so a character can come in if the story's translation table
        // has a code for it.
        int result = 0;
        if (display.canPrint((char) character)) {
            result |= 1;
        }
        if (Zscii.fromUnicode((char) character, extraCharacters) != Zscii.NONE) {
            result |= 2;
        }
        store(instruction, result);
    }

    private void selectOutputStream(Instruction instruction, int[] a) {
        // [zm op:output_stream] A stream number, and for stream 3 the table to
        // write into. In Version 6 a third operand asks for the text wrapped as
        // the window of that number would wrap it, or to a width in units when
        // negative.
        int number = signed(a[0]);
        int table = a.length > 1 ? a[1] : 0;
        int lineWidth = OutputStreams.NO_LINE_WIDTH;
        if (a.length > 2 && windows != null) {
            int width = signed(a[2]);
            lineWidth = width < 0 ? -width : windows.textWidth(width);
        }
        switch (streams.select(number, table, lineWidth)) {
            case UNKNOWN -> reportRuntimeError(instruction, "there is no output stream " + Math.abs(number));
            // [zm 7.1.2.1.1] A seventeenth nesting of stream 3 halts the
            // interpreter with an error message.
            case TOO_DEEP -> throw fail(instruction,
                    "Output stream 3 is already nested %d deep.".formatted(OutputStreams.MAX_MEMORY_DEPTH));
            // [zm 7.6.5.2] A warning to the player, and otherwise nothing.
            case UNAVAILABLE -> reportRuntimeError(instruction,
                    number == 2 ? "no transcript file is available" : "no file is available to record commands");
            case SELECTED -> { }
        }
    }

    /**
     * Sets the header fields that describe this interpreter, which the game
     * reads to learn what it can ask for. Done at the start and [zm 6.1.3] again
     * after a restart, since these are the fields [zm 11.1] marks Rst.
     */
    private void describeInterpreterInHeader() {
        Screen screen = display.screen();
        var can = screen.capabilities();
        int version = header.version();

        if (version <= 3) {
            // [zm 8.2] Bit 4 is set when no status line can be shown,
            // [zm 8.6.1.2] bit 5 when an upper window can be, and [zm 11.1.4]
            // bit 6 when the default font is proportional. [zm 11.1] Bit 3 is
            // the Tandy bit, set only when the player asks for it.
            int flags = header.flags1();
            flags = set(flags, STATUS_LINE_UNAVAILABLE, !can.contains(ScreenCapability.STATUS_LINE));
            flags = set(flags, SCREEN_SPLITTING_AVAILABLE, can.contains(ScreenCapability.UPPER_WINDOW));
            flags = set(flags, VARIABLE_PITCH_FONT_DEFAULT, can.contains(ScreenCapability.PROPORTIONAL_FONT));
            flags = set(flags, TANDY, tandy);
            header.setFlags1(flags);
        } else {
            // [zm 8.3.2] and [zm 8.3.3] Bit 0 for colors, [zm 8.7.1.1] bits 2
            // and 3 for bold and italic, bit 4 for fixed pitch, and
            // [zm 10.5.3] bit 7 for timed input.
            int flags = header.flags1();
            flags = set(flags, COLORS_AVAILABLE, version >= 5 && can.contains(ScreenCapability.COLORS));
            flags = set(flags, BOLDFACE_AVAILABLE, can.contains(ScreenCapability.BOLD));
            flags = set(flags, ITALIC_AVAILABLE, can.contains(ScreenCapability.ITALIC));
            flags = set(flags, FIXED_SPACE_AVAILABLE, can.contains(ScreenCapability.FIXED_PITCH));
            if (version == 6) {
                // [zm 9.1.1] In Version 6, bit 5 says whether sound effects can
                // be played, and [zm 8.8.6] bit 1 whether pictures can be shown.
                flags = set(flags, SOUND_EFFECTS_AVAILABLE, sound.canPlaySounds());
                flags = set(flags, PICTURES_AVAILABLE, false);
            }
            flags = set(flags, TIMED_INPUT_AVAILABLE, input.supportsTimedInput());
            header.setFlags1(flags);

            // [zm 11.1.3] The interpreter number, and [zm 11.1.3.1] a letter
            // for the interpreter version.
            header.setInterpreterNumber(interpreterNumber().number());
            header.setInterpreterVersion('R');

            // [zm 8.4] The screen's height and width.
            header.setScreenHeightLines(Math.min(display.height(), 255));
            header.setScreenWidthCharacters(Math.min(screen.width(), 255));
        }

        if (windows != null) {
            // [zm 8.8.1] In Version 6 the screen is measured in units, which
            // are whatever the frontend's font makes them, so [zm 8.4.3] the
            // size in units is the size in characters times the font size, and
            // [zm 8.1.1] the font size is written as the frontend reports it.
            header.setScreenWidthUnits(Math.min(windows.unitsWide(), 0xFFFF));
            header.setScreenHeightUnits(Math.min(windows.unitsHigh(), 0xFFFF));
            header.setFontWidthUnits(Math.min(windows.fontWidth(), 255));
            header.setFontHeightUnits(Math.min(windows.fontHeight(), 255));
        }

        if (version >= 5 && version != 6) {
            // [zm 8.4.2] Units are characters here, as the remarks on section 8
            // recommend, so [zm 8.4.3] the size in units is the size in
            // characters and [zm 8.1.1] a font is 1 by 1. [zm 8.3.3] The
            // default colors, whether or not [zm 8.3.2] colors can be shown,
            // since black and white are always a truthful pair.
            header.setScreenWidthUnits(Math.min(screen.width(), 255));
            header.setScreenHeightUnits(Math.min(display.height(), 255));
            header.setFontWidthUnits(1);
            header.setFontHeightUnits(1);
            header.setDefaultBackgroundColor(screen.defaultBackground().number());
            header.setDefaultForegroundColor(screen.defaultForeground().number());
        }

        // [zm 11.1.5] The revision of the standard obeyed.
        header.setStandardRevision(1, 1);

        // [zm 11.1.2] The interpreter clears the Flags 2 bits for what it can't
        // give: [zm 8.1.5.1] pictures and the character graphics font in
        // Version 5 (bit 3), [zm 10.3.1.1] the mouse (bit 5), [zm 9.1.2] sound
        // effects beyond a bleep (bit 7), and [zm 10.4.1.1] menus (bit 8). Bit 3 means
        // [zm 8.8.6] pictures in Version 6. [zm 6.1.4] Undo is provided, so
        // bit 4 stays as the game set it.
        int flags2 = header.flags2() & ~WANTS_MENUS;
        if (!sound.canPlaySounds()) {
            flags2 &= ~WANTS_SOUND_EFFECTS;
        }
        if (!input.supportsMouse()) {
            flags2 &= ~WANTS_MOUSE;
        }
        boolean bit3 = version != 6 && can.contains(ScreenCapability.CHARACTER_GRAPHICS_FONT);
        if (!bit3) {
            flags2 &= ~WANTS_PICTURES;
        }
        header.setFlags2(flags2);

        // [zm 11.1.7.3] The header extension: [zm 11.1.7.4] Flags 3 keeps only
        // the bits for features provided, transparency in Version 6, and
        // [zm 11.1.7.4.1] every unused bit is cleared; then the true colors
        // behind the default colors. [zm 11.1.7.2] Writing past the end of the
        // table, or without one, does nothing.
        header.writeExtensionWord(4, header.flags3() & (version == 6 ? WANTS_TRANSPARENCY : 0));
        header.writeExtensionWord(5, screen.defaultForeground().trueColor());
        header.writeExtensionWord(6, screen.defaultBackground().trueColor());
    }

    private static int set(int flags, int bit, boolean on) {
        return on ? flags | bit : flags & ~bit;
    }

    // [zm 9.1] Why a sound is missing: a game whose sounds live in a resource
    // file that was never found asks for every one of them and gets none,
    // which is worth saying rather than leaving the player to wonder why the
    // game is silent.
    private String noSuchSound(int number) {
        return sound.resources().isEmpty()
                ? "there is no sound " + number + ", since no resource file was found for this game"
                : "there is no sound " + number;
    }

    private void soundEffect(Instruction instruction, int[] a) {
        // [zm op:sound_effect] number effect volume routine. With no operands at
        // all the interpreter is asked to bleep as if the number were 1, and in
        // any case not to halt.
        int number = a.length > 0 ? a[0] : 1;

        if (number == 1 || number == 2) {
            // [zm 9.2] The bleeps, for which the other operands must be
            // omitted; when they aren't, the bleep happens anyway.
            if (a.length > 1) {
                reportRuntimeError(instruction, "a bleep takes no operands beyond its number");
            }
            sound.bleep(number);
            return;
        }

        int effect = a.length > 1 ? a[1] : 2;
        int routine = a.length > 3 ? a[3] : 0;

        if (routine != 0 && header.version() < 5) {
            // [zm op:sound_effect] The routine belongs to the Version 5 form of
            // the opcode; before that there's no fourth operand, and a game
            // that passes one isn't asking for an end-of-sound routine it
            // couldn't have.
            reportRuntimeError(instruction, "an end-of-sound routine is not supported before Version 5");
            routine = 0;
        }

        // [zm op:sound_effect] The low byte of the third operand is the volume
        // and the high byte the number of plays, 255 meaning loudest possible
        // and forever. [zm 9.3] Volume runs 1 to 8.
        int volume = a.length > 2 ? a[2] & 0xFF : 255;
        if (volume == 255) {
            volume = 8;
        }

        int repeats = a.length > 2 ? a[2] >> 8 : 1;
        if (repeats == 255) {
            repeats = -1;
        } else if (a.length > 2 && header.version() < 5 && repeats != 0) {
            // [zm op:sound_effect] Before Version 5 the high byte must be 0;
            // [blorb 11.4] a Version 3 game's looping is the resource file's
            // business.
            reportRuntimeError(instruction,
                    "repeats are not supported before Version 5, so " + repeats + " is ignored");
            repeats = 1;
        } else if (repeats == 0) {
            // [zm op:sound_effect] Zero repeats is illegal in Version 5 and
            // taken as once, with a warning, as the standard suggests.
            if (a.length > 2 && header.version() >= 5) {
                reportRuntimeError(instruction, "repeats of 0 is illegal and is taken as once");
            }
            repeats = 1;
        }

        switch (effect) {
            // [zm 9.4.1]
            case 1 -> {
                if (!sound.prepare(number)) {
                    reportRuntimeError(instruction, noSuchSound(number));
                }
            }
            // [zm 9.4.2]
            case 2 -> {
                if (!sound.canPlaySounds()) {
                    reportRuntimeError(instruction, "sound effects beyond a bleep cannot be played here");
                } else if (!sound.play(number, volume, repeats, routine)) {
                    reportRuntimeError(instruction, noSuchSound(number));
                }
            }
            // [zm op:sound_effect] Sound 0 means all of them.
            case 3 -> {
                if (number == 0) {
                    sound.stopAll();
                } else {
                    sound.stop(number);
                }
            }
            // [zm 9.4.5]
            case 4 -> {
                if (number == 0) {
                    sound.finishAll();
                } else {
                    sound.finish(number);
                }
            }
            // The Lurking Horror asks for effect 8 through a bug of its own, and
            // the standard's remarks say so.
            default -> reportRuntimeError(instruction, "there is no sound effect " + effect);
        }
    }

    private void save(Instruction instruction, int[] a) {
        // [zm op:save] With operands, the Version 5 form saves a region of
        // memory to an auxiliary file instead of the game.
        if (a.length > 0) {
            saveAuxiliary(instruction, a);
            return;
        }

        boolean saved = false;
        if (interruptDepth > 0) {
            // [zm 6.1.1.3]
            reportRuntimeError(instruction, "the game cannot be saved inside an interrupt routine");
        } else {
            OutputStream file = files.openSaveFile();
            if (file != null) {
                try (file) {
                    Quetzal.write(state.snapshot().withProgramCounter(savePoint(instruction)), header,
                            state.originalDynamicMemory(), file);
                    saved = true;
                } catch (IOException e) {
                    // [zm 7.6.4] Reported to the player, as best this can.
                    saved = false;
                    reportRuntimeError(instruction, "the game could not be saved: " + e.getMessage());
                }
            }
        }

        // [zm op:save] Versions 1 to 3 branch on success; from Version 4 the
        // result is stored, 1 for success and 0 for failure.
        if (header.version() <= 3) {
            branch(instruction, saved);
        } else {
            store(instruction, saved ? 1 : 0);
        }
    }

    private void restore(Instruction instruction, int[] a) {
        if (a.length > 0) {
            restoreAuxiliary(instruction, a);
            return;
        }

        InputStream file = files.openRestoreFile();
        if (file != null) {
            SavedState saved = null;
            try (file) {
                // [zm 6.1.2.1] The file must have been saved from this story,
                // which the reader checks.
                saved = Quetzal.read(file, header, state.originalDynamicMemory());
            } catch (SavedGameException e) {
                reportRuntimeError(instruction, "the saved game could not be restored: " + e.getMessage());
            } catch (IOException e) {
                reportRuntimeError(instruction, "the saved game could not be read: " + e.getMessage());
            }

            if (saved != null) {
                resumeFrom(saved);
                return;
            }
        }

        // [zm op:restore] Failure returns 0 from Version 4, and in Versions 1
        // to 3 the branch is never made at all.
        if (header.version() >= 4) {
            store(instruction, 0);
        }
    }

    private void saveUndo(Instruction instruction) {
        if (interruptDepth > 0) {
            // [zm 6.1.1.3]
            reportRuntimeError(instruction, "the game cannot be saved inside an interrupt routine");
            store(instruction, 0);
            return;
        }

        // [zm op:save_undo] Into the interpreter's own memory, with the same
        // result as save: 1 now, and 2 when the state comes back.
        undo.push(state.snapshot().withProgramCounter(savePoint(instruction)));
        store(instruction, 1);
    }

    private void restoreUndo(Instruction instruction) {
        // [zm op:restore_undo] Unspecified when nothing was saved, and an
        // interpreter may simply ignore it, which here is a failed restore, 0.
        SavedState saved = undo.pop();
        if (saved != null) {
            resumeFrom(saved);
        } else {
            store(instruction, 0);
        }
    }

    // [quetzal 5.8] Where a saved state resumes: at the store byte of the save
    // instruction from Version 4, or its branch data before that, so that the
    // save can be completed with a result of 2 when the state comes back.
    private int savePoint(Instruction instruction) {
        return header.version() <= 3 ? instruction.address() + 1 : instruction.nextAddress() - 1;
    }

    /**
     * Puts a saved state back and carries on from it as if the save that made
     * it had just returned 2.
     *
     * <p>[zm 6.1.2] Everything is written back except Flags 2, which the state
     * does itself. [zm 6.1.2.2] The header fields marked Rst are set again,
     * since the game may have been saved by another interpreter on another
     * screen, and [zm 8.6.1.3] in Version 3 the upper window collapses.
     * [zm op:save] The result of 2 means "the game is being restored and is
     * resuming execution again from here, the point where it was saved", which
     * is done by finishing the save instruction's store or branch by hand.
     */
    private void resumeFrom(SavedState saved) {
        state.restore(saved);
        describeInterpreterInHeader();
        if (header.version() == 3) {
            screenModel.splitWindow(0);
        }

        int pc = state.programCounter();
        if (header.version() <= 3) {
            Branch branch = InstructionDecoder.readBranch(memory, pc);
            pc += InstructionDecoder.branchLength(memory, pc);
            state.setProgramCounter(pc);
            if (branch.onTrue()) {
                if (branch.returnsFalse()) {
                    state.returnValue(0);
                } else if (branch.returnsTrue()) {
                    state.returnValue(1);
                } else {
                    state.setProgramCounter(branch.target(pc));
                }
            }
        } else {
            int variable = memory.readByte(pc);
            state.setProgramCounter(pc + 1);
            state.writeVariable(variable, 2);
        }
    }

    private void saveAuxiliary(Instruction instruction, int[] a) {
        // [zm op:save] table bytes name prompt: a region of memory, its length,
        // a suggested name, and whether to confirm it.
        int table = a[0];
        int length = a.length > 1 ? a[1] : 0;
        String name = AuxiliaryFileName.sanitize(a.length > 2 ? readStringWithLength(a[2]) : "");
        boolean prompt = a.length <= 3 || a[3] != 0;
        boolean saved = false;

        if (table + length > memory.length()) {
            reportRuntimeError(instruction,
                    "%d bytes from %04X run past the end of memory".formatted(length, table));
        } else {
            OutputStream file = files.openAuxiliaryFileToWrite(name, prompt);
            if (file != null) {
                try (file) {
                    file.write(memory.copyOf(table, length));
                    saved = true;
                } catch (IOException e) {
                    saved = false;
                    reportRuntimeError(instruction, "the file " + name + " could not be written: " + e.getMessage());
                }
            }
        }

        store(instruction, saved ? 1 : 0);
    }

    private void restoreAuxiliary(Instruction instruction, int[] a) {
        // [zm op:restore] With operands, returns the number of bytes loaded
        // into the table, or 0 on failure.
        int table = a[0];
        int length = a.length > 1 ? a[1] : 0;
        String name = AuxiliaryFileName.sanitize(a.length > 2 ? readStringWithLength(a[2]) : "");
        boolean prompt = a.length <= 3 || a[3] != 0;
        int loaded = 0;

        InputStream file = files.openAuxiliaryFileToRead(name, prompt);
        if (file != null) {
            try (file) {
                byte[] buffer = file.readNBytes(length);
                loaded = buffer.length;
                for (int i = 0; i < loaded; i++) {
                    state.writeByte(table + i, buffer[i]);
                }
            } catch (IOException e) {
                reportRuntimeError(instruction, "the file " + name + " could not be read: " + e.getMessage());
                loaded = 0;
            }
        }

        store(instruction, loaded);
    }

    // [zm op:save] A name is an array of ASCII characters preceded by a byte
    // giving their number.
    private String readStringWithLength(int address) {
        int length = memory.readByte(address);
        var characters = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            characters.append((char) memory.readByte(address + 1 + i));
        }
        return characters.toString();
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
    // An optional operand, signed, or 0 when it wasn't given.
    private static int arg(int[] a, int index) {
        return a.length > index ? signed(a[index]) : 0;
    }

    // [zm 8.8.3] An optional window operand, or the current window.
    private static int windowArg(int[] a, int index) {
        return a.length > index ? signed(a[index]) : WindowedScreenModel.CURRENT_WINDOW;
    }

    private static int signed(int value) {
        return (short) value;
    }
}
