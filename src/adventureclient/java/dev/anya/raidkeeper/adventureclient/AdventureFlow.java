package dev.anya.raidkeeper.adventureclient;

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
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.necro.raid.dens.common.client.gui.RaidDenGuiManager;
import com.necro.raid.dens.common.client.gui.RaidScreenComponents;
import com.necro.raid.dens.common.client.gui.screens.ClickHandler;
import com.necro.raid.dens.common.client.gui.screens.RaidAdventureOverlay;
import com.necro.raid.dens.common.client.gui.screens.RaidRewardOverlay;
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

/** Real user entry points only. No fabricated packets, native outcome calls, state setters or boss substitutions. */
public final class AdventureFlow {
    private static final BlockPos DEN=new BlockPos(8,200,8);
    private static final Set<UUID> CAPTURED_BATTLES=new HashSet<>();
    public static final JsonArray INPUTS=new JsonArray();
    private static final JsonArray ENTRIES=new JsonArray();
    private static int phase,frames,cooldown,choiceClicks,boosts,battleActions,sendFrames;
    private static int pendingBoss=-1,entryAttempts;
    private static boolean choiceCaptured,choicePending,moveCaptured;
    private static boolean nextBossCaptured;
    private static UUID battleId;
    private static long began,lastProgress,lastEntryAttempt;
    private static String progress="";
    private AdventureFlow(){}

