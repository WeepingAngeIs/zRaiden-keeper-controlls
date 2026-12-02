package dev.anya.raidkeeper.uitest;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.uitest.mixin.KeeperSettingsScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;

/** Only the previously tooltip-obscured compact lower-row view; no repeated edit cases. */
public final class UiCompactVisualClient {
    private static int phase, settledFrames, clearFrames, pointerMoves;
    private static long phaseStarted, clearStarted;
    private static boolean completed;
    private static boolean focusRequested;
    private static JsonObject observation;
    private static final JsonArray HOVER_TRACE = new JsonArray();

    public static int phase() { return phase; }

    public static boolean tick(Minecraft mc) throws Exception {
        if(completed)return true;
        if(phaseStarted==0)phaseStarted=System.nanoTime();
        require(System.nanoTime()-phaseStarted<120_000_000_000L,"Compact visual phase stalled: "+phase);
        require(UiSettingsClient.viewport(mc).get("base_background_calls").getAsInt()==0,"Vanilla full-screen background was invoked");
        switch(phase) {
            case 0 -> { UiClientHarness.fixture("prepare");next(1); }
            case 1 -> {
                if(!UiClientHarness.serverState().get("prepared").getAsBoolean()||System.nanoTime()-phaseStarted<30_000_000_000L)return false;
                require(mc.screen==null&&mc.player.getY()>199,"Owned world not ready");
                GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),960,720);
                mc.options.guiScale().set(3);mc.resizeDisplay();next(2);
            }
            case 2 -> {
                mc.resizeDisplay();
                if(mc.getWindow().getWidth()!=960||mc.getWindow().getHeight()!=720||mc.getWindow().getGuiScale()!=3.0)return false;
                UiClientHarness.capture("ui-10-compact-hover-world.png","Original same-run world reference for the single corrected compact hover case.");next(3);
            }
            case 3 -> {UiClientHarness.command("raidkeeper");next(4);}
            case 4 -> {
                if(!(mc.screen instanceof KeeperSettingsScreen s))return false;
                var v=access(s);var stored=UiClientHarness.serverState().getAsJsonObject("controls").getAsJsonObject("stored");
                require(!v.raidkeeperUi$error()&&!v.raidkeeperUi$pending()&&v.raidkeeperUi$originalRates().equals(stored.getAsJsonObject("spawnRates"))&&v.raidkeeperUi$originalWeights().equals(stored.getAsJsonObject("tierWeights")),"Native server snapshot differs");
                require(s.mouseScrolled(s.width/2.0,v.raidkeeperUi$top()+5,0,-1),"Native wheel rejected");
                for(int i=0;i<6;i++)require(s.keyPressed(GLFW.GLFW_KEY_PAGE_DOWN,0,0),"Native Page Down rejected");
                require(s.children().stream().anyMatch(w->w instanceof EditBox e&&e.visible&&e.getMessage().getString().startsWith("Tier 7 weight for ")),"Last tier is not visible");
                for(String label:new String[]{"Save","Reload","Close"})require(button(s,label).visible&&button(s,label).active,"Footer not accessible");
                require(s.width==320&&s.height==240&&v.raidkeeperUi$left()==48&&v.raidkeeperUi$right()==272&&v.raidkeeperUi$panelTop()==24&&v.raidkeeperUi$panelBottom()==216,"Compact layout changed from the successful original");
                next(5);
            }
            case 5 -> {
                if(++settledFrames<3)return false;
                if(!focusRequested){GLFW.glfwFocusWindow(mc.getWindow().getWindow());focusRequested=true;return false;}
                require(System.nanoTime()-phaseStarted<5_000_000_000L,"Native fixture window did not become focused");
                if(GLFW.glfwGetWindowAttrib(mc.getWindow().getWindow(),GLFW.GLFW_FOCUSED)!=GLFW.GLFW_TRUE)return false;
                require(GLFW.glfwGetInputMode(mc.getWindow().getWindow(),GLFW.GLFW_CURSOR)==GLFW.GLFW_CURSOR_NORMAL,"Keeper screen did not release the native cursor");
                trace(mc,"before_native_motion");
                // The diagnosed GLFW setters did not reach Minecraft's native input.
                // The separate pinned-JDK helper now delivers OS motion in this Xvfb.
                // No game mouse-handler, widget, focus or tooltip state is written.
                move(mc,8,8);settledFrames=0;next(6);
            }
            case 6 -> {
                if(++settledFrames<3)return false;
                require(System.nanoTime()-phaseStarted<5_000_000_000L,"First native OS pointer request was not acknowledged");
                var ack=UiEvidence.read("native-pointer-result.json");
                if(!ack.has("sequence")||ack.get("sequence").getAsInt()!=1)return false;
                trace(mc,"after_first_native_motion");
                move(mc,12,8);next(7);
            }
            case 7 -> {
                JsonObject hover=UiHoverObserver.snapshot(mc);
                require(System.nanoTime()-phaseStarted<15_000_000_000L,"Native hover did not clear in 15 seconds: "+hover);
                if(!hover.get("clear_at_noninteractive_strip").getAsBoolean()){clearFrames=0;clearStarted=0;return false;}
                if(clearStarted==0)clearStarted=System.nanoTime();
                if(++clearFrames<12||System.nanoTime()-clearStarted<750_000_000L)return false;
                trace(mc,"stable_effective_hover_clear");
                assertCapture(mc);
                observation=UiSettingsClient.viewport(mc);
                observation.addProperty("native_pointer_moves",pointerMoves);
                observation.addProperty("native_input_delivery","jdk21_robot_native_queue");
                observation.addProperty("clear_frames",clearFrames);
                observation.addProperty("clear_for_ms",(System.nanoTime()-clearStarted)/1_000_000L);
                observation.addProperty("native_scroll_inputs",7);observation.addProperty("tier7_visible",true);observation.addProperty("footer_accessible",true);observation.addProperty("renderer_overrides",false);
                UiClientHarness.pass("compact_native_hover_cleared","Actual rendered GUI coordinates agree with the native mouse handler at the noninteractive strip; no hovered/hit widget or tooltip request/draw remains after settling. No rendering or tooltip suppression.");
                UiClientHarness.capture("ui-11-compact-hover-cleared-scrolled.png","Original compact scrolled frame after native pointer movement, effective GUI/render-coordinate agreement, no hovered widget and cleared tooltip. Only the unresolved compact case executes.");next(8);
            }
            case 8 -> {UiClientHarness.click(button((KeeperSettingsScreen)mc.screen,"Close"));require(mc.screen==null,"Native Close failed");completed=true;return true;}
            default -> throw new IllegalStateException("Unknown compact visual phase");
        }
        return false;
    }

    public static JsonObject evidence(){var j=UiEvidence.provenance("Only the unresolved compact scrolled hover state; previous successful cases retain their actual provenance.");j.addProperty("passed",completed);j.addProperty("phase",phase);j.addProperty("native_pointer_moves",pointerMoves);j.add("hover_trace",HOVER_TRACE.deepCopy());j.add("latest_hover",UiHoverObserver.snapshot(Minecraft.getInstance()));if(observation!=null)j.add("observation",observation.deepCopy());return j;}
    public static void assertCapture(Minecraft mc){require(pointerMoves==2&&clearFrames>=12&&clearStarted!=0&&System.nanoTime()-clearStarted>=750_000_000L&&UiHoverObserver.snapshot(mc).get("clear_at_noninteractive_strip").getAsBoolean(),"Rendered hover changed before original screenshot: "+UiHoverObserver.snapshot(mc));}
    private static void move(Minecraft mc,int guiX,int guiY)throws Exception{var w=mc.getWindow();var x=BufferUtils.createIntBuffer(1);var y=BufferUtils.createIntBuffer(1);GLFW.glfwGetWindowPos(w.getWindow(),x,y);var request=new JsonObject();request.addProperty("sequence",++pointerMoves);request.addProperty("screen_x",x.get(0)+(int)Math.round(guiX*(double)w.getScreenWidth()/w.getGuiScaledWidth()));request.addProperty("screen_y",y.get(0)+(int)Math.round(guiY*(double)w.getScreenHeight()/w.getGuiScaledHeight()));request.addProperty("window_x",x.get(0));request.addProperty("window_y",y.get(0));request.addProperty("window_width",w.getScreenWidth());request.addProperty("window_height",w.getScreenHeight());UiEvidence.write("native-pointer-request.json",request);}
    private static void trace(Minecraft mc,String stage){var value=UiHoverObserver.snapshot(mc);value.addProperty("stage",stage);HOVER_TRACE.add(value);}
    private static KeeperSettingsScreenAccessor access(KeeperSettingsScreen s){return (KeeperSettingsScreenAccessor)(Object)s;}
    private static Button button(KeeperSettingsScreen s,String label){return s.children().stream().filter(Button.class::isInstance).map(Button.class::cast).filter(b->b.getMessage().getString().equals(label)).findFirst().orElseThrow();}
    private static void next(int value){phase=value;phaseStarted=System.nanoTime();}
    private static void require(boolean value,String message){UiEvidence.require(value,message);}
}
