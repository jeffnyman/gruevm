package io.github.jeffnyman.gruevm.core.random;

import java.security.SecureRandom;

/**
 * The Z-Machine's random number generator, with the two states the standard
 * requires and a session seed for replaying whole games.
 *
 * <p>[zm 2.4] The generator is either "random" or "predictable". It starts
 * random, [zm 2.4.1] produces uniform values from 1 to n on request, and
 * [zm 2.4.2] becomes predictable when the game gives it a seed, after which
 * the same seed always yields the same sequence.
 *
 * <p>The predictable state follows the algorithm the standard's remarks
 * suggest: a seed below 1000 counts 1, 2, 3, up to the seed and round again,
 * which walks through every value in turn and is useful for testing a game,
 * while a larger seed feeds the ordinary generator.
 *
 * <p>A session seed, the one an acceptance script or the {@code --seed} option
 * gives, is a different thing. It seeds the ordinary generator without entering
 * the predictable state, so the game sees the same dice it always does, only the
 * same dice every session. That's what a recorded playthrough needs: a fight
 * with the troll that goes the way it went, not a fight where every roll is 1,
 * 2, 3.
 *
 * <p>[zm 2.4 deviates] In a seeded session, a game that asks to be reseeded "as
 * randomly as possible" is reseeded from the stream instead, so that the session
 * stays a function of the one seed it was given. A session with no seed gets the
 * entropy the standard has in mind.
 *
 * <p>The arithmetic is unsigned 32-bit throughout, carried in {@code int}s.
 */
public final class ZMachineRandom {
    // Seeds below this count the rising sequence; from here up they seed the
    // stream.
    private static final int SEQUENCE_SEED_LIMIT = 1000;

    // Spreads a seed across the state so that small seeds don't start the
    // stream in a correlated corner, and never yields the zero that xorshift
    // can never leave.
    private static final int MIX_INCREMENT = 0x9E3779B9;
    private static final int MIX_MULTIPLIER_1 = 0x85EBCA6B;
    private static final int MIX_MULTIPLIER_2 = 0xC2B2AE35;

    private static final SecureRandom ENTROPY = new SecureRandom();

    private final boolean sessionSeeded;
    private int state;
    private boolean predictable;
    private int sequenceLength;
    private int sequenceNext;

    /** A generator in the random state, seeded from entropy. */
    public ZMachineRandom() {
        sessionSeeded = false;
        state = entropy();
    }

    /**
     * A generator with a session seed: in the random state as far as the game
     * can tell, but rolling the same dice every time.
     */
    public ZMachineRandom(int seed) {
        sessionSeeded = true;
        state = mixed(seed);
    }

    /** Whether the generator is in the predictable state. */
    public boolean isPredictable() {
        return predictable;
    }

    /**
     * [zm 2.4] Switches to the random state, as at the start of a game, or in a
     * seeded session to a fresh point on the seeded stream.
     */
    public void seedRandomly() {
        sequenceLength = 0;
        predictable = false;
        state = sessionSeeded ? mixed(advance()) : entropy();
    }

    /**
     * Seeds the stream afresh, as the constructor does, for a script that pins
     * a stretch of play: the game goes on seeing ordinary dice, only the same
     * dice from here on every time. This isn't [zm 2.4.2] the predictable state
     * the game itself can ask for, where a seed under 1000 is a rising
     * sequence, since a game that rolls until it gets a different number would
     * then roll forever.
     */
    public void reseed(int seed) {
        sequenceLength = 0;
        predictable = false;
        state = mixed(seed);
    }

    /** [zm 2.4.2] Switches to the predictable state with a seed. */
    public void seed(int seed) {
        predictable = true;

        if (seed < SEQUENCE_SEED_LIMIT) {
            sequenceLength = Math.max(seed, 1);
            sequenceNext = 1;
        } else {
            sequenceLength = 0;
            state = mixed(seed);
        }
    }

    /**
     * [zm 2.4.1] A value from 1 to {@code range} inclusive.
     *
     * @param range the largest value wanted; at least 1, and at most 32767 from
     *     the {@code random} opcode
     */
    public int next(int range) {
        if (range < 1) {
            throw new IllegalArgumentException("range must be at least 1: " + range);
        }

        if (sequenceLength > 0) {
            // The rising sequence, reduced to the range asked for so that the
            // result is still 1 to range.
            int value = sequenceNext;
            sequenceNext = (sequenceNext % sequenceLength) + 1;
            return ((value - 1) % range) + 1;
        }

        // Folding by modulo skews the distribution by under one part in 131072
        // for the largest legal range, far below anything a game's dice could
        // notice.
        return Integer.remainderUnsigned(advance(), range) + 1;
    }

    // One step of xorshift32, returning the new state.
    private int advance() {
        int x = state;
        x ^= x << 13;
        x ^= x >>> 17;
        x ^= x << 5;
        state = x;
        return x;
    }

    private static int mixed(int value) {
        value += MIX_INCREMENT;
        value ^= value >>> 16;
        value *= MIX_MULTIPLIER_1;
        value ^= value >>> 13;
        value *= MIX_MULTIPLIER_2;
        value ^= value >>> 16;
        return value == 0 ? MIX_INCREMENT : value;
    }

    private static int entropy() {
        return mixed(ENTROPY.nextInt());
    }
}
