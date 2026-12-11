package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.input.InputTimer;
import io.github.jeffnyman.gruevm.zmachine.input.LineInput;
import io.github.jeffnyman.gruevm.zmachine.input.LineInputRequest;
import io.github.jeffnyman.gruevm.zmachine.input.TextReaderInput;
import io.github.jeffnyman.gruevm.zmachine.text.UnicodeTranslationTable;
import io.github.jeffnyman.gruevm.zmachine.text.Zscii;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;

/**
 * The console as a keyboard: a {@link TextReaderInput} over standard input,
 * which echoes the commands it reads when they don't come from a person at a
 * terminal. A pipe or a file shows nothing as it's consumed, so without the
 * echo the play would read as answers to questions nobody asked.
 */
final class ConsoleInput implements Input {
    private final TextReaderInput keyboard;
    private final Writer echo;
    private final int version;
    private final UnicodeTranslationTable extraCharacters;

    /**
     * @param echo where to show the commands read, or null when the terminal
     *     shows them itself
     */
    ConsoleInput(Reader in, Writer echo, int version, UnicodeTranslationTable extraCharacters) {
        keyboard = new TextReaderInput(in, extraCharacters);
        this.echo = echo;
        this.version = version;
        this.extraCharacters = extraCharacters;
    }

    @Override
    public LineInput readLine(LineInputRequest request) {
        LineInput line = keyboard.readLine(request);
        if (echo != null) {
            var shown = new StringBuilder();
            for (int code : line.text().subList(request.initial().size(), line.text().size())) {
                int unicode = Zscii.toUnicode(code, version, extraCharacters);
                if (unicode != Zscii.NONE) {
                    shown.append((char) unicode);
                }
            }
            try {
                echo.write(shown.append('\n').toString());
                echo.flush();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return line;
    }

    @Override
    public int readKey(InputTimer timer) {
        return keyboard.readKey(timer);
    }
}
