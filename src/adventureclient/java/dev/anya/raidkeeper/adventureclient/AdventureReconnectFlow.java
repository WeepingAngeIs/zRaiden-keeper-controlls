package dev.anya.raidkeeper.adventureclient;

import com.cobblemon.mod.common.client.CobblemonClient;
import com.cobblemon.mod.common.client.gui.battle.BattleGUI;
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
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** One native active-room Disconnect and same-profile ConnectScreen. No battle,
 * room, party, reward, connection or home state is injected or repaired. */
public final class AdventureReconnectFlow {
    private static final BlockPos DEN = new BlockPos(8,200,8);
    private static final JsonArray INPUTS = new JsonArray();
    private static int phase, frames, sendFrames, entryAttempts;
    private static long began, stageBegan, lastEntry;
    private static String battleId, profileId, progress = "";
    private AdventureReconnectFlow() {}
    public static boolean disconnectWindow() { return phase >= 7 && phase <= 9; }

    public static boolean tick(Minecraft mc, JsonObject raid) throws Exception {
        if (began == 0) { began = System.nanoTime(); stageBegan = began; }
        frames++;
        require(System.nanoTime()-began < 420_000_000_000L, "Bounded reconnect fixture timed out");
        require(System.nanoTime()-stageBegan < 120_000_000_000L, "Reconnect phase stalled: "+phase+" screen="+AdventureClient.screen(mc)+" state="+raid);
        require(!flag(raid,"player_is_operator"), "Reconnect must use an ordinary real player");
        JsonObject reconnect = object(raid,"reconnect");
        observeProgress(mc,raid);
        switch (phase) {
            case 0 -> {
                if (mc.screen != null || !flag(raid,"prepared") || !originalPartySelected(raid)) return false;
                require(flag(raid,"generation_disabled") && flag(raid,"ordinary_dens_protected"), "Disposable controls changed");
                profileId = mc.player.getUUID().toString(); next(1);
            }
            case 1 -> {
                require(mc.screen == null, "Den use must start in the actual world");
                mc.player.getInventory().selected = 0; AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                if (!(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(DEN) || frames < 10) return false;
                require(mc.player.getMainHandItem().getCount() == 1 && integer(raid,"key_count") == 1, "Expected one initial entry key");
                record(mc,raid,"Right mouse use on original den","One native Raidite entry");
                require(mc.options.keyUse.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT),"Unexpected native use binding");
                KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT)); next(2);
            }
            case 2 -> {
                if (!flag(raid,"in_raid_dimension") || !flag(raid,"participant") || !RaidDenGuiManager.hasPartyOverlay()
                        || !RaidDenGuiManager.hasQueue() || !(RaidDenGuiManager.getNext() instanceof RaidAdventureOverlay) || mc.screen != null) return false;
                require(integer(raid,"key_count") == 0,"Hosting did not consume exactly one key"); next(3);
            }
            case 3 -> {
                record(mc,raid,"Native Alt and left adventure widget","Unmodified random first room");
                AbstractWidget button = RaidScreenComponents.LEFT_ADVENTURE_BUTTON;
                require(mc.screen == null && button.active && button.visible,"Native choice widget unavailable");
                RaidDenKeybinds.MOUSE_KEYDOWN.setDown(true);
                try { RaidDenKeybinds.handleKeyInput(); require(mc.screen instanceof ClickHandler,"Native Alt did not open ClickHandler"); click(mc.screen,button); }
                finally { RaidDenKeybinds.MOUSE_KEYDOWN.setDown(false); }
                next(4);
            }
            case 4 -> {
                var battle = CobblemonClient.INSTANCE.getBattle();
                if (battle == null) {
                    if (mc.screen instanceof ClickHandler) { mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0); return false; }
                    if (mc.screen != null || !flag(raid,"boss_ready") || !flag(raid,"boss_present")) return false;
                    var entity = mc.level.getEntity(integer(raid,"boss_entity_id")); if (!(entity instanceof PokemonEntity boss)) return false;
                    AdventureClient.lookAt(mc,boss.getBoundingBox().getCenter());
                    if (System.nanoTime()-lastEntry < 3_000_000_000L) return false;
                    require(entryAttempts < 4,"Four spaced native R inputs did not establish a real battle");
                    if (++sendFrames == 8) PartySendBinding.INSTANCE.setDown(true);
                    if (sendFrames >= 11) { PartySendBinding.INSTANCE.setDown(false); entryAttempts++; sendFrames=0; lastEntry=System.nanoTime(); record(mc,raid,"Native R press/release","Challenge attempt "+entryAttempts); }
                    return false;
                }
                if (mc.screen == null && battle.getMinimised()) {
                    if (frames%40 == 10) PartySendBinding.INSTANCE.setDown(true);
                    if (frames%40 == 13) PartySendBinding.INSTANCE.setDown(false); return false;
                }
                if (!(mc.screen instanceof BattleGUI gui) || gui.getOpacity()<0.8F || gui.getCurrentActionSelection()==null
                        || !flag(raid,"battle_present") || !battle.getBattleId().toString().equals(string(raid,"battle_id"))
                        || !flag(reconnect,"battle_started") || !flag(reconnect,"send_out")) return false;
                battleId = battle.getBattleId().toString();
                record(mc,raid,"Matching active client/server battle UUID",battleId);
                AdventureClient.capture("reconnect-01-active-raid.png","Original rendered native first-room battle before disconnect. Ordinary no-addon client, matching real client/server battle UUID, sent-out party, exact beta.3 server; no battle outcome is forced."); next(5);
            }
            case 5 -> {
                require(CobblemonClient.INSTANCE.getBattle()!=null && flag(raid,"battle_present"),"Battle ended before disconnect entry");
                if (mc.screen instanceof BattleGUI) { mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0); return false; }
                if (mc.screen==null) { mc.pauseGame(false); return false; }
                require(mc.screen instanceof PauseScreen,"Expected the actual vanilla pause menu");
                disconnectButton(mc.screen);
                AdventureClient.capture("reconnect-02-disconnect-control.png","Actual vanilla pause menu over the active raid room. The next input clicks its native Disconnect button; this is not the previously tested Leave widget."); next(6);
            }
            case 6 -> {
                require(flag(raid,"battle_present") && battleId.equals(string(raid,"battle_id")) && CobblemonClient.INSTANCE.getBattle()!=null,"No matching active battle immediately before Disconnect");
                require(mc.screen instanceof PauseScreen,"Disconnect entry left the native pause screen");
                Screen screen=mc.screen; AbstractWidget button=disconnectButton(screen);
                record(mc,raid,"Vanilla PauseScreen / Disconnect button","Active native battle "+battleId);
                next(7); click(screen,button);
            }
            case 7 -> {
                if (mc.player!=null || mc.level!=null || mc.getConnection()!=null || mc.getOverlay()!=null
                        || integer(reconnect,"logout_count")!=1 || integer(reconnect,"offline_server_ticks")<100) return false;
                require(CobblemonClient.INSTANCE.getBattle()==null && !RaidDenGuiManager.hasPartyOverlay() && !RaidDenGuiManager.hasQueue(),"Native client logout retained battle/raid UI");
                AdventureClient.pass("native_disconnect_offline_observed","The actual Disconnect button closed the dedicated connection. Server observed the owned profile absent for at least 100 ticks; the client cleared its battle/raid UI. Offline server cleanup is recorded in logs/JSON, not claimed from this menu image.");
                AdventureClient.capture("reconnect-03-offline-menu.png","Original native disconnected menu after at least 100 offline server ticks. This image proves only the disconnected client/menu; server-only cleanup is separate JSON/log evidence."); next(8);
            }
            case 8 -> {
                require(mc.player==null && mc.level==null && mc.getConnection()==null,"Unexpected connection before native reconnect");
                record(mc,raid,"Native ConnectScreen to the same loopback server","Same disposable profile; no new process, server restart, repair or setup command");
                ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString(AdventureEvidence.ADDRESS),new ServerData("Disposable raid-room reconnect",AdventureEvidence.ADDRESS,ServerData.Type.OTHER),false,null); next(9);
            }
            case 9 -> {
                if (mc.player==null || mc.level==null || mc.getConnection()==null || mc.getOverlay()!=null) return false;
                require(profileId.equals(mc.player.getUUID().toString()),"Native reconnect changed the profile");
                if (mc.screen!=null) return false;
                if (!flag(reconnect,"completed") || CobblemonClient.INSTANCE.getBattle()!=null || RaidDenGuiManager.hasPartyOverlay()
                        || RaidDenGuiManager.hasQueue() || !originalPartySelected(raid)) return false;
                require(flag(raid,"returned_home") && flag(raid,"party_restored") && integer(raid,"den_clears")==0,"Home, party or den did not survive native reconnect");
                AdventureClient.pass("same_profile_reconnect_clean_return","Native reconnect used the same profile and a new dedicated connection. The original home/party is restored and battle/raid UI remains clear; server independently records 100 stable ticks without stale sessions, queues, room or tracked raid Pokemon.");
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                AdventureClient.capture("reconnect-04-returned-original-den.png","Original client after native reconnect, at the original den/home. Logout cleared this solo raid rather than resuming the old battle; independent server data identifies the same den UUID and stable cleanup."); next(10);
            }
            case 10 -> {
                require(integer(raid,"key_count")==0 && integer(raid,"ball_count")==4 && integer(raid,"pouch_count")==0 && !flag(raid,"reward_offered"),"Unexpected post-reconnect rewards/inventory");
                mc.setScreen(new InventoryScreen(mc.player));
                AdventureClient.capture("reconnect-05-no-reward.png","Original post-reconnect inventory: the single entry key remains consumed, all four Poke Balls remain, and no reward pouch or loot was issued. Exact inventory, zero pouch uses and unchanged PC are independently checked."); next(11);
            }
            case 11 -> {
                if (mc.screen!=null) { AdventureClient.close(mc); return false; }
                require(flag(reconnect,"completed") && integer(reconnect,"logout_count")==1 && integer(reconnect,"reconnect_count")==1,"Isolated reconnect did not complete");
                AdventureClient.pass("no_duplicate_reward_or_stale_room","One active-room disconnect/reconnect completed with zero rewards/catches, original inventory/party, unlocked original den and no tracked stale raid Pokemon or registry state; no post-start fixture commands or cleanup mutations.");
                record(mc,raid,"Completed scoped reconnect","No second raid or passing-case replay"); return true;
            }
            default -> throw new IllegalStateException("Unknown reconnect phase");
        }
        return false;
    }
    private static AbstractWidget disconnectButton(Screen screen) {
        return screen.children().stream().filter(c -> c instanceof AbstractWidget).map(c -> (AbstractWidget)c)
                .filter(w -> w.active && w.visible && w.getMessage().getString().equals(Component.translatable("menu.disconnect").getString()))
                .findFirst().orElseThrow(() -> new IllegalStateException("Native Disconnect widget unavailable"));
    }
    private static void click(Screen screen,AbstractWidget button) {
        double x=button.getX()+button.getWidth()/2.0,y=button.getY()+button.getHeight()/2.0;
        require(x>=0 && y>=0 && x<screen.width && y<screen.height,"Native control outside viewport");
        require(screen.mouseClicked(x,y,0),"Native GUI rejected click"); screen.mouseReleased(x,y,0);
    }
    private static boolean originalPartySelected(JsonObject raid) {
        var storage=CobblemonClient.INSTANCE.getStorage(); int slot=storage.getSelectedSlot();
        return slot>=0 && storage.getParty().get(slot)!=null && storage.getParty().get(slot).getUuid().toString().equals(string(raid,"fixture_pokemon"));
    }
    private static void observeProgress(Minecraft mc,JsonObject raid) throws Exception {
        JsonObject r=object(raid,"reconnect");
        String value=phase+":"+integer(r,"logout_count")+":"+integer(r,"reconnect_count")+":"+(integer(r,"offline_server_ticks")/20)+":"+(integer(r,"clean_stable_ticks")/20)+":"+flag(r,"completed");
        if(value.equals(progress))return; progress=value;
        JsonObject report=AdventureEvidence.provenance("One native active-room reconnect; inputs alone do not establish a pass");
        report.addProperty("phase",phase);report.addProperty("screen_class",AdventureClient.screen(mc));report.add("observed_raid",raid.deepCopy());
        AdventureEvidence.write("client-flow-progress.json",report);System.out.println("RAIDKEEPER_RECONNECT_PROGRESS "+value);
    }
    private static void record(Minecraft mc,JsonObject raid,String input,String scope) throws Exception {
        JsonObject event=new JsonObject();event.addProperty("phase",phase);event.addProperty("input",input);event.addProperty("scope",scope);
        event.addProperty("screen_class",AdventureClient.screen(mc));event.add("observed_raid",raid.deepCopy());INPUTS.add(event);
        JsonObject report=AdventureEvidence.provenance("Actual no-addon client native controls; no fabricated packets, outcomes, reconnect profile, teleport or cleanup setter");
        report.add("inputs",INPUTS.deepCopy());AdventureEvidence.write("client-reconnect-inputs.json",report);
    }
    private static void next(int p){phase=p;frames=0;stageBegan=System.nanoTime();}
    private static JsonObject object(JsonObject o,String k){return AdventureClient.object(o,k);}
    private static boolean flag(JsonObject o,String k){return AdventureClient.flag(o,k);}
    private static int integer(JsonObject o,String k){return AdventureClient.integer(o,k);}
    private static String string(JsonObject o,String k){return AdventureClient.string(o,k);}
    private static void require(boolean c,String m){AdventureEvidence.require(c,m);}
}
