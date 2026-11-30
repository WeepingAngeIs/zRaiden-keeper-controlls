package dev.anya.raidkeeper.gametest;

import net.minecraft.core.BlockPos;
import net.nicguzzo.wands.wand.Wand;

/** Passive observation of the original Building Wands drop path, isolated to test fixtures. */
public final class WandDestroyObservation {
    private static Wand wand;
    private static BlockPos pos;
    private static int entries;

    private WandDestroyObservation() {}

    public static void begin(Wand target, BlockPos targetPos) {
        wand = target;
        pos = targetPos.immutable();
        entries = 0;
    }

    public static void entered(Wand target, BlockPos targetPos) {
        if (target == wand && targetPos.equals(pos)) entries++;
    }

    public static int entries() { return entries; }

    public static void end() { wand = null; pos = null; entries = 0; }
}
