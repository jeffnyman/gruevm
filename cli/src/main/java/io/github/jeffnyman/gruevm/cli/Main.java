package io.github.jeffnyman.gruevm.cli;

import io.github.jeffnyman.gruevm.core.GrueVm;

/** The console program. */
public final class Main {
    private Main() {}

    /** Runs the console program. */
    public static void main(String[] args) {
        System.out.println(GrueVm.NAME);
    }
}
