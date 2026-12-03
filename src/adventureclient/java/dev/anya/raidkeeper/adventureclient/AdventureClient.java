package dev.anya.raidkeeper.adventureclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Actual ChatScreen/native user-input driver; Keeper is absent from this client. */
@EventBusSubscriber(modid=AdventureClientMod.ID,value=Dist.CLIENT)
public final class AdventureClient {
    static final JsonArray CHECKS=new JsonArray(), CAPTURES=new JsonArray(), COMMANDS=new JsonArray();
    static final List<Chat> CHATS=new ArrayList<>();
    static final Set<String> CAPTURE_NAMES=new HashSet<>();
    static final AtomicBoolean CAPTURE_WRITTEN=new AtomicBoolean();
    static final AtomicReference<Throwable> CAPTURE_FAILURE=new AtomicReference<>();
    static JsonObject identity,captureContext;
    static int phase,frames,manualPhase,stableFrames,chatBoundary,fixtureInputs;
    static long started,connectedAt,stageStarted,observedServerTick,nextCommandTick;
    static boolean inFrame,connected,captureStarted;
    static String captureName,captureScope;
    static int captureFrames;
    private AdventureClient() {}
    @SubscribeEvent public static void chat(ClientChatReceivedEvent.System event) {
        if(CHATS.size()<256)CHATS.add(new Chat(event.getMessage().getString(),denial(event.getMessage())));
    }
    static boolean denial(Component component) {
        if(component.getContents() instanceof TranslatableContents t && Set.of("command.unknown.command","command.unknown.argument","commands.generic.permission").contains(t.getKey()))return true;
        for(Component sibling:component.getSiblings())if(denial(sibling))return true;
        return component.getString().contains("Unknown or incomplete command") || component.getString().contains("You do not have permission");
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) {
        if(phase==99 || inFrame)return;inFrame=true;
        Minecraft mc=Minecraft.getInstance();if(started==0)started=System.nanoTime();
        try {
            require(System.nanoTime()-started<1_500_000_000_000L,"Bounded native adventure fixture timed out");
            JsonObject result=AdventureEvidence.read("server-results.json");
            require(!result.has("passed") || flag(result,"passed"),"Independent server failed: "+result.get("error"));
            if(CAPTURE_FAILURE.get()!=null)throw new IllegalStateException("Original capture failed",CAPTURE_FAILURE.get());
            if(captureName!=null){captureTick(mc);return;}
            if(phase>=2)require(!mc.hasSingleplayerServer() && ((AdventureEvidence.reconnectPath() && phase==3 && AdventureReconnectFlow.disconnectWindow()) || (AdventureEvidence.removalReconnectPath() && phase==3 && AdventureRemovalFlow.disconnectWindow()) || mc.player!=null && mc.level!=null && mc.getConnection()!=null),"Lost actual dedicated connection at "+phase+"/"+manualPhase+" screen="+screen(mc));
            JsonObject state=AdventureEvidence.read("server-state.json");
            if(state.has("tick"))observedServerTick=state.get("tick").getAsLong();
            if(!result.has("passed") && observedServerTick<nextCommandTick){bounded();return;}
            switch(phase) {
                case 0 -> {
                    if(mc.getOverlay()!=null || mc.screen==null)return;
                    identity=absentIdentity();mc.getTutorial().setStep(TutorialSteps.NONE);mc.options.pauseOnLostFocus=false;
                    mc.options.guiScale().set(2);mc.options.renderDistance().set(4);mc.options.framerateLimit().set(30);mc.resizeDisplay();
                    GLFW.glfwSetCursorPos(mc.getWindow().getWindow(),4,4);mc.setScreen(new TitleScreen());phase=1;
                    ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString(AdventureEvidence.ADDRESS),new ServerData("Disposable native adventure "+AdventureEvidence.mode(),AdventureEvidence.ADDRESS,ServerData.Type.OTHER),false,null);
                }
                case 1 -> {
                    if(mc.player==null || mc.level==null || mc.getConnection()==null)return;
                    if(connectedAt==0)connectedAt=System.nanoTime();
                    if(++frames<90 || mc.getOverlay()!=null || !flag(object(state,"player"),"present"))return;
                    if(mc.screen!=null){mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);if(mc.screen!=null){require(System.nanoTime()-connectedAt<45_000_000_000L,"First join modal did not close");return;}}
                    connected=true;fixture("prepare");advance(2);
                }
                case 2 -> {
                    if(!flag(state,"prepared")){bounded();return;}
                    if(AdventureEvidence.removalReconnectPath()) {
                        if(flag(object(object(state,"raid"),"removal"),"seed_ready") && !flag(object(state,"player"),"operator"))advance(3);
                        return;
                    }
                    if(AdventureEvidence.occupiedUpdatePath()) {
                        if(AdventureOccupiedUpdateFlow.setup(mc,state))advance(3);
                        return;
                    }
                    if(AdventureEvidence.manualSpawnPath()) {
                        if(AdventureManualSpawnFlow.setup(mc,state))advance(3);
                        return;
                    }
                    if(AdventureEvidence.continuation()) {
                        if(adventureSetup(mc,state))advance(3);
                        return;
                    }
                    if(manual(mc,state)) {
                        pass("native_manual_controls","Actual client ChatScreen commands and server observations establish seven manual creation/replacement/reset/permission cases. Cross-server parity is checked independently after both processes exit.");
                        if(AdventureEvidence.candidate())advance(3);else {fixture("finish");advance(4);}
                    }
                }
                case 3 -> { if(AdventureEvidence.removalReconnectPath() ? AdventureRemovalFlow.tick(mc,object(state,"raid")) : AdventureEvidence.occupiedUpdatePath() ? AdventureOccupiedUpdateFlow.tick(mc,object(state,"raid")) : AdventureEvidence.manualSpawnPath() ? AdventureManualSpawnFlow.tick(mc,object(state,"raid")) : AdventureEvidence.reconnectPath() ? AdventureReconnectFlow.tick(mc,object(state,"raid")) : AdventureEvidence.defeatPath() ? AdventureDefeatFlow.tick(mc,object(state,"raid")) : AdventureEvidence.exitPath() ? AdventureExitFlow.tick(mc,object(state,"raid")) : AdventureFlow.tick(mc,object(state,"raid"))){fixture("finish");advance(4);} }
                case 4 -> {
                    if(!result.has("passed")){bounded();return;}
                    require(flag(result,"passed"),"Server completion failed");pass("independent_server_completion","The native server independently certified this mode before both game processes exited normally.");
                    AdventureEvidence.write("client-results.json",report(mc,true));System.out.println("RAIDKEEPER_ADVENTURE_CLIENT_PASS "+AdventureEvidence.mode());phase=99;mc.stop();
                }
                default -> throw new IllegalStateException("Unknown driver phase");
            }
        } catch(Throwable failure){fail(mc,failure);}finally{inFrame=false;}
    }
    // Only setup for the unfinished lifecycle. The seven completed manual cases
    // and their ten original screenshots are verified separately from their old run.
    static boolean adventureSetup(Minecraft mc,JsonObject state) {
        JsonObject den=object(state,"den"),player=object(state,"player");
        switch(manualPhase) {
            case 0 -> { require(flag(player,"operator"),"Fresh fixture setup requires OP2");command(mc,"crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false");actionAdvance(1); }
            case 1 -> { if(!boss(den,"aerodactyl") || !flag(den,"adventure")){bounded();return false;}fixture("raid_prepare");actionAdvance(2); }
            case 2 -> { if(!flag(object(state,"raid"),"prepared") || flag(player,"operator")){bounded();return false;}return true; }
            default -> throw new IllegalStateException("Unknown adventure-only setup phase");
        }
        return false;
    }
    static boolean manual(Minecraft mc,JsonObject state) {
        JsonObject den=object(state,"den"),marks=object(state,"marks"),player=object(state,"player");
        switch(manualPhase) {
            case 0 -> { command(mc,"crd dens 8 200 8 boss cobblemonraiddens:magikarp NONE false");actionAdvance(1); }
            case 1 -> { if(!boss(den,"magikarp")){bounded();return false;}fixture("mark created");actionAdvance(2); }
            case 2 -> { if(!marks.has("created")){bounded();return false;}lookAt(mc,new Vec3(8.5,200.5,8.5));capture("manual-01-native-create.png","Native OP2 /crd dens created exactly one ordinary den while natural generation was disabled. Mode "+AdventureEvidence.mode()+"; actual UUID/state in the server report.");actionAdvance(3); }
            case 3 -> { command(mc,"crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false");actionAdvance(4); }
            case 4 -> { if(!boss(den,"aerodactyl") || !flag(den,"adventure")){bounded();return false;}fixture("mark replaced");actionAdvance(5); }
            case 5 -> { if(!marks.has("replaced")){bounded();return false;}capture("manual-02-native-replacement.png","The native admin command selected the embedded adventure on the same den/block entity, without removing it or changing generation settings.");actionAdvance(6); }
            case 6 -> { command(mc,"crd dens 8 200 8 boss cobblemonraiddens:magikarp NONE false");actionAdvance(7); }
            case 7 -> { if(!boss(den,"magikarp") || flag(den,"adventure")){bounded();return false;}fixture("mark restored");actionAdvance(8); }
            case 8 -> { if(!marks.has("restored")){bounded();return false;}fixture("exhaust_manual");actionAdvance(9); }
            case 9 -> { if(flag(den,"active") || integer(den,"clears")<1){bounded();return false;}command(mc,"crd resetclears 8 200 8");actionAdvance(10); }
            case 10 -> { if(!flag(den,"active") || integer(den,"clears")!=0){bounded();return false;}fixture("mark reset_manual");actionAdvance(11); }
            case 11 -> { if(!marks.has("reset_manual")){bounded();return false;}capture("manual-03-native-reset-clears.png","Actual /crd resetclears reactivated the explicitly exhausted disposable den, retaining its UUID and boss. Exhaustion was setup, not an earned raid victory.");actionAdvance(12); }
            case 12 -> { fixture("exhaust_timer");actionAdvance(13); }
            case 13 -> { if(!flag(den,"active") || integer(den,"clears")!=0 || integer(den,"native_assignments")!=1){bounded();return false;}fixture("mark respawn_timer");actionAdvance(14); }
            case 14 -> { if(!marks.has("respawn_timer")){bounded();return false;}capture("manual-04-native-timer-respawn.png","The native block-entity GAME_TIME reset regenerated the existing den exactly once with generation disabled. Three seconds is an explicit disposable timer, not the pack preset.");actionAdvance(15); }
            case 15 -> { fixture("deop");actionAdvance(16); }
            case 16 -> { if(flag(player,"operator")){bounded();return false;}command(mc,"crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false");actionAdvance(17); }
            case 17 -> { if(!chatAfter("",true)){bounded();return false;}fixture("mark denied_replace");actionAdvance(18); }
            case 18 -> { if(!marks.has("denied_replace")){bounded();return false;}fixture("exhaust_manual");actionAdvance(19); }
            case 19 -> { if(flag(den,"active") || integer(den,"clears")<1){bounded();return false;}command(mc,"crd resetclears 8 200 8");actionAdvance(20); }
            case 20 -> { if(!chatAfter("",true)){bounded();return false;}fixture("mark denied_reset");actionAdvance(21); }
            case 21 -> { if(!marks.has("denied_reset")){bounded();return false;}mc.setScreen(new ChatScreen(""));capture("manual-05-ordinary-player-denied.png","Actual native command denials after OP revocation. The server independently verifies unchanged boss/UUID/NBT and retains the exhausted den after denied resetclears.");actionAdvance(22); }
            case 22 -> { close(mc);if(!AdventureEvidence.candidate())return true;fixture("adventure_operator");actionAdvance(23); }
            case 23 -> { if(!flag(player,"operator")){bounded();return false;}command(mc,"crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false");actionAdvance(24); }
            case 24 -> { if(!boss(den,"aerodactyl") || !flag(den,"active")){bounded();return false;}fixture("raid_prepare");actionAdvance(25); }
            case 25 -> { if(!flag(object(state,"raid"),"prepared") || flag(player,"operator")){bounded();return false;}return true; }
            default -> throw new IllegalStateException("Unknown manual phase");
        }
        return false;
    }
    static boolean boss(JsonObject den,String name){return flag(den,"present") && ("cobblemonraiddens:"+name).equals(string(den,"boss")) && flag(den,"active");}
    static JsonObject absentIdentity() throws Exception {
        JsonObject result = AdventureEvidence.upstreamIdentity(), absent = new JsonObject();
        require(!ModList.get().isLoaded("raidkeeper") && ModList.get().getModFileById("raidkeeper") == null, "Keeper must be physically absent from the client loader");
        ClassLoader loader = AdventureClient.class.getClassLoader();
        for (String resource : new String[]{"dev/anya/raidkeeper/RaidKeeper.class", "dev/anya/raidkeeper/client/KeeperSettingsScreen.class", "dev/anya/raidkeeper/net/KeeperNetwork.class", "raidkeeper.mixins.json"}) {
            boolean missing = loader.getResource(resource) == null;
            require(missing, "Keeper client resource is present: " + resource); absent.addProperty(resource, missing);
        }
        try { Class.forName("dev.anya.raidkeeper.RaidKeeper", false, loader); throw new IllegalStateException("Keeper class can load on absent client"); }
        catch (ClassNotFoundException expected) { absent.addProperty("class_lookup_failed_as_expected", true); }
        for (var entry : result.getAsJsonObject("loaded_mods").entrySet()) {
            JsonObject mod = entry.getValue().getAsJsonObject();
            require(!mod.has("file") || !mod.get("file").getAsString().contains("Raid-Den-Keeper-Controls-1.21.1-neoforge"), "Product archive leaked into absent client");
        }
        result.add("absent_resources", absent); result.addProperty("keeper_absent", true);
        AdventureEvidence.write("runtime-identity-adventure-client.json", result);
        return result;
    }

    static void lookAt(Minecraft mc, Vec3 target) {
        Vec3 delta = target.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.x * delta.x + delta.z * delta.z))));
        mc.player.setYHeadRot(mc.player.getYRot());
    }

    static void command(Minecraft mc, String command) {
        COMMANDS.add(command); chatBoundary = CHATS.size(); mc.setScreen(new ChatScreen("/" + command));
        require(mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0), "Native command Enter was rejected");
        nextCommandTick = observedServerTick + 30;
    }
    static boolean chatAfter(String expected, boolean denied) {
        return CHATS.subList(chatBoundary, CHATS.size()).stream().anyMatch(chat -> denied ? chat.denied : chat.text.contains(expected));
    }
    static void fixture(String command) {
        require(command.matches("[a-z_ ]{1,100}"), "Invalid setup command");
        Minecraft.getInstance().getConnection().sendCommand("keeperadventure " + command); fixtureInputs++;
        nextCommandTick = observedServerTick + 30;
    }
    static void close(Minecraft mc) {
        if (mc.screen != null) mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
        require(mc.screen == null, "Screen did not close through native Escape: " + screen(mc));
    }
    static void advance(int next) { phase = next; stageStarted = System.nanoTime(); }
    static void actionAdvance(int next) { manualPhase = next; stableFrames = 0; stageStarted = System.nanoTime(); }
    static void bounded() {
        require(stageStarted == 0 || System.nanoTime() - stageStarted < 60_000_000_000L,
                "Input phase timed out: " + phase + "/" + manualPhase);
    }
    static JsonObject object(JsonObject value, String key) { return value.has(key) && value.get(key).isJsonObject() ? value.getAsJsonObject(key) : new JsonObject(); }
    static boolean flag(JsonObject value, String key) { return value.has(key) && value.get(key).getAsBoolean(); }
    static String string(JsonObject value, String key) { return value.has(key) ? value.get(key).getAsString() : ""; }
    static int integer(JsonObject value, String key) { return value.has(key) ? value.get(key).getAsInt() : 0; }
    static BlockPos target(JsonObject action) { return new BlockPos(action.get("x").getAsInt(), action.get("y").getAsInt(), action.get("z").getAsInt()); }
    static String screen(Minecraft mc) { return mc.screen == null ? "none" : mc.screen.getClass().getName(); }
    static void require(boolean condition, String message) { AdventureEvidence.require(condition, message); }
    private record Chat(String text, boolean denied) {}

    static void pass(String name, String scope) {
        JsonObject value = new JsonObject(); value.addProperty("check", name); value.addProperty("status", "passed"); value.addProperty("scope", scope); CHECKS.add(value);
        System.out.println("RAIDKEEPER_ADVENTURE_CLIENT_CHECK " + name + " " + scope);
    }
    static void capture(String name, String scope) {
        require(captureName == null && CAPTURE_NAMES.add(name), "Overlapping or repeated original capture");
        captureName = name; captureScope = scope; captureFrames = 0; captureStarted = false; CAPTURE_WRITTEN.set(false);
    }
    static void captureTick(Minecraft mc) throws Exception {
        Path path = AdventureEvidence.directory().resolve("screenshots").resolve(captureName);
        if (!captureStarted) {
            if (++captureFrames < 5 || mc.getOverlay() != null) return;
            require(!Files.exists(path), "Original capture cannot be overwritten"); Files.createDirectories(path.getParent());
            captureContext = AdventureEvidence.provenance(captureScope);
            captureContext.addProperty("screenshot", captureName); captureContext.addProperty("client_connected", mc.getConnection() != null && mc.player != null);
            captureContext.addProperty("framebuffer_width", mc.getWindow().getWidth()); captureContext.addProperty("framebuffer_height", mc.getWindow().getHeight());
            captureContext.addProperty("gui_scale", mc.getWindow().getGuiScale()); captureContext.addProperty("screen_class", screen(mc));
            captureContext.add("observed_server_state", AdventureEvidence.read("server-state.json"));
            captureStarted = true;
            Screenshot.grab(AdventureEvidence.directory().toFile(), captureName, mc.getMainRenderTarget(), message -> {
                try { require(Files.isRegularFile(path) && Files.size(path) > 33, "Original PNG was not written"); CAPTURE_WRITTEN.set(true); }
                catch (Throwable failure) { CAPTURE_FAILURE.set(failure); }
            });
            return;
        }
        if (!CAPTURE_WRITTEN.get()) return;
        captureContext.addProperty("sha256", AdventureEvidence.sha256(path)); captureContext.addProperty("bytes", Files.size(path));
        CAPTURES.add(captureContext); captureName = null; captureContext = null;
        AdventureEvidence.write("client-progress.json", report(mc, false));
    }
    static JsonObject report(Minecraft mc,boolean passed) {
        JsonObject r=AdventureEvidence.provenance("Real client without Keeper. Native ChatScreen commands, den use, adventure/raid widgets, battle actions and rewards; original PNG frames. No direct outcome setters or custom/live preset inputs.");
        r.addProperty("passed",passed);r.addProperty("phase",phase);r.addProperty("manual_phase",manualPhase);r.addProperty("server_connected",connected);r.addProperty("integrated_server",mc.hasSingleplayerServer());
        r.addProperty("screen_class",screen(mc));
        r.add("runtime_identity",identity);r.add("checks",CHECKS.deepCopy());r.add("scenarios",CAPTURES.deepCopy());r.add("native_chat_commands",COMMANDS.deepCopy());r.addProperty("fixture_setup_commands",fixtureInputs);
        JsonArray messages=new JsonArray();for(Chat c:CHATS){JsonObject m=new JsonObject();m.addProperty("text",c.text);m.addProperty("command_denial",c.denied);messages.add(m);}r.add("received_system_messages",messages);
        return r;
    }
    static void fail(Minecraft mc,Throwable failure){failure.printStackTrace();try{JsonObject r=report(mc,false);r.addProperty("error",failure.toString());r.add("last_server_state",AdventureEvidence.read("server-state.json"));AdventureEvidence.write("client-results.json",r);}catch(Throwable e){e.printStackTrace();}phase=99;mc.stop();}
}
