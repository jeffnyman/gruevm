package io.github.jeffnyman.gruevm.zmachine.sound;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * One sound effect a game can ask for, as a frontend receives it.
 *
 * <p>[zm 9.2] Sound effects are numbered from 3 upward, 1 and 2 being the
 * bleeps, and [zm 9.2.1] come in two kinds, samples and music, which the game
 * can't tell apart but the interpreter must, since [zm 9.4.2] only one of each
 * kind plays at a time. [blorb 3] The format says which kind a sound is.
 *
 * @param number [zm 9.2] the number the game uses, 3 or more
 * @param format [blorb 3] AIFF, OGGV, MOD, or SONG, as the resource file has it
 * @param data the sound file's bytes, read-only; a complete AIFF file for that
 *     format
 * @param playsOnce [blorb 11.4] for a Version 3 game, whether the sound plays
 *     once rather than repeating until stopped, which the resource file says
 *     because the opcode can't
 */
public record SoundResource(int number, String format, ByteBuffer data, boolean playsOnce) {
    /** A sound, holding its bytes read-only. */
    public SoundResource {
        Objects.requireNonNull(format, "format");
        data = Objects.requireNonNull(data, "data").asReadOnlyBuffer();
    }

    @Override
    public ByteBuffer data() {
        return data.duplicate();
    }

    /** [blorb 14.3] Music, which has its own channel: MOD and SONG. */
    public boolean isMusic() {
        return format.equals("MOD ") || format.equals("SONG");
    }
}
