package io.github.jeffnyman.gruevm.zmachine.objects;

import io.github.jeffnyman.gruevm.zmachine.StoryFormatException;
import io.github.jeffnyman.gruevm.zmachine.StoryHeader;
import io.github.jeffnyman.gruevm.zmachine.ZMemory;
import io.github.jeffnyman.gruevm.zmachine.text.ZTextDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The object table: property defaults, the object tree, and each object's
 * attributes and properties.
 *
 * <p>[zm 12.1] The table lives in dynamic memory at the address in header word
 * $0A. Objects carry attributes, which are flags numbered from 0, and
 * properties, which are variables numbered from 1 that an object need not
 * provide.
 *
 * <p>Like the header, this is a view over memory rather than a copy. The tree
 * changes constantly during play, so every read goes to memory.
 *
 * <p>The layout differs between Versions 1 to 3 and Version 4 onward in almost
 * every dimension: how many objects, attributes, and properties there can be,
 * how wide the tree links are, and how a property's size is encoded. Each
 * difference is resolved once, in the constructor, so the rest of the class
 * reads the same way for every version.
 */
public final class ObjectTable {
    private final ZMemory memory;
    private final ZTextDecoder text;

    // [zm 12.3.1] and [zm 12.3.2] The two entry layouts.
    private final boolean early;
    private final int entrySize;
    private final int parentOffset;
    private final int siblingOffset;
    private final int childOffset;
    private final int propertiesOffset;

    private final int address;
    private final int firstObjectAddress;
    private final int maxObjects;
    private final int attributeCount;
    private final int maxPropertyNumber;
    private final int count;

    /** The object table of the story in {@code memory}, decoding names with {@code text}. */
    public ObjectTable(ZMemory memory, StoryHeader header, ZTextDecoder text) {
        this.memory = Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(header, "header");
        this.text = Objects.requireNonNull(text, "text");

        // [zm 12.1]
        address = header.objectTableAddress();
        early = header.version() <= 3;

        if (early) {
            // [zm 12.3.1] Up to 255 objects of 9 bytes: 32 attribute bits in 4
            // bytes, then parent, sibling, and child as single bytes, then the
            // property table address.
            maxObjects = 255;
            attributeCount = 32;
            maxPropertyNumber = 31;
            entrySize = 9;
            parentOffset = 4;
            siblingOffset = 5;
            childOffset = 6;
            propertiesOffset = 7;
        } else {
            // [zm 12.3.2] Up to 65535 objects of 14 bytes: 48 attribute bits in
            // 6 bytes, then parent, sibling, and child as words, then the
            // property table address.
            maxObjects = 65535;
            attributeCount = 48;
            maxPropertyNumber = 63;
            entrySize = 14;
            parentOffset = 6;
            siblingOffset = 8;
            childOffset = 10;
            propertiesOffset = 12;
        }

        // [zm 12.2] The property defaults table comes first, one word per
        // possible property number, and the object entries follow it.
        firstObjectAddress = address + (maxPropertyNumber * 2);
        count = deduceCount();
    }

    /** [zm 12.1] The byte address of the table. */
    public int address() {
        return address;
    }

    /** The byte address of object 1's entry. */
    public int firstObjectAddress() {
        return firstObjectAddress;
    }

    /** The highest object number the layout allows. */
    public int maxObjects() {
        return maxObjects;
    }

    /** The number of attributes each object has. */
    public int attributeCount() {
        return attributeCount;
    }

    /** The highest property number the layout allows. */
    public int maxPropertyNumber() {
        return maxPropertyNumber;
    }

    /**
     * The number of objects the story file appears to define.
     *
     * <p>[zm 12] The remarks note that the largest valid object number isn't
     * stored anywhere, and that tools such as infodump deduce it by assuming
     * the object entries end where the first property table begins. This is
     * that deduction, made once when the table is created. The interpreter
     * itself never needs it, since opcodes name objects directly, but tools and
     * tests do.
     */
    public int count() {
        return count;
    }

