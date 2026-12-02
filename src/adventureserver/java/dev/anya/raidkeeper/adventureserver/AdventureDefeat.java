package dev.anya.raidkeeper.adventureserver;

import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.battles.model.BattleEndResult;
import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.battles.BattleEndedEvent;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.block.entity.HealingMachineBlockEntity;
import com.cobblemon.mod.common.pokemon.Pokemon;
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
import kotlin.Unit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Initial owned setup, then passive native observations only. Defeat must be an
 * actual opponent victory with the player's team fainted, never a forced stop,
 * forfeit, flee or active-battle Leave. Native post-defeat return and healing are
 * driven by the real client. No outcome/health/cleanup repair is injected.
 */
public final class AdventureDefeat {
    public static final BlockPos HEALER = new BlockPos(10, 200, 11);
    private static final List<Visit> VISITS = new ArrayList<>();
    private static final JsonArray RETURNS = new JsonArray();
    private static final Set<UUID> ORIGINAL_PC = new HashSet<>();
    private static ServerPlayer ownerPlayer;
    private static UUID owner, denId;
    private static Pokemon originalPokemon;
    private static Vec3 home;
    private static boolean prepared, completed, rewardObserved, fledObserved, healerActivated, healerCompleted;
    private static int lastTick = -1, healerStartedTick, healerCompletedTick;
    private static float initialHealerCharge;
    private AdventureDefeat() {}

