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

/** Actual no-addon client inputs for one uncovered failure path. No native state
 * setters, fabricated packets, forced outcomes or post-start fixture commands.
 */
public final class AdventureExitFlow {
    private static final BlockPos DEN = new BlockPos(8, 200, 8);
    private static final JsonArray INPUTS = new JsonArray();
    private static final Set<UUID> BATTLES = new HashSet<>();
    private static int phase, visit = 1, frames, cooldown, sendFrames, entryAttempts;
    private static boolean moveSubmitted;
    private static long began, stageBegan, lastEntry;
    private static String progress = "";
    private AdventureExitFlow() {}

    public static boolean tick(Minecraft mc, JsonObject raid) throws Exception {
        if (began == 0) { began = System.nanoTime(); stageBegan = began; }
        frames++; if (cooldown > 0) cooldown--;
        require(System.nanoTime() - began < 540_000_000_000L, "Bounded native exit/reentry fixture timed out");
        require(System.nanoTime() - stageBegan < 120_000_000_000L, "Native exit phase stalled: " + phase + "/" + visit + " screen=" + AdventureClient.screen(mc) + " state=" + raid);
        require(!flag(raid, "player_is_operator"), "The failure path must use an ordinary real player");
        observeProgress(mc, raid);
        switch (phase) {
            case 0 -> {
                if (mc.screen != null || !flag(raid, "prepared") || !originalPartySelected(raid)) return false;
                require(flag(raid, "generation_disabled") && flag(raid, "ordinary_dens_protected"), "Disposable controls changed");
                AdventureClient.lookAt(mc, Vec3.atCenterOf(DEN));
                if (frames < 10) return false;
                capture("exit-01-native-den-two-keys.png", "Ordinary connected no-addon client at the original native Aerodactyl den. Two keys and four balls were supplied before deop; no setup mutations occur after hosting."); next(1);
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
                require(integer(raid, "key_count") == 2 - visit && integer(object(raid, "exit"), "visit_count") == visit, "Native hosting did not consume exactly one key/new session");
                capture("exit-02-visit-" + visit + "-choice.png", "Actual native adventure choice after normal den use for visit " + visit + ". Visit two is a fresh native session at the same den after the first active-battle Leave; no reset or repair."); next(3);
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
                capture("exit-03-visit-" + visit + "-active-battle.png", "Actual rendered native battle for visit " + visit + ", matching the independently observed server battle UUID. Visit two proves normal same-den reentry after cleanup.");
                if (visit == 2) AdventureClient.pass("same_den_native_reentry", "Without reset, give, teleport or operator permission, the remaining key and normal choice/R controls started a second distinct native battle at the same den.");
                next(visit == 1 ? 5 : 6);
            }
            case 5 -> {
                require(flag(raid, "battle_present") && !flag(raid, "native_victory"), "Battle ended before voluntary exit input");
                if (moveSubmitted && integer(raid, "battle_turn") >= 2 && mc.screen instanceof BattleGUI gui && gui.getCurrentActionSelection() != null) {
                    AdventureClient.pass("real_turn_before_exit", "One real Calm Mind action resolved through the native battle widgets; the battle remains active at turn two before voluntary Leave.");
                    capture("exit-04-resolved-turn.png", "Actual battle UI after the first real Calm Mind turn, while the native battle is still active. No victory, catch or reward is requested."); next(6); return false;
                }
                if (cooldown > 0 || !(mc.screen instanceof BattleGUI gui) || gui.getOpacity() < 0.8F) return false;
                var selection = gui.getCurrentActionSelection();
                if (selection instanceof BattleGeneralActionSelection general && !moveSubmitted) {
                    BattleOptionTile fight = general.getTiles().stream().filter(t -> t.getResource().getPath().endsWith("battle_menu_fight.png")).findFirst().orElseThrow();
                    click(gui, fight.getX() + 45, fight.getY() + 13); cooldown = 8;
                } else if (selection instanceof BattleMoveSelection moves && !moveSubmitted) {
                    var tile = moves.getMoveTiles().stream().filter(t -> t.getSelectable() && t.getMove().getId().equals("calmmind")).findFirst().orElseThrow();
                    record(mc, raid, "Native Fight / Calm Mind widgets", "One normal battle turn");
                    click(gui, tile.getX() + 46, tile.getY() + 12); moveSubmitted = true; cooldown = 12;
                } else if (selection instanceof BattleTargetSelection targets) {
                    var tile = targets.getTargetTiles().stream().filter(t -> t.getSelectable() && t.getTarget().isAllied(targets.getRequest().getActivePokemon())).findFirst().orElseThrow();
                    click(gui, tile.getX() + 46, tile.getY() + 16); cooldown = 12;
                } else if (selection instanceof BattleSwitchPokemonSelection) throw new IllegalStateException("Unexpected defeat before the chosen voluntary-exit path");
            }
            case 6 -> {
                require(CobblemonClient.INSTANCE.getBattle() != null && flag(raid, "battle_present"), "Leave must occur during a live battle");
                if (mc.screen instanceof BattleGUI) { mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0); return false; }
                if (mc.screen != null || !CobblemonClient.INSTANCE.getBattle().getMinimised() || frames < 8) return false;
                require(RaidDenGuiManager.hasPartyOverlay() && RaidScreenComponents.LEAVE_RAID_BUTTON.active && RaidScreenComponents.LEAVE_RAID_BUTTON.visible, "Actual native Leave control unavailable");
                capture("exit-05-visit-" + visit + "-leave-control.png", "Native Leave control in the actual raid HUD while the battle is active but minimized through Escape. The next input uses native Alt and this displayed widget."); next(7);
            }
            case 7 -> {
                require(flag(raid, "battle_present") && CobblemonClient.INSTANCE.getBattle() != null, "Battle disappeared before actual Leave input");
                record(mc, raid, "Native Alt / Leave widget", "Voluntary exit during active battle");
                clickOverlay(mc, RaidScreenComponents.LEAVE_RAID_BUTTON); next(8);
            }
            case 8 -> {
                JsonObject exit = object(raid, "exit");
                if (!exit.has("visits") || exit.getAsJsonArray("visits").size() != visit) return false;
                var evidence = exit.getAsJsonArray("visits").get(visit - 1).getAsJsonObject();
                if (!evidence.has("clean_return") || CobblemonClient.INSTANCE.getBattle() != null || RaidDenGuiManager.hasPartyOverlay()
                        || RaidDenGuiManager.hasQueue() || !originalPartySelected(raid) || mc.screen != null) return false;
                require(flag(raid, "returned_home") && flag(raid, "party_restored") && integer(raid, "den_clears") == 0, "Original den/home/party not restored");
                AdventureClient.pass("clean_return_" + visit, "Actual Leave returned the ordinary client to the original den with restored party and no client battle/overlay/choice. Server independently observed 100 clean ticks, no reward, and no stale native session, battle, participant, request, close queue or region.");
                AdventureClient.lookAt(mc, Vec3.atCenterOf(DEN));
                capture("exit-06-visit-" + visit + "-return.png", "Original no-addon client at the same den after active-battle Leave " + visit + ". Independent server observations certify stable cleanup, unchanged den UUID and zero clears."); next(9);
            }
            case 9 -> {
                require(mc.screen == null && integer(raid, "key_count") == 2 - visit && integer(raid, "ball_count") == 4
                        && integer(raid, "pouch_count") == 0 && !flag(raid, "reward_offered"), "Unexpected reward or key/ball count after exit");
                mc.setScreen(new InventoryScreen(mc.player));
                capture("exit-07-visit-" + visit + "-no-reward.png", "Original inventory view after Leave " + visit + ": four unused Poke Balls, " + (2 - visit) + " remaining entry keys, no pouch or loot. Exact inventory and unchanged PC are checked independently by the server."); next(10);
            }
            case 10 -> {
                if (mc.screen != null) { AdventureClient.close(mc); return false; }
                if (visit == 1) { visit = 2; entryAttempts = 0; sendFrames = 0; lastEntry = 0; next(1); }
                else {
                    require(flag(raid, "completed") && BATTLES.size() == 2, "Both native clean exits and distinct reentry battle not independently complete");
                    AdventureClient.pass("no_duplicate_reward_or_stale_lock", "Two native active-battle exits delivered no rewards; normal same-den reentry and second stable cleanup completed without any post-start fixture mutation.");
                    record(mc, raid, "Completed native failure path", "No further game actions"); return true;
                }
            }
            default -> throw new IllegalStateException("Unknown native exit phase");
        }
        return false;
    }

    private static boolean originalPartySelected(JsonObject raid) {
        var storage = CobblemonClient.INSTANCE.getStorage(); int slot = storage.getSelectedSlot();
        return slot >= 0 && storage.getParty().get(slot) != null && storage.getParty().get(slot).getUuid().toString().equals(string(raid, "fixture_pokemon"));
    }
    private static void observeProgress(Minecraft mc, JsonObject raid) throws Exception {
        String value = phase + ":" + visit + ":" + integer(raid, "battle_turn") + ":" + string(raid, "battle_id") + ":" + flag(raid, "returned_home") + ":" + flag(raid, "completed");
        if (value.equals(progress)) return; progress = value;
        JsonObject report = AdventureEvidence.provenance("Actual native voluntary-exit progress; no pass inferred from an input alone");
        report.addProperty("phase", phase); report.addProperty("visit", visit); report.addProperty("screen_class", AdventureClient.screen(mc));
        report.addProperty("battle_inputs", INPUTS.size()); report.add("observed_raid", raid.deepCopy());
        AdventureEvidence.write("client-flow-progress.json", report); System.out.println("RAIDKEEPER_EXIT_PROGRESS " + value);
    }
    private static void record(Minecraft mc, JsonObject raid, String input, String scope) throws Exception {
        JsonObject event = new JsonObject(); event.addProperty("visit", visit); event.addProperty("phase", phase);
        event.addProperty("input", input); event.addProperty("scope", scope); event.addProperty("screen_class", AdventureClient.screen(mc));
        event.add("observed_raid", raid.deepCopy()); INPUTS.add(event);
        JsonObject report = AdventureEvidence.provenance("Native no-addon client user-entry observations; no packets, outcomes, teleports or repairs are injected");
        report.add("inputs", INPUTS.deepCopy()); AdventureEvidence.write("client-exit-inputs.json", report);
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
