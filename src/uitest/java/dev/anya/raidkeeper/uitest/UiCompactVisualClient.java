package dev.anya.raidkeeper.uitest;

import com.google.gson.JsonObject;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.uitest.mixin.KeeperSettingsScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;

/** Only the previously tooltip-obscured compact lower-row view; no repeated edit cases. */
public final class UiCompactVisualClient {
    private static int phase, settledFrames;
    private static long phaseStarted;
    private static boolean completed;
    private static JsonObject observation;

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
                UiClientHarness.capture("ui-08-compact-clear-world.png","Unedited world reference for only this compact scrolling follow-up, with its own actual run and JAR provenance.");next(3);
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
                // Ordinary pointer motion after opening, not a renderer/tooltip override.
                GLFW.glfwSetCursorPos(mc.getWindow().getWindow(),4,4);next(5);
            }
            case 5 -> {
                if(++settledFrames<12)return false;
                var x=BufferUtils.createDoubleBuffer(1);var y=BufferUtils.createDoubleBuffer(1);
                GLFW.glfwGetCursorPos(mc.getWindow().getWindow(),x,y);
                require(x.get(0)>=0&&x.get(0)<10&&y.get(0)>=0&&y.get(0)<10,"Native pointer did not leave the panel");
                observation=UiSettingsClient.viewport(mc);observation.addProperty("pointer_x",x.get(0));observation.addProperty("pointer_y",y.get(0));
                observation.addProperty("native_scroll_inputs",7);observation.addProperty("tier7_visible",true);observation.addProperty("footer_accessible",true);observation.addProperty("renderer_overrides",false);
                UiClientHarness.pass("compact_scroll_unhovered","Native wheel/Page Down reached the last tier in the same compact panel; real GLFW pointer moved outside it without suppressing tooltips or changing the renderer.");
                UiClientHarness.capture("ui-09-compact-clear-scrolled.png","Original rendered compact lower tier rows with native pointer outside the panel. Only this prior tooltip-obscured visual condition is retested; no Save/Reload/permission case.");next(6);
            }
            case 6 -> {UiClientHarness.click(button((KeeperSettingsScreen)mc.screen,"Close"));require(mc.screen==null,"Native Close failed");completed=true;return true;}
            default -> throw new IllegalStateException("Unknown compact visual phase");
        }
        return false;
    }

    public static JsonObject evidence(){var j=UiEvidence.provenance("Read-only compact scrolling view only; original successful UI behavior remains attributed to run 46940652663.");j.addProperty("passed",completed);j.addProperty("phase",phase);if(observation!=null)j.add("observation",observation.deepCopy());return j;}
    private static KeeperSettingsScreenAccessor access(KeeperSettingsScreen s){return (KeeperSettingsScreenAccessor)(Object)s;}
    private static Button button(KeeperSettingsScreen s,String label){return s.children().stream().filter(Button.class::isInstance).map(Button.class::cast).filter(b->b.getMessage().getString().equals(label)).findFirst().orElseThrow();}
    private static void next(int value){phase=value;phaseStarted=System.nanoTime();}
    private static void require(boolean value,String message){UiEvidence.require(value,message);}
}
