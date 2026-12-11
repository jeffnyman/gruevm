package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.zmachine.ZMemory;

/**
 * [zm op:push_stack] Version 6's user stacks: a table whose first word counts
 * the slots still free, with the values in the words after it, the first one
 * pushed in the last word.
 */
final class UserStack {
    private UserStack() {}

    /** Pushes {@code value}, returning false if the stack is full. */
    static boolean tryPush(ZMemory memory, int table, int value) {
        int spare = memory.readWord(table);
        if (spare == 0) {
            return false;
        }
        memory.writeWord(table + spare * 2, value);
        memory.writeWord(table, spare - 1);
        return true;
    }

    /** [zm op:pull] Pulls the top value. */
    static int pull(ZMemory memory, int table) {
        int spare = (memory.readWord(table) + 1) & 0xFFFF;
        memory.writeWord(table, spare);
        return memory.readWord(table + spare * 2);
    }

    /** [zm op:pop_stack] Throws away {@code items} values. */
    static void pop(ZMemory memory, int table, int items) {
        memory.writeWord(table, memory.readWord(table) + items);
    }
}
