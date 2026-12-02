package dev.anya.raidkeeper.uitest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.uitest.mixin.WidgetHoverAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;

/** Passive observations only: no field setters, event cancellation or render replacement. */
@EventBusSubscriber(modid = UiTestMod.ID, value = Dist.CLIENT)
public final class UiHoverObserver {
    private static long frame, renderedFrame = -1, renderCalls;
    private static int renderX, renderY, tooltipRequests, tooltipDraws;
    private static KeeperSettingsScreen renderedScreen;
    private static JsonArray hovered = new JsonArray(), hits = new JsonArray(), focused = new JsonArray();

    @SubscribeEvent
    public static void frameStart(RenderFrameEvent.Pre event) {
        if (!UiEvidence.compactVisual()) return;
        frame++;
        tooltipRequests = tooltipDraws = 0;
    }

    @SubscribeEvent
    public static void tooltipRequest(RenderTooltipEvent.Pre event) {
        if (UiEvidence.compactVisual() && Minecraft.getInstance().screen instanceof KeeperSettingsScreen)
            tooltipRequests++;
    }

    @SubscribeEvent
    public static void tooltipDraw(RenderTooltipEvent.Color event) {
        if (UiEvidence.compactVisual() && Minecraft.getInstance().screen instanceof KeeperSettingsScreen)
            tooltipDraws++;
    }

    /** Called at the tail of the real packaged screen's render, with its actual arguments. */
    public static void rendered(KeeperSettingsScreen screen, int mouseX, int mouseY) {
        if (!UiEvidence.compactVisual()) return;
        renderedScreen = screen;
        renderedFrame = frame;
        renderCalls++;
        renderX = mouseX;
        renderY = mouseY;
        hovered = new JsonArray();
        hits = new JsonArray();
        focused = new JsonArray();
        for (var child : screen.children()) {
            if (!(child instanceof AbstractWidget widget) || !widget.visible) continue;
            String name = widget.getMessage().getString();
            if (((WidgetHoverAccessor) widget).raidkeeperUi$isHovered()) hovered.add(name);
            if (widget.isMouseOver(mouseX, mouseY)) hits.add(name);
            if (widget.isFocused()) focused.add(name);
        }
    }

    public static JsonObject snapshot(Minecraft mc) {
        JsonObject value = new JsonObject();
        var window = mc.getWindow();
        var x = BufferUtils.createDoubleBuffer(1);
        var y = BufferUtils.createDoubleBuffer(1);
        GLFW.glfwGetCursorPos(window.getWindow(), x, y);
        double effectiveX = mc.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth();
        double effectiveY = mc.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight();
        value.addProperty("native_x", x.get(0));
        value.addProperty("native_y", y.get(0));
        value.addProperty("window_focused", GLFW.glfwGetWindowAttrib(window.getWindow(), GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE);
        value.addProperty("native_cursor_normal", GLFW.glfwGetInputMode(window.getWindow(), GLFW.GLFW_CURSOR) == GLFW.GLFW_CURSOR_NORMAL);
        value.addProperty("mouse_handler_x", mc.mouseHandler.xpos());
        value.addProperty("mouse_handler_y", mc.mouseHandler.ypos());
        value.addProperty("effective_gui_x", effectiveX);
        value.addProperty("effective_gui_y", effectiveY);
        value.addProperty("render_mouse_x", renderX);
        value.addProperty("render_mouse_y", renderY);
        value.addProperty("frame", frame);
        value.addProperty("rendered_frame", renderedFrame);
        value.addProperty("screen_render_calls", renderCalls);
        boolean current = renderedScreen == mc.screen && mc.screen instanceof KeeperSettingsScreen && renderedFrame == frame;
        value.addProperty("current_render_observed", current);
        value.add("hovered_widgets", hovered.deepCopy());
        value.add("hit_widgets", hits.deepCopy());
        value.add("focused_widgets", focused.deepCopy());
        value.addProperty("tooltip_requests", tooltipRequests);
        value.addProperty("tooltip_draws", tooltipDraws);
        value.addProperty("observer_mutates_rendering", false);
        boolean clear = current && value.get("window_focused").getAsBoolean() && value.get("native_cursor_normal").getAsBoolean()
                && renderX == 12 && renderY == 8
                && Math.abs(effectiveX - 12.0) < 0.1 && Math.abs(effectiveY - 8.0) < 0.1
                && Math.abs(x.get(0) - 36.0) < 0.1 && Math.abs(y.get(0) - 24.0) < 0.1
                && hovered.isEmpty() && hits.isEmpty() && tooltipRequests == 0 && tooltipDraws == 0;
        value.addProperty("clear_at_noninteractive_strip", clear);
        return value;
    }
}
