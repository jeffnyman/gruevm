package io.github.jeffnyman.gruevm.core.story;

import io.github.jeffnyman.gruevm.core.blorb.BlorbFile;
import io.github.jeffnyman.gruevm.core.blorb.BlorbFormatException;
import io.github.jeffnyman.gruevm.core.blorb.BlorbResource;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Reads a story file from disk, with its resources.
 *
 * <p>A game comes either alone or [blorb 5] packaged in a Blorb file with its
 * resources. One that comes alone may have a resource file beside it, under
 * the same name with a Blorb extension, or one named by the player.
 */
public final class StoryLoader {
    private static final String[] RESOURCE_EXTENSIONS = {".blb", ".blorb", ".zblorb"};

    private StoryLoader() {}

    /**
     * The story at {@code path}, or null after saying on {@code errors} why
     * there isn't one.
     *
     * @param blorbPath the resource file to use, or null to look beside the
     *     story
     * @throws IOException if a file that's there can't be read
     */
    public static LoadedStory load(Path path, Path blorbPath, PrintStream errors) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(errors, "errors");

        if (!Files.isRegularFile(path)) {
            errors.println("gruevm: no such file: " + path);
            return null;
        }

        // [zm 1.1.4] A story file is at most 512K, so reading the whole thing
        // up front costs nothing worth avoiding.
        byte[] bytes = Files.readAllBytes(path);
        StoryFormat format = StoryFormat.detect(bytes);
        String name = path.getFileName().toString();

        if (format == StoryFormat.BLORB) {
            // [blorb 5] A resource file with an executable chunk has everything
            // needed to run the game.
            BlorbFile packaged = readBlorb(bytes, name, errors);
            if (packaged == null) {
                return null;
            }

            // [blorb 5] ZCOD is a Z-code game and GLUL a Glulx one.
            BlorbResource executable = packaged.executable().orElse(null);
            StoryFormat machine = executable == null ? StoryFormat.UNKNOWN : switch (executable.chunkType()) {
                case "ZCOD" -> StoryFormat.Z_MACHINE;
                case "GLUL" -> StoryFormat.GLULX;
                default -> StoryFormat.UNKNOWN;
            };
            if (machine == StoryFormat.UNKNOWN) {
                errors.println("gruevm: " + name + " has no game in it");
                return null;
            }
            return new LoadedStory(executable.bytes(), packaged, machine);
        }

        if (format == StoryFormat.UNKNOWN) {
            errors.println("gruevm: " + name + " is not a story file GrueVM recognizes");
            return null;
        }

        return new LoadedStory(bytes, findResources(path, blorbPath, errors), format);
    }

    /** The Blorb file in {@code bytes}, or null after saying on {@code errors} what's wrong with it. */
    public static BlorbFile readBlorb(byte[] bytes, String name, PrintStream errors) {
        try {
            return BlorbFile.read(bytes);
        } catch (BlorbFormatException e) {
            errors.println("gruevm: " + name + ": " + e.getMessage());
            return null;
        }
    }

    private static BlorbFile findResources(Path storyPath, Path blorbPath, PrintStream errors) throws IOException {
        if (blorbPath == null) {
            String name = storyPath.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String stem = dot > 0 ? name.substring(0, dot) : name;
            for (String extension : RESOURCE_EXTENSIONS) {
                Path candidate = storyPath.resolveSibling(stem + extension);
                if (Files.isRegularFile(candidate)) {
                    blorbPath = candidate;
                    break;
                }
            }
        }

        if (blorbPath == null) {
            return null;
        }
        if (!Files.isRegularFile(blorbPath)) {
            errors.println("gruevm: no such file: " + blorbPath);
            return null;
        }
        return readBlorb(Files.readAllBytes(blorbPath), blorbPath.getFileName().toString(), errors);
    }
}
