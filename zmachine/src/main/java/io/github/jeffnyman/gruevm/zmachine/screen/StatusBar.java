package io.github.jeffnyman.gruevm.zmachine.screen;

import java.util.Arrays;

/** [zm 8.2] Lays out the Version 3 status line. */
final class StatusBar {
    // The narrowest room the name may have before the score is shortened.
    private static final int LEAST_ROOM = 16;

    private StatusBar() {}

    /**
     * The status line as a row of cells: the location at the left, and the
     * score and moves, or [zm 8.2.3] the time, at the right.
     */
    static Cell[] compose(String name, boolean timeGame, int first, int second, int width, TextAttributes attributes) {
        String right = timeGame ? time(first, second) : score(first, second, width);

        // One space at the left, two before the right-hand text, and one after
        // it.
        int room = width - right.length() - 4;
        if (name.length() > room) {
            // [zm 8.2.2.2] A name too long for the room it has is broken at its
            // last space and given an ellipsis.
            int cut = room > 3 ? name.lastIndexOf(' ', room - 3) : -1;
            name = (cut > 0 ? name.substring(0, cut) : name.substring(0, Math.max(room - 3, 0))) + "...";
        }

        Cell[] cells = new Cell[width];
        Arrays.fill(cells, new Cell(' ', attributes));
        for (int i = 0; i < name.length() && i + 1 < width; i++) {
            cells[i + 1] = new Cell(name.charAt(i), attributes);
        }
        int start = width - right.length() - 1;
        for (int i = 0; i < right.length() && start + i >= 0 && start + i < width; i++) {
            cells[start + i] = new Cell(right.charAt(i), attributes);
        }
        return cells;
    }

    private static String score(int score, int turns, int width) {
        String written = "Score: " + score + "     Moves: " + turns;
        return width - written.length() - 4 >= LEAST_ROOM ? written : score + "/" + turns;
    }

    // [zm 8.2.3.2] A twelve-hour clock with AM or PM, so that 4am and 4pm can
    // be told apart.
    private static String time(int hours, int minutes) {
        String meridian = hours >= 12 ? "PM" : "AM";
        int shown = hours % 12;
        if (shown == 0) {
            shown = 12;
        }
        // At least two digits after any minus sign, as .NET's D2 writes them.
        String digits = "%02d".formatted(Math.abs(minutes));
        return shown + ":" + (minutes < 0 ? "-" : "") + digits + " " + meridian;
    }
}
