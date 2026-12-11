package io.github.jeffnyman.gruevm.zmachine.streams;

import java.io.Writer;

/**
 * Where the frontend puts the files a game asks for: [zm 7.1.1.2] a
 * transcript, and [zm 7.1.2.3] a record of commands.
 *
 * <p>Each returns null when there's no file, because the player declined or
 * the frontend has no files at all, which the game is then told.
 */
public interface FileChooser {
    /** A frontend with no files. */
    FileChooser NONE = new FileChooser() {
        @Override
        public Writer openTranscript() {
            return null;
        }

        @Override
        public Writer openCommandRecord() {
            return null;
        }
    };

    /** A file to write the transcript to, or null. */
    Writer openTranscript();

    /** A file to record commands in, or null. */
    Writer openCommandRecord();
}
