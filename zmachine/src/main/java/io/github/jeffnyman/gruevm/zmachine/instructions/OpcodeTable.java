package io.github.jeffnyman.gruevm.zmachine.instructions;

import static io.github.jeffnyman.gruevm.zmachine.instructions.OpcodeInfo.branching;
import static io.github.jeffnyman.gruevm.zmachine.instructions.OpcodeInfo.plain;
import static io.github.jeffnyman.gruevm.zmachine.instructions.OpcodeInfo.storing;
import static io.github.jeffnyman.gruevm.zmachine.instructions.OpcodeInfo.storingAndBranching;
import static io.github.jeffnyman.gruevm.zmachine.instructions.OpcodeInfo.withText;

/**
 * Section 14's table of opcodes as code: which opcode an operand count and
 * number name in a given version, and what follows its operands.
 *
 * <p>[zm 14] Every row of the table is here, including the version column.
 * [zm 14.2] An opcode that doesn't exist in the story's version is illegal, and
 * resolves to null so the decoder can refuse it; the interpreter is meant to
 * halt with a message rather than guess.
 *
 * <p>Where the table gives a version as "5/3", the first number is the version
 * whose specification the opcode belongs to and the second the earliest version
 * any Infocom game used it in. sound_effect is the one case that matters: a
 * Version 5 opcode that The Lurking Horror, a Version 3 game, uses, so it's
 * accepted from Version 3.
 */
public final class OpcodeTable {
    private OpcodeTable() {}

    /**
     * [zm 4.4.3.1] call_vs2 and call_vn2, VAR numbers 12 and 26, are the only
     * instructions that carry a second byte of operand types, and so the only
     * ones that can have more than four operands.
     */
    public static boolean hasSecondTypesByte(OperandCount count, int number) {
        return count == OperandCount.VAR && (number == 12 || number == 26);
    }

    /** The opcode for an operand count and number, or null if there's no such opcode in this version. */
    public static OpcodeInfo resolve(InstructionForm form, OperandCount count, int number, int version) {
        if (form == InstructionForm.EXTENDED) {
            return extended(number, version);
        }
        return switch (count) {
            case TWO_OP -> twoOp(number, version);
            case ONE_OP -> oneOp(number, version);
            case ZERO_OP -> zeroOp(number, version);
            case VAR -> var(number, version);
        };
    }

    private static OpcodeInfo twoOp(int number, int v) {
        return switch (number) {
            // [zm 14] The remarks say 2OP:0 was possibly meant for breakpoints
            // and was never nop, so it stays illegal.
            case 1 -> branching(Opcode.JE, "je");
            case 2 -> branching(Opcode.JL, "jl");
            case 3 -> branching(Opcode.JG, "jg");
            case 4 -> branching(Opcode.DEC_CHK, "dec_chk");
            case 5 -> branching(Opcode.INC_CHK, "inc_chk");
            case 6 -> branching(Opcode.JIN, "jin");
            case 7 -> branching(Opcode.TEST, "test");
            case 8 -> storing(Opcode.OR, "or");
            case 9 -> storing(Opcode.AND, "and");
            case 10 -> branching(Opcode.TEST_ATTR, "test_attr");
            case 11 -> plain(Opcode.SET_ATTR, "set_attr");
            case 12 -> plain(Opcode.CLEAR_ATTR, "clear_attr");
            case 13 -> plain(Opcode.STORE, "store");
            case 14 -> plain(Opcode.INSERT_OBJ, "insert_obj");
            case 15 -> storing(Opcode.LOADW, "loadw");
            case 16 -> storing(Opcode.LOADB, "loadb");
            case 17 -> storing(Opcode.GET_PROP, "get_prop");
            case 18 -> storing(Opcode.GET_PROP_ADDR, "get_prop_addr");
            case 19 -> storing(Opcode.GET_NEXT_PROP, "get_next_prop");
            case 20 -> storing(Opcode.ADD, "add");
            case 21 -> storing(Opcode.SUB, "sub");
            case 22 -> storing(Opcode.MUL, "mul");
            case 23 -> storing(Opcode.DIV, "div");
            case 24 -> storing(Opcode.MOD, "mod");
            case 25 -> from(v, 4, storing(Opcode.CALL2S, "call_2s"));
            case 26 -> from(v, 5, plain(Opcode.CALL2N, "call_2n"));
            case 27 -> from(v, 5, plain(Opcode.SET_COLOUR, "set_colour"));
            case 28 -> from(v, 5, plain(Opcode.THROW, "throw"));
            default -> null;
        };
    }