    public static boolean tick(Minecraft mc,JsonObject raid) throws Exception {
        if(began==0)began=System.nanoTime();frames++;if(cooldown>0)cooldown--;
        observeProgress(mc,raid);
        require(System.nanoTime()-began<1_260_000_000_000L,"Bounded native adventure lifecycle timed out at phase "+phase+"; server="+raid);
        require(!flag(raid,"player_is_operator"),"Adventure must use an ordinary real player");
        switch(phase) {
            case 0 -> {
                if(mc.screen instanceof StarterSelectionScreen){mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);return false;}
                if(mc.screen!=null || !flag(raid,"prepared"))return false;
                var storage=CobblemonClient.INSTANCE.getStorage();
                if(storage.getSelectedSlot()<0 || storage.getParty().get(storage.getSelectedSlot())==null)return false;
                require(storage.getParty().get(storage.getSelectedSlot()).getUuid().toString().equals(string(raid,"fixture_pokemon")),"Wrong actual native party");
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                if(frames<10)return false;
                require(flag(raid,"generation_disabled") && flag(raid,"ordinary_dens_protected"),"Startup controls changed");
                capture("adventure-01-native-den-and-key.png","Actual ordinary client without Keeper before using the native Raidite key on the packaged Aerodactyl adventure. A strong setup party is supplied; no raid outcome is forced.");next(1);
            }
            case 1 -> {
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                if(!(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(DEN) || frames<6)return false;
                require(mc.player.getMainHandItem().getCount()==1,"Expected the one native Raidite key in the actual hotbar");
                nativeUse(mc);next(2);
            }
            case 2 -> {
                if(!flag(raid,"native_host_observed") || !flag(raid,"in_raid_dimension") || !RaidDenGuiManager.hasPartyOverlay())return false;
                require(integer(raid,"key_count")==0,"Native hosting did not consume the actual key exactly once");
                AdventureClient.pass("no_addon_native_adventure_host","Actual right-mouse use of native Raidite hosted the unmodified embedded Aerodactyl adventure and teleported the ordinary no-addon client; the native server consumed one key.");
                capture("adventure-02-native-host-and-arena.png","Actual native adventure arena/HUD after connected hosting; native choice packets may already be visible. No addon is loaded on this client.");next(3);
            }
            case 3 -> {
                if(flag(raid,"native_victory") && flag(raid,"reward_pending") && rewardVisible() && CobblemonClient.INSTANCE.getBattle()==null && mc.screen==null) {
                    require(choiceClicks==2 && CAPTURED_BATTLES.size()==3 && flag(raid,"recovery_node_completed"),"Native adventure did not complete both choices, all three battles and recovery node");
                    AdventureClient.pass("no_addon_three_native_battles","Two native adventure selections, three real client battles and the native recovery node completed through actual GUI/key inputs. Server independently records distinct battles, native damage and SUCCESS for every instance.");
                    capture("adventure-06-native-final-victory.png","Actual native final reward prompt after the three-battle fossil adventure. Embedded tier-five boss rules and all native outcomes remain unchanged.");next(4);return false;
                }
                if(raid.has("native_raid_state"))require(!Set.of("FAILED","CANCELLED").contains(string(raid,"native_raid_state")),"Native adventure failed without fixture intervention: "+raid);
                if(cooldown>0)return false;
                if(RaidDenGuiManager.hasQueue() && RaidDenGuiManager.getNext() instanceof RaidAdventureOverlay && mc.screen==null) {
                    if(choicePending)return false;
                    require(choiceClicks<2,"Unexpected extra native adventure choice");
                    if(!choiceCaptured) {
                        choiceCaptured=true;
                        capture("adventure-03-choice-"+(choiceClicks+1)+".png","Original native two-option adventure overlay "+(choiceClicks+1)+" received by the actual no-addon client. The driver clicks its displayed left button; random boss selection is not replaced.");return false;
                    }
                    clickOverlay(mc,RaidScreenComponents.LEFT_ADVENTURE_BUTTON);choiceClicks++;choicePending=true;choiceCaptured=false;cooldown=12;return false;
                }
                if(!(RaidDenGuiManager.hasQueue() && RaidDenGuiManager.getNext() instanceof RaidAdventureOverlay))choicePending=false;
                ClientBattle battle=CobblemonClient.INSTANCE.getBattle();
                if(battle==null) {
                    if(mc.screen instanceof ClickHandler){mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);return false;}
                    if(mc.screen!=null || !flag(raid,"boss_ready") || !flag(raid,"boss_present"))return false;
                    var entity=mc.level.getEntity(integer(raid,"boss_entity_id"));
                    if(!(entity instanceof PokemonEntity boss))return false;
                    if(pendingBoss!=boss.getId()){pendingBoss=boss.getId();entryAttempts=0;lastEntryAttempt=0;sendFrames=0;}
                    AdventureClient.lookAt(mc,boss.getBoundingBox().getCenter());
                    if(integer(raid,"instance_index")==1 && !nextBossCaptured){nextBossCaptured=true;capture("adventure-03-next-boss-entry.png","Actual view towards the second native boss after the first victory. R may first recall the player's own obstructing Pokemon; only a real client/server battle UUID establishes successful challenge.");return false;}
                    // The native R binding recalls an owned Pokemon when it blocks
                    // the ray. A key release alone is not proof that a raid started.
                    // Wait for native processing, then retry the same normal input.
                    if(System.nanoTime()-lastEntryAttempt<3_000_000_000L)return false;
                    require(entryAttempts<4,"Native R entry did not start the observed boss after four spaced attempts; inspect client-entry-inputs.json");
                    sendFrames++;
                    if(sendFrames==8)PartySendBinding.INSTANCE.setDown(true);
                    if(sendFrames>=11){PartySendBinding.INSTANCE.setDown(false);entryAttempts++;recordEntry(mc,raid,boss);lastEntryAttempt=System.nanoTime();sendFrames=0;cooldown=10;}
                    return false;
                }
                if(!battle.getBattleId().equals(battleId)){battleId=battle.getBattleId();boosts=0;battleActions=0;}
                if(mc.screen==null && battle.getMinimised()) {
                    if(frames%40==10)PartySendBinding.INSTANCE.setDown(true);
                    if(frames%40==13)PartySendBinding.INSTANCE.setDown(false);
                    return false;
                }
                if(!(mc.screen instanceof BattleGUI gui) || gui.getOpacity()<0.8F || gui.getCurrentActionSelection()==null)return false;
                if(!flag(raid,"battle_present") || !battle.getBattleId().toString().equals(string(raid,"battle_id")))return false;
                if(CAPTURED_BATTLES.add(battle.getBattleId())) {
                    capture("adventure-04-battle-"+CAPTURED_BATTLES.size()+".png","Actual rendered native battle "+CAPTURED_BATTLES.size()+" of the fossil adventure; the server and client agree on this battle UUID.");return false;
                }
                var selection=gui.getCurrentActionSelection();
                if(selection instanceof BattleGeneralActionSelection general) {
                    BattleOptionTile fight=general.getTiles().stream().filter(t->t.getResource().getPath().endsWith("battle_menu_fight.png")).findFirst().orElseThrow();
                    click(gui,fight.getX()+45,fight.getY()+13);cooldown=8;
                } else if(selection instanceof BattleMoveSelection moves) {
                    if(!moveCaptured){moveCaptured=true;capture("adventure-05-native-move-controls.png","The real native move controls for the supplied legal fixture Arceus. Calm Mind, healing and damage use these displayed widgets; no battle state is patched.");return false;}
                    double hp=raid.has("player_pokemon_hp")?raid.get("player_pokemon_hp").getAsDouble():1;
                    double max=raid.has("player_pokemon_max_hp")?raid.get("player_pokemon_max_hp").getAsDouble():1;
                    String desired;
                    int targetBoosts=integer(raid,"instance_index")==2?6:3;
                    if(hp/max<0.60 && moves.getMoveTiles().stream().anyMatch(t->t.getSelectable() && t.getMove().getId().equals("recover")))desired="recover";
                    else if(boosts<targetBoosts && moves.getMoveTiles().stream().anyMatch(t->t.getSelectable() && t.getMove().getId().equals("calmmind")))desired="calmmind";
                    else desired=Set.of("cobblemon:aerodactyl","cobblemon:lileep","cobblemon:cradily","cobblemon:tyrunt","cobblemon:tyrantrum","cobblemon:archeops").contains(string(raid,"boss_species"))?"icebeam":"earthpower";
                    var move=moves.getMoveTiles().stream().filter(t->t.getSelectable() && t.getMove().getId().equals(desired)).findFirst().orElseThrow(()->new IllegalStateException("Native move is not available: "+desired));
                    click(gui,move.getX()+46,move.getY()+12);if(desired.equals("calmmind"))boosts++;battleActions++;
                    require(battleActions<=70,"Bounded normal-action attempt exhausted");
                    JsonObject input=new JsonObject();input.addProperty("battle_id",battleId.toString());input.addProperty("turn",integer(raid,"battle_turn"));input.addProperty("move",desired);input.addProperty("observed_hp",hp);input.addProperty("observed_max_hp",max);INPUTS.add(input);
                    JsonObject log=AdventureEvidence.provenance("Actual native battle GUI input observations, never server action injection");log.add("inputs",INPUTS.deepCopy());AdventureEvidence.write("client-battle-inputs.json",log);cooldown=12;
                } else if(selection instanceof BattleTargetSelection targets) {
                    var target=targets.getTargetTiles().stream().filter(t->t.getSelectable() && !t.getTarget().isAllied(targets.getRequest().getActivePokemon())).findFirst().orElseThrow();
                    click(gui,target.getX()+46,target.getY()+16);cooldown=12;
                } else if(selection instanceof BattleSwitchPokemonSelection)throw new IllegalStateException("The supplied native party fainted; no outcome or battle healing is forced by this fixture");
            }
            case 4 -> {
                if(frames==1)mc.player.getInventory().selected=1;if(frames<8)return false;
                require(mc.player.getMainHandItem().getItem() instanceof PokeBallItem && rewardVisible(),"Actual native Catch entry unavailable");
                clickOverlay(mc,RaidScreenComponents.ACCEPT_REWARD_BUTTON);next(5);
            }
            case 5 -> {
                if(!flag(raid,"native_final_boss_caught") || flag(raid,"reward_pending") || integer(raid,"pouch_count")!=1)return false;
                require(integer(raid,"ball_count")==3,"Native catch must consume exactly one ordinary Poke Ball");
                AdventureClient.pass("no_addon_native_adventure_rewards","Actual Catch widget delivered native Aerodactyl to the PC, consumed one ball and issued the final adventure pouch.");
                mc.setScreen(new InventoryScreen(mc.player));capture("adventure-07-native-reward-inventory.png","Actual inventory containing the native adventure reward pouch after Catch. PC capture is independently proven by server data, not depicted in this inventory view.");next(6);
            }
            case 6 -> {
                if(mc.screen!=null){mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);return false;}if(frames<8)return false;
                require(RaidDenGuiManager.hasPartyOverlay(),"Native Leave button missing");clickOverlay(mc,RaidScreenComponents.LEAVE_RAID_BUTTON);next(7);
            }
            case 7 -> {
                if(!flag(raid,"returned_home") || !flag(raid,"party_restored") || !flag(raid,"region_cleaned") || flag(raid,"session_present"))return false;
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));capture("adventure-08-native-return-and-den.png","Actual native Leave returned the no-addon client to the original protected den. Server verifies retained UUID, one clear, restored party and removed session/region.");next(8);
            }
            case 8 -> {
                require(integer(raid,"pouch_slot")>=0,"Native pouch absent from hotbar");if(frames==1)mc.player.getInventory().selected=integer(raid,"pouch_slot");
                AdventureClient.lookAt(mc,mc.player.getEyePosition().add(0,20,1));if(frames<10)return false;
                require(mc.screen==null,"Pouch use must start in actual world");nativeUse(mc);next(9);
            }
            case 9 -> {
                if(!flag(raid,"completed"))return false;
                AdventureClient.pass("no_addon_complete_adventure","Native final victory, catch, issued/opened pouch, loot, return home and native session/battle/participant/region cleanup all independently completed; original den/UUID and party remain intact.");
                mc.setScreen(new InventoryScreen(mc.player));capture("adventure-09-native-pouch-loot.png","Actual inventory after normal right-mouse use of the native adventure pouch. Native loot and consumption are independently recorded; no reward injection.");next(10);
            }
            case 10 -> { if(mc.screen!=null)mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);return true; }
            default -> throw new IllegalStateException("Unknown native adventure input phase");
        }
        return false;
    }
    private static void observeProgress(Minecraft mc,JsonObject raid) throws Exception {
        String current=phase+":"+integer(raid,"instance_index")+":"+string(raid,"battle_id")+":"+integer(raid,"battle_turn")+":"+string(raid,"native_raid_state")+":"+choiceClicks+":"+INPUTS.size()+":"+flag(raid,"native_final_boss_caught")+":"+flag(raid,"returned_home")+":"+flag(raid,"completed");
        if(!current.equals(progress)) {
            progress=current;lastProgress=System.nanoTime();
            JsonObject report=AdventureEvidence.provenance("Native input progress only; no outcome is inferred from a key press");
            report.addProperty("phase",phase);report.addProperty("screen_class",AdventureClient.screen(mc));report.addProperty("choice_clicks",choiceClicks);report.addProperty("battle_inputs",INPUTS.size());report.add("observed_raid",raid.deepCopy());
            AdventureEvidence.write("client-flow-progress.json",report);
            System.out.println("RAIDKEEPER_ADVENTURE_PROGRESS "+current);
        }
        require(System.nanoTime()-lastProgress<120_000_000_000L,"No native adventure progress for two minutes at "+progress+"; screen="+AdventureClient.screen(mc));
    }
    private static void recordEntry(Minecraft mc,JsonObject raid,PokemonEntity boss) throws Exception {
        JsonObject entry=new JsonObject();entry.addProperty("boss_entity",boss.getId());entry.addProperty("boss_species",string(raid,"boss_species"));entry.addProperty("attempt",entryAttempts);entry.addProperty("input","Native R key press/release");entry.addProperty("screen_class",AdventureClient.screen(mc));
        entry.addProperty("boss_distance",mc.player.distanceTo(boss));entry.addProperty("selected_party_slot",CobblemonClient.INSTANCE.getStorage().getSelectedSlot());
        JsonArray own=new JsonArray();
        for(var entity:mc.level.entitiesForRendering())if(entity instanceof PokemonEntity pokemon && pokemon.getPokemon().getUuid().toString().equals(string(raid,"fixture_pokemon"))) {
            JsonObject observed=new JsonObject();observed.addProperty("entity_id",pokemon.getId());observed.addProperty("removed",pokemon.isRemoved());observed.addProperty("distance",mc.player.distanceTo(pokemon));
            observed.addProperty("intersects_aim_segment",pokemon.getBoundingBox().inflate(0.3).clip(mc.player.getEyePosition(),boss.getBoundingBox().getCenter()).isPresent());own.add(observed);
        }
        entry.add("owned_pokemon_entities",own);entry.add("observed_raid",raid.deepCopy());ENTRIES.add(entry);
        JsonObject report=AdventureEvidence.provenance("Spaced native client R input attempts and passive entity observations; successful challenge requires the independent actual battle UUID");report.add("entries",ENTRIES.deepCopy());AdventureEvidence.write("client-entry-inputs.json",report);
    }
    private static void nativeUse(Minecraft mc){require(mc.options.keyUse.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT),"Unexpected native use binding");KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT));}
    private static boolean rewardVisible(){return RaidDenGuiManager.hasQueue() && RaidDenGuiManager.getNext() instanceof RaidRewardOverlay;}
    private static void clickOverlay(Minecraft mc,AbstractWidget button){require(mc.screen==null && button!=null && button.active && button.visible,"Native overlay control unavailable");RaidDenKeybinds.MOUSE_KEYDOWN.setDown(true);try{RaidDenKeybinds.handleKeyInput();require(mc.screen instanceof ClickHandler,"Native overlay key did not open ClickHandler");click(mc.screen,button.getX()+button.getWidth()/2.0,button.getY()+button.getHeight()/2.0);}finally{RaidDenKeybinds.MOUSE_KEYDOWN.setDown(false);}}
    private static void click(Screen screen,double x,double y){require(x>=0 && y>=0 && x<screen.width && y<screen.height,"Native GUI control outside viewport");require(screen.mouseClicked(x,y,0),"Actual GUI rejected click");screen.mouseReleased(x,y,0);}
    private static void next(int value){phase=value;frames=0;}
    private static void capture(String name,String scope){AdventureClient.capture(name,scope);}
    private static boolean flag(JsonObject value,String key){return AdventureClient.flag(value,key);}
    private static int integer(JsonObject value,String key){return AdventureClient.integer(value,key);}
    private static String string(JsonObject value,String key){return AdventureClient.string(value,key);}
    private static void require(boolean condition,String message){AdventureEvidence.require(condition,message);}
}
