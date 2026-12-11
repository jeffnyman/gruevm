package io.github.jeffnyman.gruevm.zmachine.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jeffnyman.gruevm.zmachine.sound.RecordingSound;
import io.github.jeffnyman.gruevm.zmachine.sound.SoundResource;
import java.nio.ByteBuffer;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The sound_effect opcode, and how the header tells a game about sound. */
class SoundOpcodesTest {
    private static final int QUIT = 0xBA;

    private static Machine machine(int version, RecordingSound sound, int... code) {
        var machine = Machine.of(TestStory.story(version, code), sound);
        machine.interpreter.sound().addResource(new SoundResource(3, "AIFF", ByteBuffer.allocate(0), true));
        return machine;
    }

    @Nested
    class Bleeps {
        @Test
        void soundHighAndLow() {
            var sound = new RecordingSound(false);
            var machine = Machine.of(TestStory.story(5,
                    0xF5, 0x7F, 0x01, // sound_effect #01
                    0xF5, 0x7F, 0x02, // sound_effect #02
                    0xF5, 0xFF, // sound_effect, which is a bleep too
                    QUIT), sound).run();

            assertEquals(List.of("bleep 1", "bleep 2", "bleep 1"), sound.calls);
            assertEquals(List.of(), machine.interpreter.runtimeErrors());
        }

        @Test
        void happenEvenWithOperandsTheyShouldNotHave() {
            var sound = new RecordingSound(false);
            // sound_effect #02 #02
            var machine = Machine.of(TestStory.story(5, 0xF5, 0x5F, 0x02, 0x02, QUIT), sound).run();

            assertEquals(List.of("bleep 2"), sound.calls);
            assertEquals(List.of("At 0500, sound_effect #02 #02: a bleep takes no operands beyond its number"),
                    machine.interpreter.runtimeErrors());
        }
    }

    @Nested
    class Effects {
        @Test
        void playAndCallTheRoutineWhenTheSoundEndsByItself() {
            // sound_effect #03 #02 #0108 #0180, print_num G00, quit, with the
            // routine at $600 adding 1 to G00. The sound plays once, at volume
            // 8, and ends at once.
            var sound = new RecordingSound(true);
            var machine = Machine.of(TestStory.story(5,
                    0xF5, 0x50, 0x03, 0x02, 0x01, 0x08, 0x01, 0x80, // $500 sound_effect
                    0xE6, 0xBF, 0x10, // $508 print_num G00
                    QUIT).set(0x600, 0x00).set(0x601, 0x95).set(0x602, 0x10).set(0x603, 0xB0), sound);
            machine.interpreter.sound().addResource(new SoundResource(3, "AIFF", ByteBuffer.allocate(0), true));

            machine.interpreter.step(); // the sound_effect
            sound.endCycle(3);
            machine.run();

            assertEquals("1", machine.printed());
            assertEquals(List.of("play 3 at 8 x1"), sound.calls);
        }

        @Test
        void areReportedWhenTheyCannotBePlayed() {
            var machine = machine(5, new RecordingSound(false),
                    0xF5, 0x5F, 0x03, 0x02, // sound_effect #03 #02
                    QUIT).run();

            assertEquals(List.of("At 0500, sound_effect #03 #02: sound effects beyond a bleep cannot be played here"),
                    machine.interpreter.runtimeErrors());
        }

        @Test
        void sayWhyASoundIsMissing() {
            var noResources = Machine.of(TestStory.story(5, 0xF5, 0x5F, 0x04, 0x01, QUIT), new RecordingSound(true))
                    .run(); // sound_effect #04 #01
            var someResources = machine(5, new RecordingSound(true), 0xF5, 0x5F, 0x04, 0x01, QUIT).run();

            assertEquals(List.of("At 0500, sound_effect #04 #01: there is no sound 4, since no resource file was "
                    + "found for this game"), noResources.interpreter.runtimeErrors());
            assertEquals(List.of("At 0500, sound_effect #04 #01: there is no sound 4"),
                    someResources.interpreter.runtimeErrors());
        }

