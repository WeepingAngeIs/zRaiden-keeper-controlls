package dev.anya.raidkeeper.server;

import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.block.RaidHomeBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.util.RaidUtils;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

/** Only adds den protection. It never grants permission or clears another mod's denial. */
public final class KeeperProtection {
    private record ArenaWrite(Level level, BlockPos pos) {}
    private static final ThreadLocal<ArenaWrite> NATIVE_PLACEMENT = new ThreadLocal<>();
    private KeeperProtection() {}

    /** Only the audited upstream arena placement method enters this exception-safe scope. */
    public static boolean nativeArenaPlacement(Level level, BlockPos pos, BooleanSupplier action) {
        if (!RaidUtils.isRaidDimension(level)) return action.getAsBoolean();
        ArenaWrite previous = NATIVE_PLACEMENT.get();
        NATIVE_PLACEMENT.set(new ArenaWrite(level, pos.immutable()));
        try { return action.getAsBoolean(); }
        finally {
            if (previous == null) NATIVE_PLACEMENT.remove();
            else NATIVE_PLACEMENT.set(previous);
        }
    }

    public static boolean isDen(BlockState state) {
        return state.getBlock() instanceof RaidCrystalBlock || state.getBlock() instanceof RaidHomeBlock;
    }

    public static boolean isProtected(Level level, BlockPos pos, BlockState state) {
        if (!isDen(state)) return false;
        ArenaWrite write = NATIVE_PLACEMENT.get();
        if (write != null && write.level() == level && write.pos().equals(pos)) return false;
        if (state.getBlock() instanceof RaidHomeBlock) return true;
        if (!KeeperService.configuration().can_break || RaidUtils.isRaidDimension(level)) return true;
        if (state.hasProperty(RaidCrystalBlock.IS_ADVENTURE) && state.getValue(RaidCrystalBlock.IS_ADVENTURE)) return true;
        if (level.isClientSide()) return false; // All removal authority is enforced on the server.
        if (!(level.getBlockEntity(pos) instanceof RaidCrystalBlockEntity crystal)) return true;
        return crystal.isInProgress() || crystal.getPlayerCount() > 0;
    }

    /** True only means Keeper does not deny. Claims, tools, hardness and upstream rules still apply. */
    public static boolean canBreak(Player player, Level level, BlockPos pos, BlockState state) {
        return !isProtected(level, pos, state);
    }

    public static void breakBlock(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide()
                && !canBreak(event.getPlayer(), level, event.getPos(), event.getState())) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.literal("This raid den is protected."), true);
        }
    }

    public static void explosion(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (!level.isClientSide()) event.getAffectedBlocks().removeIf(pos ->
                isProtected(level, pos, level.getBlockState(pos)));
    }

    public static void piston(PistonEvent.Pre event) {
        // Native block entities already resist vanilla pistons. Also deny direct pushes of protected dens.
        if (event.getLevel() instanceof Level level && !level.isClientSide()) {
            BlockPos front = event.getPos().relative(event.getDirection());
            if (isProtected(level, front, level.getBlockState(front))) event.setCanceled(true);
        }
    }
}
