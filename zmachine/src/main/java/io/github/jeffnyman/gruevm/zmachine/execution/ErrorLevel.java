package io.github.jeffnyman.gruevm.zmachine.execution;

/**
 * How much to make of a story file doing something the standard leaves
 * undefined, such as operating on object 0.
 *
 * <p>[zm A] Infocom's files are close to bug free, but many games released
 * since have errors of this kind, most often illegal operations on object 0.
 * Interpreters that ignored them silently made the bugs hard to find;
 * interpreters that halted made the games unplayable. The standard's answer is
 * four levels the player can choose between, and these are those four.
 */
public enum ErrorLevel {
    /** Never report the bug. */
    NEVER,
    /** Report the first instance of each type of error. */
    REPORT_ONCE,
    /** Report every error. */
    REPORT_ALL,
    /** Treat every error as fatal and end the game. */
    FATAL
}
