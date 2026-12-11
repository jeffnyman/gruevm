package io.github.jeffnyman.gruevm.core.random;

import java.security.SecureRandom;

/**
 * The random number generator behind Glulx's {@code random} and
 * {@code setrandom} opcodes.
 *
 * <p>[glulx op:setrandom] A nonzero seed starts a sequence that is always the
 * same for that seed, and a zero seed asks for numbers as unpredictable as the
 * interpreter can make them. The machine starts in the unpredictable mode. The
 * specification asks nothing of the sequence but determinism. [glulx
 * #saveformat] Its state isn't part of a saved game.
 *
 * <p>[glulx op:setrandom deviates] In a session with a seed, the one an
 * acceptance script or the {@code --seed} option gives, a game that asks for
 * unpredictable numbers is reseeded from the stream instead, so that the whole
 * session stays a function of that seed: glulxercise's random test does exactly
 * that, and its recording has to play the same way twice. A session with no
 * seed gets the entropy the specification has in mind.
 *
 * <p>Seeds and results are unsigned 32-bit values carried in {@code int}s. A
 * session seed of 0 means no seed at all, as it does for {@code setrandom}.
 */
public final class GlulxRandom {
    private static final int ZERO_STATE_REPLACEMENT = 0x9E3779B9;

    private static final SecureRandom ENTROPY = new SecureRandom();

    private final boolean sessionSeeded;
    private int state;

    /** A generator seeded from entropy. */
    public GlulxRandom() {
        this(0);
    }

    /**
     * A generator with a session seed, or seeded from entropy when {@code seed}
     * is 0.
     */
    public GlulxRandom(int seed) {
        sessionSeeded = seed != 0;
        if (sessionSeeded) {
            seed(seed);
        } else {
            seedRandomly();
        }
    }

    /** [glulx op:setrandom] Starts the deterministic sequence for a nonzero seed. */
    public void seed(int seed) {
        // A xorshift generator must never hold zero, and nearby seeds would
        // otherwise give similar early values, so the seed is scrambled first.
        int mixed = seed;
        mixed ^= mixed >>> 16;
        mixed *= 0x85EBCA6B;
        mixed ^= mixed >>> 13;
        mixed *= 0xC2B2AE35;
        mixed ^= mixed >>> 16;
        state = mixed == 0 ? ZERO_STATE_REPLACEMENT : mixed;
    }

    /**
     * [glulx op:setrandom] Leaves determinism behind: the sequence from here on
     * depends on entropy, or in a seeded session on the next point of the
     * seeded stream.
     */
    public void seedRandomly() {
        seed(sessionSeeded ? next() : entropy());
    }

    /** The next 32 bits of the sequence. */
    public int next() {
        int x = state;
        x ^= x << 13;
        x ^= x >>> 17;
        x ^= x << 5;
        state = x;
        return x;
    }

    /**
     * [glulx op:random] A number from 0 to {@code range} less one for a positive
     * range, from the range plus one to 0 for a negative one, and anything at
     * all for zero. The range is read as signed.
     */
    public int inRange(int range) {
        if (range == 0) {
            return next();
        }
        if (range > 0) {
            return Integer.remainderUnsigned(next(), range);
        }
        return -Integer.remainderUnsigned(next(), -range);
    }

    // Any value but 0 and 0xFFFFFFFF, the range of Rezrov's clock seed.
    private static int entropy() {
        int value;
        do {
            value = ENTROPY.nextInt();
        } while (value == 0 || value == -1);
        return value;
    }
}
