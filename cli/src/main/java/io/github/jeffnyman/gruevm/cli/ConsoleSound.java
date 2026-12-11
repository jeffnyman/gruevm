package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.zmachine.sound.Sound;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;

/**
 * [zm 9.2] The console's sound: a bleep, as the terminal's bell, and nothing
 * more, which the game is told so that it plays its sounds silently.
 */
final class ConsoleSound implements Sound {
    private final Writer screen;

    ConsoleSound(Writer screen) {
        this.screen = screen;
    }

    @Override
    public boolean canPlaySounds() {
        return false;
    }

    @Override
    public void bleep(int number) {
        try {
            screen.write(0x07);
            screen.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
