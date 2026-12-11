package io.github.jeffnyman.gruevm.core.blorb;

/**
 * [blorb 6] Which Z-code game a resource file belongs to: the release, serial,
 * and checksum from the story's header.
 */
public record GameIdentifier(int release, String serial, int checksum) {}
