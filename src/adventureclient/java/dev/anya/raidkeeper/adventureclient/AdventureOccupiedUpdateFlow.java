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
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** One existing native command, then den use through the existing client inputs.
 * Ends at a matching active battle; does not replay any lifecycle/cleanup suite. */
public final class AdventureOccupiedUpdateFlow {
    private static final BlockPos DEN = new BlockPos(8,200,8);
    private static final JsonArray INPUTS = new JsonArray();
    private static int setupPhase, phase, frames, sendFrames, entryAttempts;
    private static long began, stageBegan, lastEntry;
    private AdventureOccupiedUpdateFlow() {}

    public static boolean setup(Minecraft mc,JsonObject state) throws Exception {
        JsonObject spawn=object(object(state,"raid"),"occupied_update");
        AdventureClient.bounded();
        switch(setupPhase) {
            case 0 -> {
                if(!flag(spawn,"seed_ready"))return false;
                require(flag(object(state,"player"),"operator") && flag(object(state,"den"),"present")
                        && "cobblemonraiddens:magikarp".equals(string(object(state,"den"),"boss")),"Expected the fixture-seeded occupied Magikarp den before OP2 update");
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                AdventureClient.capture("occupied-update-01-before.png","Original rendered fixture-seeded ordinary Magikarp den before the one native operator update. Existing-den identity and CONFIG settings are independently recorded; fresh creation is setup only.");
                setupPhase=1;
            }
            case 1 -> {
                record(mc,object(state,"raid"),"Native ChatScreen /crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false","One OP2 update at the already-occupied den target");
                AdventureClient.command(mc,"crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false"); setupPhase=2;
            }
            case 2 -> {
                if(!flag(spawn,"update_verified")) return false;
                require(integer(spawn,"den_blocks")==1 && integer(spawn,"den_block_entities")==1 && flag(spawn,"neighbors_unchanged"),"One-den/neighbor observation failed");
                require(flag(object(state,"player"),"operator"),"Occupied update observation must remain operator-level");
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                AdventureClient.pass("one_native_occupied_update","Actual OP2 ChatScreen command updated the existing Magikarp/CONFIG den to Aerodactyl/NONE through the native existing-den branch. Independent observations retain the same block entity/UUID, one den, unchanged neighbors and at least 100 stable ticks.");
                AdventureClient.capture("occupied-update-02-updated.png","Original rendered updated den at 8,200,8 after one native OP2 existing-den command. Native boss/cycle/type/tier/adventure settings changed as intended; same block entity and UUID, one den and 2022 unchanged neighbors are independently observed for at least 100 ticks.");
                setupPhase=3;
            }
            case 3 -> { AdventureClient.fixture("raid_prepare");setupPhase=4; }
            case 4 -> { return flag(object(state,"raid"),"prepared") && !flag(object(state,"player"),"operator"); }
            default -> throw new IllegalStateException("Unexpected occupied update setup phase");
        }
        return false;
    }
    public static boolean tick(Minecraft mc,JsonObject raid) throws Exception {
        if(began==0){began=System.nanoTime();stageBegan=began;}
        frames++;
        require(System.nanoTime()-began<240_000_000_000L && System.nanoTime()-stageBegan<120_000_000_000L,"Occupied update usability timed out at "+phase);
        require(!flag(raid,"player_is_operator"),"Usability must use the ordinary real client");
        switch(phase) {
            case 0 -> {
                var storage=CobblemonClient.INSTANCE.getStorage();int slot=storage.getSelectedSlot();
                if(mc.screen!=null || !flag(raid,"prepared") || slot<0 || storage.getParty().get(slot)==null
                        || !storage.getParty().get(slot).getUuid().toString().equals(string(raid,"fixture_pokemon"))) return false;
                require(flag(raid,"generation_disabled") && flag(raid,"ordinary_dens_protected"),"Synthetic settings changed");next(1);
            }
            case 1 -> {
                require(mc.screen==null,"Den use must start in the actual world");
                mc.player.getInventory().selected=0;AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                if(!(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(DEN) || frames<10) return false;
                require(mc.player.getMainHandItem().getCount()==1 && integer(raid,"key_count")==1,"Expected one initial key");
                record(mc,raid,"Native right mouse on updated occupied den","One Raidite use; no direct host packet");
                require(mc.options.keyUse.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT),"Unexpected native use binding");
                KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT));next(2);
            }
            case 2 -> {
                if(!flag(raid,"in_raid_dimension") || !flag(raid,"participant") || !RaidDenGuiManager.hasPartyOverlay()
                        || !RaidDenGuiManager.hasQueue() || !(RaidDenGuiManager.getNext() instanceof RaidAdventureOverlay) || mc.screen!=null)return false;
                require(integer(raid,"key_count")==0,"Native den use did not consume exactly one key");next(3);
            }
            case 3 -> {
                AbstractWidget button=RaidScreenComponents.LEFT_ADVENTURE_BUTTON;
                require(mc.screen==null && button.active && button.visible,"Native first-room choice unavailable");
                record(mc,raid,"Native Alt and left adventure widget","Unmodified native first-room choice");
                RaidDenKeybinds.MOUSE_KEYDOWN.setDown(true);
                try { RaidDenKeybinds.handleKeyInput();require(mc.screen instanceof ClickHandler,"Native Alt did not open ClickHandler");click(mc.screen,button); }
                finally { RaidDenKeybinds.MOUSE_KEYDOWN.setDown(false); }
                next(4);
            }
            case 4 -> {
                var battle=CobblemonClient.INSTANCE.getBattle();
                if(battle==null) {
                    if(mc.screen instanceof ClickHandler){mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);return false;}
                    if(mc.screen!=null || !flag(raid,"boss_ready") || !flag(raid,"boss_present"))return false;
                    var entity=mc.level.getEntity(integer(raid,"boss_entity_id"));if(!(entity instanceof PokemonEntity boss))return false;
                    AdventureClient.lookAt(mc,boss.getBoundingBox().getCenter());
                    if(System.nanoTime()-lastEntry<3_000_000_000L)return false;
                    require(entryAttempts<4,"Spaced native R inputs did not establish a battle");
                    if(++sendFrames==8)PartySendBinding.INSTANCE.setDown(true);
                    if(sendFrames>=11){PartySendBinding.INSTANCE.setDown(false);entryAttempts++;sendFrames=0;lastEntry=System.nanoTime();record(mc,raid,"Native R press/release","Challenge attempt "+entryAttempts);}
                    return false;
                }
                if(mc.screen==null && battle.getMinimised()) {
                    if(frames%40==10)PartySendBinding.INSTANCE.setDown(true);
                    if(frames%40==13)PartySendBinding.INSTANCE.setDown(false);return false;
                }
                if(!(mc.screen instanceof BattleGUI gui) || gui.getOpacity()<0.8F || gui.getCurrentActionSelection()==null
                        || !flag(raid,"battle_present") || !battle.getBattleId().toString().equals(string(raid,"battle_id"))
                        || !flag(object(raid,"occupied_update"),"completed"))return false;
                record(mc,raid,"Matching active client/server battle UUID",battle.getBattleId().toString());
                AdventureClient.pass("updated_den_native_usability","The updated same-UUID den hosted the ordinary no-addon player and a real active battle with matching client/server UUID. No outcome was forced; the scoped update check ends here.");
                AdventureClient.capture("occupied-update-03-usable.png","Original rendered native first-room battle entered through the updated occupied den. Client/server battle UUID matches and the pre-update den UUID survives. No full lifecycle or cleanup is claimed from this run.");next(5);
            }
            case 5 -> {require(flag(object(raid,"occupied_update"),"completed"),"Native usability observation no longer valid");return true;}
            default -> throw new IllegalStateException("Unexpected usability phase");
        }
        return false;
    }
    private static void click(Screen screen,AbstractWidget button) {
        double x=button.getX()+button.getWidth()/2.0,y=button.getY()+button.getHeight()/2.0;
        require(x>=0 && y>=0 && x<screen.width && y<screen.height,"Native widget outside viewport");
        require(screen.mouseClicked(x,y,0),"Native click rejected");screen.mouseReleased(x,y,0);
    }
    private static void record(Minecraft mc,JsonObject raid,String input,String scope) throws Exception {
        JsonObject event=new JsonObject();event.addProperty("setup_phase",setupPhase);event.addProperty("phase",phase);
        event.addProperty("input",input);event.addProperty("scope",scope);event.addProperty("screen_class",AdventureClient.screen(mc));event.add("observed_raid",raid.deepCopy());INPUTS.add(event);
        JsonObject report=AdventureEvidence.provenance("Actual native command/use/widget inputs; no direct spawn, host, battle or outcome setter");report.add("inputs",INPUTS.deepCopy());AdventureEvidence.write("client-occupied-update-inputs.json",report);
    }
    private static void next(int p){phase=p;frames=0;stageBegan=System.nanoTime();}
    private static JsonObject object(JsonObject o,String k){return AdventureClient.object(o,k);}
    private static boolean flag(JsonObject o,String k){return AdventureClient.flag(o,k);}
    private static int integer(JsonObject o,String k){return AdventureClient.integer(o,k);}
    private static String string(JsonObject o,String k){return AdventureClient.string(o,k);}
    private static void require(boolean c,String m){AdventureEvidence.require(c,m);}
}
