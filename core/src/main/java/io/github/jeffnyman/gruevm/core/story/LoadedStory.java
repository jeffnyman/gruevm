package io.github.jeffnyman.gruevm.core.story;

import io.github.jeffnyman.gruevm.core.blorb.BlorbFile;
import java.util.Objects;
import java.util.Optional;

/**
 * A story read from disk: the game's own bytes, the resources that go with it,
 * and which machine runs it.
 *
 * @param bytes the game, unwrapped from its Blorb file if it came in one
 * @param resources [blorb] the resource file, the packaging one or one found
 *     beside the story, or null
 * @param format the machine the game is for
 */
public record LoadedStory(byte[] bytes, BlorbFile resources, StoryFormat format) {
    /** A story. */
    public LoadedStory {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(format, "format");
    }

    /** The resource file, if there's one. */
    public Optional<BlorbFile> resourceFile() {
        return Optional.ofNullable(resources);
    }
}
