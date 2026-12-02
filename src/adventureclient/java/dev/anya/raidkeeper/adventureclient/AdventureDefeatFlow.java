package dev.anya.raidkeeper.adventureclient;

import com.cobblemon.mod.common.client.CobblemonClient;
import com.cobblemon.mod.common.client.battle.ClientBattle;
import com.cobblemon.mod.common.client.gui.battle.BattleGUI;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleGeneralActionSelection;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleSwitchPokemonSelection;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleTargetSelection;
import com.cobblemon.mod.common.client.gui.battle.widgets.BattleOptionTile;
import com.cobblemon.mod.common.client.keybind.keybinds.PartySendBinding;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.necro.raid.dens.common.client.gui.RaidDenGuiManager;
import com.necro.raid.dens.common.client.gui.RaidScreenComponents;
import com.necro.raid.dens.common.client.gui.screens.ClickHandler;
import com.necro.raid.dens.common.client.gui.screens.RaidAdventureOverlay;
import com.necro.raid.dens.common.client.keybind.RaidDenKeybinds;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Actual no-addon client inputs for normal combat defeat and post-defeat return. No native state
 * setters, fabricated packets, forced outcomes or post-start fixture commands.
 */
public final class AdventureDefeatFlow {
    private static final BlockPos DEN = new BlockPos(8, 200, 8);
    private static final BlockPos HEALER = new BlockPos(10, 200, 11);
    private static final JsonArray INPUTS = new JsonArray();
    private static final Set<UUID> BATTLES = new HashSet<>();
    private static int phase, visit = 1, frames, cooldown, sendFrames, entryAttempts;
    private static int lastActionTurn = -1, battleActions;
    private static long began, stageBegan, lastEntry;
    private static String progress = "";
    private AdventureDefeatFlow() {}

