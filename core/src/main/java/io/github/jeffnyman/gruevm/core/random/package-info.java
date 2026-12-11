/**
 * The random number generators behind the Z-Machine's {@code random} opcode
 * and Glulx's {@code random} and {@code setrandom} opcodes.
 *
 * <p>Both are a 32-bit xorshift over a mixed seed, owned here rather than taken
 * from the platform, so that a seed produces the same session forever. They
 * reproduce Rezrov's generators value for value, which is what lets GrueVM
 * replay Rezrov's acceptance scripts and compare against their recordings.
 */
package io.github.jeffnyman.gruevm.core.random;
