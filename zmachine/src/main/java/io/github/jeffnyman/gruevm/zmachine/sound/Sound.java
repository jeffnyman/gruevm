package io.github.jeffnyman.gruevm.zmachine.sound;

/**
 * What a frontend provides for sound: a bleep, and the playing of sound
 * resources in the background.
 *
 * <p>[zm 9.1] The interpreter is expected to know where sound effects come
 * from, and [zm 9.4] they play in the background while the machine goes on
 * working. The rules of section 9 (which sounds may play at once, when the
 * game's end-of-sound routine runs, and the queueing The Lurking Horror needs)
 * live in {@link SoundModel}; what's left for a frontend is to make noise. A
 * frontend with no audio says so through {@link #canPlaySounds()}, which the
 * header passes on to the game, and need only bleep, or not even that.
 *
 * <p>A frontend that plays sounds calls the callback it's given at the end of
 * every cycle of a sound, on whatever thread it likes; the model takes it from
 * there at a safe point in the interpreter.
 */
public interface Sound {
    /** A frontend with no audio at all: no sounds, and a bleep that goes nowhere. */
    Sound NONE = new Sound() {
        @Override
        public boolean canPlaySounds() {
            return false;
        }

        @Override
        public void bleep(int number) {}
    };

    /** [zm 9.1.2] Whether sounds beyond a bleep can be played. */
    boolean canPlaySounds();

    /** [zm 9.2] A bleep: 1 is high-pitched, 2 low-pitched. */
    void bleep(int number);

    /** [zm 9.4.1] The game intends to use this sound soon; it may be loaded ahead of time. */
    default void prepare(SoundResource sound) {}

    /**
     * [zm 9.4.2] Starts a sound in the background.
     *
     * @param volume [zm 9.3] from 1 to 8, 8 being loudest
     * @param repeats [zm 9.4.3] how many times to play it in all, or -1 forever
     * @param cycleEnded to be called each time one play of the sound ends, the
     *     last included, from any thread
     */
    default void play(SoundResource sound, int volume, int repeats, Runnable cycleEnded) {}

    /** [zm 9.4.2] Stops a sound if it's playing. */
    default void stopPlaying(SoundResource sound) {}

    /** [zm 9.4.5] The game is done with this sound for a while; it may be thrown out of memory. */
    default void finish(SoundResource sound) {}
}
