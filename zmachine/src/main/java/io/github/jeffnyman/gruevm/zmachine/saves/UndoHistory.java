package io.github.jeffnyman.gruevm.zmachine.saves;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * The cache of states that save_undo fills and restore_undo drains.
 *
 * <p>[zm op:save_undo] The game is saved into a cache of memory held by the
 * interpreter, typically once per turn, and [zm op:restore_undo] the most
 * recent one is restored. The cache is a bounded stack: the oldest state is
 * dropped when it's full, so a long game doesn't grow without limit, and a
 * player can still undo a good many turns. [zm 6.1.1.2] None of this is part of
 * the state of play, so a saved game never contains it.
 */
public final class UndoHistory {
    /**
     * How many turns back a player can go. Each state is a copy of dynamic
     * memory and the stack, so this is at most a few megabytes for the largest
     * games and almost nothing for the old ones.
     */
    public static final int MAX_STATES = 100;

    private final Deque<SavedState> states = new ArrayDeque<>();

    /** How many states are held. */
    public int size() {
        return states.size();
    }

    /** Remembers a state, forgetting the oldest if full. */
    public void push(SavedState state) {
        Objects.requireNonNull(state, "state");
        if (states.size() == MAX_STATES) {
            states.removeFirst();
        }
        states.addLast(state);
    }

    /** Takes back the most recent state, or returns null if there's none. */
    public SavedState pop() {
        return states.pollLast();
    }

    /** Forgets every state. */
    public void clear() {
        states.clear();
    }
}
