package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.input.Input;
import io.github.jeffnyman.gruevm.zmachine.screen.TextWriterScreen;
import io.github.jeffnyman.gruevm.zmachine.sound.Sound;
import io.github.jeffnyman.gruevm.zmachine.streams.FileChooser;
import java.io.StringWriter;

/** A {@link TestStory} and the interpreter running it. */
final class Machine {
    final ZMemory memory;
    final Interpreter interpreter;
    private final StringWriter screen = new StringWriter();

    private Machine(byte[] story, Input input, FileChooser files, Sound sound) {
        memory = new ZMemory(story);
        interpreter = new Interpreter(memory, new TextWriterScreen(screen), input, new ZMachineRandom(1234), files,
                sound, null, false);
    }

    /** Everything the game has printed to the screen. */
    String printed() {
        interpreter.streams().flush();
        return screen.toString();
    }

    /** A machine for {@code version} with {@code code} at $500. */
    static Machine of(int version, int... code) {
        return new Machine(TestStory.story(version, code).build(), Input.NONE, FileChooser.NONE, Sound.NONE);
    }

    /** A machine for a story already laid out. */
    static Machine of(StoryBuilder story) {
        return new Machine(story.build(), Input.NONE, FileChooser.NONE, Sound.NONE);
    }

    /** A machine for a story already laid out, with a keyboard and files. */
    static Machine of(StoryBuilder story, Input input, FileChooser files) {
        return new Machine(story.build(), input, files, Sound.NONE);
    }

    /** A machine for a story already laid out, making sound through {@code sound}. */
    static Machine of(StoryBuilder story, Sound sound) {
        return new Machine(story.build(), Input.NONE, FileChooser.NONE, sound);
    }

    /** Runs to the end, which the code must reach within a thousand instructions. */
    Machine run() {
        if (interpreter.run(1000) != StopReason.QUIT) {
            throw new AssertionError("The code didn't quit.");
        }
        return this;
    }

    /** Global variable {@code index}, counting from 0 as G00. */
    int global(int index) {
        return memory.readWord(TestStory.GLOBALS + 2 * index);
    }
}