    public static boolean tick(Minecraft mc, JsonObject raid) throws Exception {
        if (began == 0) { began = System.nanoTime(); stageBegan = began; }
        frames++; if (cooldown > 0) cooldown--;
        require(System.nanoTime() - began < 720_000_000_000L, "Bounded native defeat/reentry fixture timed out");
        require(System.nanoTime() - stageBegan < 120_000_000_000L, "Native defeat phase stalled: " + phase + "/" + visit + " screen=" + AdventureClient.screen(mc) + " state=" + raid);
        require(!flag(raid, "player_is_operator"), "The failure path must use an ordinary real player");
        observeProgress(mc, raid);
        switch (phase) {
            case 0 -> {
                if (mc.screen != null || !flag(raid, "prepared") || !originalPartySelected(raid)) return false;
                require(flag(raid, "generation_disabled") && flag(raid, "ordinary_dens_protected"), "Disposable controls changed");
                AdventureClient.lookAt(mc, Vec3.atCenterOf(DEN));
                if (frames < 10) return false;
                capture("defeat-01-native-den-two-keys.png", "Ordinary no-addon client with one fully healed level-1 Magikarp, two keys and four balls at the native Aerodactyl den. A charged native healer was placed nearby during initial setup. No party damage or outcomes are forced."); next(1);
            }
            case 1 -> {
                require(mc.screen == null, "Native den use must start in the actual world");
                mc.player.getInventory().selected = 0;
                AdventureClient.lookAt(mc, Vec3.atCenterOf(DEN));
                if (!(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(DEN) || frames < 10) return false;
                require(mc.player.getMainHandItem().getCount() == 3 - visit && integer(raid, "key_count") == 3 - visit, "Expected remaining native keys before host");
                record(mc, raid, "Right mouse use on original den", "Native Raidite entry"); nativeUse(mc); next(2);
            }
            case 2 -> {
                if (!flag(raid, "in_raid_dimension") || !flag(raid, "participant") || !RaidDenGuiManager.hasPartyOverlay()
                        || !RaidDenGuiManager.hasQueue() || !(RaidDenGuiManager.getNext() instanceof RaidAdventureOverlay) || mc.screen != null) return false;
                require(integer(raid, "key_count") == 2 - visit && integer(object(raid, "defeat"), "visit_count") == visit, "Native hosting did not consume exactly one key/new session");
                capture("defeat-02-visit-" + visit + "-choice.png", "Actual native adventure choice after normal den use for visit " + visit + ". Visit two is a fresh native session at the same den after the first genuine combat defeat, normal return and native healer use; no den reset or repair."); next(3);
            }
            case 3 -> {
                require(RaidDenGuiManager.hasQueue() && RaidDenGuiManager.getNext() instanceof RaidAdventureOverlay, "Native choice disappeared before input");
                record(mc, raid, "Native Alt and left adventure widget", "Unmodified native random choice");
                clickOverlay(mc, RaidScreenComponents.LEFT_ADVENTURE_BUTTON); next(4);
            }
            case 4 -> {
                ClientBattle battle = CobblemonClient.INSTANCE.getBattle();
                if (battle == null) {
                    if (mc.screen instanceof ClickHandler) { mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0); return false; }
                    if (mc.screen != null || !flag(raid, "boss_ready") || !flag(raid, "boss_present")) return false;
                    var entity = mc.level.getEntity(integer(raid, "boss_entity_id"));
                    if (!(entity instanceof PokemonEntity boss)) return false;
                    AdventureClient.lookAt(mc, boss.getBoundingBox().getCenter());
                    if (System.nanoTime() - lastEntry < 3_000_000_000L) return false;
                    require(entryAttempts < 4, "Four spaced native R inputs did not establish a real battle");
                    if (++sendFrames == 8) PartySendBinding.INSTANCE.setDown(true);
                    if (sendFrames >= 11) {
                        PartySendBinding.INSTANCE.setDown(false); entryAttempts++; sendFrames = 0; lastEntry = System.nanoTime();
                        record(mc, raid, "Native R press/release", "Challenge attempt " + entryAttempts + "; successful entry requires matching real client/server battle UUIDs");
                    }
                    return false;
                }
                if (mc.screen == null && battle.getMinimised()) {
                    if (frames % 40 == 10) PartySendBinding.INSTANCE.setDown(true);
                    if (frames % 40 == 13) PartySendBinding.INSTANCE.setDown(false);
                    return false;
                }
                if (!(mc.screen instanceof BattleGUI gui) || gui.getOpacity() < 0.8F || gui.getCurrentActionSelection() == null
                        || !flag(raid, "battle_present") || !battle.getBattleId().toString().equals(string(raid, "battle_id"))) return false;
                require(BATTLES.add(battle.getBattleId()), "Same battle UUID reused across native retry");
                record(mc, raid, "Matching client/server battle UUID", battle.getBattleId().toString());
                capture("defeat-03-visit-" + visit + "-active-battle.png", "Actual rendered native battle for visit " + visit + ", matching the independently observed server battle UUID. Visit two proves normal same-den reentry after cleanup.");
                if (visit == 2) AdventureClient.pass("same_den_native_reentry", "After native combat defeat, return and normal healer use, the remaining key and ordinary choice/R controls started a second distinct native battle at the same den; no reset or repair command.");
                lastActionTurn = -1; battleActions = 0; next(5);
            }
            case 5 -> {
                JsonObject defeat = object(raid, "defeat");
                JsonObject current = currentVisit(defeat);
                if (flag(current, "normal_defeat")) {
                    if (CobblemonClient.INSTANCE.getBattle() != null) return false;
                    if (mc.screen instanceof BattleGUI) { mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0); return false; }
                    if (mc.screen != null) return false;
                    JsonObject event = object(current, "defeat_event");
                    require(string(event, "result").equals("VICTORY") && flag(event, "player_is_loser") && flag(event, "whole_player_team_fainted")
                            && !flag(event, "fled") && !flag(event, "forfeited") && battleActions > 0, "Not a normal combat defeat");
                    AdventureClient.pass("native_combat_defeat_" + visit, "Normal Splash choices let the unmodified boss win. The server observed actual Cobblemon VICTORY with the player as loser and the whole party fainted; no flee, forfeit or forced stop.");
                    record(mc, raid, "Native combat defeat observed", "Opponent victory and player faint from ordinary battle actions");
                    capture("defeat-04-visit-" + visit + "-defeat.png", "Actual no-addon client immediately after normal combat defeat in visit " + visit + ". The independent native battle event records opponent victory, player loser and fainted party. No return input has occurred yet."); next(6); return false;
                }
                require(!flag(raid, "native_victory"), "Unexpected player victory instead of the requested normal defeat");
                if (cooldown > 0 || !(mc.screen instanceof BattleGUI gui) || gui.getOpacity() < 0.8F) return false;
                int turn = integer(raid, "battle_turn");
                var selection = gui.getCurrentActionSelection();
                if (selection instanceof BattleTargetSelection targets) {
                    var tile = targets.getTargetTiles().stream().filter(t -> t.getSelectable() && t.getTarget().isAllied(targets.getRequest().getActivePokemon())).findFirst().orElseThrow();
                    click(gui, tile.getX() + 46, tile.getY() + 16); cooldown = 12; return false;
                }
                if (turn == lastActionTurn) return false;
                if (selection instanceof BattleGeneralActionSelection general) {
                    BattleOptionTile fight = general.getTiles().stream().filter(t -> t.getResource().getPath().endsWith("battle_menu_fight.png")).findFirst().orElseThrow();
                    click(gui, fight.getX() + 45, fight.getY() + 13); cooldown = 8;
                } else if (selection instanceof BattleMoveSelection moves) {
                    var tile = moves.getMoveTiles().stream().filter(t -> t.getSelectable() && t.getMove().getId().equals("splash")).findFirst().orElseThrow();
                    require(++battleActions <= 12, "Native battle did not defeat the weak party within twelve normal actions");
                    record(mc, raid, "Native Fight / Splash widgets", "Normal action " + battleActions + " on turn " + turn + "; boss damage/outcome unchanged");
                    click(gui, tile.getX() + 46, tile.getY() + 12); lastActionTurn = turn; cooldown = 12;
                } else if (selection instanceof BattleSwitchPokemonSelection) {
                    // A one-member fainted team normally ends without a replacement choice.
                    require(integer(defeat, "party_pokemon_hp") == 0, "Unexpected replacement choice with a surviving party");
                }
            }
            case 6 -> {
                JsonObject defeat = object(raid, "defeat"), current = currentVisit(defeat);
                require(flag(current, "normal_defeat") && CobblemonClient.INSTANCE.getBattle() == null && !flag(raid, "battle_present"), "Return control is tested only after combat defeat");
                if (mc.screen != null || integer(defeat, "current_server_tick") - integer(object(current, "defeat_event"), "server_tick") < 40) return false;
                require(RaidDenGuiManager.hasPartyOverlay() && RaidScreenComponents.LEAVE_RAID_BUTTON.active && RaidScreenComponents.LEAVE_RAID_BUTTON.visible, "Native post-defeat return control unavailable");
                capture("defeat-05-visit-" + visit + "-return-control.png", "Actual native Leave/return control after the recorded battle defeat and forty server ticks. There is no active client or server battle; this is the post-defeat return path."); next(7);
            }
            case 7 -> {
                require(!flag(raid, "battle_present") && CobblemonClient.INSTANCE.getBattle() == null && flag(currentVisit(object(raid, "defeat")), "normal_defeat"), "Never leave an active battle in this scenario");
                record(mc, raid, "Native post-defeat Alt / Leave widget", "Normal return after opponent victory, not active-battle voluntary exit");
                clickOverlay(mc, RaidScreenComponents.LEAVE_RAID_BUTTON); next(8);
            }
            case 8 -> {
                JsonObject defeat = object(raid, "defeat");
                if (!defeat.has("visits") || defeat.getAsJsonArray("visits").size() != visit) return false;
                var evidence = defeat.getAsJsonArray("visits").get(visit - 1).getAsJsonObject();
                if (!evidence.has("clean_return") || CobblemonClient.INSTANCE.getBattle() != null || RaidDenGuiManager.hasPartyOverlay()
                        || RaidDenGuiManager.hasQueue() || !originalPartySelected(raid) || mc.screen != null) return false;
                require(flag(raid, "returned_home") && flag(raid, "party_restored") && integer(raid, "den_clears") == 0, "Original den/home/party not restored");
                AdventureClient.pass("clean_return_" + visit, "After native combat defeat, the normal return control restored the original den/party with no client battle or overlay. Server observed 100 clean ticks, no reward and no stale session, battle, participant, request, close queue or region; the party remains naturally fainted.");
                AdventureClient.lookAt(mc, Vec3.atCenterOf(DEN));
                capture("defeat-06-visit-" + visit + "-return.png", "Original no-addon client at the same den after native defeat and normal return " + visit + ". Independent server observations certify stable cleanup, unchanged den UUID and zero clears."); next(9);
            }
            case 9 -> {
                require(mc.screen == null && integer(raid, "key_count") == 2 - visit && integer(raid, "ball_count") == 4
                        && integer(raid, "pouch_count") == 0 && !flag(raid, "reward_offered"), "Unexpected reward or key/ball count after defeat/return");
                mc.setScreen(new InventoryScreen(mc.player));
                capture("defeat-07-visit-" + visit + "-no-reward.png", "Original inventory view after defeat/return " + visit + ": four unused Poke Balls, " + (2 - visit) + " remaining entry keys, no pouch or loot. Exact inventory and unchanged PC are checked independently by the server."); next(10);
            }
            case 10 -> {
                if (mc.screen != null) { AdventureClient.close(mc); return false; }
                if (visit == 1) next(11);
                else {
                    require(flag(raid, "completed") && BATTLES.size() == 2, "Both native defeats, clean returns and distinct reentry battle not independently complete");
                    AdventureClient.pass("no_duplicate_reward_or_stale_lock", "Two native combat defeats and normal returns delivered no rewards; normal native healing and same-den reentry completed without post-start fixture mutations.");
                    record(mc, raid, "Completed native defeat path", "No further game actions"); return true;
                }
            }
            case 11 -> {
                require(mc.screen == null && integer(object(raid, "defeat"), "party_pokemon_hp") == 0, "Native healer must begin with the naturally fainted party");
                mc.player.getInventory().selected = 2;
                AdventureClient.lookAt(mc, Vec3.atCenterOf(HEALER));
                if (!(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(HEALER) || frames < 10) return false;
                require(mc.player.getMainHandItem().isEmpty(), "Healer interaction must use the empty hand");
                record(mc, raid, "Native right mouse on healer", "Normal post-defeat party recovery; no healing command or fixture mutation"); nativeUse(mc); next(12);
            }
            case 12 -> {
                JsonObject healing = object(object(raid, "defeat"), "healing");
                if (!flag(healing, "activated_by_ordinary_player")) return false;
                capture("defeat-08-native-healer-use.png", "Actual native healer after the ordinary no-addon client's right-click. Server independently records this player as the machine user and its normal healing ticks; charge was supplied only before the test began."); next(13);
            }
            case 13 -> {
                JsonObject defeat = object(raid, "defeat"), healing = object(defeat, "healing");
                if (!flag(healing, "native_healing_completed") || flag(healing, "in_use") || !originalPartySelected(raid)) return false;
                var storage = CobblemonClient.INSTANCE.getStorage(); var pokemon = storage.getParty().get(storage.getSelectedSlot());
                if (pokemon.getCurrentHealth() != integer(defeat, "party_pokemon_max_hp")) return false;
                AdventureClient.pass("native_healer_recovery", "The ordinary client used the native healer block; its user/ticks and restored full party health were independently observed before same-den retry. No post-start healing command or state setter.");
                capture("defeat-09-native-healer-recovered.png", "Actual no-addon party HUD after normal native healer completion, before reusing the remaining entry key on the original den."); next(14);
            }
            case 14 -> { visit = 2; entryAttempts = 0; sendFrames = 0; lastEntry = 0; next(1); }
            default -> throw new IllegalStateException("Unknown native defeat phase");
        }
        return false;
    }

