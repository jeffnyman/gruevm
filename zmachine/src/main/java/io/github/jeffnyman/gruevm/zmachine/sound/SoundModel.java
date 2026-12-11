package io.github.jeffnyman.gruevm.zmachine.sound;

import io.github.jeffnyman.gruevm.core.blorb.BlorbFile;
import io.github.jeffnyman.gruevm.core.blorb.BlorbResource;
import io.github.jeffnyman.gruevm.core.blorb.ResourceUsage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The sound model of section 9: which sounds exist, which are playing, which
 * may interrupt which, and when the game's routine is called.
 *
 * <p>The frontend's {@link Sound} makes the noise and reports when each play of
 * a sound ends. Everything else is here: [zm 9.4.2] one sample and one piece of
 * music at a time, [zm 9.4.4] the routine called only when a sound ends by
 * itself, and the rule from the remarks on section 9 that a new sample started
 * while one begun since the last keyboard input is still playing waits for that
 * one to finish a cycle, which is what The Lurking Horror needs to sound as it
 * did on Infocom's slow Amiga interpreter. [blorb 14.3] Music is never held up
 * that way.
 *
 * <p>A frontend reports the end of a cycle from any thread, so the report is
 * queued and acted on when the interpreter asks, at a point where running a
 * game routine is safe.
 */
public final class SoundModel {
    private final Sound sound;
    private final int version;
    private final Map<Integer, SoundResource> resources = new HashMap<>();
    private final Queue<Integer> endedCycles = new ConcurrentLinkedQueue<>();
    private Playing sample;
    private Playing music;
    private Request waitingSample;

    /** The model for a game of {@code version}, making noise through {@code sound}. */
    public SoundModel(Sound sound, int version) {
        this.sound = Objects.requireNonNull(sound, "sound");
        this.version = version;
    }

    /** [zm 9.1.2] Whether sounds beyond a bleep can be played at all. */
    public boolean canPlaySounds() {
        return sound.canPlaySounds();
    }

    /** The sounds available, by number. */
    public Map<Integer, SoundResource> resources() {
        return Collections.unmodifiableMap(resources);
    }

    /** The number of the sample now playing, if one is. */
    public OptionalInt playingSample() {
        return sample == null ? OptionalInt.empty() : OptionalInt.of(sample.sound.number());
    }

    /** The number of the music now playing, if any is. */
    public OptionalInt playingMusic() {
        return music == null ? OptionalInt.empty() : OptionalInt.of(music.sound.number());
    }

    /**
     * Whether a frontend has reported the end of a cycle that hasn't been acted
     * on yet. Cheap enough to ask before every instruction.
     */
    public boolean hasPendingEvents() {
        return !endedCycles.isEmpty();
    }

    /**
     * [zm 9.1] Takes the sounds from a resource file, which is where a modern
     * interpreter finds them, with [blorb 11.4] the looping table a Version 3
     * game relies on.
     */
    public void loadResources(BlorbFile blorb) {
        Objects.requireNonNull(blorb, "blorb");
        for (BlorbResource resource : blorb.resources()) {
            if (resource.usage() != ResourceUsage.SOUND) {
                continue;
            }
            boolean loopsForever = blorb.loopingSounds().getOrDefault(resource.number(), false);
            resources.put(resource.number(),
                    new SoundResource(resource.number(), resource.chunkType(), resource.data(), !loopsForever));
        }
    }

    /** Makes a sound available, for tests and other sources. */
    public void addResource(SoundResource resource) {
        Objects.requireNonNull(resource, "resource");
        resources.put(resource.number(), resource);
    }

    /** [zm 9.2] Bleeps, high for 1 and low for 2. */
    public void bleep(int number) {
        sound.bleep(number);
    }

    /**
     * [zm 9.4.1] Prepares a sound for use.
     *
     * @return false if there's no such sound
     */
    public boolean prepare(int number) {
        SoundResource resource = resources.get(number);
        if (resource == null) {
            return false;
        }
        sound.prepare(resource);
        return true;
    }

