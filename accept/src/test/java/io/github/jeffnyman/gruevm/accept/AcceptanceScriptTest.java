package io.github.jeffnyman.gruevm.accept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AcceptanceScriptTest {
    private static final Path SCRIPT = Path.of("scripts", "test.accept").toAbsolutePath();

    private static AcceptanceScript parse(String text) {
        return AcceptanceScript.parse(text, SCRIPT);
    }

    @Test
    void hasDirectivesCommentsAndCommands() {
        var script = parse("# Zork, briefly.\n! SEED=20\n!GAME = ../games/zork1.z3\n\nn. n. u\n> get egg\nlook[13]\n>#help\n");

        assertEquals(20, script.seed());
        assertEquals(SCRIPT.getParent().resolve("../games/zork1.z3").normalize(), script.gamePath());
        assertNull(script.blorbPath());
        assertEquals(List.of("n. n. u", "get egg", "look[13]", "#help"), script.commands());
        assertEquals(List.of(5, 6, 7, 8), script.commandLines());
        assertEquals(SCRIPT.resolveSibling("test.expected"), script.expectedPath());
    }

    @Test
    void readsLinesEndedTheWindowsWay() {
        var script = parse("! SEED=1\r\n! GAME=zork1.z3\r\nlook\r\n");

        assertEquals(List.of("look"), script.commands());
    }

    @Test
    void takesASeedAfterCommandsAsAChangeOfSeed() {
        var script = parse("! SEED=1000\n! GAME=zork1.z3\nd. w\nkill troll\n! SEED=1010\ns\n! SEED=1020\n! SEED=1021\n"
                + "get all\n! SEED=1030\n");

        assertEquals(1000, script.seed());
        assertEquals(List.of("d. w", "kill troll", "s", "get all"), script.commands());
        assertEquals(Map.of(2, 1010, 3, 1021, 4, 1030), script.seedChanges());
    }

    @Test
    void needsTheFirstSeedBeforeTheFirstCommand() {
        var thrown = assertThrows(AcceptanceScriptException.class, () -> parse("! GAME=zork1.z3\nlook\n! SEED=1000\n"));

        assertEquals("test.accept, line 3: the first SEED directive must come before the first command",
                thrown.getMessage());
    }

    @Test
    void namesKeysAndPointers() {
        var script = parse("! SEED=1\n! GAME=windowtest.ulx\n<click 3,1>\n<CLICK 0, 0>\n<link 5>\n<up>\n<Escape>\n"
                + "<space>\n");

        assertEquals(List.of("[click 3,1]", "[click 0,0]", "[link 5]", "[129]", "[27]", "[32]"), script.commands());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "<click 3>|is not a click",
        "<click 3,>|is not a click",
        "<click left,1>|is not a click",
        "<link>|is not a key",
        "<link 0>|is not a link",
        "<link two>|is not a link",
        "<home>|is not a key",
    })
    void refusesAKeyOrPointerThatMakesNoSense(String command, String complaint) {
        var thrown = assertThrows(AcceptanceScriptException.class,
                () -> parse("! SEED=1\n! GAME=windowtest.ulx\n" + command + "\n"));

        assertTrue(thrown.getMessage().contains(complaint), thrown.getMessage());
    }

    @Test
    void skipsAFencedSection() {
        var script = parse("! SEED=1\n! GAME=zork1.z3\ngo north\n``` PATH 1\nkill troll\n! SEED=99\n```\nsave troll\n"
                + "```\ntake axe\n");

        assertEquals(1, script.seed());
        assertEquals(List.of("go north", "save troll"), script.commands());
        assertEquals(List.of(3, 8), script.commandLines());
    }

    @Test
    void refusesALabeledFenceInsideAFencedSection() {
        var thrown = assertThrows(AcceptanceScriptException.class,
                () -> parse("! SEED=1\n! GAME=zork1.z3\n``` PATH 1\nkill troll\n``` PATH 2\ntake axe\n"));

        assertEquals("test.accept, line 5: a fenced section is still open from line 3; close it with a bare ``` first",
                thrown.getMessage());
    }

    @Test
    void resolvesABlorbAgainstTheScript() {
        var script = parse("! SEED=1\n! GAME=lurking.z3\n! BLORB=sounds/lurking.blb\n");

        assertEquals(SCRIPT.getParent().resolve("sounds/lurking.blb"), script.blorbPath());
    }

    @Test
    void readsTheScreenDirectives() {
        var script = parse("! SEED=1\n! GAME=random.z5\n! UPPER=yes\n! HEIGHT=24\n! TANDY=on\n! INTERPRETER=amiga\n");
        var plain = parse("! SEED=1\n! GAME=random.z5\n");

        assertEquals(24, script.height());
        assertTrue(script.upper());
        assertTrue(script.tandy());
        assertEquals("amiga", script.interpreter());
        assertNull(plain.height());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "! SEED=20\\n|no GAME directive",
        "! GAME=zork1.z3\\n|no SEED directive",
        "! GAME=zork1.z3\\n! SEED=0\\n|line 2: SEED must be",
        "! GAME=zork1.z3\\n! SEED=soon\\n|line 2: SEED must be",
        "! GAME=zork1.z3\\n! SEED=1\\n! SAVE=here\\n|line 3: there is no SAVE directive",
        "! GAME=zork1.z3\\n! SEED=1\\n! hello\\n|line 3: a directive is written",
        "! GAME=zork1.z3\\n! SEED=1\\n! HEIGHT=0\\n|line 3: HEIGHT must be a whole number of 1 to 255",
        "! GAME=zork1.z3\\n! SEED=1\\n! HEIGHT=256\\n|line 3: HEIGHT must be",
        "! GAME=zork1.z3\\n! SEED=1\\n! HEIGHT=tall\\n|line 3: HEIGHT must be",
        "! GAME=zork1.z3\\n! SEED=1\\n! UPPER=maybe\\n|line 3: UPPER must be yes or no",
    })
    void saysWhyAScriptCannotBeUsed(String text, String reason) {
        var thrown = assertThrows(AcceptanceScriptException.class, () -> parse(text.replace("\\n", "\n")));

        assertTrue(thrown.getMessage().startsWith("test.accept"), thrown.getMessage());
        assertTrue(thrown.getMessage().contains(reason), thrown.getMessage());
    }
}
