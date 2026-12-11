package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.core.random.ZMachineRandom;
import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;

/** A {@link TestStory} and the interpreter running it. */
final class Machine {
    final ZMemory memory;
    final Interpreter interpreter;
    final StringBuilder printed = new StringBuilder();

    private Machine(byte[] story) {
        memory = new ZMemory(story);
        interpreter = new Interpreter(memory, zscii -> printed.append(zscii == 13 ? '\n' : (char) zscii),
                new ZMachineRandom(1234));
    }

    /** A machine for {@code version} with {@code code} at $500. */
    static Machine of(int version, int... code) {
        return new Machine(TestStory.story(version, code).build());
    }

    /** A machine for a story already laid out. */
    static Machine of(StoryBuilder story) {
        return new Machine(story.build());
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