    /**
     * [zm 9.4.2] Starts a sound, stopping whatever of its kind was playing, or
     * holding it back as the remarks on section 9 ask.
     *
     * @param volume [zm 9.3] 1 to 8
     * @param repeats [zm 9.4.3] plays in all, or -1 forever; ignored in Version
     *     3, where [blorb 11.4] the resource file decides
     * @param routine [zm 9.4.4] the routine to call when the sound ends by
     *     itself, or 0 for none
     * @return false if there's no such sound
     */
    public boolean play(int number, int volume, int repeats, int routine) {
        SoundResource resource = resources.get(number);
        if (resource == null) {
            return false;
        }

        // [zm 9.1.2] With no audio the game was told, and a sound it asks for
        // anyway plays nowhere and ends never.
        if (!sound.canPlaySounds()) {
            return true;
        }

        if (version == 3) {
            repeats = resource.playsOnce() ? 1 : -1;
        }

        var request = new Request(resource, Math.clamp(volume, 1, 8), repeats, routine);
        if (resource.isMusic()) {
            // [blorb 14.3] New music interrupts old music at once.
            music = start(request, music);
            return true;
        }

        if (sample != null && sample.startedSinceInput) {
            // The remarks on section 9: wait for the earlier sample to finish a
            // cycle, then replace it.
            waitingSample = request;
            return true;
        }

        sample = start(request, sample);
        return true;
    }

    /** [zm op:sound_effect] Stops a sound if it's playing, without calling its routine. */
    public void stop(int number) {
        if (sample != null && sample.sound.number() == number) {
            sample = stopPlaying(sample);
        }
        if (music != null && music.sound.number() == number) {
            music = stopPlaying(music);
        }
        if (waitingSample != null && waitingSample.sound.number() == number) {
            waitingSample = null;
        }
    }

    /** [zm op:sound_effect] Stops everything. */
    public void stopAll() {
        sample = stopPlaying(sample);
        music = stopPlaying(music);
        waitingSample = null;
    }

    /** [zm 9.4.5] The game is done with a sound: it's stopped if it plays and the frontend may forget it. */
    public void finish(int number) {
        stop(number);
        SoundResource resource = resources.get(number);
        if (resource != null) {
            sound.finish(resource);
        }
    }

    /** [zm op:sound_effect] Finishes with everything. */
    public void finishAll() {
        stopAll();
        for (SoundResource resource : resources.values()) {
            sound.finish(resource);
        }
    }

    /**
     * The player has been asked for input, so anything playing was started
     * before it, and a new sample may replace it at once.
     */
    public void inputHappened() {
        if (sample != null) {
            sample.startedSinceInput = false;
        }
        if (music != null) {
            music.startedSinceInput = false;
        }
    }

    /**
     * Acts on the cycle ends the frontend has reported, and returns the
     * routines the game asked to have called, [zm 9.4.4] for the sounds that
     * ended by themselves. The interpreter calls these as interrupt routines.
     */
    public List<Integer> update() {
        var routines = new ArrayList<Integer>();
        Integer number;
        while ((number = endedCycles.poll()) != null) {
            if (sample != null && sample.sound.number() == number) {
                sample = cycleEnded(sample, routines);

                // A sample held back for this one takes over now.
                if (waitingSample != null && (sample == null || sample.sound.number() == number)) {
                    Request waiting = waitingSample;
                    waitingSample = null;
                    sample = start(waiting, sample);
                }
            } else if (music != null && music.sound.number() == number) {
                music = cycleEnded(music, routines);
            }
        }
        return routines;
    }

    // The slot's sound after a cycle: still playing, or null once it has played
    // the requested number of times.
    private static Playing cycleEnded(Playing playing, List<Integer> routines) {
        playing.cyclesPlayed++;
        if (playing.repeats >= 0 && playing.cyclesPlayed >= playing.repeats) {
            // [zm 9.4.4] Ended by itself, having played the requested number of
            // times: now, and only now, the routine.
            if (playing.routine != 0) {
                routines.add(playing.routine);
            }
            return null;
        }
        return playing;
    }

    private Playing start(Request request, Playing slot) {
        stopPlaying(slot);
        var playing = new Playing(request.sound, request.repeats, request.routine);
        int number = request.sound.number();
        sound.play(request.sound, request.volume, request.repeats, () -> endedCycles.add(number));
        return playing;
    }

    // [zm 9.4.4] Stopped, so its routine is never called. The slot is then
    // empty.
    private Playing stopPlaying(Playing slot) {
        if (slot != null) {
            sound.stopPlaying(slot.sound);
        }
        return null;
    }

    private static final class Playing {
        final SoundResource sound;
        final int repeats;
        final int routine;
        int cyclesPlayed;
        boolean startedSinceInput = true;

        Playing(SoundResource sound, int repeats, int routine) {
            this.sound = sound;
            this.repeats = repeats;
            this.routine = routine;
        }
    }

    private record Request(SoundResource sound, int volume, int repeats, int routine) {}
}
