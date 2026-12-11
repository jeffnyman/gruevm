package io.github.jeffnyman.gruevm.core.random;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** A recorded generator session, read from a test resource one step per line. */
record RecordedSequence(String name, List<Step> steps) {
    /** One line of a recording: an operation, its arguments, and where it was. */
    record Step(int line, String operation, String[] arguments) {
        int argument(int index) {
            return Integer.parseUnsignedInt(arguments[index]);
        }

        int signedArgument(int index) {
            return Integer.parseInt(arguments[index]);
        }

        @Override
        public String toString() {
            return "line " + line + ": " + operation + " " + String.join(" ", arguments);
        }
    }

    static RecordedSequence load(String name) {
        try (InputStream in = RecordedSequence.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("missing test resource " + name);
            }
            var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            List<Step> steps = new ArrayList<>();
            String text;
            int line = 0;
            while ((text = reader.readLine()) != null) {
                line++;
                text = text.strip();
                if (text.isEmpty() || text.startsWith("#")) {
                    continue;
                }
                String[] parts = text.split("\\s+");
                String[] arguments = new String[parts.length - 1];
                System.arraycopy(parts, 1, arguments, 0, arguments.length);
                steps.add(new Step(line, parts[0], arguments));
            }
            return new RecordedSequence(name, steps);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
