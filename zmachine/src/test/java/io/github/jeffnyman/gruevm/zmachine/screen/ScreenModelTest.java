package io.github.jeffnyman.gruevm.zmachine.screen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ScreenModelTest {
    /**
     * A grid of 10 by 6 that writes what it's given as text: a game's line
     * break as a newline, the width's as "~", and a more prompt as "[MORE]".
     */
    private static final class GridScreen implements Screen {
        final StringBuilder shown = new StringBuilder();
        int upperUpdates;
        private final Set<ScreenCapability> capabilities;

        GridScreen(boolean grid) {
            capabilities = grid
                    ? EnumSet.of(ScreenCapability.FIXED_GRID, ScreenCapability.FIXED_PITCH)
                    : EnumSet.of(ScreenCapability.FIXED_PITCH);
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
        public Set<ScreenCapability> capabilities() {
            return capabilities;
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
        public void wrapLine() {
            shown.append('~');
        }

        @Override
        public void eraseLowerWindow(ScreenColor background) {}

        @Override
        public void eraseToEndOfLine(ScreenColor background) {}

        @Override
        public void morePrompt() {
            shown.append("[MORE]");
        }

        @Override
        public void updateUpperWindow(ScreenModel model) {
            upperUpdates++;
        }
    }

    private static ScreenModel model(int version, Screen screen) {
        var memory = new ZMemory(StoryBuilder.version(version).build());
        return new ScreenModel(screen, new StoryHeader(memory), memory);
    }

    private static void print(ScreenModel model, String text) {
        text.chars().forEach(c -> model.print(c == '\n' ? 13 : c));
    }

    @Nested
    class LowerWindow {
        @Test
        void holdsAWordBackUntilItEnds() {
            var screen = new GridScreen(true);
            var model = model(5, screen);

            print(model, "open the");

            assertEquals("open ", screen.shown.toString());
            model.flush();
            assertEquals("open the", screen.shown.toString());
        }

        @Test
        void movesAWordThatWouldSpanTwoLinesOnAGrid() {
            var screen = new GridScreen(true);
            var model = model(5, screen);

            print(model, "a mailboxx is here\n");

            // "mailboxx" ends at the right edge, so the space after it is
            // swallowed rather than wrapped.
            assertEquals("a mailboxx~is here\n", screen.shown.toString());
        }

        @Test
        void breaksAWordWiderThanTheScreenWhereItMust() {
            var screen = new GridScreen(true);
            var model = model(5, screen);

            print(model, "abcdefghijklm\n");

            assertEquals("abcdefghij~klm\n", screen.shown.toString());
        }

        @Test
        void leavesWrappingToAScreenThatIsNotAGrid() {
            var screen = new GridScreen(false);
            var model = model(5, screen);

            print(model, "a mailbox is here\n");

            assertEquals("a mailbox is here\n", screen.shown.toString());
        }

        @Test
        void pausesOnceAScreenfulHasGoneBy() {
            var screen = new GridScreen(true);
            var model = model(5, screen);

            print(model, "1\n2\n3\n4\n5\n6\n");

            // Six lines high: five lines go by, and then a pause, so that the
            // first is still on the screen.
            assertEquals("1\n2\n3\n4\n5\n[MORE]6\n", screen.shown.toString());
        }

        @Test
        void doesNotPageWhileCommandsComeFromAFile() {
            var screen = new GridScreen(true);
            var model = model(5, screen);
            model.prepareForInput(true);

            print(model, "1\n2\n3\n4\n5\n6\n");

            assertFalse(screen.shown.toString().contains("[MORE]"));
        }

        @Test
        void printsAtOnceWhenNotBuffering() {
            var screen = new GridScreen(true);
            var model = model(5, screen);
            model.setBuffering(false);

            print(model, "ab");

            assertEquals("ab", screen.shown.toString());
        }
    }

    @Nested
    class UpperWindowTests {
        @Test
        void writesIntoTheGridAndDropsWhatRunsOffTheRight() {
            var model = model(5, new GridScreen(true));
            model.splitWindow(2);
            model.setWindow(ScreenModel.UPPER);

            print(model, "Hello there, world");

            assertEquals("Hello ther", model.upperWindow().rowText(1));
            assertArrayEquals(new int[] {1, 11}, model.cursor());
        }

        @Test
        void neverScrollsPastItsLastLine() {
            var model = model(5, new GridScreen(true));
            model.splitWindow(2);
            model.setWindow(ScreenModel.UPPER);

            print(model, "a\nb\nc");

            assertEquals("a         ", model.upperWindow().rowText(1));
            assertEquals("c         ", model.upperWindow().rowText(2));
        }

        @Test
        void growsToReachACursorBelowIt() {
            var model = model(5, new GridScreen(true));
            model.splitWindow(1);
            model.setWindow(ScreenModel.UPPER);

            assertFalse(model.setCursor(3, 4));

            assertEquals(3, model.upperWindow().lines());
            assertArrayEquals(new int[] {3, 4}, model.cursor());
            assertTrue(model.setCursor(2, 10));
        }

        @Test
        void isClearedWhenSplitInVersion3() {
            var model = model(3, new GridScreen(true));
            model.splitWindow(1);
            model.setWindow(ScreenModel.UPPER);
            print(model, "x");
            model.setWindow(ScreenModel.LOWER);

            model.splitWindow(2);

            assertEquals(" ", model.upperWindow().rowText(1).substring(0, 1));
        }

        @Test
        void keepsTheVersion3StatusLineOutOfTheUpperWindow() {
            var model = model(3, new GridScreen(true));

            model.splitWindow(20);

            assertEquals(5, model.upperWindow().lines());
        }

        @Test
        void isFixedPitchWhateverTheStyle() {
            var model = model(5, new GridScreen(true));
            model.setWindow(ScreenModel.UPPER);
            model.setTextStyle(TextAttributes.BOLD);

            assertEquals(TextAttributes.BOLD | TextAttributes.FIXED_PITCH, model.attributes().style());
        }

        @Test
        void unsplitsAndClearsOnEraseWindowMinusOne() {
            var model = model(5, new GridScreen(true));
            model.splitWindow(2);
            model.setWindow(ScreenModel.UPPER);

            assertTrue(model.eraseWindow(-1));

            assertEquals(0, model.upperWindow().lines());
            assertEquals(ScreenModel.LOWER, model.currentWindow());
            assertFalse(model.eraseWindow(2));
        }

        @Test
        void refusesWindowsThatDoNotExist() {
            var model = model(5, new GridScreen(true));

            assertThrows(IllegalArgumentException.class, () -> model.setWindow(2));
        }
    }

    @Nested
    class Appearance {
        @Test
        void addsStylesUntilRomanClearsThem() {
            var model = model(5, new GridScreen(false));

            model.setTextStyle(TextAttributes.BOLD);
            model.setTextStyle(TextAttributes.ITALIC);
            assertEquals(TextAttributes.BOLD | TextAttributes.ITALIC, model.attributes().style());

            model.setTextStyle(0);
            assertEquals(TextAttributes.ROMAN, model.attributes().style());
        }

        @Test
        void resolvesCurrentAndDefaultColors() {
            var model = model(5, new GridScreen(false));

            assertTrue(model.setColors(ScreenColor.RED, ScreenColor.BLUE));
            assertTrue(model.setColors(ScreenColor.CURRENT, ScreenColor.DEFAULT));

            assertEquals(ScreenColor.RED, model.attributes().foreground());
            assertEquals(ScreenColor.BLACK, model.attributes().background());
        }

        @Test
        void refusesTheVersion6ColorsElsewhere() {
            var model = model(5, new GridScreen(false));

            assertFalse(model.setColors(ScreenColor.LIGHT_GRAY, ScreenColor.BLACK));
            assertFalse(model.setColors(null, ScreenColor.BLACK));
        }

        @Test
        void takesTheNearestColorToATrueColor() {
            var model = model(5, new GridScreen(false));

            assertTrue(model.setTrueColors(0x001C, ScreenColor.TRUE_DEFAULT));

            assertEquals(ScreenColor.RED, model.attributes().foreground());
            assertFalse(model.setTrueColors(-3, 0));
        }

        @Test
        void changesFontOnlyToOneTheScreenHas() {
            var model = model(5, new GridScreen(false));

            assertEquals(TextAttributes.NORMAL_FONT, model.setFont(TextAttributes.FIXED_PITCH_FONT));
            assertEquals(0, model.setFont(TextAttributes.CHARACTER_GRAPHICS_FONT));
            assertEquals(TextAttributes.FIXED_PITCH_FONT, model.setFont(0));
        }
    }

    @Nested
    class StatusLine {
        @Test
        void showsTheLocationAndScore() {
            var model = model(3, new WideScreen());

            model.showStatusLine("West of House", false, 0, 1);

            assertEquals(" West of House" + " ".repeat(44) + "Score: 0     Moves: 1 ", text(model));
        }

        @Test
        void showsTheTimeOnATwelveHourClock() {
            var model = model(3, new WideScreen());

            model.showStatusLine("Bedroom", true, 0, 5);

            assertTrue(text(model).endsWith(" 12:05 AM "));
        }

        @Test
        void shortensTheScoreAndTheNameWhenRoomRunsOut() {
            var model = model(3, new GridScreen(false));

            model.showStatusLine("Hall", false, 10, 20);

            assertEquals(" ...10/20 ", text(model));
        }

        @Test
        void isOnlyForVersions1To3() {
            var model = model(4, new WideScreen());

            model.showStatusLine("Hall", false, 0, 0);

            assertEquals(null, model.statusLine());
        }

        private String text(ScreenModel model) {
            var text = new StringBuilder();
            model.statusLine().forEach(cell -> text.append(cell.character()));
            return text.toString();
        }
    }

    private static final class WideScreen implements Screen {
        @Override
        public int width() {
            return 80;
        }

        @Override
        public int height() {
            return 25;
        }

        @Override
        public Set<ScreenCapability> capabilities() {
            return EnumSet.noneOf(ScreenCapability.class);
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
            return true;
        }

        @Override
        public void print(String text, TextAttributes attributes) {}

        @Override
        public void newLine() {}

        @Override
        public void eraseLowerWindow(ScreenColor background) {}

        @Override
        public void eraseToEndOfLine(ScreenColor background) {}

        @Override
        public void morePrompt() {}

        @Override
        public void updateUpperWindow(ScreenModel model) {}
    }
}
