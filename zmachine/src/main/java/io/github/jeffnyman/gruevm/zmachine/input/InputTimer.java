package io.github.jeffnyman.gruevm.zmachine.input;

import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * The timer a game can attach to a read or read_char: an interval and what to
 * do when it elapses.
 *
 * <p>[zm op:read] In Version 4 and later, when the time and routine operands
 * are supplied and non-zero, the routine is called every time/10 seconds
 * while the player is being waited on. If it returns true the reading stops at
 * once. The interpreter builds one of these with the routine call inside it,
 * so that an input source only has to keep time and ask.
 */
public final class InputTimer {
    private final int tenthsOfSeconds;
    private final BooleanSupplier interrupt;

    /** A timer that runs {@code interrupt} every {@code tenthsOfSeconds}. */
    public InputTimer(int tenthsOfSeconds, BooleanSupplier interrupt) {
        if (tenthsOfSeconds < 1) {
            throw new IllegalArgumentException("A timer needs an interval of at least a tenth of a second.");
        }
        this.tenthsOfSeconds = tenthsOfSeconds;
        this.interrupt = Objects.requireNonNull(interrupt, "interrupt");
    }

    /** The interval as the game gave it, in tenths of a second. */
    public int tenthsOfSeconds() {
        return tenthsOfSeconds;
    }

    /** The interval as a span of time. */
    public Duration interval() {
        return Duration.ofMillis(tenthsOfSeconds * 100L);
    }

    /**
     * Runs the game's interrupt routine, and returns true if input is to stop,
     * with whatever was typed so far handed back under terminator 0.
     */
    public boolean interrupt() {
        return interrupt.getAsBoolean();
    }
}
