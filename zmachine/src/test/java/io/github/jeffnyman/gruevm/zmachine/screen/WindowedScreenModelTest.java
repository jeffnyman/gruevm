package io.github.jeffnyman.gruevm.zmachine.screen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WindowedScreenModelTest {
    /**
     * A screen of 10 by 6 cells, each {@code fontWidth} units wide and
     * {@code fontHeight} high, that writes what it's given as text: a line
     * break as a newline and a more prompt as "[MORE]".
     */
    private static final class CellScreen implements Screen {
        final StringBuilder shown = new StringBuilder();
        final List<ScreenColor> erasedTo = new ArrayList<>();
        int updates;
        private final boolean grid;
        private final int fontWidth;
        private final int fontHeight;

        CellScreen(boolean grid, int fontWidth, int fontHeight) {
            this.grid = grid;
            this.fontWidth = fontWidth;
            this.fontHeight = fontHeight;
        }

        @Override
        public int width() {
            return 10;
        }

        @Override
        public int height() {
            return 6;
        }

        @Override
        public int fontWidth() {
            return fontWidth;
        }

        @Override
        public int fontHeight() {
            return fontHeight;
        }

        @Override
        public Set<ScreenCapability> capabilities() {
            return grid
                    ? EnumSet.of(ScreenCapability.FIXED_GRID, ScreenCapability.FIXED_PITCH)
                    : EnumSet.of(ScreenCapability.FIXED_PITCH);
        }

        @Override
        public ScreenColor defaultForeground() {
            return ScreenColor.WHITE;
        }

        @Override
        public ScreenColor defaultBackground() {
            return ScreenColor.BLACK;
        }

        @Override
        public boolean canPrint(char character) {
            return character < 0x100;
        }

        @Override
        public void print(String text, TextAttributes attributes) {
            shown.append(text);
        }

        @Override
        public void newLine() {
            shown.append('\n');
        }

        @Override
        public void eraseLowerWindow(ScreenColor background) {
            erasedTo.add(background);
        }

        @Override
        public void eraseToEndOfLine(ScreenColor background) {}

        @Override
        public void morePrompt() {
            shown.append("[MORE]");
        }

        @Override
        public void updateUpperWindow(ScreenModel model) {}

        @Override
        public void updateWindows(WindowedScreenModel model) {
            updates++;
        }
    }

    private static WindowedScreenModel model(Screen screen) {
        var memory = new ZMemory(StoryBuilder.version(6).build());
        return new WindowedScreenModel(screen, new StoryHeader(memory), memory);
    }

    private static WindowedScreenModel grid() {
        return model(new CellScreen(true, 1, 1));
    }

    private static void print(WindowedScreenModel model, String text) {
        text.chars().forEach(c -> model.print(c == '\n' ? 13 : c));
    }

    private static String rows(WindowedScreenModel model) {
        var rows = new StringBuilder();
        for (int row = 0; row < model.height(); row++) {
            rows.append(model.rowText(row).stripTrailing()).append('|');
        }
        return rows.toString();
    }

    @Nested
    class Windows {
        @Test
        void startWithWindow0FillingTheScreenInUnits() {
            var model = model(new CellScreen(true, 4, 2));

            assertEquals(List.of(40, 12), List.of(model.unitsWide(), model.unitsHigh()));
            ZWindow lower = model.window(0);
            assertEquals(List.of(1, 1, 12, 40), List.of(lower.y(), lower.x(), lower.height(), lower.width()));
            // [zm 8.8.3.3] Window 0 wraps, scrolls, copies to the transcript,
            // and buffers; the others only buffer.
            assertEquals(0x0F, lower.attributes());
            ZWindow upper = model.window(1);
            assertEquals(List.of(0, 40, 0x08), List.of(upper.height(), upper.width(), upper.attributes()));
            assertEquals(List.of(0, 0), List.of(model.window(7).height(), model.window(7).width()));
            assertEquals(0, model.currentWindow());
        }

        @Test
        void splitTheScreenBetweenWindows1And0() {
            var model = grid();
            print(model, "a\nb\nc\nd");
            model.flush();

            model.splitWindow(2);

            assertEquals(List.of(1, 2), List.of(model.window(1).y(), model.window(1).height()));
            assertEquals(List.of(3, 4), List.of(model.window(0).y(), model.window(0).height()));
            // [zm op:split_window] Window 0's cursor keeps its place on the
            // screen, the fourth line, which is now the window's second.
            assertEquals(List.of(2, 2), List.of(model.window(0).cursorY(), model.window(0).cursorX()));
        }

        @Test
        void sendACursorLeftOutsideBySplittingToTheTop() {
            var model = grid();
            model.splitWindow(3);
            print(model, "a\nb\n");
            model.flush();

            model.splitWindow(5);

            // Window 0's cursor was at the screen's sixth line, now outside.
            assertEquals(1, model.window(0).cursorY());
        }

        @Test
        void areSelectedByNumberOrAsTheCurrentOne() {
            var model = grid();

            assertTrue(model.setWindow(3));
            assertEquals(3, model.currentWindow());
            assertTrue(model.setWindow(WindowedScreenModel.CURRENT_WINDOW));
            assertEquals(3, model.currentWindow());
            assertFalse(model.setWindow(8));
            assertFalse(model.setWindow(-1));
        }

        @Test
        void moveAndResizeWithoutChangingTheScreen() {
            var model = grid();
            print(model, "abc");
            model.flush();

            assertTrue(model.moveWindow(2, 3, 4));
            assertTrue(model.windowSize(2, 2, 5));

            ZWindow window = model.window(2);
            assertEquals(List.of(3, 4, 2, 5), List.of(window.y(), window.x(), window.height(), window.width()));
            assertEquals("abc", model.rowText(0).stripTrailing());
            assertFalse(model.moveWindow(9, 1, 1));
            assertFalse(model.windowSize(9, 1, 1));
        }

        @Test
        void sendACursorLeftOutsideAResizedWindowToTheTop() {
            var model = grid();
            print(model, "a\nb\nc\n");
            model.flush();

            model.windowSize(0, 2, 10);

            assertEquals(List.of(1, 1), List.of(model.window(0).cursorY(), model.window(0).cursorX()));
        }

        @Test
        void setOrClearOrFlipTheirAttributes() {
            var model = grid();

            model.windowStyle(1, ZWindow.WRAPPING, 1);
            assertEquals(0x09, model.window(1).attributes());
            model.windowStyle(1, ZWindow.BUFFERING, 2);
            assertEquals(0x01, model.window(1).attributes());
            model.windowStyle(1, 0x03, 3);
            assertEquals(0x02, model.window(1).attributes());
            model.windowStyle(1, 0xFF, 0);
            assertEquals(0x0F, model.window(1).attributes());
            assertFalse(model.windowStyle(9, 0, 0));
        }

        @Test
        void readAndWriteTheirProperties() {
            var model = grid();

            assertTrue(model.putProperty(2, 6, 3));
            assertTrue(model.putProperty(2, 11, 0x0504));
            assertEquals(3, model.property(2, 6));
            assertEquals(0x0504, model.property(2, 11));
            assertEquals(ScreenColor.GREEN, model.window(2).foreground);
            assertEquals(ScreenColor.YELLOW, model.window(2).background);
            // [zm 8.8.3.2.8] The true colors can be read but not written.
            assertEquals(0x7FFF, model.property(2, 16));
            assertFalse(model.putProperty(2, 16, 0));
            assertNull(model.property(2, 18));
            assertNull(model.property(8, 0));
            assertFalse(model.putProperty(8, 0, 0));
        }

        @Test
        void giveTheWidthTextMustFitInsideTheMargins() {
            var model = grid();
            model.setMargins(2, 3, 0);

            assertEquals(5, model.textWidth(0));
            assertEquals(10, model.textWidth(9));
        }

        @Test
        void haveTheirOwnColorsAndFonts() {
            var model = grid();

            assertTrue(model.setColors(ScreenColor.RED, ScreenColor.BLUE, 2));
            assertEquals(1, model.setFont(TextAttributes.FIXED_PITCH_FONT, 2));

            assertEquals(ScreenColor.WHITE, model.window(0).foreground);
            assertEquals(ScreenColor.RED, model.window(2).foreground);
            assertEquals(TextAttributes.FIXED_PITCH_FONT, model.window(2).font());
            assertEquals(TextAttributes.NORMAL_FONT, model.window(0).font());
            // Font 0 asks which font is in use, and an unavailable one is refused.
            assertEquals(TextAttributes.FIXED_PITCH_FONT, model.setFont(0, 2));
            assertEquals(0, model.setFont(TextAttributes.PICTURE_FONT, 2));
            assertEquals(0, model.setFont(1, 9));
        }
    }

    @Nested
    class Text {
        @Test
        void wrapsWholeWordsInAWindowThatWraps() {
            var model = grid();

            print(model, "a mailboxx is here");
            model.flush();

            assertEquals("a mailboxx|is here|||||", rows(model));
        }

        @Test
        void dropsWhatPassesTheMarginInAWindowThatDoesNot() {
            var model = grid();
            model.windowStyle(0, ZWindow.WRAPPING, 2);

            print(model, "abcdefghijklm");
            model.flush();

            assertEquals("abcdefghij|||||", rows(model).substring(0, 15));
            // [zm 8.8.3.1.1] The cursor stays at the right margin.
            assertEquals(11, model.window(0).cursorX());
        }

        @Test
        void placesCharactersAtOnceWhenNotBuffering() {
            var model = grid();
            model.setBuffering(false);

            print(model, "ab");

            assertEquals("ab", model.rowText(0).stripTrailing());
        }

        @Test
        void keepsInsideTheMargins() {
            var model = grid();
            model.setMargins(2, 3, 0);

            print(model, "abc defgh");
            model.flush();

            assertEquals("  abc|  defgh|||||", rows(model));
        }

        @Test
        void scrollsAWindowThatHasRunOutOfLines() {
            var model = grid();

            print(model, "1\n2\n3\n4\n5\n6\n7");
            model.flush();

            assertEquals("2|3|4|5|6|7|", rows(model));
        }

        @Test
        void overprintsTheLastLineOfAWindowThatDoesNotScroll() {
            var model = grid();
            model.splitWindow(2);
            model.setWindow(1);

            print(model, "ab\ncd\nef");
            model.flush();

            assertEquals("ab|ef|", rows(model).substring(0, 6));
        }

        @Test
        void pausesBeforeScrollingAwayLinesNotYetRead() {
            var screen = new CellScreen(true, 1, 1);
            var model = model(screen);

            print(model, "1\n2\n3\n4\n5\n6\n7\n");

            assertTrue(screen.shown.toString().contains("[MORE]"), screen.shown.toString());
        }

        @Test
        void doesNotPauseForInputPlayedFromAFile() {
            var screen = new CellScreen(true, 1, 1);
            var model = model(screen);
            model.prepareForInput(true);

            print(model, "1\n2\n3\n4\n5\n6\n7\n");

            assertEquals("", screen.shown.toString());
        }

        @Test
        void streamsTextRowByRowToAScreenThatIsNotAGrid() {
            var screen = new CellScreen(false, 1, 1);
            var model = model(screen);

            print(model, "west of\nhouse");
            model.flush();

            assertEquals("west of\nhouse", screen.shown.toString());
        }

        @Test
        void recordsTypedInputInTheCellsWithoutStreamingIt() {
            var screen = new CellScreen(false, 1, 1);
            var model = model(screen);
            print(model, ">");
            model.flush();

            model.inputEnded(new LineInput(List.of((int) 'g', (int) 'o'), 13));

            assertEquals(">go", model.rowText(0).stripTrailing());
            assertEquals(2, model.window(0).cursorY());
            assertEquals(">", screen.shown.toString());
        }

        @Test
        void measuresAndPlacesInUnits() {
            // Characters 2 units wide and 2 high: the screen is 20 by 12.
            var model = model(new CellScreen(true, 2, 2));

            print(model, "ab\nc");
            model.flush();

            assertEquals(List.of(3, 3), List.of(model.window(0).cursorY(), model.window(0).cursorX()));
            assertEquals("ab|c|", rows(model).substring(0, 5));
        }

        @Test
        void placesACharacterInTheCellHoldingItsMiddle() {
            // Characters 1 unit wide and 4 high, so a line of text five units
            // down sits mostly in the second row.
            var model = model(new CellScreen(true, 1, 4));
            model.setCursor(4, 1, 0);

            print(model, "x");
            model.flush();

            assertEquals("|x|", rows(model).substring(0, 3));
        }

        @Test
        void rescuesAWindow0ThatCanNeverBeSeen() {
            var model = grid();
            model.windowSize(0, 0, 0);

            print(model, "ok");
            model.flush();

            assertEquals(List.of(6, 10), List.of(model.window(0).height(), model.window(0).width()));
            assertEquals("ok", model.rowText(0).stripTrailing());
        }

        @Test
        void givesTransparentTextTheBackgroundAlreadyThere() {
            var model = grid();
            model.setColors(ScreenColor.CURRENT, ScreenColor.TRANSPARENT, 0);

            print(model, "a");
            model.flush();

            assertEquals(ScreenColor.BLACK, model.cell(0, 0).attributes().background());
        }
    }

    @Nested
    class Erasing {
        @Test
        void clearsOneWindowAndSendsItsCursorHome() {
            var model = grid();
            print(model, "abc\ndef\nghi");
            model.flush();
            model.moveWindow(2, 2, 2);
            model.windowSize(2, 1, 2);
            model.setCursor(1, 2, 2);

            assertTrue(model.eraseWindow(2));

            assertEquals("abc|d|ghi|", rows(model).substring(0, 10));
            assertEquals(List.of(1, 1), List.of(model.window(2).cursorY(), model.window(2).cursorX()));
            assertFalse(model.eraseWindow(8));
        }

        @Test
        void clearsTheCurrentWindowForMinus3() {
            var model = grid();
            print(model, "abc");
            model.flush();

            assertTrue(model.eraseWindow(WindowedScreenModel.CURRENT_WINDOW));

            assertEquals("", model.rowText(0).strip());
        }

        @Test
        void clearsAndUnsplitsTheScreenForMinus1() {
            var screen = new CellScreen(true, 1, 1);
            var model = model(screen);
            model.splitWindow(2);
            model.setWindow(1);
            print(model, "top");

            model.eraseWindow(-1);

            assertEquals("||||||", rows(model));
            assertEquals(0, model.currentWindow());
            assertEquals(List.of(1, 6), List.of(model.window(0).y(), model.window(0).height()));
            assertEquals(0, model.window(1).height());
        }

        @Test
        void clearsTheScreenAsItIsForMinus2() {
            var model = grid();
            model.splitWindow(2);
            model.setWindow(1);
            print(model, "top");
            model.setColors(ScreenColor.CURRENT, ScreenColor.BLUE, 1);

            model.eraseWindow(-2);

            assertEquals("||||||", rows(model));
            assertEquals(1, model.currentWindow());
            assertEquals(2, model.window(1).height());
            assertEquals(ScreenColor.BLUE, model.cell(5, 9).attributes().background());
        }

        @Test
        void clearsALineFromTheCursorToTheMargin() {
            var model = grid();
            print(model, "abcdefgh");
            model.flush();
            model.setCursor(1, 3, 0);

            model.eraseLine(1);

            assertEquals("ab", model.rowText(0).stripTrailing());
            assertEquals(3, model.window(0).cursorX());
        }

        @Test
        void clearsAGivenNumberOfUnitsLessOne() {
            var model = grid();
            print(model, "abcdefgh");
            model.flush();
            model.setCursor(1, 3, 0);

            model.eraseLine(3);

            assertEquals("ab  efgh", model.rowText(0).stripTrailing());
        }
    }

    @Nested
    class Cursor {
        @Test
        void isBroughtInsideTheWindow() {
            var model = grid();

            model.setCursor(20, 30, 0);

            assertEquals(List.of(6, 10), List.of(model.window(0).cursorY(), model.window(0).cursorX()));
        }

        @Test
        void goesToTheLeftMarginFromOutsideTheMargins() {
            var model = grid();
            model.setMargins(2, 2, 0);

            model.setCursor(3, 10, 0);

            assertEquals(List.of(3, 3), List.of(model.window(0).cursorY(), model.window(0).cursorX()));
        }

        @Test
        void canBeHiddenAndShownAgain() {
            var model = grid();

            model.setCursor(-1, 0, 0);
            assertFalse(model.cursorVisible());
            model.setCursor(-2, 0, 0);
            assertTrue(model.cursorVisible());
            assertFalse(model.setCursor(1, 1, 9));
        }

        @Test
        void isReadAfterBufferedTextIsPlaced() {
            var model = grid();

            print(model, "abc");

            assertArrayEquals(new int[] {1, 4}, model.cursor());
        }
    }

    @Nested
    class Colors {
        @Test
        void canBeTakenFromUnderTheCursor() {
            var model = grid();
            model.setColors(ScreenColor.RED, ScreenColor.GREEN, 0);
            print(model, "a");
            model.flush();
            model.setColors(ScreenColor.WHITE, ScreenColor.BLACK, 0);
            model.setCursor(1, 1, 2);

            assertTrue(model.setColors(ScreenColor.UNDER_CURSOR, ScreenColor.UNDER_CURSOR, 2));

            assertEquals(List.of(ScreenColor.RED, ScreenColor.GREEN),
                    List.of(model.window(2).foreground, model.window(2).background));
        }

        @Test
        void refuseATransparentForeground() {
            var model = grid();

            assertFalse(model.setColors(ScreenColor.TRANSPARENT, ScreenColor.BLACK, 0));
            assertTrue(model.setColors(ScreenColor.BLACK, ScreenColor.TRANSPARENT, 0));
            assertEquals(ScreenColor.TRUE_TRANSPARENT, model.window(0).property(17));
        }

        @Test
        void comeFromTrueColorsAsTheNearestAndKeepTheExactValue() {
            var model = grid();

            assertTrue(model.setTrueColors(0x001C, ScreenColor.TRUE_DEFAULT, 0));

            assertEquals(ScreenColor.RED, model.window(0).foreground);
            assertEquals(ScreenColor.BLACK, model.window(0).background);
            assertEquals(0x001C, model.window(0).property(16));
            assertFalse(model.setTrueColors(ScreenColor.TRUE_TRANSPARENT, 0, 0));
            assertFalse(model.setTrueColors(0, -5, 0));
        }

        @Test
        void areSharedByEveryWindowUnderTheAmigaRule() {
            var model = grid();
            print(model, "a");
            model.flush();
            model.setSharedColors(true);

            model.setColors(ScreenColor.RED, ScreenColor.BLUE, 3);

            assertEquals(ScreenColor.RED, model.window(0).foreground);
            assertEquals(ScreenColor.BLUE, model.window(7).background);
            assertEquals(ScreenColor.RED, model.cell(0, 0).attributes().foreground());
            assertEquals(ScreenColor.BLUE, model.cell(5, 9).attributes().background());
        }
    }

    @Nested
    class Scrolling {
        @Test
        void movesAWindowsContentsUpOrDown() {
            var model = grid();
            print(model, "a\nb\nc");
            model.flush();

            model.scrollWindow(0, 1);
            assertEquals("b|c|||||", rows(model).substring(0, 8));
            model.scrollWindow(0, -2);
            assertEquals("||b|c|||", rows(model).substring(0, 8));
            assertFalse(model.scrollWindow(9, 1));
        }

        @Test
        void clearsAWindowScrolledFurtherThanItIsHigh() {
            var model = grid();
            print(model, "a\nb");
            model.flush();

            model.scrollWindow(0, 6);

            assertEquals("||||||", rows(model));
        }
    }

    @Nested
    class NewlineInterrupts {
        @Test
        void callTheRoutineWhenTheCountdownEndsBeforeMovingToTheNewLine() {
            var model = grid();
            List<Integer> calls = new ArrayList<>();
            model.setNewlineInterrupt(routine -> calls.add(routine * 100 + model.window(0).cursorY()));
            model.putProperty(0, 8, 0x1234 & 0xFF);
            model.putProperty(0, 9, 2);

            print(model, "a\nb\nc\n");

            // Called once, on the second newline, while still on line 2.
            assertEquals(List.of(0x34 * 100 + 2), calls);
            assertEquals(0, model.window(0).property(9));
        }

        @Test
        void callTheRoutineAfterMovingForZorkZero() {
            var model = grid();
            List<Integer> lines = new ArrayList<>();
            model.setZorkZeroInterruptOrder(true);
            model.setNewlineInterrupt(routine -> lines.add(model.window(0).cursorY()));
            model.putProperty(0, 9, 1);

            print(model, "a\n");

            assertEquals(List.of(2), lines);
        }
    }

    @Test
    void startsOverWhenReset() {
        var screen = new CellScreen(true, 1, 1);
        var model = model(screen);
        model.splitWindow(2);
        model.setWindow(1);
        print(model, "top");
        model.setMargins(1, 1, 0);

        model.reset();

        assertEquals("||||||", rows(model));
        assertEquals(0, model.currentWindow());
        assertEquals(List.of(1, 6, 0), List.of(model.window(0).y(), model.window(0).height(),
                model.window(0).property(6)));
        assertEquals(List.of(ScreenColor.BLACK, ScreenColor.BLACK), screen.erasedTo);
    }
}
