package dev.anya.raidkeeper.gametest;

import com.mojang.authlib.GameProfile;
import dev.anya.raidkeeper.server.KeeperProtection;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import xaero.pac.common.server.api.OpenPACServerAPI;
import xaero.pac.common.server.player.config.api.v2.PlayerConfigOptions;
import xaero.pac.common.server.player.data.api.ServerPlayerDataAPI;

import java.util.UUID;

/** Optional, disposable-server fixture. No OPAC classes are required by the production mod. */
public final class OpacClaimsFixture {
    private static final UUID OUTSIDER_ID = UUID.fromString("ff84e346-c83d-4bca-a214-6515a5785d99");

    private OpacClaimsFixture() {}

    /**
     * Consumes the supplied idle ordinary den after checking outsider denial and owner access.
     * Direct claim creation is fixture setup, not a test of the claim command or claiming limits.
     */
    public static String verify(ServerLevel level, FakePlayer owner, BlockPos ordinaryDen) {
        String version = ModList.get().getModContainerById("openpartiesandclaims")
                .orElseThrow(() -> new GameTestAssertException("OPAC is absent from its optional fixture"))
                .getModInfo().getVersion().toString();
        require(version.equals("0.33.0"), "Unexpected OPAC fixture version: " + version);
        require(owner.serverLevel() == level, "OPAC fixture owner is in another level");
        require(!owner.isCreative() && !owner.isSpectator(), "OPAC owner must use ordinary survival breaking");
        require(!KeeperService.authorized(owner), "OPAC owner must not have Keeper administrator permission");

        BlockState state = level.getBlockState(ordinaryDen);
        BlockEntity entity = level.getBlockEntity(ordinaryDen);
        require(KeeperProtection.isDen(state) && entity != null, "OPAC fixture needs an existing den block entity");
        require(!KeeperProtection.isProtected(level, ordinaryDen, state),
                "Keeper must allow this ordinary den so the denial is attributable to OPAC");
        CompoundTag beforeNbt = entity.saveWithFullMetadata(level.registryAccess());
        AABB dropArea = new AABB(ordinaryDen).inflate(2);
        int dropsBefore = droppedItems(level, dropArea);

        FakePlayer outsider = new FakePlayer(level, new GameProfile(OUTSIDER_ID, "KeeperOpacOther"));
        outsider.setGameMode(GameType.SURVIVAL);
        outsider.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
        outsider.setPos(ordinaryDen.getX() + 0.5, ordinaryDen.getY(), ordinaryDen.getZ() + 1.5);
        require(!KeeperService.authorized(outsider), "OPAC outsider must not have Keeper administrator permission");
        require(!ServerPlayerDataAPI.from(owner).isClaimsAdminMode()
                        && !ServerPlayerDataAPI.from(outsider).isClaimsAdminMode(),
                "OPAC fixture players must not use claims administrator mode");

        var api = OpenPACServerAPI.get(level.getServer());
        var claims = api.getServerClaimsManager();
        var dimension = level.dimension().location();
        int chunkX = ordinaryDen.getX() >> 4;
        int chunkZ = ordinaryDen.getZ() >> 4;
        require(claims.isClaimable(dimension), "OPAC fixture dimension is not claimable");
        require(claims.get(dimension, chunkX, chunkZ) == null, "OPAC fixture would overwrite an existing claim");
        require(api.getPlayerConfigManager().getLoadedConfig(owner.getUUID())
                        .getEffective(PlayerConfigOptions.PROTECT_CLAIMED_CHUNKS),
                "OPAC owner configuration does not protect claimed chunks");

        BreakWitness witness = new BreakWitness(level, ordinaryDen, owner.getUUID());
        boolean registered = false;
        try {
            var claim = claims.claim(dimension, owner.getUUID(), -1, chunkX, chunkZ, false);
            require(claim != null && owner.getUUID().equals(claim.getPlayerId()),
                    "OPAC did not create the fixture owner's claim");
            require(api.getChunkProtection().hasChunkAccess(owner, dimension, chunkX, chunkZ),
                    "Native OPAC access policy denied the claim owner");
            require(!api.getChunkProtection().hasChunkAccess(outsider, dimension, chunkX, chunkZ),
                    "Native OPAC access policy allowed the unrelated outsider");
            NeoForge.EVENT_BUS.register(witness);
            registered = true;

            require(!outsider.gameMode.destroyBlock(ordinaryDen), "OPAC allowed an outsider to break the claimed den");
            require(witness.outsiderDenied > 0 && witness.outsiderAllowed == 0,
                    "No actual cancelled outsider BreakEvent was observed");
            require(level.getBlockState(ordinaryDen).equals(state) && level.getBlockEntity(ordinaryDen) == entity,
                    "Claim-denied break altered the original den or block entity");
            require(entity.saveWithFullMetadata(level.registryAccess()).equals(beforeNbt),
                    "Claim-denied break altered the original den NBT");
            require(droppedItems(level, dropArea) == dropsBefore, "Claim-denied break emitted extra item drops");

            require(owner.gameMode.destroyBlock(ordinaryDen), "Native OPAC owner positive control could not break the den");
            require(witness.ownerAllowed > 0 && witness.ownerDenied == 0,
                    "No actual uncancelled owner BreakEvent was observed");
            require(level.isEmptyBlock(ordinaryDen) && level.getBlockEntity(ordinaryDen) == null,
                    "Owner-allowed ordinary den remained after breaking");
        } finally {
            if (registered) NeoForge.EVENT_BUS.unregister(witness);
            var remaining = claims.get(dimension, chunkX, chunkZ);
            if (remaining != null && owner.getUUID().equals(remaining.getPlayerId())) {
                claims.unclaim(dimension, chunkX, chunkZ);
            }
            require(claims.get(dimension, chunkX, chunkZ) == null, "Temporary OPAC fixture claim was not removed");
        }
        return "Actual Open Parties and Claims 0.33.0 native claim access and BreakEvent handlers denied an unrelated "
                + "non-admin survival FakePlayer, preserving the same den state/entity/NBT and item-drop count. "
                + "The non-admin claim owner then broke the same ordinary den through ServerPlayerGameMode. "
                + "A passive event witness observed both outcomes; the temporary claim was removed. Direct claim "
                + "creation is fixture setup, not a claim-command, client login, GUI or claiming-limit test.";
    }

    private static int droppedItems(ServerLevel level, AABB area) {
        return level.getEntitiesOfClass(ItemEntity.class, area).stream()
                .mapToInt(item -> item.getItem().getCount()).sum();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    /** Observes native outcomes; never changes event cancellation. */
    public static final class BreakWitness {
        private final ServerLevel level;
        private final BlockPos pos;
        private final UUID owner;
        private int outsiderDenied;
        private int outsiderAllowed;
        private int ownerDenied;
        private int ownerAllowed;

        private BreakWitness(ServerLevel level, BlockPos pos, UUID owner) {
            this.level = level;
            this.pos = pos.immutable();
            this.owner = owner;
        }

        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void onBreak(BlockEvent.BreakEvent event) {
            if (event.getLevel() != level || !event.getPos().equals(pos)) return;
            UUID player = event.getPlayer().getUUID();
            if (player.equals(OUTSIDER_ID)) {
                if (event.isCanceled()) outsiderDenied++;
                else outsiderAllowed++;
            } else if (player.equals(owner)) {
                if (event.isCanceled()) ownerDenied++;
                else ownerAllowed++;
            }
        }
    }
}
