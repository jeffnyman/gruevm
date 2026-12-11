package io.github.jeffnyman.gruevm.zmachine.screen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.io.StringWriter;
import java.util.List;
import org.junit.jupiter.api.Test;

class TextWriterScreenTest {
    private final StringWriter written = new StringWriter();

    private ScreenModel model(boolean showUpperWindow) {
        var memory = new ZMemory(StoryBuilder.version(5).build());
        return new ScreenModel(new TextWriterScreen(written, 80, 255, showUpperWindow), new StoryHeader(memory), memory);
    }

    private static void print(ScreenModel model, String text) {
        text.chars().forEach(c -> model.print(c == '\n' ? 13 : c));
    }

    // Writes "Score 10" into a one-line upper window, then a prompt below.
    private static void statusThenPrompt(ScreenModel model) {
        model.splitWindow(1);
        model.setWindow(ScreenModel.UPPER);
        print(model, "Score 10");
        model.setWindow(ScreenModel.LOWER);
        print(model, ">");
    }

    @Test
    void writesTheLowerWindowWithLineFeeds() {
        var model = model(false);

        print(model, "West of House\nYou are standing.");
        model.flush();

        assertEquals("West of House\nYou are standing.", written.toString());
    }

    @Test
    void writesTheCharacterGraphicsFontAsUnicode() {
        var model = model(false);
        model.setFont(TextAttributes.CHARACTER_GRAPHICS_FONT);

        print(model, "OOO");
        model.flush();

        assertEquals("═══", written.toString());
    }

    @Test
    void showsTheUpperWindowWhenTheGamePauses() {
        var model = model(true);
        statusThenPrompt(model);

        model.prepareForInput(false);

        // The prompt is ended, the window written, and the prompt begun again.
        assertEquals(">\nScore 10\n\n>", written.toString());
    }

    @Test
    void showsAnUnchangedUpperWindowOnlyOnce() {
        var model = model(true);
        statusThenPrompt(model);
        model.prepareForInput(false);
        model.inputEnded(new LineInput(List.of(), Zscii.NEWLINE));
        print(model, "\n>");

        model.prepareForInput(false);

        assertEquals(">\nScore 10\n\n>\n>", written.toString());
    }

    @Test
    void leavesTheUpperWindowOutUnlessAsked() {
        var model = model(false);
        statusThenPrompt(model);

        model.prepareForInput(false);

        assertEquals(">", written.toString());
    }

    @Test
    void needsAtLeastOneCell() {
        assertThrows(IllegalArgumentException.class, () -> new TextWriterScreen(written, 0, 1, false));
    }
}
