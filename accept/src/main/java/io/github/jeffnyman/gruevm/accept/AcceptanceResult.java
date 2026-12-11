package io.github.jeffnyman.gruevm.accept;

import java.util.List;
import java.util.Objects;

/**
 * What an acceptance run produced: the text of the play, how it ended, and what
 * the interpreter noticed along the way.
 *
 * @param output everything the game printed, the commands included
 * @param ending how the run stopped
 * @param message why, when the ending wasn't a normal one, or null
 * @param runtimeErrors [zm A] what the game did that it shouldn't have
 * @param commandOffsets how long {@code output} was when each command was read,
 *     which is how a line of the play is traced to a line of the script
 */
public record AcceptanceResult(String output, AcceptanceEnding ending, String message, List<String> runtimeErrors,
        List<Integer> commandOffsets) {
    /** The mark on the lines the interpreter adds to the play. */
    public static final String MARK = "[gruevm: ";

    public AcceptanceResult {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(ending, "ending");
        runtimeErrors = List.copyOf(runtimeErrors);
        commandOffsets = List.copyOf(commandOffsets);
    }

    /**
     * The whole record of the run as one text: the output, and after it a line
     * for an abnormal ending and one for each runtime error. This is what an
     * expected file holds, so that a game that starts failing, or stops, changes
     * the text and shows up.
     */
    public String text() {
        var text = new StringBuilder(output);
        boolean abnormal = ending == AcceptanceEnding.NOT_SUPPORTED || ending == AcceptanceEnding.FAILED;
        if (abnormal || !runtimeErrors.isEmpty()) {
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') {
                text.append('\n');
            }
            if (ending == AcceptanceEnding.NOT_SUPPORTED) {
                text.append(MARK).append("stopped: ").append(message).append("]\n");
            } else if (ending == AcceptanceEnding.FAILED) {
                text.append(MARK).append("error: ").append(message).append("]\n");
            }
            for (String error : runtimeErrors) {
                text.append(MARK).append(error).append("]\n");
            }
        }
        return text.toString();
    }
}
