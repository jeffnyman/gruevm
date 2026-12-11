package io.github.jeffnyman.gruevm.zmachine.objects;

/**
 * One property in an object's property table: its number, where its data
 * starts, and how many bytes of data it has.
 *
 * <p>[zm 12.4] Properties are listed in an object's table in descending order
 * of number, and that order is a rule rather than a convention. The size and
 * number are packed into one or two bytes ahead of the data, in a layout that
 * differs between Versions 1 to 3 and Version 4 onward; {@link ObjectTable}
 * does the unpacking and hands back one of these.
 *
 * @param number the property number, 1 upward
 * @param dataAddress the byte address of the first data byte
 * @param length the number of data bytes
 */
public record PropertyBlock(int number, int dataAddress, int length) {}
