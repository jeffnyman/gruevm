package io.github.jeffnyman.gruevm.zmachine.execution;

/**
 * Where printed text goes: one ZSCII code at a time.
 *
 * <p>The interpreter produces ZSCII, not strings, because that's what the
 * machine operates on. Turning it into something a person can see is a
 * separate step, and [zm 3.1] draws exactly that line. The output streams of
 * section 7 and the screen model of section 8 will sit behind this.
 */
@FunctionalInterface
public interface Output {
    /** Receives one ZSCII code to print. */
    void print(int zscii);
}
