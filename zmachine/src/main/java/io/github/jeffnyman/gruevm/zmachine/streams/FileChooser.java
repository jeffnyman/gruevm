package io.github.jeffnyman.gruevm.zmachine.streams;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;

/**
 * Where the frontend finds the files a game asks for: [zm 7.1.1.2] a
 * transcript, [zm 7.1.2.3] a record of commands, [zm 10.2.3] a file of
 * commands to play, [zm op:save] saved games, and [zm 7.6] auxiliary files.
 *
 * <p>Each returns null when there's no file, because the player declined or
 * the frontend has no files at all, which the game is then told.
 * [zm 7.6.5] Interpreters are allowed not to support external files, so saved
 * games and auxiliary files are declined unless a frontend offers them.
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

        @Override
        public Reader openCommandFile() {
            return null;
        }
    };

    /** A file to write the transcript to, or null. */
    Writer openTranscript();

    /** A file to record commands in, or null. */
    Writer openCommandRecord();

    /** A file of commands to play as input stream 1, or null, in which case the keyboard stays current. */
    Reader openCommandFile();

    /** [zm op:save] Where a saved game is written, or null if the player declined, which makes the save fail. */
    default OutputStream openSaveFile() {
        return null;
    }

    /**
     * [zm op:restore] The saved game to read, or null if the player declined or
     * there's none, which makes the restore fail.
     */
    default InputStream openRestoreFile() {
        return null;
    }

    /**
     * [zm 7.6] An auxiliary file the game named, to write, or null if it can't
     * be.
     *
     * @param name the game's name for it, already made safe by
     *     {@link io.github.jeffnyman.gruevm.zmachine.saves.AuxiliaryFileName}
     * @param prompt [zm op:save] whether the game wants the player asked to
     *     confirm the name
     */
    default OutputStream openAuxiliaryFileToWrite(String name, boolean prompt) {
        return null;
    }

    /** [zm 7.6] An auxiliary file the game named, to read, or null if it can't be. */
    default InputStream openAuxiliaryFileToRead(String name, boolean prompt) {
        return null;
    }
}
