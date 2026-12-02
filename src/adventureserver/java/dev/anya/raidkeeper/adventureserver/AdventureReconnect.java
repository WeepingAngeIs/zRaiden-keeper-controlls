package dev.anya.raidkeeper.adventureserver;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.party.RaidStoreFactory;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.RaidState;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.raids.helpers.RaidJoinHelper;
import com.necro.raid.dens.common.raids.helpers.RaidRegionHelper;
import com.necro.raid.dens.common.util.IRaidBattle;
import com.necro.raid.dens.common.util.RaidUtils;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** Initial owned setup and passive observations only. Native logout/save/login
 * code performs all battle, party, home and room cleanup; this observer never repairs it. */
public final class AdventureReconnect {
    private static final Set<UUID> ORIGINAL_PC = new HashSet<>();
    private static final Set<PokemonEntity> ROOM_ENTITIES = new LinkedHashSet<>();
    private static final JsonArray EVENTS = new JsonArray();
    private static ServerPlayer originalPlayer, reconnectedPlayer;
    private static UUID owner, denId;
    private static Vec3 home;
    private static AABB roomBounds;
    private static ServerLevel roomLevel;
    private static RaidSession session;
    private static PokemonBattle battle;
    private static JsonObject activeSnapshot, offlineSnapshot, cleanReturn;
    private static int lastTick = -1, offlineTicks, cleanTicks, logoutCount, reconnectCount;
    private static boolean prepared, started, sent, rewardObserved, completed;
    private AdventureReconnect() {}

    public static void prepare(ServerPlayer player) throws Exception {
        require(AdventureEvidence.reconnectPath() && !prepared, "Only the scoped reconnect setup is allowed");
        AdventureRaid.prepare(player);
        originalPlayer = player; owner = player.getUUID(); denId = AdventureServer.crystal().getUuid(); home = player.position();
        for (var pokemon : PlayerExtensionsKt.pc(player)) ORIGINAL_PC.add(pokemon.getUuid());
        require(CobblemonRaidDens.CONFIG.retry_failed_raids && !CobblemonRaidDens.CONFIG.max_clears_include_fails,
                "Exact disposable native defaults differ; do not infer the live preset");
        prepared = true;
    }

    public static void logout(ServerPlayer player) throws Exception {
        if (!prepared || completed || !owner.equals(player.getUUID())) return;
        require(player == originalPlayer && ++logoutCount == 1 && reconnectCount == 0,
                "Only one deliberate active-room disconnect is scoped");
        require(started && sent && activeSnapshot != null && battle != null && session != null,
                "Disconnect lacks independently observed active native battle/send-out");
        require(!player.hasPermissions(2) && flag(activeSnapshot,"in_raid_dimension")
                && player.server.getTickCount()-activeSnapshot.get("server_tick").getAsInt() <= 20,
                "Disconnect lacks a recent ordinary-player active room observation");
        JsonObject event = event("native_player_logout", player);
        event.addProperty("battle_id", battle.getBattleId().toString());
        event.addProperty("battle_ended_at_event", battle.getEnded());
        event.add("last_active_observation", activeSnapshot.deepCopy());
        // Other native logout subscribers can precede this passive observer.
        // The pre-click client/server UUID match and last active tick are retained separately.
        EVENTS.add(event); writeEvents();
    }

    public static void login(ServerPlayer player) throws Exception {
        if (!prepared || completed || !owner.equals(player.getUUID())) return;
        AdventureServer.real(player);
        require(logoutCount == 1 && ++reconnectCount == 1 && offlineTicks >= 100
                && player != originalPlayer && player.connection != originalPlayer.connection
                && !player.hasPermissions(2), "Reconnect must be a fresh ordinary connection of the same profile after the offline observation");
        reconnectedPlayer = player;
        JsonObject event = event("native_player_reconnect", player);
        event.addProperty("same_profile", true); event.addProperty("new_server_player_and_connection", true);
        event.addProperty("offline_server_ticks", offlineTicks); EVENTS.add(event); writeEvents();
    }

