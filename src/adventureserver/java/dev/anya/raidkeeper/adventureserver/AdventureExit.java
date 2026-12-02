package dev.anya.raidkeeper.adventureserver;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.RaidState;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.raids.helpers.RaidJoinHelper;
import com.necro.raid.dens.common.util.IRaidBattle;
import com.necro.raid.dens.common.util.RaidUtils;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Initial owned setup followed exclusively by read-only native observations.
 * No teleport, battle termination, inventory repair, reward or raid-state injection.
 */
public final class AdventureExit {
    private static final List<Visit> VISITS = new ArrayList<>();
    private static final JsonArray LEAVES = new JsonArray();
    private static final Set<UUID> ORIGINAL_PC = new HashSet<>();
    private static UUID owner, denId;
    private static Vec3 home;
    private static boolean prepared, completed, rewardObserved;
    private static int lastTick = -1;
    private AdventureExit() {}

    public static void prepare(ServerPlayer player) throws Exception {
        require(AdventureEvidence.exitPath() && !prepared, "Only the owned new exit setup is allowed");
        AdventureRaid.prepare(player);
        // Two initial keys allow a native retry without a post-exit give/reset/repair.
        player.getInventory().getItem(0).setCount(2);
        player.inventoryMenu.broadcastChanges();
        owner = player.getUUID(); denId = AdventureServer.crystal().getUuid(); home = player.position();
        for (var pokemon : PlayerExtensionsKt.pc(player)) ORIGINAL_PC.add(pokemon.getUuid());
        require(CobblemonRaidDens.CONFIG.retry_failed_raids && !CobblemonRaidDens.CONFIG.max_clears_include_fails,
                "Exact native retry/failure defaults differ; no live preset is inferred");
        prepared = true;
    }

    public static void leave(ServerPlayer player, boolean returned) {
        if (!prepared || !player.getUUID().equals(owner)) return;
        AdventureServer.real(player);
        require(!player.hasPermissions(2), "Leave must arrive from the ordinary no-addon client");
        if (!returned) {
            observe(player);
            RaidSession session = RaidHelper.ACTIVE_RAIDS.get(denId);
            PokemonBattle battle = BattleRegistry.getBattleByParticipatingPlayer(player);
            require(!VISITS.isEmpty(), "No observed native adventure before Leave");
            Visit visit = VISITS.getLast();
            require(session == visit.session && battle == visit.battle && battle != null && battle.getStarted()
                    && !battle.getEnded() && session.getRaidState() == RaidState.IN_PROGRESS
                    && session.getActive() != null && session.getActive().getRaidState() == RaidState.IN_PROGRESS
                    && RaidUtils.isRaidDimension(player.level()), "Leave did not enter during a real active native battle");
            require(!visit.leaveReceived && (VISITS.size() != 1 || battle.getTurn() >= 2), "Duplicate Leave or missing first resolved battle turn");
            visit.leaveReceived = true;
            JsonObject event = new JsonObject();
            event.addProperty("visit", VISITS.size()); event.addProperty("server_tick", player.server.getTickCount());
            event.addProperty("battle_id", battle.getBattleId().toString()); event.addProperty("battle_turn", battle.getTurn());
            event.addProperty("entry", "Native LeaveRaidPacket.handleServer from actual Leave widget");
            event.addProperty("operator", false); event.addProperty("battle_active_at_entry", true);
            event.addProperty("raid_state_at_entry", session.getRaidState().name());
            event.addProperty("dimension_before", player.level().dimension().location().toString());
            LEAVES.add(event);
        } else {
            Visit visit = VISITS.getLast(); require(visit.leaveReceived, "Native Leave return without entry");
            visit.handlerReturned = true;
            JsonObject event = LEAVES.get(LEAVES.size() - 1).getAsJsonObject();
            event.addProperty("native_handler_returned", true);
            event.addProperty("dimension_after", player.level().dimension().location().toString());
            event.addProperty("home_distance_squared_after", player.position().distanceToSqr(home));
        }
    }

