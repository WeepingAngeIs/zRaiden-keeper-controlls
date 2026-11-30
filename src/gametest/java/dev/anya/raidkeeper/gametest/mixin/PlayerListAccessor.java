package dev.anya.raidkeeper.gametest.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Only the disposable hosted fixture uses this; absent from the production addon. */
@Mixin(PlayerList.class)
public interface PlayerListAccessor {
    @Accessor("players")
    List<ServerPlayer> raidkeeperTests$players();

    @Accessor("playersByUUID")
    Map<UUID, ServerPlayer> raidkeeperTests$playersByUuid();
}
