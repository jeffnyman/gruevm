package io.github.jeffnyman.gruevm.accept;

/** A script is missing a directive or has one it can't use. The message says where. */
public final class AcceptanceScriptException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** A script that can't be used, for the reason in {@code message}. */
    public AcceptanceScriptException(String message) {
        super(message);
    }
}