    private static JsonObject currentVisit(JsonObject defeat) {
        if (!defeat.has("visits") || defeat.getAsJsonArray("visits").size() < visit) return new JsonObject();
        return defeat.getAsJsonArray("visits").get(visit - 1).getAsJsonObject();
    }
    private static boolean originalPartySelected(JsonObject raid) {
        var storage = CobblemonClient.INSTANCE.getStorage(); int slot = storage.getSelectedSlot();
        return slot >= 0 && storage.getParty().get(slot) != null && storage.getParty().get(slot).getUuid().toString().equals(string(raid, "fixture_pokemon"));
    }
    private static void observeProgress(Minecraft mc, JsonObject raid) throws Exception {
        String value = phase + ":" + visit + ":" + integer(raid, "battle_turn") + ":" + string(raid, "battle_id") + ":" + flag(raid, "returned_home") + ":" + flag(raid, "completed");
        if (value.equals(progress)) return; progress = value;
        JsonObject report = AdventureEvidence.provenance("Actual native normal-defeat progress; no pass inferred from an input alone");
        report.addProperty("phase", phase); report.addProperty("visit", visit); report.addProperty("screen_class", AdventureClient.screen(mc));
        report.addProperty("battle_inputs", INPUTS.size()); report.add("observed_raid", raid.deepCopy());
        AdventureEvidence.write("client-flow-progress.json", report); System.out.println("RAIDKEEPER_DEFEAT_PROGRESS " + value);
    }
    private static void record(Minecraft mc, JsonObject raid, String input, String scope) throws Exception {
        JsonObject event = new JsonObject(); event.addProperty("visit", visit); event.addProperty("phase", phase);
        event.addProperty("input", input); event.addProperty("scope", scope); event.addProperty("screen_class", AdventureClient.screen(mc));
        event.add("observed_raid", raid.deepCopy()); INPUTS.add(event);
        JsonObject report = AdventureEvidence.provenance("Native no-addon client user-entry observations; no packets, outcomes, teleports or repairs are injected");
        report.add("inputs", INPUTS.deepCopy()); AdventureEvidence.write("client-defeat-inputs.json", report);
    }
    private static void nativeUse(Minecraft mc) { require(mc.options.keyUse.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT), "Unexpected native use binding"); KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT)); }
    private static void clickOverlay(Minecraft mc, AbstractWidget button) {
        require(mc.screen == null && button != null && button.active && button.visible, "Native overlay control unavailable");
        RaidDenKeybinds.MOUSE_KEYDOWN.setDown(true);
        try { RaidDenKeybinds.handleKeyInput(); require(mc.screen instanceof ClickHandler, "Native Alt did not open ClickHandler"); click(mc.screen, button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0); }
        finally { RaidDenKeybinds.MOUSE_KEYDOWN.setDown(false); }
    }
    private static void click(Screen screen, double x, double y) { require(x >= 0 && y >= 0 && x < screen.width && y < screen.height, "Native control outside viewport"); require(screen.mouseClicked(x, y, 0), "Native GUI rejected click"); screen.mouseReleased(x, y, 0); }
    private static void next(int value) { phase = value; frames = 0; stageBegan = System.nanoTime(); }
    private static void capture(String name, String scope) { AdventureClient.capture(name, scope); }
    private static JsonObject object(JsonObject o, String k) { return AdventureClient.object(o, k); }
    private static boolean flag(JsonObject o, String k) { return AdventureClient.flag(o, k); }
    private static int integer(JsonObject o, String k) { return AdventureClient.integer(o, k); }
    private static String string(JsonObject o, String k) { return AdventureClient.string(o, k); }
    private static void require(boolean c, String m) { AdventureEvidence.require(c, m); }
}
