package io.github.jeffnyman.gruevm.core.story;

import java.util.Objects;

/** The kinds of story file there are, told apart by their first bytes. */
public enum StoryFormat {
    /** A Z-Machine story. */
    Z_MACHINE("ZMachine"),
    /** A Glulx story. */
    GLULX("Glulx"),
    /** [blorb] A Blorb resource file, which may hold a game. */
    BLORB("Blorb"),
    /** An Aa-machine story. */
    AA_MACHINE("AaMachine"),
    /** None of these. */
    UNKNOWN("Unknown");

    private final String displayName;

    StoryFormat(String displayName) {
        this.displayName = displayName;
    }

    /**
     * What kind of story {@code bytes} hold. A Blorb file is an IFF FORM of
     * type IFRS, an Aa-machine story one of type AAVM, a Glulx story starts
     * with "Glul", and [zm 11.1] a Z-Machine story's first byte is its
     * version, 1 to 8.
     */
    public static StoryFormat detect(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length >= 12 && startsWith(bytes, 0, "FORM") && startsWith(bytes, 8, "IFRS")) {
            return BLORB;
        }
        if (bytes.length >= 12 && startsWith(bytes, 0, "FORM") && startsWith(bytes, 8, "AAVM")) {
            return AA_MACHINE;
        }
        if (bytes.length >= 4 && startsWith(bytes, 0, "Glul")) {
            return GLULX;
        }
        if (bytes.length >= 64 && bytes[0] >= 1 && bytes[0] <= 8) {
            return Z_MACHINE;
        }
        return UNKNOWN;
    }

    private static boolean startsWith(byte[] bytes, int at, String text) {
        for (int i = 0; i < text.length(); i++) {
            if (bytes[at + i] != text.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