    /**
     * The value a property has for any object that doesn't provide it.
     *
     * <p>[zm 12.2] Entry n of the defaults table, which holds 31 words in
     * Versions 1 to 3 and 63 from Version 4.
     */
    public int propertyDefault(int property) {
        requireProperty(property);
        return memory.readWord(address + ((property - 1) * 2));
    }

    /**
     * The byte address of an object's entry in the tree.
     *
     * <p>[zm 1.2.1] An entry's address is a byte address, 16 bits wide, so a
     * number past the end of the table wraps around, as it does on the
     * interpreters the games were written against, which keep object addresses
     * in 16 bits. Beyond Zork depends on that: when the circlet's film is used
     * up it hands a dictionary word to a routine that wants an object, and
     * whatever the word's address lands on, 16 bits around, is read as that
     * object's entry and found to have no synonyms to replace.
     */
    public int objectAddress(int object) {
        requireObject(object);
        return (firstObjectAddress + ((object - 1) * entrySize)) & 0xFFFF;
    }

    /** The object's parent, or 0 for none. */
    public int parent(int object) {
        return readLink(object, parentOffset);
    }

    /** The object's next sibling, or 0 for none. */
    public int sibling(int object) {
        return readLink(object, siblingOffset);
    }

    /** The object's first child, or 0 for none. */
    public int child(int object) {
        return readLink(object, childOffset);
    }

    /** Sets the object's parent, or 0 for none. */
    public void setParent(int object, int parent) {
        writeLink(object, parentOffset, parent);
    }

    /** Sets the object's next sibling, or 0 for none. */
    public void setSibling(int object, int sibling) {
        writeLink(object, siblingOffset, sibling);
    }

    /** Sets the object's first child, or 0 for none. */
    public void setChild(int object, int child) {
        writeLink(object, childOffset, child);
    }

    /**
     * Whether an attribute flag is set on an object.
     *
     * <p>[zm 12.3.1] Attributes are stored topmost bit first: attribute 0 is
     * bit 7 of the first byte, and the last attribute is bit 0 of the last
     * byte. That holds for the 48 attributes of later versions too.
     */
    public boolean hasAttribute(int object, int attribute) {
        int at = attributeByte(object, attribute);
        return (memory.readByte(at) & attributeMask(attribute)) != 0;
    }

    /** Sets an attribute flag on an object. */
    public void setAttribute(int object, int attribute) {
        int at = attributeByte(object, attribute);
        memory.writeByte(at, memory.readByte(at) | attributeMask(attribute));
    }

    /** Clears an attribute flag on an object. */
    public void clearAttribute(int object, int attribute) {
        int at = attributeByte(object, attribute);
        memory.writeByte(at, memory.readByte(at) & ~attributeMask(attribute));
    }

    /**
     * The byte address of an object's property table.
     *
     * <p>[zm 12.4] Each table can be anywhere in dynamic memory, and a game may
     * legally change an object's table address during play so long as the new
     * address points at another valid table.
     */
    public int propertyTableAddress(int object) {
        return memory.readWord(objectAddress(object) + propertiesOffset);
    }

    /** Points an object at a different property table. */
    public void setPropertyTableAddress(int object, int tableAddress) {
        if (tableAddress < 0 || tableAddress > 0xFFFF) {
            throw new IllegalArgumentException("A property table address must fit in 16 bits: " + tableAddress);
        }
        memory.writeWord(objectAddress(object) + propertiesOffset, tableAddress);
    }

    /**
     * The object's short name, decoded.
     *
     * <p>[zm 12.4] A property table begins with a byte giving the length of the
     * short name in words, then the name itself as ordinary encoded text. A
     * length of 0 means no name at all, and nothing is decoded.
     */
    public String shortName(int object) {
        int table = propertyTableAddress(object);
        return memory.readByte(table) == 0 ? "" : text.decode(table + 1);
    }

    /** The byte address of the first property block, which follows the short name. */
    public int firstPropertyAddress(int object) {
        int table = propertyTableAddress(object);
        return table + 1 + (memory.readByte(table) * 2);
    }