    public static JsonObject observe(ServerPlayer player) {
        JsonObject result = AdventureRaid.observe(player);
        if (!prepared || player == null || !player.getUUID().equals(owner)) return result;
        AdventureServer.real(player);
        require(!player.hasPermissions(2), "No operator or setup repair is allowed after initial preparation");
        int now = player.server.getTickCount(); boolean newTick = now != lastTick; lastTick = now;
        RaidSession current = RaidHelper.ACTIVE_RAIDS.get(denId);
        if (current != null && VISITS.stream().noneMatch(v -> v.session == current)) {
            require(VISITS.isEmpty() || VISITS.getLast().cleanReturn != null, "Reentry before independently stable cleanup");
            require(VISITS.size() < 2 && current.getRaid().equals(denId) && current.isAdventure(), "Unexpected native session or den");
            VISITS.add(new Visit(current));
        }
        Visit visit = VISITS.isEmpty() ? null : VISITS.getLast();
        PokemonBattle battle = BattleRegistry.getBattleByParticipatingPlayer(player);
        if (visit != null && current == visit.session && battle != null) {
            require(visit.battle == null || visit.battle == battle, "Unexpected extra battle in this failure-path visit");
            visit.battle = battle; visit.maxTurn = Math.max(visit.maxTurn, battle.getTurn());
            visit.started |= battle.getStarted() && !battle.getEnded() && ((IRaidBattle) battle).crd_getRaidSession() == current;
            if (battle.getActor(player) instanceof PlayerBattleActor actor)
                visit.sent |= actor.getActivePokemon().stream().anyMatch(a -> a.getBattlePokemon() != null
                        && a.getBattlePokemon().getEntity() != null && !a.getBattlePokemon().getEntity().isRemoved());
        }
        Set<UUID> pc = new HashSet<>(); for (var pokemon : PlayerExtensionsKt.pc(player)) pc.add(pokemon.getUuid());
        boolean pcUnchanged = pc.equals(ORIGINAL_PC);
        rewardObserved |= flag(result, "reward_pending") || flag(result, "reward_offered") || flag(result, "native_victory")
                || flag(result, "pouch_issued") || integer(result, "pouch_uses") != 0 || flag(result, "loot_received") || !pcUnchanged;
        require(!rewardObserved, "Unexpected native reward/catch/loot during voluntary failure");
        var den = AdventureServer.crystal();
        JsonObject clean = new JsonObject();
        clean.addProperty("returned_to_original_home", player.level().dimension().equals(Level.OVERWORLD) && player.position().distanceToSqr(home) < 4);
        clean.addProperty("home_distance_squared", player.position().distanceToSqr(home));
        clean.addProperty("original_party_restored", flag(result, "party_restored"));
        clean.addProperty("pc_unchanged", pcUnchanged);
        clean.addProperty("session_absent", current == null);
        clean.addProperty("participant_and_join_queue_absent", !RaidJoinHelper.isParticipatingOrInQueue(player, false));
        clean.addProperty("host_request_absent", !RaidHelper.REQUEST_QUEUE.containsKey(owner));
        clean.addProperty("reward_queue_absent", !RaidHelper.REWARD_QUEUE.containsKey(owner));
        clean.addProperty("native_close_queue_consumed", !RaidHelper.hasRaidState(denId));
        clean.addProperty("battle_registry_clear", battle == null && visit != null && visit.battle != null
                && visit.battle.getEnded() && BattleRegistry.getBattle(visit.battle.getBattleId()) == null);
        clean.addProperty("region_removed", flag(result, "region_cleaned"));
        clean.addProperty("boss_entity_removed", visit != null && visit.session.getActive() != null && visit.session.getActive().getBossEntity().isRemoved());
        clean.addProperty("same_den_uuid", den.getUuid().equals(denId));
        clean.addProperty("den_unlocked", !den.isOpen() && !den.isInProgress() && !den.hasStartedAdventure() && den.isIdle());
        clean.addProperty("den_active_zero_clears", den.getBlockState().getValue(RaidCrystalBlock.ACTIVE) && den.getClears() == 0 && !RaidHelper.hasClearedRaid(denId, player));
        int expectedKeys = 2 - VISITS.size();
        var inventory = result.getAsJsonObject("inventory");
        clean.addProperty("inventory_exact", integer(result, "key_count") == expectedKeys && integer(result, "ball_count") == 4
                && inventory.size() == (expectedKeys > 0 ? 2 : 1) && integer(result, "pouch_count") == 0 && integer(result, "pouch_uses") == 0);
        clean.addProperty("no_reward_ever_observed", !rewardObserved);
        clean.addProperty("ordinary_player", !player.hasPermissions(2));
        clean.addProperty("native_session_failed", visit != null && visit.session.getRaidState() == RaidState.FAILED);
        boolean allClean = clean.entrySet().stream().filter(e -> !e.getKey().equals("home_distance_squared")).allMatch(e -> e.getValue().getAsBoolean());
        if (visit != null && visit.leaveReceived && visit.handlerReturned && newTick) {
            visit.stableTicks = allClean ? visit.stableTicks + 1 : 0;
            if (visit.stableTicks >= 100 && visit.cleanReturn == null) {
                require(visit.started && visit.sent && visit.battle != null, "No actual started/send-out battle before exit");
                visit.cleanReturn = clean.deepCopy(); visit.cleanReturn.addProperty("stable_server_ticks", visit.stableTicks);
                visit.cleanReturn.addProperty("server_tick", now); visit.cleanReturn.add("inventory", inventory.deepCopy());
            }
        }
        JsonArray visits = new JsonArray();
        for (int i = 0; i < VISITS.size(); i++) {
            Visit v = VISITS.get(i); JsonObject item = new JsonObject();
            item.addProperty("visit", i + 1); item.addProperty("new_session_reference", true);
            item.addProperty("battle_started", v.started); item.addProperty("send_out", v.sent); item.addProperty("max_turn", v.maxTurn);
            item.addProperty("state", v.session.getRaidState().name()); item.addProperty("leave_received", v.leaveReceived);
            item.addProperty("native_handler_returned", v.handlerReturned); item.addProperty("clean_stable_ticks", v.stableTicks);
            if (v.battle != null) item.addProperty("battle_id", v.battle.getBattleId().toString());
            if (v.cleanReturn != null) item.add("clean_return", v.cleanReturn.deepCopy());
            visits.add(item);
        }
        completed = VISITS.size() == 2 && VISITS.stream().allMatch(v -> v.cleanReturn != null)
                && VISITS.getFirst().maxTurn >= 2 && VISITS.getFirst().battle != VISITS.getLast().battle
                && !VISITS.getFirst().battle.getBattleId().equals(VISITS.getLast().battle.getBattleId()) && LEAVES.size() == 2 && allClean;
        JsonObject exit = new JsonObject();
        exit.addProperty("path", "Voluntary native Leave during active battle, then normal same-den reentry and clean voluntary exit");
        exit.addProperty("visit_count", VISITS.size()); exit.addProperty("stable_cleanup_ticks_required", 100);
        exit.addProperty("retry_failed_raids", CobblemonRaidDens.CONFIG.retry_failed_raids);
        exit.addProperty("max_clears_include_fails", CobblemonRaidDens.CONFIG.max_clears_include_fails);
        exit.addProperty("config_scope", "Observed exact upstream defaults in the disposable fixture; not the live pack preset");
        exit.addProperty("initial_keys", 2); exit.addProperty("post_start_fixture_mutations", 0);
        exit.addProperty("reward_ever_observed", rewardObserved); exit.add("native_leave_entries", LEAVES.deepCopy());
        exit.add("visits", visits); exit.add("current_cleanup", clean); exit.addProperty("completed", completed);
        result.add("exit", exit); result.addProperty("completed", completed);
        return result;
    }

    public static boolean completed() { return completed; }
    private static boolean flag(JsonObject o, String k) { return o.has(k) && o.get(k).getAsBoolean(); }
    private static int integer(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsInt() : 0; }
    private static void require(boolean c, String m) { AdventureEvidence.require(c, m); }
    private static final class Visit {
        final RaidSession session; PokemonBattle battle; JsonObject cleanReturn;
        boolean started, sent, leaveReceived, handlerReturned; int maxTurn, stableTicks;
        Visit(RaidSession session) { this.session = session; }
    }
}
