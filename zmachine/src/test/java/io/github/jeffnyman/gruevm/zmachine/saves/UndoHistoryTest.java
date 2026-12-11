package io.github.jeffnyman.gruevm.zmachine.saves;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class UndoHistoryTest {
    private static SavedState at(int programCounter) {
        return new SavedState(new byte[0], programCounter, List.of(), new int[0]);
    }

    @Test
    void givesBackTheMostRecentStateFirst() {
        var undo = new UndoHistory();
        undo.push(at(1));
        undo.push(at(2));

        assertEquals(2, undo.pop().programCounter());
        assertEquals(1, undo.pop().programCounter());
        assertNull(undo.pop());
    }

    @Test
    void forgetsTheOldestWhenFull() {
        var undo = new UndoHistory();
        for (int i = 1; i <= UndoHistory.MAX_STATES + 5; i++) {
            undo.push(at(i));
        }

        assertEquals(UndoHistory.MAX_STATES, undo.size());
        SavedState last = null;
        for (SavedState state = undo.pop(); state != null; state = undo.pop()) {
            last = state;
        }
        assertEquals(6, last.programCounter());
    }

    @Test
    void canBeCleared() {
        var undo = new UndoHistory();
        undo.push(at(1));
        undo.clear();

        assertEquals(0, undo.size());
        assertNull(undo.pop());
    }
}
