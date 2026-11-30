package dev.anya.raidkeeper.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/** Passive server-thread observation; never changes Carry On behavior. Test source set only. */
public final class CarryPickupObservation {
    private static UUID player;
    private static BlockPos pos;
    private static int entries;

    private CarryPickupObservation() {}

    public static void begin(ServerPlayer target, BlockPos targetPos) {
        player = target.getUUID();
        pos = targetPos.immutable();
        entries = 0;
    }

    public static void entered(ServerPlayer target, BlockPos targetPos) {
        if (target.getUUID().equals(player) && targetPos.equals(pos)) entries++;
    }

    public static int entries() { return entries; }

    public static void end() {
        player = null;
        pos = null;
        entries = 0;
    }
}
