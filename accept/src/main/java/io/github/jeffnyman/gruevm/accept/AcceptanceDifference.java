package io.github.jeffnyman.gruevm.accept;

/**
 * Where a recorded play and a new one first part company.
 *
 * @param line the line of the recording, counting from 1
 * @param description what was expected there and what came instead
 * @param recordingEnded whether the two agree as far as the recording goes and
 *     the play simply carries on past it, as happens when a script grows after
 *     its recording was made
 */
public record AcceptanceDifference(int line, String description, boolean recordingEnded) {}