    private static OpcodeInfo oneOp(int number, int v) {
        return switch (number) {
            case 0 -> branching(Opcode.JZ, "jz");
            case 1 -> storingAndBranching(Opcode.GET_SIBLING, "get_sibling");
            case 2 -> storingAndBranching(Opcode.GET_CHILD, "get_child");
            case 3 -> storing(Opcode.GET_PARENT, "get_parent");
            case 4 -> storing(Opcode.GET_PROP_LEN, "get_prop_len");
            case 5 -> plain(Opcode.INC, "inc");
            case 6 -> plain(Opcode.DEC, "dec");
            case 7 -> plain(Opcode.PRINT_ADDR, "print_addr");
            case 8 -> from(v, 4, storing(Opcode.CALL1S, "call_1s"));
            case 9 -> plain(Opcode.REMOVE_OBJ, "remove_obj");
            case 10 -> plain(Opcode.PRINT_OBJ, "print_obj");
            case 11 -> plain(Opcode.RET, "ret");
            // [zm op:jump] Not a branch instruction: its operand is a signed
            // offset, so there's no branch data to read.
            case 12 -> plain(Opcode.JUMP, "jump");
            case 13 -> plain(Opcode.PRINT_PADDR, "print_paddr");
            case 14 -> storing(Opcode.LOAD, "load");
            // [zm 14] 1OP:15 is not, which stores, through Version 4, and
            // call_1n, which doesn't, from Version 5.
            case 15 -> v <= 4 ? storing(Opcode.NOT, "not") : plain(Opcode.CALL1N, "call_1n");
            default -> null;
        };
    }

    private static OpcodeInfo zeroOp(int number, int v) {
        return switch (number) {
            case 0 -> plain(Opcode.RTRUE, "rtrue");
            case 1 -> plain(Opcode.RFALSE, "rfalse");
            case 2 -> withText(Opcode.PRINT, "print");
            case 3 -> withText(Opcode.PRINT_RET, "print_ret");
            case 4 -> plain(Opcode.NOP, "nop");
            // [zm 14] save and restore branch through Version 3, store in
            // Version 4, and are illegal from Version 5, where EXT:0 and EXT:1
            // replace them.
            case 5 -> v <= 3 ? branching(Opcode.SAVE, "save") : v == 4 ? storing(Opcode.SAVE, "save") : null;
            case 6 -> v <= 3 ? branching(Opcode.RESTORE, "restore")
                    : v == 4 ? storing(Opcode.RESTORE, "restore") : null;
            case 7 -> plain(Opcode.RESTART, "restart");
            case 8 -> plain(Opcode.RET_POPPED, "ret_popped");
            // [zm 14] 0OP:9 is pop through Version 4 and catch, which stores,
            // from Version 5.
            case 9 -> v <= 4 ? plain(Opcode.POP, "pop") : storing(Opcode.CATCH, "catch");
            case 10 -> plain(Opcode.QUIT, "quit");
            case 11 -> plain(Opcode.NEW_LINE, "new_line");
            // [zm 14] show_status exists in Version 3 only. [zm op:show_status]
            // Version 3 only in theory, but Version 5 Release 23 of Wishbringer
            // contains it by accident and the standard asks for a nop there, so
            // it decodes from Version 3 on.
            case 12 -> from(v, 3, plain(Opcode.SHOW_STATUS, "show_status"));
            case 13 -> from(v, 3, branching(Opcode.VERIFY, "verify"));
            // [zm 14] 0OP:14 is the first byte of an extended opcode from
            // Version 5, which the decoder handles by form before it gets here,
            // and nothing at all before that.
            case 15 -> from(v, 5, branching(Opcode.PIRACY, "piracy"));
            default -> null;
        };
    }