        @Test
        void prepareStopAndFinish() {
            var sound = new RecordingSound(true);
            machine(5, sound,
                    0xF5, 0x5F, 0x03, 0x01, // sound_effect #03 #01
                    0xF5, 0x5F, 0x03, 0x02, // sound_effect #03 #02
                    0xF5, 0x5F, 0x00, 0x03, // sound_effect #00 #03
                    0xF5, 0x5F, 0x03, 0x04, // sound_effect #03 #04
                    QUIT).run();

            assertEquals(List.of("prepare 3", "play 3 at 8 x1", "stop 3", "finish 3"), sound.calls);
        }

        @Test
        void reportWhatTheGameShouldNotAskFor() {
            var version5 = machine(5, new RecordingSound(true),
                    0xF5, 0x50, 0x03, 0x02, 0x00, 0x05, 0x00, 0x00, // sound_effect #03 #02 #0005 #0000
                    0xF5, 0x5F, 0x03, 0x08, // sound_effect #03 #08
                    QUIT).run();
            var version3 = machine(3, new RecordingSound(true),
                    0xF5, 0x50, 0x03, 0x02, 0x02, 0x05, 0x01, 0x80, // sound_effect #03 #02 #0205 #0180
                    QUIT).run();

            assertEquals(List.of(
                    "At 0500, sound_effect #03 #02 #0005 #0000: repeats of 0 is illegal and is taken as once",
                    "At 0508, sound_effect #03 #08: there is no sound effect 8"), version5.interpreter.runtimeErrors());
            assertEquals(List.of(
                    "At 0500, sound_effect #03 #02 #0205 #0180: an end-of-sound routine is not supported before "
                            + "Version 5",
                    "At 0500, sound_effect #03 #02 #0205 #0180: repeats are not supported before Version 5, so 2 is "
                            + "ignored"), version3.interpreter.runtimeErrors());
        }

        @Test
        void stopWhenTheGameQuits() {
            var sound = new RecordingSound(true);
            machine(5, sound, 0xF5, 0x5F, 0x03, 0x02, QUIT).run(); // sound_effect #03 #02

            assertEquals(List.of("play 3 at 8 x1", "stop 3"), sound.calls);
        }
    }

    @Nested
    class Header {
        @Test
        void keepsTheSoundBitOnlyWhenSoundsCanBePlayed() {
            var playing = Machine.of(TestStory.story(5, QUIT).word(0x10, 0x80), new RecordingSound(true));
            var silent = Machine.of(TestStory.story(5, QUIT).word(0x10, 0x80), new RecordingSound(false));

            assertEquals(0x80, playing.memory.readWord(0x10) & 0x80);
            assertEquals(0, silent.memory.readWord(0x10) & 0x80);
        }

        @Test
        void saysSoInFlags1InVersion6() {
            var playing = Machine.of(TestStory.story(6).word(0x06, 0x140), new RecordingSound(true));
            var silent = Machine.of(TestStory.story(6).word(0x06, 0x140), new RecordingSound(false));

            assertEquals(0x20, playing.memory.readByte(0x01) & 0x20);
            assertEquals(0, silent.memory.readByte(0x01) & 0x20);
        }

        @Test
        void refusesAnotherGamesResources() {
            var machine = Machine.of(TestStory.story(5, QUIT).release(2).serial("990101"), new RecordingSound(true));
            byte[] ifhd = {0, 1, '8', '4', '0', '7', '2', '6', 0, 0, 0, 0, 0};

            var thrown = assertThrows(IllegalArgumentException.class,
                    () -> machine.interpreter.useResources(Blorbs.withChunk("IFhd", ifhd)));
            assertEquals("The resource file belongs to release 1 serial 840726, not to release 2 serial 990101.",
                    thrown.getMessage());
        }
    }
}
