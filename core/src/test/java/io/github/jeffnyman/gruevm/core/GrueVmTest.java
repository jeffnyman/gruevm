package io.github.jeffnyman.gruevm.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GrueVmTest {
    @Test
    void namesItself() {
        assertEquals("GrueVM", GrueVm.NAME);
    }
}