    private static OpcodeInfo var(int number, int v) {
        return switch (number) {
            // [zm 14] The same opcode, named call through Version 3 and call_vs
            // from Version 4.
            case 0 -> v <= 3 ? storing(Opcode.CALL, "call") : storing(Opcode.CALL_VS, "call_vs");
            case 1 -> plain(Opcode.STOREW, "storew");
            case 2 -> plain(Opcode.STOREB, "storeb");
            case 3 -> plain(Opcode.PUT_PROP, "put_prop");
            // [zm 14] sread through Version 4, and aread, which stores the
            // terminating character, from Version 5.
            case 4 -> v <= 4 ? plain(Opcode.SREAD, "sread") : storing(Opcode.AREAD, "aread");
            case 5 -> plain(Opcode.PRINT_CHAR, "print_char");
            case 6 -> plain(Opcode.PRINT_NUM, "print_num");
            case 7 -> storing(Opcode.RANDOM, "random");
            case 8 -> plain(Opcode.PUSH, "push");
            // [zm 14] pull names its variable as an operand through Version 5,
            // and stores in Version 6.
            case 9 -> v == 6 ? storing(Opcode.PULL, "pull") : plain(Opcode.PULL, "pull");
            case 10 -> from(v, 3, plain(Opcode.SPLIT_WINDOW, "split_window"));
            case 11 -> from(v, 3, plain(Opcode.SET_WINDOW, "set_window"));
            case 12 -> from(v, 4, storing(Opcode.CALL_VS2, "call_vs2"));
            case 13 -> from(v, 4, plain(Opcode.ERASE_WINDOW, "erase_window"));
            case 14 -> from(v, 4, plain(Opcode.ERASE_LINE, "erase_line"));
            case 15 -> from(v, 4, plain(Opcode.SET_CURSOR, "set_cursor"));
            case 16 -> from(v, 4, plain(Opcode.GET_CURSOR, "get_cursor"));
            case 17 -> from(v, 4, plain(Opcode.SET_TEXT_STYLE, "set_text_style"));
            case 18 -> from(v, 4, plain(Opcode.BUFFER_MODE, "buffer_mode"));
            case 19 -> from(v, 3, plain(Opcode.OUTPUT_STREAM, "output_stream"));
            case 20 -> from(v, 3, plain(Opcode.INPUT_STREAM, "input_stream"));
            case 21 -> from(v, 3, plain(Opcode.SOUND_EFFECT, "sound_effect"));
            case 22 -> from(v, 4, storing(Opcode.READ_CHAR, "read_char"));
            case 23 -> from(v, 4, storingAndBranching(Opcode.SCAN_TABLE, "scan_table"));
            case 24 -> from(v, 5, storing(Opcode.NOT, "not"));
            case 25 -> from(v, 5, plain(Opcode.CALL_VN, "call_vn"));
            case 26 -> from(v, 5, plain(Opcode.CALL_VN2, "call_vn2"));
            case 27 -> from(v, 5, plain(Opcode.TOKENISE, "tokenise"));
            case 28 -> from(v, 5, plain(Opcode.ENCODE_TEXT, "encode_text"));
            case 29 -> from(v, 5, plain(Opcode.COPY_TABLE, "copy_table"));
            case 30 -> from(v, 5, plain(Opcode.PRINT_TABLE, "print_table"));
            case 31 -> from(v, 5, branching(Opcode.CHECK_ARG_COUNT, "check_arg_count"));
            default -> null;
        };
    }