    public static void prepare(ServerPlayer player) throws Exception {
        require(AdventureEvidence.defeatPath() && !prepared, "Only the owned normal-defeat setup is allowed");
        AdventureRaid.prepareDefeat(player);
        player.getInventory().getItem(0).setCount(2); player.inventoryMenu.broadcastChanges();
        ownerPlayer = player; owner = player.getUUID(); denId = AdventureServer.crystal().getUuid(); home = player.position();
        originalPokemon = PlayerExtensionsKt.party(player).get(0);
        require(originalPokemon != null && originalPokemon.getLevel() == 1 && !originalPokemon.isFainted()
                && originalPokemon.getCurrentHealth() == originalPokemon.getMaxHealth(), "Expected one healthy legal weak party member");
        for (var pokemon : PlayerExtensionsKt.pc(player)) ORIGINAL_PC.add(pokemon.getUuid());
        require(CobblemonRaidDens.CONFIG.retry_failed_raids && !CobblemonRaidDens.CONFIG.max_clears_include_fails,
                "Exact native failure defaults differ; no live preset is inferred");
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("cobblemon:healing_machine"));
        require(block != Blocks.AIR && player.serverLevel().isEmptyBlock(HEALER), "Fresh native healer location unavailable");
        player.serverLevel().setBlock(HEALER, block.defaultBlockState(), 3);
        require(player.serverLevel().getBlockEntity(HEALER) instanceof HealingMachineBlockEntity, "Exact native healer entity missing");
        var healer = healer(player); healer.setHealingCharge(healer.getMaxCharge()); initialHealerCharge = healer.getHealingCharge();
        healer.setChanged(); player.serverLevel().sendBlockUpdated(HEALER, healer.getBlockState(), healer.getBlockState(), 3);
        // Initial charge only. Actual healing later requires ordinary block use.
        CobblemonEvents.BATTLE_ENDED.subscribe(Priority.LOWEST, event -> { ended(event); return Unit.INSTANCE; });
        CobblemonEvents.BATTLE_FLED.subscribe(Priority.LOWEST, event -> {
            if (VISITS.stream().anyMatch(v -> v.battle == event.getBattle())) fledObserved = true;
            return Unit.INSTANCE;
        });
        prepared = true;
    }

    /** Observe the actual Cobblemon result after native highest-priority handlers. */
    private static void ended(BattleEndedEvent event) {
        if (!prepared || VISITS.isEmpty()) return;
        Visit visit = VISITS.getLast(); PokemonBattle battle = event.getBattle();
        if (visit.battle != battle) return;
        visit.endEvents++;
        var actor = battle.getActor(ownerPlayer);
        boolean fainted = actor instanceof PlayerBattleActor p && !p.getPokemonList().isEmpty()
                && p.getPokemonList().stream().allMatch(mon -> mon.getHealth() <= 0 && mon.getEffectedPokemon().isFainted());
        boolean lost = actor != null && battle.getLosers().contains(actor) && !battle.getWinners().contains(actor)
                && !battle.getWinners().isEmpty() && battle.getWinners().stream().noneMatch(a -> a instanceof PlayerBattleActor);
        JsonObject item = new JsonObject();
        item.addProperty("battle_id", battle.getBattleId().toString()); item.addProperty("result", event.getResult().name());
        item.addProperty("server_tick", ownerPlayer.server.getTickCount()); item.addProperty("battle_turn", battle.getTurn());
        item.addProperty("player_is_loser", lost); item.addProperty("whole_player_team_fainted", fainted);
        item.addProperty("player_pokemon_hp", originalPokemon.getCurrentHealth()); item.addProperty("fled", battle.getFled());
        item.addProperty("forfeited", event.getForfeitedBy() != null); item.addProperty("battle_ended", battle.getEnded());
        item.addProperty("operator", ownerPlayer.hasPermissions(2)); item.addProperty("native_session_state_at_defeat", visit.session.getRaidState().name());
        item.addProperty("native_instance_state_at_defeat", visit.session.getActive() == null ? "ABSENT" : visit.session.getActive().getRaidState().name());
        item.addProperty("still_in_raid_dimension", RaidUtils.isRaidDimension(ownerPlayer.level()));
        JsonArray faintLines = new JsonArray();
        battle.getShowdownMessages().stream().filter(s -> s.contains("|faint|")).forEach(faintLines::add);
        item.add("native_faint_protocol", faintLines);
        boolean normal = event.getResult() == BattleEndResult.VICTORY && lost && fainted && battle.getEnded()
                && !battle.getFled() && event.getForfeitedBy() == null && !ownerPlayer.hasPermissions(2);
        item.addProperty("normal_combat_defeat", normal); visit.defeat = item; visit.normalDefeat = normal;
        // This listener does not throw into or change native end-of-battle processing.
    }

    public static void leave(ServerPlayer player, boolean returned) {
        if (!prepared || !player.getUUID().equals(owner)) return;
        AdventureServer.real(player);
        require(!player.hasPermissions(2) && !VISITS.isEmpty(), "Post-defeat return must use the ordinary client");
        Visit visit = VISITS.getLast();
        if (!returned) {
            observe(player);
            require(visit.normalDefeat && visit.endEvents == 1 && visit.battle != null && visit.battle.getEnded()
                    && BattleRegistry.getBattleByParticipatingPlayer(player) == null && RaidUtils.isRaidDimension(player.level())
                    && !visit.returnReceived, "Return is allowed only after genuine combat defeat, never during active battle");
            visit.returnReceived = true;
            JsonObject event = new JsonObject();
            event.addProperty("visit", VISITS.size()); event.addProperty("server_tick", player.server.getTickCount());
            event.addProperty("battle_id", visit.battle.getBattleId().toString()); event.addProperty("battle_active_at_entry", false);
            event.addProperty("normal_defeat_preceded_return", true); event.addProperty("operator", false);
            event.addProperty("entry", "Native Leave widget after recorded opponent victory and player faint, not active-battle voluntary exit");
            event.addProperty("native_session_state_before_return", visit.session.getRaidState().name());
            event.addProperty("dimension_before", player.level().dimension().location().toString()); RETURNS.add(event);
        } else {
            require(visit.returnReceived, "Native return without observed post-defeat entry"); visit.handlerReturned = true;
            JsonObject event = RETURNS.get(RETURNS.size() - 1).getAsJsonObject();
            event.addProperty("native_handler_returned", true); event.addProperty("dimension_after", player.level().dimension().location().toString());
            event.addProperty("home_distance_squared_after", player.position().distanceToSqr(home));
        }
    }

    public static JsonObject observe(ServerPlayer player) {
        JsonObject result = AdventureRaid.observe(player);
        if (!prepared || player == null || !player.getUUID().equals(owner)) return result;
        AdventureServer.real(player); require(!player.hasPermissions(2), "No operator/setup repair after initial preparation");
        int now = player.server.getTickCount(); boolean newTick = now != lastTick; lastTick = now;
        RaidSession current = RaidHelper.ACTIVE_RAIDS.get(denId);
        if (current != null && VISITS.stream().noneMatch(v -> v.session == current)) {
            require(VISITS.isEmpty() || VISITS.getLast().cleanReturn != null && healerCompleted, "Reentry before stable cleanup and normal native healing");
            require(VISITS.size() < 2 && current.getRaid().equals(denId) && current.isAdventure(), "Unexpected native session or den");
            VISITS.add(new Visit(current));
        }
        Visit visit = VISITS.isEmpty() ? null : VISITS.getLast();
        PokemonBattle battle = BattleRegistry.getBattleByParticipatingPlayer(player);
        if (visit != null && current == visit.session && battle != null) {
            require(visit.battle == null || visit.battle == battle, "Unexpected extra battle during a defeat visit");
            visit.battle = battle; visit.maxTurn = Math.max(visit.maxTurn, battle.getTurn());
            visit.started |= battle.getStarted() && !battle.getEnded() && ((IRaidBattle) battle).crd_getRaidSession() == current;
            if (battle.getActor(player) instanceof PlayerBattleActor actor) {
                visit.sent |= actor.getActivePokemon().stream().anyMatch(a -> a.getBattlePokemon() != null && a.getBattlePokemon().getEntity() != null && !a.getBattlePokemon().getEntity().isRemoved());
                actor.getPokemonList().forEach(p -> visit.minHealth = Math.min(visit.minHealth, p.getHealth()));
            }
        }
        require(!fledObserved, "Flee is not normal-defeat evidence");
        if (visit != null && visit.defeat != null) require(visit.normalDefeat && visit.endEvents == 1, "Native result was not exactly one ordinary combat defeat: " + visit.defeat);
        Set<UUID> pc = new HashSet<>(); for (var pokemon : PlayerExtensionsKt.pc(player)) pc.add(pokemon.getUuid());
        boolean pcUnchanged = pc.equals(ORIGINAL_PC);
        rewardObserved |= flag(result, "reward_pending") || flag(result, "reward_offered") || flag(result, "native_victory")
                || flag(result, "pouch_issued") || integer(result, "pouch_uses") != 0 || flag(result, "loot_received") || !pcUnchanged;
        require(!rewardObserved, "Unexpected native reward/catch/loot during normal defeat");
        var machine = healer(player);
        if (owner.equals(machine.getCurrentUser())) {
            require(VISITS.size() == 1 && VISITS.getFirst().cleanReturn != null && !healerCompleted, "Healer used outside the normal post-defeat recovery step");
            if (!healerActivated) { require(originalPokemon.isFainted(), "Expected naturally fainted party at healer activation"); healerStartedTick = now; }
            healerActivated = true;
        }
        if (healerActivated && !healerCompleted && machine.getCurrentUser() == null && !originalPokemon.isFainted()
                && originalPokemon.getCurrentHealth() == originalPokemon.getMaxHealth()) { healerCompleted = true; healerCompletedTick = now; }
        var den = AdventureServer.crystal(); JsonObject clean = new JsonObject();
        clean.addProperty("returned_to_original_home", player.level().dimension().equals(Level.OVERWORLD) && player.position().distanceToSqr(home) < 4);
        clean.addProperty("home_distance_squared", player.position().distanceToSqr(home)); clean.addProperty("original_party_restored", flag(result, "party_restored"));
        clean.addProperty("pc_unchanged", pcUnchanged); clean.addProperty("session_absent", current == null);
        clean.addProperty("participant_and_join_queue_absent", !RaidJoinHelper.isParticipatingOrInQueue(player, false));
        clean.addProperty("host_request_absent", !RaidHelper.REQUEST_QUEUE.containsKey(owner)); clean.addProperty("reward_queue_absent", !RaidHelper.REWARD_QUEUE.containsKey(owner));
        clean.addProperty("native_close_queue_consumed", !RaidHelper.hasRaidState(denId));
        clean.addProperty("battle_registry_clear", battle == null && visit != null && visit.battle != null && visit.battle.getEnded() && BattleRegistry.getBattle(visit.battle.getBattleId()) == null);
        clean.addProperty("region_removed", flag(result, "region_cleaned"));
        clean.addProperty("boss_entity_removed", visit != null && visit.session.getActive() != null && visit.session.getActive().getBossEntity().isRemoved());
        clean.addProperty("same_den_uuid", den.getUuid().equals(denId)); clean.addProperty("den_unlocked", !den.isOpen() && !den.isInProgress() && !den.hasStartedAdventure() && den.isIdle());
        clean.addProperty("den_active_zero_clears", den.getBlockState().getValue(RaidCrystalBlock.ACTIVE) && den.getClears() == 0 && !RaidHelper.hasClearedRaid(denId, player));
        int expectedKeys = 2 - VISITS.size(); var inventory = result.getAsJsonObject("inventory");
        clean.addProperty("inventory_exact", integer(result, "key_count") == expectedKeys && integer(result, "ball_count") == 4
                && inventory.size() == (expectedKeys > 0 ? 2 : 1) && integer(result, "pouch_count") == 0 && integer(result, "pouch_uses") == 0);
        clean.addProperty("no_reward_ever_observed", !rewardObserved); clean.addProperty("ordinary_player", !player.hasPermissions(2));
        clean.addProperty("normal_combat_defeat", visit != null && visit.normalDefeat);
        clean.addProperty("native_instance_failed", visit != null && visit.session.getActive() != null && visit.session.getActive().getRaidState() == RaidState.FAILED);
        boolean allClean = clean.entrySet().stream().filter(e -> !e.getKey().equals("home_distance_squared")).allMatch(e -> e.getValue().getAsBoolean());
        if (visit != null && visit.normalDefeat && visit.returnReceived && visit.handlerReturned && newTick) {
            visit.stableTicks = allClean ? visit.stableTicks + 1 : 0;
            if (visit.stableTicks >= 100 && visit.cleanReturn == null) {
                require(visit.started && visit.sent && originalPokemon.isFainted(), "Expected genuine started battle and unrepaired fainted party on return");
                visit.cleanReturn = clean.deepCopy(); visit.cleanReturn.addProperty("stable_server_ticks", visit.stableTicks); visit.cleanReturn.addProperty("server_tick", now);
                visit.cleanReturn.addProperty("party_pokemon_hp", originalPokemon.getCurrentHealth()); visit.cleanReturn.add("inventory", inventory.deepCopy());
            }
        }
        JsonArray visits = new JsonArray();
        for (int i = 0; i < VISITS.size(); i++) {
            Visit v = VISITS.get(i); JsonObject item = new JsonObject();
            item.addProperty("visit", i + 1); item.addProperty("new_session_reference", true); item.addProperty("battle_started", v.started); item.addProperty("send_out", v.sent);
            item.addProperty("max_turn", v.maxTurn); item.addProperty("minimum_observed_battle_hp", v.minHealth); item.addProperty("state", v.session.getRaidState().name());
            item.addProperty("return_received", v.returnReceived); item.addProperty("native_handler_returned", v.handlerReturned); item.addProperty("clean_stable_ticks", v.stableTicks);
            item.addProperty("normal_defeat", v.normalDefeat); item.addProperty("battle_end_events", v.endEvents);
            if (v.battle != null) item.addProperty("battle_id", v.battle.getBattleId().toString());
            if (v.defeat != null) item.add("defeat_event", v.defeat.deepCopy());
            if (v.cleanReturn != null) item.add("clean_return", v.cleanReturn.deepCopy()); visits.add(item);
        }
        completed = VISITS.size() == 2 && VISITS.stream().allMatch(v -> v.normalDefeat && v.cleanReturn != null && v.endEvents == 1)
                && VISITS.getFirst().battle != VISITS.getLast().battle && !VISITS.getFirst().battle.getBattleId().equals(VISITS.getLast().battle.getBattleId())
                && RETURNS.size() == 2 && healerCompleted && allClean && !fledObserved;
        JsonObject defeat = new JsonObject();
        defeat.addProperty("path", "Natural combat defeat, native post-battle return, normal healer use, same-den reentry and second natural defeat/return");
        defeat.addProperty("visit_count", VISITS.size()); defeat.addProperty("stable_cleanup_ticks_required", 100);
        defeat.addProperty("current_server_tick", now);
        defeat.addProperty("retry_failed_raids", CobblemonRaidDens.CONFIG.retry_failed_raids); defeat.addProperty("max_clears_include_fails", CobblemonRaidDens.CONFIG.max_clears_include_fails);
        defeat.addProperty("config_scope", "Exact upstream defaults in a fresh disposable fixture; no live preset input");
        defeat.addProperty("initial_keys", 2); defeat.addProperty("post_start_fixture_mutations", 0); defeat.addProperty("reward_ever_observed", rewardObserved);
        defeat.addProperty("fled_observed", fledObserved); defeat.addProperty("active_battle_leave_count", 0);
        defeat.addProperty("party_pokemon_hp", originalPokemon.getCurrentHealth()); defeat.addProperty("party_pokemon_max_hp", originalPokemon.getMaxHealth());
        JsonObject healing = new JsonObject(); healing.addProperty("initial_charge", initialHealerCharge); healing.addProperty("activated_by_ordinary_player", healerActivated);
        healing.addProperty("native_healing_completed", healerCompleted); healing.addProperty("started_server_tick", healerStartedTick); healing.addProperty("completed_server_tick", healerCompletedTick);
        healing.addProperty("in_use", machine.getCurrentUser() != null); healing.addProperty("time_left", machine.getHealTimeLeft()); healing.addProperty("charge", machine.getHealingCharge());
        healing.addProperty("scope", "Healer placed and charged only during initial setup; activation and healing use the native block and ticks after a real client right-click");
        defeat.add("healing", healing); defeat.add("native_return_entries", RETURNS.deepCopy()); defeat.add("visits", visits); defeat.add("current_cleanup", clean); defeat.addProperty("completed", completed);
        result.add("defeat", defeat); result.addProperty("completed", completed); return result;
    }
    public static boolean completed() { return completed; }
    private static HealingMachineBlockEntity healer(ServerPlayer player) { return (HealingMachineBlockEntity) player.server.overworld().getBlockEntity(HEALER); }
    private static boolean flag(JsonObject o, String k) { return o.has(k) && o.get(k).getAsBoolean(); }
    private static int integer(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsInt() : 0; }
    private static void require(boolean c, String m) { AdventureEvidence.require(c, m); }
    private static final class Visit {
        final RaidSession session; PokemonBattle battle; JsonObject defeat, cleanReturn;
        boolean started, sent, normalDefeat, returnReceived, handlerReturned; int maxTurn, stableTicks, endEvents, minHealth = Integer.MAX_VALUE;
        Visit(RaidSession session) { this.session = session; }
    }
}
