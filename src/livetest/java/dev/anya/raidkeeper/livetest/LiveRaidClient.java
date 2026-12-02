package dev.anya.raidkeeper.livetest;

import com.cobblemon.mod.common.client.CobblemonClient;
import com.cobblemon.mod.common.client.battle.ClientBattle;
import com.cobblemon.mod.common.client.gui.battle.BattleGUI;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleGeneralActionSelection;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleSwitchPokemonSelection;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleTargetSelection;
import com.cobblemon.mod.common.client.gui.battle.widgets.BattleOptionTile;
import com.cobblemon.mod.common.client.gui.startselection.StarterSelectionScreen;
import com.cobblemon.mod.common.client.keybind.keybinds.PartySendBinding;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.item.PokeBallItem;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.client.gui.RaidDenGuiManager;
import com.necro.raid.dens.common.client.gui.RaidScreenComponents;
import com.necro.raid.dens.common.client.gui.screens.ClickHandler;
import com.necro.raid.dens.common.client.gui.screens.RaidRewardOverlay;
import com.necro.raid.dens.common.client.keybind.RaidDenKeybinds;
import com.necro.raid.dens.common.items.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * A driver of the actual rendered, logged-in client. Native key handling,
 * Screen.mouseClicked and MultiPlayerGameMode carry every tested action over
 * the real connection. It never constructs battle/reward server packets,
 * calls a server handler, supplies a fake player, or changes battle state.
 */
public final class LiveRaidClient {
    private static int phase;
    private static int ticks;
    private static int actionCooldown;
    private static int moveChoices;
    private static boolean moveScreenCaptured;
    private static boolean nativeBattleReported;
    private static boolean preparedViewAimed;

    private LiveRaidClient() {}

