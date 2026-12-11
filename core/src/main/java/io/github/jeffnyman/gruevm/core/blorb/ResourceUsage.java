package io.github.jeffnyman.gruevm.core.blorb;

/** [blorb 1] What a resource is for. */
public enum ResourceUsage {
    /** A usage this reader doesn't know. */
    UNKNOWN,
    /** A picture, Pict. */
    PICTURE,
    /** A sound, Snd. */
    SOUND,
    /** Data the game reads itself, Data. */
    DATA,
    /** The game itself, Exec. */
    EXECUTABLE;

    static ResourceUsage of(String usage) {
        return switch (usage) {
            case "Pict" -> PICTURE;
            case "Snd " -> SOUND;
            case "Data" -> DATA;
            case "Exec" -> EXECUTABLE;
            default -> UNKNOWN;
        };
    }
}
