package io.github.jeffnyman.gruevm.zmachine.lexing;

/**
 * One word found by lexical analysis: where it is in the text, how long it is,
 * and the dictionary entry it matched, or 0 if none did.
 *
 * <p>[zm 13.6.3] These are what the parse table records. Writing that table into
 * memory in the layout the read opcode describes is the opcode's job; this is
 * the information it needs.
 *
 * @param start offset of the word's first character in the text
 * @param length the word's length in characters
 * @param dictionaryAddress the byte address of the matching dictionary entry, or 0
 */
public record Token(int start, int length, int dictionaryAddress) {}
