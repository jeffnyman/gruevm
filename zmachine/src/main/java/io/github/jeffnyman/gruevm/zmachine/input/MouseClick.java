package io.github.jeffnyman.gruevm.zmachine.input;

/**
 * [zm 10.3] A mouse click, as the keyboard reports it alongside the click
 * character it delivers.
 *
 * @param x [zm 10.3.2] the x coordinate in screen units, from 1 at the left
 * @param y the y coordinate in screen units, from 1 at the top
 * @param buttons [zm op:read_mouse] the buttons held, the primary as bit 0
 */
public record MouseClick(int x, int y, int buttons) {}
