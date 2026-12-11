package io.github.jeffnyman.gruevm.zmachine.saves;

import java.util.Objects;

/**
 * One routine of a saved call chain.
 *
 * @param returnAddress where the routine returns to
 * @param storeVariable the variable its result goes into, or -1 when the result
 *     is thrown away, which [quetzal 4.6] marks with the p flag
 * @param locals its local variables
 * @param argumentCount [quetzal 4.7] how many arguments were supplied
 * @param stackBase how many words of the stack belong to older frames
 */
public record SavedFrame(int returnAddress, int storeVariable, int[] locals, int argumentCount, int stackBase) {
    /** The value of {@link #storeVariable()} for a result thrown away. */
    public static final int DISCARD = -1;

    /** A frame, holding its own copy of the locals. */
    public SavedFrame {
        locals = Objects.requireNonNull(locals, "locals").clone();
    }

    @Override
    public int[] locals() {
        return locals.clone();
    }
}