    /** Returns true only after all native outcomes and server cleanup have been observed. */
    public static boolean tick(Minecraft minecraft, JsonObject observation) {
        LiveClientHarness.require(minecraft.player != null && minecraft.level != null
                        && minecraft.getConnection() != null && minecraft.gameMode != null,
                "The live raid driver requires a logged-in rendered client");
        JsonObject raid = observation == null ? new JsonObject() : observation;
        if (raid.has("error") && !raid.get("error").getAsString().isBlank()) {
            throw new IllegalStateException("Native raid fixture preparation failed: " + raid.get("error").getAsString());
        }
        ticks++;
        if (actionCooldown > 0) actionCooldown--;
        int limit = phase == 6 ? 3600 : 1800;
        LiveClientHarness.require(ticks <= limit,
                "Connected raid phase " + phase + " timed out; observed server state: " + raid);

        switch (phase) {
            case 0 -> {
                LiveClientHarness.fixture("raid_prepare");
                next(1);
            }
            case 1 -> {
                if (!flag(raid, "prepared")) return false;
                if (minecraft.screen instanceof StarterSelectionScreen) {
                    minecraft.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
                    return false;
                }
                if (minecraft.screen != null) return false;
                BlockPos den = blockPosition(raid.getAsJsonObject("den"));
                if (!minecraft.level.getBlockState(den).is(ModBlocks.RAID_CRYSTAL_BLOCK.value())) return false;
                var party = CobblemonClient.INSTANCE.getStorage();
                if (party.getSelectedSlot() < 0 || party.getParty().get(party.getSelectedSlot()) == null) return false;
                if (!party.getParty().get(party.getSelectedSlot()).getUuid().toString().equals(string(raid, "fixture_pokemon"))) return false;
                LiveClientHarness.require(!flag(raid, "player_is_operator"), "The connected raid host unexpectedly became an operator");
                LiveClientHarness.require(flag(raid, "generation_disabled") && flag(raid, "ordinary_dens_protected"),
                        "The live raid must run with natural generation off and ordinary dens protected");
                if (!preparedViewAimed) {
                    lookAt(minecraft, Vec3.atCenterOf(den));
                    preparedViewAimed = true;
                    ticks = 0;
                    return false;
                }
                if (ticks < 10) return false;
                LiveClientHarness.capture("raid-01-native-den-before-host.png",
                        "Real connected non-operator client looking at the explicitly prepared ordinary native den. "
                                + "The server reports generation disabled and dens protected; setup supplies the known Magikarp and Pikachu, not a generated den sample.");
                next(2);
            }
            case 2 -> {
                if (ticks < 5) return false;
                BlockPos den = blockPosition(raid.getAsJsonObject("den"));
                lookAt(minecraft, Vec3.atCenterOf(den));
                LiveClientHarness.require(minecraft.player.getMainHandItem().isEmpty(), "Native hosting expects the fixture's empty hand");
                HitResult target = minecraft.player.pick(5.0, 1.0F, false);
                LiveClientHarness.require(target instanceof BlockHitResult hit && hit.getBlockPos().equals(den),
                        "The client's actual eye ray did not hit the native fixture den: " + target);
                InteractionResult result = minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND, (BlockHitResult) target);
                LiveClientHarness.require(result.consumesAction(), "The normal connected client crystal interaction was rejected locally");
                minecraft.player.swing(InteractionHand.MAIN_HAND);
                next(3);
            }
            case 3 -> {
                if (!flag(raid, "native_host_observed") || !flag(raid, "in_raid_dimension")
                        || !flag(raid, "boss_native_state_ready") || !flag(raid, "boss_present")) return false;
                if (!minecraft.level.dimension().location().toString().equals(string(raid, "dimension"))) return false;
                PokemonEntity boss = boss(minecraft, raid);
                if (boss == null || !RaidDenGuiManager.hasPartyOverlay()) return false;
                lookAt(minecraft, boss.getBoundingBox().getCenter());
                LiveClientHarness.pass("connected_native_raid_host",
                        "A real non-operator client's MultiPlayerGameMode crystal use crossed the native connection, "
                                + "allocated the native session and boss, and teleported this same player into the native raid dimension. "
                                + "The client received its actual raid HUD while natural generation remained disabled and ordinary dens protected.");
                LiveClientHarness.capture("raid-02-native-host-and-teleport.png",
                        "The genuinely connected client after native crystal hosting and teleport, showing the actual arena, native boss and raid HUD.");
                next(4);
            }
            case 4 -> {
                PokemonEntity boss = boss(minecraft, raid);
                if (boss == null) return false;
                LiveClientHarness.require(minecraft.screen == null, "An unexpected screen blocks the ordinary boss challenge");
                lookAt(minecraft, boss.getBoundingBox().getCenter());
                if (ticks == 8) PartySendBinding.INSTANCE.setDown(true);
                if (ticks >= 11) {
                    // Cobblemon's normal CLIENT_TICK_POST key handler processes the
                    // release, traces the visible entity, and Raid Dens sends its
                    // actual RaidChallengePacket through the negotiated connection.
                    PartySendBinding.INSTANCE.setDown(false);
                    next(5);
                }
            }
            case 5 -> {
                ClientBattle battle = CobblemonClient.INSTANCE.getBattle();
                if (battle == null) return false;
                if (minecraft.screen == null && battle.getMinimised()) {
                    if (ticks % 40 == 10) PartySendBinding.INSTANCE.setDown(true);
                    if (ticks % 40 == 13) PartySendBinding.INSTANCE.setDown(false);
                    return false;
                }
                if (!(minecraft.screen instanceof BattleGUI gui) || gui.getCurrentActionSelection() == null
                        || gui.getOpacity() < 0.8F || !flag(raid, "battle_started_observed")
                        || !flag(raid, "battle_send_out_observed")) return false;
                LiveClientHarness.require(battle.getBattleId().toString().equals(string(raid, "battle_id")),
                        "The rendered client and native server are not observing the same battle UUID");
                LiveClientHarness.pass("connected_native_battle_transport",
                        "Native send-Pokemon key press/release aimed at the actual boss delivered the challenge over the real connection. "
                                + "The rendered BattleGUI and server BattleRegistry agree on the same started battle UUID and real Pokemon send-out.");
                nativeBattleReported = true;
                LiveClientHarness.capture("raid-03-native-battle-actions.png",
                        "Actual Cobblemon BattleGUI received through the connected native raid battle, before an ordinary player move choice.");
                next(6);
            }
            case 6 -> {
                if (flag(raid, "native_victory") && flag(raid, "reward_pending")
                        && CobblemonClient.INSTANCE.getBattle() == null && rewardVisible()
                        && minecraft.screen == null) {
                    LiveClientHarness.require(nativeBattleReported && moveChoices > 0 && flag(raid, "native_damage_observed"),
                            "A native victory must follow at least one actual GUI-selected damaging move");
                    LiveClientHarness.pass("connected_native_battle_action",
                            "The rendered native Fight and Thunderbolt widgets were mouse-clicked; native action packets produced observed "
                                    + "raid HP loss. No server response, damage or battle outcome was assigned by the fixture. Move selections: " + moveChoices + ".");
                    LiveClientHarness.pass("connected_native_raid_victory",
                            "The same native session reached SUCCESS and recorded this player as having cleared the raid after normal battle actions. "
                                    + "The actual reward packet reached the rendered client and its reward overlay; this uses the supplied strong fixture party, not pack-balance sampling.");
                    LiveClientHarness.capture("raid-05-native-victory-reward-prompt.png",
                            "Actual reward overlay delivered to the connected client after the native raid victory; no synthetic reward or completed-state injection.");
                    next(7);
                    return false;
                }
                if (!(minecraft.screen instanceof BattleGUI gui) || actionCooldown > 0 || gui.getOpacity() < 0.8F) return false;
                var selection = gui.getCurrentActionSelection();
                if (selection instanceof BattleGeneralActionSelection general) {
                    BattleOptionTile fight = general.getTiles().stream()
                            .filter(tile -> tile.getResource().getPath().endsWith("battle_menu_fight.png"))
                            .findFirst().orElseThrow(() -> new IllegalStateException("Native Fight widget missing"));
                    click(gui, fight.getX() + 45, fight.getY() + 13);
                    actionCooldown = 8;
                } else if (selection instanceof BattleMoveSelection moves) {
                    if (!moveScreenCaptured) {
                        moveScreenCaptured = true;
                        LiveClientHarness.capture("raid-04-native-thunderbolt-selection.png",
                                "Actual native move-selection screen for the real connected battle. The fixture clicks the displayed Thunderbolt control after this capture.");
                        return false;
                    }
                    var move = moves.getMoveTiles().stream()
                            .filter(tile -> tile.getMove().getId().equals("thunderbolt") && tile.getSelectable())
                            .findFirst().orElseThrow(() -> new IllegalStateException("The native UI offers no selectable Thunderbolt"));
                    click(gui, move.getX() + 46, move.getY() + 12);
                    moveChoices++;
                    LiveClientHarness.require(moveChoices <= 25, "Bounded ordinary-move victory attempt exhausted its action budget");
                    actionCooldown = 12;
                } else if (selection instanceof BattleTargetSelection targets) {
                    var target = targets.getTargetTiles().stream()
                            .filter(tile -> tile.getSelectable() && !tile.getTarget().isAllied(targets.getRequest().getActivePokemon()))
                            .findFirst().orElseThrow(() -> new IllegalStateException("Native move target selection has no eligible opponent"));
                    click(gui, target.getX() + 46, target.getY() + 16);
                    actionCooldown = 12;
                } else if (selection instanceof BattleSwitchPokemonSelection) {
                    throw new IllegalStateException("The ordinary fixture Pokemon fainted; the driver will not heal or replace it during battle");
                }
            }
            case 7 -> {
                if (ticks == 1) minecraft.player.getInventory().selected = integer(raid, "ball_slot", 1);
                if (ticks < 8) return false; // Native gameMode tick synchronizes the normal hotbar selection.
                LiveClientHarness.require(minecraft.player.getMainHandItem().getItem() instanceof PokeBallItem,
                        "The native catch button must see the actual Poke Ball in the client's selected hotbar slot");
                LiveClientHarness.require(rewardVisible(), "The actual native reward overlay disappeared before the catch choice");
                clickOverlay(minecraft, RaidScreenComponents.ACCEPT_REWARD_BUTTON);
                next(8);
            }
            case 8 -> {
                if (!flag(raid, "native_magikarp_caught") || flag(raid, "reward_pending")
                        || integer(raid, "pouch_count", 0) < 1) return false;
                LiveClientHarness.require(integer(raid, "ball_count", -1) == integer(raid, "initial_ball_count", 4) - 1,
                        "Native catching did not consume exactly one supplied Poke Ball");
                LiveClientHarness.pass("connected_native_catch_reward",
                        "The actual native reward Catch widget sent the response over the connection. Native server code added a new Magikarp "
                                + "to the player's PC, consumed one ordinary Poke Ball, issued the native raid pouch, and removed the pending reward.");
                minecraft.setScreen(new InventoryScreen(minecraft.player));
                LiveClientHarness.capture("raid-06-native-issued-reward-inventory.png",
                        "The normal connected player's inventory screen after the native catch response, showing its genuinely issued raid pouch. "
                                + "The caught Magikarp is independently observed in the native server PC store; this inventory image does not depict the PC.");
                next(9);
            }
            case 9 -> {
                if (minecraft.screen != null) {
                    minecraft.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
                    return false;
                }
                if (ticks < 8) return false;
                LiveClientHarness.require(RaidDenGuiManager.hasPartyOverlay(), "Native Leave raid HUD missing after the victory");
                clickOverlay(minecraft, RaidScreenComponents.LEAVE_RAID_BUTTON);
                next(10);
            }
            case 10 -> {
                if (!flag(raid, "returned_to_native_home") || !minecraft.level.dimension().equals(Level.OVERWORLD)
                        || flag(raid, "participant") || !flag(raid, "party_restored")) return false;
                LiveClientHarness.pass("connected_native_raid_return",
                        "The actual native Leave raid HUD widget sent LeaveRaidPacket over the connection. The same logged-in player returned "
                                + "to the recorded Overworld home position and recovered the original native party store without fixture teleport or raid cleanup calls.");
                lookAt(minecraft, Vec3.atCenterOf(blockPosition(raid.getAsJsonObject("den"))));
                LiveClientHarness.capture("raid-07-native-return-to-den.png",
                        "The same connected player after native Leave/return teleport, back at the preserved original den in the Overworld.");
                next(11);
            }
            case 11 -> {
                int slot = integer(raid, "pouch_hotbar_slot", -1);
                LiveClientHarness.require(slot >= 0 && slot < 9, "The naturally issued fixture pouch is not in a hotbar slot");
                if (ticks == 1) minecraft.player.getInventory().selected = slot;
                if (ticks < 8) return false;
                LiveClientHarness.require(minecraft.player.getMainHandItem().is(ModItems.RAID_POUCH.value()),
                        "The connected client's real selected stack is not the naturally awarded raid pouch");
                InteractionResult result = minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
                LiveClientHarness.require(result.consumesAction(), "The normal client raid-pouch use was rejected locally");
                minecraft.player.swing(InteractionHand.MAIN_HAND);
                next(12);
            }
            case 12 -> {
                if (integer(raid, "native_pouch_uses", 0) < 1 || !flag(raid, "reward_inventory_increased")) return false;
                LiveClientHarness.pass("connected_native_pouch_loot",
                        "Normal MultiPlayerGameMode item use delivered the native raid-pouch request over the connection. The native item-use statistic "
                                + "incremented and reward item counts increased through the upstream loot path; no fixture loot table or reward grant was used.");
                minecraft.setScreen(new InventoryScreen(minecraft.player));
                LiveClientHarness.capture("raid-08-native-pouch-loot-inventory.png",
                        "The real connected inventory after using the naturally earned raid pouch; server evidence records native pouch-use and reward item-count changes.");
                next(13);
            }
            case 13 -> {
                if (minecraft.screen != null) {
                    minecraft.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
                    return false;
                }
                if (!flag(raid, "completed")) return false;
                LiveClientHarness.pass("connected_native_raid_cleanup",
                        "Read-only native observations confirm the original den remains with an incremented clear count, the native region/session/battle "
                                + "and participant registration are gone, reward queue is empty, the original party is restored, and the player is home. "
                                + "The fixture made no forced finish, return, removal or cleanup call.");
                next(14);
                return true;
            }
            case 14 -> { return true; }
            default -> throw new IllegalStateException("Unknown live raid phase " + phase);
        }
        return false;
    }

    private static PokemonEntity boss(Minecraft minecraft, JsonObject raid) {
        if (!raid.has("boss_entity_id")) return null;
        var entity = minecraft.level.getEntity(raid.get("boss_entity_id").getAsInt());
        return entity instanceof PokemonEntity pokemon ? pokemon : null;
    }

    private static boolean rewardVisible() {
        return RaidDenGuiManager.hasQueue() && RaidDenGuiManager.getNext() instanceof RaidRewardOverlay;
    }

    private static void clickOverlay(Minecraft minecraft, AbstractWidget button) {
        LiveClientHarness.require(minecraft.screen == null, "A different screen blocks the native raid overlay click");
        LiveClientHarness.require(button != null && button.active && button.visible,
                "The native raid overlay button is unavailable");
        // Native Alt handling creates the genuine ClickHandler and registers the
        // already-rendered native buttons. The click occurs before its next tick;
        // no physical-GLFW key-state override or special input patch is installed.
        RaidDenKeybinds.MOUSE_KEYDOWN.setDown(true);
        try {
            RaidDenKeybinds.handleKeyInput();
            LiveClientHarness.require(minecraft.screen instanceof ClickHandler,
                    "The native raid overlay key handler did not open its actual input screen");
            click(minecraft.screen, button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0);
        } finally {
            RaidDenKeybinds.MOUSE_KEYDOWN.setDown(false);
        }
    }

    private static void click(Screen screen, double x, double y) {
        LiveClientHarness.require(x >= 0 && y >= 0 && x < screen.width && y < screen.height,
                "Native UI target lies outside the actual rendered screen: " + x + "," + y);
        LiveClientHarness.require(screen.mouseClicked(x, y, 0), "The native screen did not accept its displayed control at " + x + "," + y);
        screen.mouseReleased(x, y, 0);
    }

    private static void lookAt(Minecraft minecraft, Vec3 target) {
        Vec3 delta = target.subtract(minecraft.player.getEyePosition());
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        minecraft.player.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0));
        minecraft.player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, horizontal)));
        minecraft.player.setYHeadRot(minecraft.player.getYRot());
    }

    private static BlockPos blockPosition(JsonObject position) {
        return BlockPos.containing(position.get("x").getAsDouble(), position.get("y").getAsDouble(), position.get("z").getAsDouble());
    }

    private static boolean flag(JsonObject object, String key) {
        return object.has(key) && object.get(key).getAsBoolean();
    }

    private static String string(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsString() : "";
    }

    private static int integer(JsonObject object, String key, int fallback) {
        return object.has(key) ? object.get(key).getAsInt() : fallback;
    }

    private static void next(int nextPhase) {
        phase = nextPhase;
        ticks = 0;
    }
}
