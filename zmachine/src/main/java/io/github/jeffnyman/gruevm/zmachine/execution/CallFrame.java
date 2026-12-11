package io.github.jeffnyman.gruevm.zmachine.execution;

import io.github.jeffnyman.gruevm.zmachine.instructions.Instruction;

/**
 * One routine on the call stack: where to go back to, what to do with the
 * result, its locals, and how much of the value stack is its own.
 *
 * <p>[zm 6.1] The routine call state lives in the interpreter's own memory
 * rather than in the Z-machine's, so a game can neither read nor corrupt it.
 * This is one link of that chain.
 *
 * @param returnAddress where execution resumes when this routine returns
 * @param storeVariable the variable the routine's result goes into, or
 *     {@link Instruction#NONE} when [zm 6.4.1] the result is thrown away
 * @param locals [zm 6.4.4] the routine's local variables, initialized from the
 *     header or to zero and then overwritten by the arguments
 * @param argumentCount [zm 6.4.4.1] how many arguments the caller supplied,
 *     which the locals alone can't reveal and check_arg_count needs
 * @param stackBase the depth of the value stack when the routine was entered;
 *     [zm 6.3.1] the routine may not pop below it
 */
public record CallFrame(int returnAddress, int storeVariable, int[] locals, int argumentCount, int stackBase) {}