    /**
     * The object's properties, in the order they're stored, which [zm 12.4] is
     * descending by number. This reads the whole list; to look one property up,
     * use {@link #findProperty}, which stops as early as it can.
     *
     * @throws StoryFormatException if a Version 1 to 3 size byte names property 0
     */
    public List<PropertyBlock> properties(int object) {
        List<PropertyBlock> blocks = new ArrayList<>();
        int at = firstPropertyAddress(object);
        PropertyBlock block;
        while ((block = readPropertyBlock(at)) != null) {
            blocks.add(block);
            at = block.dataAddress() + block.length();
        }
        return blocks;
    }

    /**
     * Finds a property on an object, if the object provides it.
     *
     * <p>The scan stops as soon as the numbers drop below the one wanted,
     * relying on [zm 12.4] descending order, which is also how Frotz does it.
     * That has two consequences for real story files. A few Inform 6 games list
     * a property number twice in a row, and the first copy is the one found.
     * And Sherlock's object 308 has garbage after its property 43, which this
     * never reads.
     */
    public Optional<PropertyBlock> findProperty(int object, int property) {
        requireProperty(property);

        int at = firstPropertyAddress(object);
        PropertyBlock block;
        while ((block = readPropertyBlock(at)) != null) {
            if (block.number() == property) {
                return Optional.of(block);
            }
            // [zm 12.4] Descending order means that once the numbers have
            // dropped below the one wanted, it isn't there.
            if (block.number() < property) {
                break;
            }
            at = block.dataAddress() + block.length();
        }
        return Optional.empty();
    }

    /**
     * The length of a property given only the address of its data.
     *
     * <p>[zm 12] The remarks explain why the size bytes are laid out as they
     * are: the machine has to be able to recover a property's length from the
     * address of its first data byte alone, reading backward. That's why, when
     * there are two size bytes, the second always has its top bit set: it lets
     * this method tell a second byte from a lone one.
     */
    public int propertyLength(int dataAddress) {
        int size = memory.readByte(dataAddress - 1);

        if (early) {
            // [zm 12.4.1] 32 times the length minus one, plus the number.
            return (size >>> 5) + 1;
        }
        if ((size & 0x80) != 0) {
            // [zm 12.4.2.1] The second of two size bytes, with the length in
            // its bottom six bits and [zm 12.4.2.1.1] 0 meaning 64.
            int length = size & 0x3F;
            return length == 0 ? 64 : length;
        }
        // [zm 12.4.2.2] A lone size byte, where bit 6 chooses 1 or 2.
        return (size & 0x40) != 0 ? 2 : 1;
    }

    /**
     * Detaches an object from its parent, leaving its own children with it.
     *
     * <p>[zm op:remove_obj] Afterward the object has no parent and, since it's
     * no longer in any sibling chain, no sibling either.
     */
    public void remove(int object) {
        int parent = parent(object);
        if (parent == 0) {
            return;
        }

        // Unlink from the parent's chain of children, which starts at the
        // parent's child field and continues through sibling fields.
        if (child(parent) == object) {
            setChild(parent, sibling(object));
        } else {
            int previous = child(parent);
            while (previous != 0 && sibling(previous) != object) {
                previous = sibling(previous);
            }
            if (previous != 0) {
                setSibling(previous, sibling(object));
            }
        }

        setParent(object, 0);
        setSibling(object, 0);
    }

    /**
     * Moves an object to become the first child of another.
     *
     * <p>[zm op:insert_obj] Afterward the destination's child is the object, and
     * the object's sibling is whatever the destination's child was before. The
     * object's own children move with it. It may start out anywhere in the
     * tree, including with no parent at all.
     */
    public void insert(int object, int destination) {
        requireObject(destination);

        remove(object);

        setSibling(object, child(destination));
        setChild(destination, object);
        setParent(object, destination);
    }

