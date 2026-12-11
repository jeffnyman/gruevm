package io.github.jeffnyman.gruevm.zmachine.saves;

import java.util.Objects;

/**
 * Turns the name a game suggests for an auxiliary file into one the
 * interpreter can use.
 *
 * <p>[zm 7.6.1] As of Standard 1.1 a game may pass any string, and the
 * interpreter converts it: [zm 7.6.1.4] characters illegal in a file name are
 * deleted, the name is cut at its first full stop, and an empty result becomes
 * "NULL"; [zm 7.6.1.1] the name is converted to upper case. [zm 7.6.1.3]
 * Whatever extension to add is the frontend's choice, and ".AUX" is the one the
 * older text suggested.
 */
public final class AuxiliaryFileName {
    // The characters [zm 7.6.1.4] names as illegal, and a few more the
    // operating systems in use reject.
    private static final String ILLEGAL = "/\\<>:\"|?*";

    private AuxiliaryFileName() {}

    /** Sanitizes a suggested name to a bare upper case name with no extension, never empty. */
    public static String sanitize(String suggested) {
        Objects.requireNonNull(suggested, "suggested");

        int stop = suggested.indexOf('.');
        if (stop >= 0) {
            suggested = suggested.substring(0, stop);
        }

        var name = new StringBuilder(suggested.length());
        for (int i = 0; i < suggested.length(); i++) {
            char c = suggested.charAt(i);
            if (ILLEGAL.indexOf(c) < 0 && !Character.isISOControl(c)) {
                name.append(Character.toUpperCase(c));
            }
        }

        String result = name.toString().strip();
        return result.isEmpty() ? "NULL" : result;
    }
}
