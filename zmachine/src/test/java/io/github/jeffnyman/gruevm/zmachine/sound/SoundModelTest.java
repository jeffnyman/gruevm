package io.github.jeffnyman.gruevm.zmachine.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jeffnyman.gruevm.core.blorb.BlorbFile;
import io.github.jeffnyman.gruevm.core.blorb.BlorbFormatException;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class SoundModelTest {
    private final RecordingSound frontend = new RecordingSound(true);

    // Samples 3 and 4, and music 5 and 6.
    private SoundModel model(int version) {
        var model = new SoundModel(frontend, version);
        model.addResource(sound(3, "OGGV", true));
        model.addResource(sound(4, "AIFF", true));
        model.addResource(sound(5, "MOD ", true));
        model.addResource(sound(6, "SONG", true));
        return model;
    }

    private static SoundResource sound(int number, String format, boolean playsOnce) {
        return new SoundResource(number, format, ByteBuffer.allocate(0), playsOnce);
    }

    @Test
    void playsOneSampleAndOnePieceOfMusicAtATime() {
        var model = model(5);

        model.play(3, 8, 1, 0);
        model.play(5, 4, 2, 0);
        model.inputHappened();
        model.play(4, 9, 1, 0);
        model.play(6, 0, 1, 0);

        assertEquals(List.of("play 3 at 8 x1", "play 5 at 4 x2", "stop 3", "play 4 at 8 x1", "stop 5",
                "play 6 at 1 x1"), frontend.calls);
        assertEquals(OptionalInt.of(4), model.playingSample());
        assertEquals(OptionalInt.of(6), model.playingMusic());
    }

    @Test
    void holdsANewSampleBackUntilOneStartedSinceInputFinishesACycle() {
        // The remarks on section 9, for The Lurking Horror.
        var model = model(5);
        model.play(3, 8, -1, 0);
        model.play(4, 8, 1, 0);

        assertEquals(List.of("play 3 at 8 x-1"), frontend.calls);

        frontend.endCycle(3);
        assertEquals(List.of(), model.update());
        assertEquals(List.of("play 3 at 8 x-1", "stop 3", "play 4 at 8 x1"), frontend.calls);
        assertEquals(OptionalInt.of(4), model.playingSample());
    }

    @Test
    void callsTheRoutineOnlyWhenASoundEndsByItself() {
        var model = model(5);
        model.play(3, 8, 2, 0x180);

        frontend.endCycle(3);
        assertTrue(model.hasPendingEvents());
        assertEquals(List.of(), model.update());
        assertFalse(model.hasPendingEvents());

        frontend.endCycle(3);
        assertEquals(List.of(0x180), model.update());
        assertEquals(OptionalInt.empty(), model.playingSample());

        // Stopped, it never calls its routine.
        model.play(5, 8, 1, 0x190);
        model.stop(5);
        frontend.endCycle(5);
        assertEquals(List.of(), model.update());
    }

    @Test
    void playsForeverWhenAsked() {
        var model = model(5);
        model.play(5, 8, -1, 0x180);

        for (int i = 0; i < 10; i++) {
            frontend.endCycle(5);
        }

        assertEquals(List.of(), model.update());
        assertEquals(OptionalInt.of(5), model.playingMusic());
    }

    @Test
    void takesAVersion3SoundsRepeatsFromTheResourceFile() {
        var model = new SoundModel(frontend, 3);
        model.addResource(sound(3, "AIFF", true));
        model.addResource(sound(4, "AIFF", false));

        model.play(3, 8, 5, 0);
        model.inputHappened();
        model.play(4, 8, 5, 0);

        assertEquals(List.of("play 3 at 8 x1", "stop 3", "play 4 at 8 x-1"), frontend.calls);
    }

    @Test
    void stopsAndFinishesOneSoundOrAll() {
        var model = model(5);
        model.play(3, 8, 1, 0);
        model.play(5, 8, 1, 0);

        model.stop(3);
        model.finish(5);
        model.play(4, 8, 1, 0);
        model.stopAll();
        model.finishAll();

        assertEquals(List.of("play 3 at 8 x1", "play 5 at 8 x1", "stop 3", "stop 5", "finish 5", "play 4 at 8 x1",
                "stop 4"), frontend.calls.subList(0, 7));
        assertEquals(List.of("finish 3", "finish 4", "finish 5", "finish 6"),
                frontend.calls.subList(7, 11).stream().sorted().toList());
    }

    @Test
    void saysWhenThereIsNoSuchSound() {
        var model = model(5);

        assertFalse(model.prepare(9));
        assertFalse(model.play(9, 8, 1, 0));
        assertTrue(model.prepare(3));
        assertEquals(List.of("prepare 3"), frontend.calls);
    }

    @Test
    void playsNothingWithoutAudio() {
        var silent = new RecordingSound(false);
        var model = new SoundModel(silent, 5);
        model.addResource(sound(3, "AIFF", true));

        assertTrue(model.play(3, 8, 1, 0));
        assertEquals(List.of(), silent.calls);
        assertEquals(OptionalInt.empty(), model.playingSample());
    }

    @Test
    void takesItsSoundsFromAResourceFile() throws BlorbFormatException {
        // An index of three resources: sounds 3 (once) and 4 (forever), and a
        // picture, then a Loop chunk.
        var file = new ByteArrayOutputStream();
        var index = new ByteArrayOutputStream();
        int first = 12 + 8 + 4 + 3 * 12;
        ints(index, 3);
        index.writeBytes("Snd ".getBytes(StandardCharsets.US_ASCII));
        ints(index, 3, first);
        index.writeBytes("Snd ".getBytes(StandardCharsets.US_ASCII));
        ints(index, 4, first + 10);
        index.writeBytes("Pict".getBytes(StandardCharsets.US_ASCII));
        ints(index, 1, first + 20);
        var body = new ByteArrayOutputStream();
        body.writeBytes("IFRS".getBytes(StandardCharsets.US_ASCII));
        chunk(body, "RIdx", index.toByteArray());
        chunk(body, "OGGV", new byte[2]);
        chunk(body, "MOD ", new byte[2]);
        chunk(body, "PNG ", new byte[2]);
        var loop = new ByteArrayOutputStream();
        ints(loop, 3, 1, 4, 0);
        chunk(body, "Loop", loop.toByteArray());
        chunk(file, "FORM", body.toByteArray());

        var model = new SoundModel(frontend, 3);
        model.loadResources(BlorbFile.read(file.toByteArray()));

        assertEquals(List.of(3, 4), model.resources().keySet().stream().sorted().toList());
        assertTrue(model.resources().get(3).playsOnce());
        assertFalse(model.resources().get(4).playsOnce());
        assertTrue(model.resources().get(4).isMusic());
    }

    private static void ints(ByteArrayOutputStream output, int... values) {
        for (int value : values) {
            output.write(value >>> 24);
            output.write(value >>> 16);
            output.write(value >>> 8);
            output.write(value);
        }
    }

    private static void chunk(ByteArrayOutputStream output, String id, byte[] data) {
        output.writeBytes(id.getBytes(StandardCharsets.US_ASCII));
        ints(output, data.length);
        output.writeBytes(data);
    }
}