    // [zm 12] The remark's deduction: walk the entries in order, keeping the
    // lowest property table address seen, and stop when the next entry would
    // start at or past it, since that's where the entries must end and the
    // property tables begin.
    private int deduceCount() {
        int deduced = 0;
        int lowestPropertyTable = Integer.MAX_VALUE;

        while (deduced < maxObjects) {
            int entry = firstObjectAddress + (deduced * entrySize);
            if (entry + entrySize > memory.length() || entry >= lowestPropertyTable) {
                break;
            }
            lowestPropertyTable = Math.min(lowestPropertyTable, memory.readWord(entry + propertiesOffset));
            deduced++;
        }
        return deduced;
    }

    // The property block at the given address, or null at the end of the list.
    private PropertyBlock readPropertyBlock(int at) {
        int first = memory.readByte(at);

        if (early) {
            // [zm 12.4.1] A size byte of 0 ends the list.
            if (first == 0) {
                return null;
            }

            // [zm 12.4.1] The byte is 32 times the length minus one, plus the
            // number, so the number is the bottom five bits. Anything else
            // that's a multiple of 32 would have number 0, which the standard
            // says is illegal.
            int number = first & 0x1F;
            if (number == 0) {
                throw new StoryFormatException(
                        "The property size byte $%02X at %04X is a multiple of 32, which is not allowed."
                                .formatted(first, at));
            }
            return new PropertyBlock(number, at + 1, (first >>> 5) + 1);
        }

        // [zm 12.4.2] The number is the bottom six bits of the first byte, and
        // a number of 0 ends the list.
        int number = first & 0x3F;
        if (number == 0) {
            return null;
        }

        if ((first & 0x80) != 0) {
            // [zm 12.4.2.1] Two size bytes. The length is the bottom six bits
            // of the second, and [zm 12.4.2.1.1] a length of 0 means 64. Bit 6
            // of both bytes is undetermined and ignored: Infocom set it in the
            // second byte and Inform didn't.
            int length = memory.readByte(at + 1) & 0x3F;
            return new PropertyBlock(number, at + 2, length == 0 ? 64 : length);
        }

        // [zm 12.4.2.2] One size byte, where bit 6 set means a length of 2 and
        // clear means 1.
        return new PropertyBlock(number, at + 1, (first & 0x40) != 0 ? 2 : 1);
    }

    private int readLink(int object, int offset) {
        int at = objectAddress(object) + offset;
        return early ? memory.readByte(at) : memory.readWord(at);
    }

    private void writeLink(int object, int offset, int value) {
        if (value < 0 || value > maxObjects) {
            throw new IllegalArgumentException(
                    "A tree link must be an object number from 1 to " + maxObjects + ", or 0 for nothing: " + value);
        }
        int at = objectAddress(object) + offset;
        if (early) {
            memory.writeByte(at, value);
        } else {
            memory.writeWord(at, value);
        }
    }

    private int attributeByte(int object, int attribute) {
        int entry = objectAddress(object);

        // [zm 12] The remarks note that Sherlock tries to set and clear
        // attribute 48, one past the last. The interpreter reports that as the
        // game's error and leaves the attribute alone, so this is a guard for
        // callers that didn't check first.
        if (attribute < 0 || attribute >= attributeCount) {
            throw new IllegalArgumentException(
                    "Attributes run from 0 to " + (attributeCount - 1) + ": " + attribute);
        }

        // [zm 12.3.1] Topmost bit first.
        return entry + (attribute / 8);
    }

    private static int attributeMask(int attribute) {
        return 0x80 >>> (attribute % 8);
    }

    private void requireObject(int object) {
        // [zm 12.3] Object 0 means "nothing" and isn't an object.
        if (object < 1 || object > maxObjects) {
            throw new IllegalArgumentException(
                    "Object numbers run from 1 to " + maxObjects + ", and 0 means nothing: " + object);
        }
    }

    private void requireProperty(int property) {
        if (property < 1 || property > maxPropertyNumber) {
            throw new IllegalArgumentException("Property numbers run from 1 to " + maxPropertyNumber + ": " + property);
        }
    }
}