    // Extended opcodes exist only from Version 5, which the decoder has already
    // established by the time the form is extended.
    private static OpcodeInfo extended(int number, int v) {
        return switch (number) {
            case 0 -> storing(Opcode.SAVE, "save");
            case 1 -> storing(Opcode.RESTORE, "restore");
            case 2 -> storing(Opcode.LOG_SHIFT, "log_shift");
            case 3 -> storing(Opcode.ART_SHIFT, "art_shift");
            case 4 -> storing(Opcode.SET_FONT, "set_font");
            case 5 -> only(v, 6, plain(Opcode.DRAW_PICTURE, "draw_picture"));
            case 6 -> only(v, 6, branching(Opcode.PICTURE_DATA, "picture_data"));
            case 7 -> only(v, 6, plain(Opcode.ERASE_PICTURE, "erase_picture"));
            case 8 -> only(v, 6, plain(Opcode.SET_MARGINS, "set_margins"));
            case 9 -> storing(Opcode.SAVE_UNDO, "save_undo");
            case 10 -> storing(Opcode.RESTORE_UNDO, "restore_undo");
            case 11 -> plain(Opcode.PRINT_UNICODE, "print_unicode");
            case 12 -> storing(Opcode.CHECK_UNICODE, "check_unicode");
            case 13 -> plain(Opcode.SET_TRUE_COLOUR, "set_true_colour");
            // [zm 14.2.2] EXT:14 and EXT:15 are reserved.
            case 16 -> only(v, 6, plain(Opcode.MOVE_WINDOW, "move_window"));
            case 17 -> only(v, 6, plain(Opcode.WINDOW_SIZE, "window_size"));
            case 18 -> only(v, 6, plain(Opcode.WINDOW_STYLE, "window_style"));
            case 19 -> only(v, 6, storing(Opcode.GET_WIND_PROP, "get_wind_prop"));
            case 20 -> only(v, 6, plain(Opcode.SCROLL_WINDOW, "scroll_window"));
            case 21 -> only(v, 6, plain(Opcode.POP_STACK, "pop_stack"));
            case 22 -> only(v, 6, plain(Opcode.READ_MOUSE, "read_mouse"));
            case 23 -> only(v, 6, plain(Opcode.MOUSE_WINDOW, "mouse_window"));
            case 24 -> only(v, 6, branching(Opcode.PUSH_STACK, "push_stack"));
            case 25 -> only(v, 6, plain(Opcode.PUT_WIND_PROP, "put_wind_prop"));
            case 26 -> only(v, 6, plain(Opcode.PRINT_FORM, "print_form"));
            case 27 -> only(v, 6, branching(Opcode.MAKE_MENU, "make_menu"));
            case 28 -> only(v, 6, plain(Opcode.PICTURE_TABLE, "picture_table"));
            case 29 -> only(v, 6, storing(Opcode.BUFFER_SCREEN, "buffer_screen"));
            default -> {
                // [arc opcode] Arcturus draws its picture band with EXT:0x80,
                // which sits in the range [zm 14.2.2] reserves for private use.
                // Two operands, no store, no branch. Version 6 is left out: it
                // has picture opcodes of its own, and the extension is defined
                // for Versions 5, 7, and 8 only.
                if (number == 128 && v != 6) {
                    yield plain(Opcode.DRAW_IMAGE, "draw_image");
                }
                // [zm 14.2.1] EXT:30 and up are to be ignored rather than
                // treated as errors. Nothing says whether they store or branch,
                // so they're decoded as if they do neither.
                if (number >= 30 && number <= 255) {
                    yield plain(Opcode.UNKNOWN, "ext_" + number);
                }
                yield null;
            }
        };
    }

    private static OpcodeInfo from(int version, int earliest, OpcodeInfo info) {
        return version >= earliest ? info : null;
    }

    private static OpcodeInfo only(int version, int onlyVersion, OpcodeInfo info) {
        return version == onlyVersion ? info : null;
    }
}