    public static JsonObject observe(ServerPlayer player) {
        JsonObject result = AdventureRaid.observe(player);
        if (!prepared) return result;
        int now = originalPlayer.server.getTickCount(); boolean newTick = now != lastTick; lastTick = now;
        RaidSession current = RaidHelper.ACTIVE_RAIDS.get(denId);
        if (current != null) {
            require(session == null || current == session, "Unexpected second session in this single-room case");
            session = current;
        }
        if (player != null) {
            AdventureServer.real(player); require(owner.equals(player.getUUID()) && !player.hasPermissions(2), "Wrong profile or operator during reconnect case");
            PokemonBattle currentBattle = BattleRegistry.getBattleByParticipatingPlayer(player);
            if (currentBattle != null) {
                require(battle == null || battle == currentBattle, "Unexpected extra battle in the single-room case");
                battle = currentBattle;
                started |= battle.getStarted() && !battle.getEnded() && ((IRaidBattle) battle).crd_getRaidSession() == session;
                if (battle.getActor(player) instanceof PlayerBattleActor actor)
                    sent |= actor.getActivePokemon().stream().anyMatch(a -> a.getBattlePokemon() != null
                            && a.getBattlePokemon().getEntity() != null && !a.getBattlePokemon().getEntity().isRemoved());
                var region = RaidRegionHelper.getRegion(denId);
                if (region != null && RaidUtils.isRaidDimension(player.level())) {
                    roomBounds = region.bound(); roomLevel = player.serverLevel();
                    ROOM_ENTITIES.addAll(player.serverLevel().getEntitiesOfClass(PokemonEntity.class, region.bound(), e -> true));
                }
                if (started && sent && !battle.getEnded() && current == session && RaidUtils.isRaidDimension(player.level())) {
                    activeSnapshot = result.deepCopy(); activeSnapshot.addProperty("server_tick", now);
                    activeSnapshot.addProperty("tracked_room_pokemon", ROOM_ENTITIES.size());
                }
            }
            rewardObserved |= flag(result,"reward_pending") || flag(result,"reward_offered") || flag(result,"native_victory")
                    || flag(result,"pouch_issued") || integer(result,"pouch_uses") != 0 || flag(result,"loot_received")
                    || result.getAsJsonArray("new_pc_species").size() != 0;
        }
        rewardObserved |= RaidHelper.REWARD_QUEUE.containsKey(owner) || session != null && session.getRaidState() == RaidState.SUCCESS;
        require(!rewardObserved, "Unexpected reward/catch/loot in the native logout failure path");
        JsonObject clean = new JsonObject();
        clean.addProperty("session_absent", current == null);
        clean.addProperty("participant_and_old_join_queue_absent", !RaidJoinHelper.isParticipatingOrInQueue(originalPlayer, false));
        clean.addProperty("new_join_queue_absent", player == null || !RaidJoinHelper.isParticipatingOrInQueue(player, false));
        clean.addProperty("host_request_absent", !RaidHelper.REQUEST_QUEUE.containsKey(owner));
        clean.addProperty("reward_queue_absent", !RaidHelper.REWARD_QUEUE.containsKey(owner));
        clean.addProperty("native_close_queue_consumed", !RaidHelper.hasRaidState(denId));
        clean.addProperty("battle_registry_clear", battle != null && battle.getEnded() && BattleRegistry.getBattle(battle.getBattleId()) == null
                && (player == null || BattleRegistry.getBattleByParticipatingPlayer(player) == null));
        clean.addProperty("region_removed", RaidRegionHelper.getRegion(denId) == null);
        clean.addProperty("raid_party_store_removed", !RaidStoreFactory.hasPlayerParty(owner));
        clean.addProperty("boss_entity_removed", session != null && session.getActive() != null && session.getActive().getBossEntity().isRemoved());
        clean.addProperty("tracked_room_pokemon_removed", ROOM_ENTITIES.size() >= 2 && ROOM_ENTITIES.stream().allMatch(PokemonEntity::isRemoved));
        clean.addProperty("original_room_nonplayer_entities_absent", roomBounds != null && roomLevel != null
                && roomLevel.getEntitiesOfClass(Entity.class,roomBounds,e -> !(e instanceof Player) && !e.isRemoved()).isEmpty());
        var den = AdventureServer.crystal();
        clean.addProperty("same_den_uuid", den.getUuid().equals(denId));
        clean.addProperty("den_unlocked", !den.isOpen() && !den.isInProgress() && !den.hasStartedAdventure() && den.isIdle());
        clean.addProperty("den_active_zero_clears", den.getBlockState().getValue(RaidCrystalBlock.ACTIVE) && den.getClears() == 0 && !RaidHelper.hasClearedRaid(denId, originalPlayer));
        clean.addProperty("no_reward_ever_observed", !rewardObserved);
        if (logoutCount == 1 && player == null && newTick) {
            offlineTicks++;
            if (offlineTicks >= 100 && offlineSnapshot == null) {
                offlineSnapshot = clean.deepCopy(); offlineSnapshot.addProperty("server_tick", now);
                offlineSnapshot.addProperty("offline_server_ticks", offlineTicks);
            }
        }
        if (player == reconnectedPlayer && player != null && reconnectCount == 1) {
            Set<UUID> pc = new HashSet<>(); for (var pokemon : PlayerExtensionsKt.pc(player)) pc.add(pokemon.getUuid());
            clean.addProperty("returned_to_original_home", player.level().dimension().equals(Level.OVERWORLD) && player.position().distanceToSqr(home) < 4);
            clean.addProperty("original_party_restored", flag(result,"party_restored"));
            clean.addProperty("pc_unchanged", pc.equals(ORIGINAL_PC));
            clean.addProperty("inventory_exact", result.getAsJsonObject("inventory").size() == 1 && integer(result,"ball_count") == 4
                    && integer(result,"key_count") == 0 && integer(result,"pouch_count") == 0 && integer(result,"pouch_uses") == 0);
            clean.addProperty("ordinary_player", !player.hasPermissions(2));
            boolean allClean = clean.entrySet().stream().allMatch(e -> e.getValue().getAsBoolean());
            if (newTick) cleanTicks = allClean ? cleanTicks + 1 : 0;
            if (cleanTicks >= 100 && cleanReturn == null) {
                cleanReturn = clean.deepCopy(); cleanReturn.addProperty("stable_server_ticks", cleanTicks);
                cleanReturn.addProperty("server_tick", now); cleanReturn.addProperty("home_distance_squared", player.position().distanceToSqr(home));
                cleanReturn.add("inventory", result.getAsJsonObject("inventory").deepCopy());
            }
            completed = allClean && cleanReturn != null && offlineSnapshot != null && started && sent && logoutCount == 1 && reconnectCount == 1;
        }
        JsonObject reconnect = new JsonObject();
        reconnect.addProperty("logout_count", logoutCount); reconnect.addProperty("reconnect_count", reconnectCount);
        reconnect.addProperty("offline_server_ticks", offlineTicks); reconnect.addProperty("clean_stable_ticks", cleanTicks);
        reconnect.addProperty("battle_started", started); reconnect.addProperty("send_out", sent);
        reconnect.addProperty("initial_keys", 1); reconnect.addProperty("post_start_fixture_mutations", 0);
        reconnect.addProperty("reward_ever_observed", rewardObserved); reconnect.addProperty("completed", completed);
        if (battle != null) reconnect.addProperty("battle_id", battle.getBattleId().toString());
        if (session != null) reconnect.addProperty("retired_session_state", session.getRaidState().name());
        reconnect.add("native_connection_events", EVENTS.deepCopy()); reconnect.add("current_cleanup", clean);
        JsonArray entities = new JsonArray();
        for (PokemonEntity entity : ROOM_ENTITIES) { JsonObject value = new JsonObject(); value.addProperty("uuid",entity.getUUID().toString()); value.addProperty("removed",entity.isRemoved()); value.addProperty("species",entity.getPokemon().getSpecies().getResourceIdentifier().toString()); entities.add(value); }
        reconnect.add("tracked_room_pokemon", entities);
        if (activeSnapshot != null) reconnect.add("last_active_observation", activeSnapshot.deepCopy());
        if (offlineSnapshot != null) reconnect.add("offline_observation", offlineSnapshot.deepCopy());
        if (cleanReturn != null) reconnect.add("clean_return", cleanReturn.deepCopy());
        result.add("reconnect", reconnect); result.addProperty("completed", completed);
        return result;
    }
    private static JsonObject event(String kind, ServerPlayer player) {
        JsonObject value = new JsonObject(); value.addProperty("event", kind); value.addProperty("server_tick", player.server.getTickCount());
        value.addProperty("profile_uuid",player.getUUID().toString()); value.addProperty("dimension",player.level().dimension().location().toString());
        value.addProperty("operator",player.hasPermissions(2)); return value;
    }
    private static void writeEvents() throws Exception { JsonObject value = AdventureEvidence.provenance("Passive native logout/login events; no synthetic network disconnect or cleanup setter"); value.add("events", EVENTS.deepCopy()); AdventureEvidence.write("server-reconnect-events.json",value); }
    public static boolean completed() { return completed; }
    private static boolean flag(JsonObject o,String k) { return o.has(k) && o.get(k).getAsBoolean(); }
    private static int integer(JsonObject o,String k) { return o.has(k) ? o.get(k).getAsInt() : 0; }
    private static void require(boolean c,String m) { AdventureEvidence.require(c,m); }
}
