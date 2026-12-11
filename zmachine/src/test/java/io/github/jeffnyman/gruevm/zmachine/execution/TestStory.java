package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.zmachine.StoryBuilder;

/**
 * A small story to run hand-assembled code in.
 *
 * <p>The layout: the object table at $80, an empty dictionary at $1F0, the
 * globals at $200, and code from $500, where static and high memory begin.
 * Versions 1 to 3 get two objects, the first with properties 5 (one byte, $2A)
 * and 3 (two bytes, $1234); later versions get one object with no properties.
 */
final class TestStory {
    static final int OBJECTS = 0x80;
    static final int DICTIONARY = 0x1F0;
    static final int GLOBALS = 0x200;
    static final int CODE = 0x500;

    private TestStory() {}

    /** The story for {@code version}, with {@code code} at $500, ready for more. */
    static StoryBuilder story(int version, int... code) {
        var builder = StoryBuilder.version(version, 2048).memoryMap(CODE, CODE)
                .word(0x06, CODE).word(0x0A, OBJECTS).word(0x0C, GLOBALS).word(0x08, DICTIONARY)
                .set(DICTIONARY, 0).set(DICTIONARY + 1, 7);
        if (version <= 3) {
            // Objects 1 and 2 at $BE and $C7; object 1's properties at $D0 and
            // object 2's, empty, at $D7.
            builder.word(0xBE + 7, 0xD0).word(0xC7 + 7, 0xD7)
                    .set(0xD1, 0x05).set(0xD2, 0x2A)
                    .set(0xD3, 0x23).word(0xD4, 0x1234);
        } else {
            // Object 1 at $FE, with its empty properties at $10C.
            builder.word(0xFE + 12, 0x10C);
        }
        for (int i = 0; i < code.length; i++) {
            builder.set(CODE + i, code[i]);
        }
        return builder;
    }
}
