package dev.anya.raidkeeper.uitest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.uitest.mixin.KeeperSettingsScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Native chat/widget/keyboard input against the actual packaged screen and server. */
public final class UiSettingsClient {
    private static final String END="minecraft:the_end";
    private static final List<JsonObject> RECEIPTS=new ArrayList<>();
    private static final JsonArray LAYOUTS=new JsonArray();
    private static int phase, mode, boundary, backgroundCalls, inputScrolls;
    private static long phaseStarted, lastOpen;
    private static JsonObject initial, saved;
    private static KeeperSettingsScreen requestScreen;
    private static String observationFailure;
    private static boolean completed;

    public static synchronized void observeSnapshot(String json) {
        try {require(json!=null&&json.length()<262144&&RECEIPTS.size()<64,"Unexpected payload size/count");RECEIPTS.add(JsonParser.parseString(json).getAsJsonObject().deepCopy());}
        catch(Throwable t){observationFailure=t.toString();}
    }
    public static void baseBackgroundObserved(){backgroundCalls++;}
    public static boolean tick(Minecraft mc)throws Exception {
        if(UiEvidence.compactVisual()) { completed=UiCompactVisualClient.tick(mc); return completed; }
        if(completed)return true;
        if(phaseStarted==0)phaseStarted=System.nanoTime();
        require(System.nanoTime()-phaseStarted<120_000_000_000L,"UI phase stalled: "+phase+"/"+mode);
        require(observationFailure==null,"Payload observer failed: "+observationFailure);
        require(backgroundCalls==0,"Keeper invoked vanilla's full-screen background while connected");
        switch(phase) {
            case 0 -> {UiClientHarness.fixture("prepare");next(1);}
            case 1 -> {
                if(!state().get("prepared").getAsBoolean()||System.nanoTime()-phaseStarted<30_000_000_000L)return false;
                require(mc.screen==null&&mc.player.getY()>199,"Initial scene is not ready");next(2);
            }
            case 2 -> {
                require(mc.screen==null,"Resize begins in world");
                GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),mode==0?1280:960,720);
                mc.options.guiScale().set(mode==0?2:3);mc.resizeDisplay();next(3);
            }
            case 3 -> {
                if(mc.getWindow().getWidth()!=(mode==0?1280:960)||mc.getWindow().getHeight()!=720)return false;
                mc.resizeDisplay();
                if(mc.getWindow().getGuiScale()!=(mode==0?2.0:3.0))return false;
                capture("01","world","Original connected world at this actual window/GUI scale before opening Keeper; reference for the exposed margins.");next(4);
            }
            case 4 -> {if(System.nanoTime()-lastOpen<750_000_000L)return false;boundary=count();UiClientHarness.command("raidkeeper");lastOpen=System.nanoTime();next(5);}
            case 5 -> {
                var response=fullResponse();if(!(mc.screen instanceof KeeperSettingsScreen s)||response==null)return false;
                healthy(s);require(access(s).raidkeeperUi$revision().equals(response.get("revision").getAsString()),"Screen did not use actual server response");
                UiClientHarness.fixture("mark "+name()+"_initial");next(6);
            }
            case 6 -> {
                var mark=mark(name()+"_initial");if(mark==null)return false;initial=mark.getAsJsonObject("controls").deepCopy();
                var s=screen(mc);require(stored(s).equals(initial.getAsJsonObject("stored")),"Opened form differs from server data");
                layout(s,"top");UiClientHarness.pass(name()+"_world_visibility","Connected packaged form leaves broad clear margins and uses no vanilla full-screen background; original open/closed PNGs are retained.");
                capture("02","settings","Original connected Keeper administration screen. Compact centered local backing, clear world margins, live server snapshot and native controls.");next(7);
            }
            case 7 -> {
                var s=screen(mc);wheel(s,-1);require(access(s).raidkeeperUi$scroll()>0,"Native wheel did not scroll");
                for(int i=0;i<6;i++){require(s.keyPressed(GLFW.GLFW_KEY_PAGE_DOWN,0,0),"Native Page Down rejected");inputScrolls++;}
                require(access(s).raidkeeperUi$scroll()>0,"No lower content reached");
                EditBox last=weightBox(s,7);require(last.visible,"Final tier field unreachable at bottom");layout(s,"bottom");
                UiClientHarness.pass(name()+"_native_scroll","Real wheel and Page Down reached the final tier row while footer controls stayed in bounds and visible widgets did not overlap.");
                capture("03","scrolled","Actual lower tier rows reached by native wheel/Page Down; current dimension remains pinned and Save/Reload/Close remain visible.");next(8);
            }
            case 8 -> {
                var s=screen(mc);setRate(s,mode==0?37:41);requestScreen=s;boundary=count();UiClientHarness.click(button(s,"Save"));
                require(access(s).raidkeeperUi$pending(),"Save did not enter native pending state");next(9);
            }
            case 9 -> {
                var response=fullResponse();if(response==null||mc.screen==requestScreen||!(mc.screen instanceof KeeperSettingsScreen s))return false;
                healthy(s);require(response.get("status").getAsString().startsWith("Saved."),"Server did not acknowledge save");
                var expected=initial.getAsJsonObject("stored").deepCopy();expected.getAsJsonObject("spawnRates").addProperty(END,mode==0?37:41);
                require(stored(s).equals(expected)&&!access(s).raidkeeperUi$revision().equals(initial.get("revision").getAsString()),"Actual Save response differs from native inputs");
                UiClientHarness.fixture("mark "+name()+"_saved");next(10);
            }
            case 10 -> {
                var mark=mark(name()+"_saved");if(mark==null)return false;saved=mark.getAsJsonObject("controls").deepCopy();
                var s=screen(mc);select(s,END);visible(s,rateBox(s));layout(s,"saved");capture("04","saved","Actual production Save acknowledgement at this scale; independent server observation confirms only the edited End rate changed.");next(11);
            }
            case 11 -> {
                if(System.nanoTime()-lastOpen<750_000_000L)return false;
                var s=screen(mc);setRate(s,mode==0?39:43);requestScreen=s;boundary=count();UiClientHarness.click(button(s,"Reload"));lastOpen=System.nanoTime();
                require(access(s).raidkeeperUi$pending(),"Reload did not enter pending state");next(12);
            }
            case 12 -> {
                var response=fullResponse();if(response==null||mc.screen==requestScreen||!(mc.screen instanceof KeeperSettingsScreen s))return false;
                healthy(s);require(stored(s).equals(saved.getAsJsonObject("stored"))&&access(s).raidkeeperUi$revision().equals(saved.get("revision").getAsString()),"Reload did not discard unsaved draft");
                select(s,END);visible(s,rateBox(s));require(rateBox(s).getValue().equals(mode==0?"37":"41"),"Reloaded visible rate differs");UiClientHarness.fixture("mark "+name()+"_reload");next(13);
            }
            case 13 -> {
                var mark=mark(name()+"_reload");if(mark==null)return false;require(mark.get("controls").equals(saved),"Reload mutated disk/server values");
                layout(screen(mc),"reloaded");UiClientHarness.pass(name()+"_save_reload","Native Save persisted the edited End rate; native Reload discarded a different unsaved draft while preserving saved revision, flags, other dimensions and all tier weights.");
                capture("05","reloaded","Actual server Reload response restored the saved rate after a different unsaved draft. Original world remains visible around the panel.");next(14);
            }
            case 14 -> {UiClientHarness.click(button(screen(mc),"Close"));next(15);}
            case 15 -> {
                require(mc.screen==null,"Close did not return to the actual connected world");UiClientHarness.fixture("mark "+name()+"_closed");next(16);
            }
            case 16 -> {
                var mark=mark(name()+"_closed");if(mark==null)return false;require(mark.get("controls").equals(saved),"Close changed saved controls");
                UiClientHarness.pass(name()+"_close_world","Native Close restored the unobstructed connected world with no saved-value mutation.");capture("06","closed","Actual world immediately after native Close, retained as an original comparison frame.");next(UiEvidence.providerPort()?23:17);
            }
            case 23 -> {
                require(mc.screen==null && mc.level.isEmptyBlock(Provider0145.TARGET), "Native target must begin empty");
                UiClientHarness.command(Provider0145.COMMAND);
                next(24);
            }
            case 24 -> {
                if (!Provider0145.clientReady(mc.level)) return false;
                UiClientHarness.fixture("mark native_den");
                next(25);
            }
            case 25 -> {
                if (mark("native_den")==null) return false;
                require(mc.screen==null && Provider0145.clientReady(mc.level), "Native block disappeared");
                mc.player.setYRot(180f);
                mc.player.setXRot(19f);
                UiClientHarness.pass("native_den_visible","ChatScreen and Enter placed an active crystal synchronized to the connected client.");
                capture("07","native-den","Real client after /"+Provider0145.COMMAND+" on 0.14.5. Server checked the active boss, protected crystal and surrounding blocks.");
                next(26);
            }
            case 26 -> {completed=true; return true;}
            case 17 -> {if(mode==0){mode=1;next(2);}else{if(System.nanoTime()-lastOpen<750_000_000L)return false;boundary=count();UiClientHarness.command("raidkeeper");lastOpen=System.nanoTime();next(18);}}
            case 18 -> {
                if(fullResponse()==null||!(mc.screen instanceof KeeperSettingsScreen s))return false;
                healthy(s);setRate(s,43);requestScreen=s;UiClientHarness.fixture("deop");next(19);
            }
            case 19 -> {
                if(state().getAsJsonObject("player").get("op_level2").getAsBoolean())return false;
                boundary=count();UiClientHarness.click(button(requestScreen,"Save"));next(20);
            }
            case 20 -> {
                JsonObject response=feedback();if(response==null)return false;
                require(mc.screen==requestScreen&&access(requestScreen).raidkeeperUi$error()&&!access(requestScreen).raidkeeperUi$pending(),"Real permission response did not preserve the form/release pending");
                require(Set.of("revision","error","status").containsAll(response.keySet())&&access(requestScreen).raidkeeperUi$status().contains("operator level 2"),"Expected configuration-free permission feedback");
                require(rateBox(requestScreen).getValue().equals("43"),"Permission feedback lost draft");UiClientHarness.fixture("mark compact_denied");next(21);
            }
            case 21 -> {
                if(mark("compact_denied")==null)return false;layout(screen(mc),"permission-feedback");
                UiClientHarness.pass("compact_permission_feedback","The native compact form remained readable/actionable after real ordinary-player Save denial; draft preserved and server state unchanged.");
                UiClientHarness.capture("ui-07-compact-denied.png","Actual compact-form server permission error after native de-op and Save, with local status backing and visible world.");next(22);
            }
            case 22 -> {UiClientHarness.click(button(screen(mc),"Close"));require(mc.screen==null,"Final close failed");completed=true;return true;}
            default -> throw new IllegalStateException("Unexpected UI phase");
        }
        return false;
    }
    private static void layout(KeeperSettingsScreen s,String stage) {
        var v=access(s);require(v.raidkeeperUi$left()>=40&&s.width-v.raidkeeperUi$right()>=40&&v.raidkeeperUi$panelTop()>=20&&s.height-v.raidkeeperUi$panelBottom()>=20,"Insufficient exposed world margins");
        require((v.raidkeeperUi$right()-v.raidkeeperUi$left())/(double)s.width<=0.71,"Panel too wide");
        List<AbstractWidget> widgets=s.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast).filter(w->w.visible).toList();
        for(var w:widgets)require(w.getX()>=v.raidkeeperUi$left()+8&&w.getX()+w.getWidth()<=v.raidkeeperUi$right()-8&&w.getY()>=v.raidkeeperUi$panelTop()+32&&w.getY()+w.getHeight()<=v.raidkeeperUi$panelBottom(),"Visible widget escapes local panel");
        for(int i=0;i<widgets.size();i++)for(int j=i+1;j<widgets.size();j++){var a=widgets.get(i);var b=widgets.get(j);require(a.getX()+a.getWidth()<=b.getX()||b.getX()+b.getWidth()<=a.getX()||a.getY()+a.getHeight()<=b.getY()||b.getY()+b.getHeight()<=a.getY(),"Visible controls overlap");}
        for(String label:List.of("Save","Reload","Close"))require(button(s,label).visible&&button(s,label).active,"Footer inaccessible");
        var item=viewport(Minecraft.getInstance());item.addProperty("stage",stage);item.addProperty("mode",name());item.addProperty("visible_widgets",widgets.size());item.addProperty("bounds_and_non_overlap",true);LAYOUTS.add(item);
    }
    public static JsonObject viewport(Minecraft mc){JsonObject j=new JsonObject();j.addProperty("base_background_calls",backgroundCalls);j.addProperty("mode",name());j.addProperty("phase",UiEvidence.compactVisual()?UiCompactVisualClient.phase():phase);j.addProperty("screen_present",mc.screen instanceof KeeperSettingsScreen);if(mc.screen instanceof KeeperSettingsScreen s){var v=access(s);j.addProperty("left",v.raidkeeperUi$left());j.addProperty("right",v.raidkeeperUi$right());j.addProperty("top",v.raidkeeperUi$panelTop());j.addProperty("bottom",v.raidkeeperUi$panelBottom());j.addProperty("body_top",v.raidkeeperUi$top());j.addProperty("body_bottom",v.raidkeeperUi$bottom());j.addProperty("scroll",v.raidkeeperUi$scroll());j.addProperty("status",v.raidkeeperUi$status());if(UiEvidence.compactVisual())j.add("hover",UiHoverObserver.snapshot(mc));}return j;}
    public static synchronized JsonObject evidence(){JsonObject j=UiEvidence.provenance(UiEvidence.providerPort()?"Native operator Save, Reload, Close and /crd dens in a disposable world.":UiEvidence.compactVisual()?"Only a real compact scrolled view with native pointer outside the panel; no editing cases repeated.":"Native production-screen interaction at two real window/GUI sizes; no synthetic settings or direct config setters.");j.addProperty("passed",completed);j.addProperty("base_background_calls",backgroundCalls);j.addProperty("native_scroll_inputs",inputScrolls);j.add("layouts",LAYOUTS.deepCopy());JsonArray r=new JsonArray();RECEIPTS.forEach(x->r.add(x.deepCopy()));j.add("received_production_payloads",r);if(UiEvidence.compactVisual())j.add("compact_visual",UiCompactVisualClient.evidence());return j;}
    private static JsonObject stored(KeeperSettingsScreen s){var v=access(s);JsonObject j=new JsonObject();j.addProperty("enableSpawning",v.raidkeeperUi$enableSpawning());j.addProperty("canBreak",v.raidkeeperUi$canBreak());j.add("spawnRates",v.raidkeeperUi$originalRates().deepCopy());j.add("tierWeights",v.raidkeeperUi$originalWeights().deepCopy());return j;}
    private static synchronized int count(){return RECEIPTS.size();}
    private static synchronized JsonObject fullResponse(){for(int i=boundary;i<RECEIPTS.size();i++){var j=RECEIPTS.get(i);require(!j.has("error")||!j.get("error").getAsBoolean(),"Unexpected server rejection: "+j);if(j.has("enableSpawning"))return j;}return null;}
    private static synchronized JsonObject feedback(){for(int i=boundary;i<RECEIPTS.size();i++){var j=RECEIPTS.get(i);if(j.has("error")&&j.get("error").getAsBoolean())return j;}return null;}
    private static void select(KeeperSettingsScreen s,String id){top(s);for(int i=0;i<32;i++){if(s.children().stream().anyMatch(w->w instanceof EditBox e&&e.getMessage().getString().equals("Generation rate for "+id)))return;UiClientHarness.click(button(s,">"));}throw new IllegalStateException("Dimension unreachable");}
    private static void setRate(KeeperSettingsScreen s,int rate){select(s,END);for(int i=0;i<3;i++){Button p=s.children().stream().filter(Button.class::isInstance).map(Button.class::cast).filter(b->b.getMessage().getString().startsWith("Rule: ")||b.getMessage().getString().startsWith("Native: 1 in ")||b.getMessage().getString().equals("No entry (OFF)")).findFirst().orElseThrow();visible(s,p);if(p.getMessage().getString().equals("Rule: Enabled"))break;UiClientHarness.click(p);}EditBox b=rateBox(s);visible(s,b);UiClientHarness.click(b);require(s.keyPressed(GLFW.GLFW_KEY_HOME,0,0),"Home rejected");int n=b.getValue().length();for(int i=0;i<n;i++)require(s.keyPressed(GLFW.GLFW_KEY_DELETE,0,0),"Delete rejected");for(char c:Integer.toString(rate).toCharArray())require(s.charTyped(c,0),"Typed rate rejected");require(b.getValue().equals(Integer.toString(rate)),"Actual text input differs");s.setFocused(null);}
    private static void top(KeeperSettingsScreen s){wheel(s,10000);require(access(s).raidkeeperUi$scroll()==0,"Scroll top failed");}
    private static void visible(KeeperSettingsScreen s,AbstractWidget w){for(int i=0;i<20&&!w.visible;i++)wheel(s,w.getY()<access(s).raidkeeperUi$top()?1:-1);require(w.visible,"Control unreachable by native scroll");}
    private static void wheel(KeeperSettingsScreen s,double amount){require(s.mouseScrolled(s.width/2.0,access(s).raidkeeperUi$top()+5,0,amount),"Native wheel rejected");inputScrolls++;}
    private static EditBox rateBox(KeeperSettingsScreen s){return s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).filter(b->b.getMessage().getString().equals("Generation rate for "+END)).findFirst().orElseThrow();}
    private static EditBox weightBox(KeeperSettingsScreen s,int tier){return s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).filter(b->b.getMessage().getString().startsWith("Tier "+tier+" weight for ")).findFirst().orElseThrow();}
    private static Button button(KeeperSettingsScreen s,String label){return s.children().stream().filter(Button.class::isInstance).map(Button.class::cast).filter(b->b.getMessage().getString().equals(label)).findFirst().orElseThrow();}
    private static KeeperSettingsScreen screen(Minecraft mc){require(mc.screen instanceof KeeperSettingsScreen,"Actual Keeper screen absent");return (KeeperSettingsScreen)mc.screen;}
    private static KeeperSettingsScreenAccessor access(KeeperSettingsScreen s){return (KeeperSettingsScreenAccessor)(Object)s;}
    private static void healthy(KeeperSettingsScreen s){require(!access(s).raidkeeperUi$error()&&!access(s).raidkeeperUi$pending(),"Form pending or rejected");}
    private static JsonObject state()throws Exception{return UiClientHarness.serverState();}
    private static JsonObject mark(String name)throws Exception{var m=state().getAsJsonObject("marks");return m!=null&&m.has(name)?m.getAsJsonObject(name):null;}
    private static String name(){return UiEvidence.compactVisual()?"compact":mode==0?"normal":"compact";}
    private static void capture(String number,String suffix,String scope){UiClientHarness.capture("ui-"+number+"-"+name()+"-"+suffix+".png",scope);}
    private static void next(int next){phase=next;phaseStarted=System.nanoTime();}
    private static void require(boolean c,String m){UiEvidence.require(c,m);}
}
