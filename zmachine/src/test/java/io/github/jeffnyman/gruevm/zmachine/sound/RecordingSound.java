package io.github.jeffnyman.gruevm.zmachine.sound;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A frontend that can play sounds, which notes what it's asked to do and ends a sound's cycle when told. */
public final class RecordingSound implements Sound {
    /** What the frontend was asked, in order. */
    public final List<String> calls = new ArrayList<>();

    private final boolean canPlay;
    private final Map<Integer, Runnable> cycleEnds = new HashMap<>();

    /** A frontend that can play sounds, or only bleep. */
    public RecordingSound(boolean canPlay) {
        this.canPlay = canPlay;
    }

    /** Ends one cycle of sound {@code number}, as the frontend would when it finished playing. */
    public void endCycle(int number) {
        cycleEnds.get(number).run();
    }

    @Override
    public boolean canPlaySounds() {
        return canPlay;
    }

    @Override
    public void bleep(int number) {
        calls.add("bleep " + number);
    }

    @Override
    public void prepare(SoundResource sound) {
        calls.add("prepare " + sound.number());
    }

    @Override
    public void play(SoundResource sound, int volume, int repeats, Runnable cycleEnded) {
        calls.add("play " + sound.number() + " at " + volume + " x" + repeats);
        cycleEnds.put(sound.number(), cycleEnded);
    }

    @Override
    public void stopPlaying(SoundResource sound) {
        calls.add("stop " + sound.number());
    }

    @Override
    public void finish(SoundResource sound) {
        calls.add("finish " + sound.number());
    }
}
