package dev.anya.raidkeeper.uitest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.tutorial.TutorialSteps;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Automated ordinary UI/key input in a real rendered client connected over localhost. */
@EventBusSubscriber(modid = UiTestMod.ID, value = Dist.CLIENT)
public final class UiClientHarness {
    private static final JsonArray CHECKS = new JsonArray();
    private static final JsonArray CAPTURES = new JsonArray();
    private static final Set<String> CHECK_NAMES = new HashSet<>();
    private static final Set<String> CAPTURE_NAMES = new HashSet<>();
    private static final AtomicBoolean CAPTURE_WRITTEN = new AtomicBoolean();
    private static final AtomicReference<Throwable> CAPTURE_FAILURE = new AtomicReference<>();
    private static JsonObject identity;
    private static JsonObject captureContext;
    private static long start;
    private static long connectedAt;
    private static int phase;
    private static int frames;
    private static String captureName;
    private static String captureScope;
    private static int captureFrames;
    private static boolean captureStarted;
    private static int commandInputs;
    private static int fixtureCommands;
    private static int widgetInputs;
    private static boolean wasConnected;
    private static boolean executingFrame;

    private UiClientHarness() {}

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (!"client".equals(System.getProperty("raidkeeper.uitest.role")) || phase == 99 || executingFrame) return;
        // Native connection/screen transitions can synchronously render another
        // frame. Drive at most one input transition at a time without intercepting
        // Minecraft's own nested rendering or tick behavior.
        executingFrame = true;
        Minecraft minecraft = Minecraft.getInstance();
        if (start == 0) start = System.nanoTime();
        try {
            require(System.nanoTime() - start < 720_000_000_000L, "Connected client fixture exceeded its bounded duration");
            JsonObject serverResult = UiEvidence.read("server-results.json");
            if (serverResult.has("passed") && !serverResult.get("passed").getAsBoolean()) {
                throw new IllegalStateException("Dedicated server fixture failed: " + serverResult.get("error"));
            }
            if (CAPTURE_FAILURE.get() != null) throw new IOException("Original screenshot failed", CAPTURE_FAILURE.get());
            if (captureName != null) {
                processCapture(minecraft);
                return;
            }
            if (phase >= 2 && phase < 90) {
                require(minecraft.level != null && minecraft.player != null && minecraft.getConnection() != null,
                        "The actual multiplayer connection was lost during phase " + phase + ": " + currentScreen(minecraft));
                require(!minecraft.hasSingleplayerServer(), "An integrated server cannot substitute for this dedicated fixture");
            }
            switch (phase) {
                case 0 -> {
                    if (minecraft.getOverlay() != null || minecraft.screen == null) return;
                    identity = UiEvidence.identity("ui-client", KeeperSettingsScreen.class);
                    minecraft.getTutorial().setStep(TutorialSteps.NONE);
                    minecraft.options.pauseOnLostFocus = false;
                    minecraft.options.guiScale().set(2);
                    minecraft.options.renderDistance().set(4);
                    minecraft.options.simulationDistance().set(5);
                    minecraft.options.framerateLimit().set(30);
                    minecraft.resizeDisplay();
                    GLFW.glfwSetCursorPos(minecraft.getWindow().getWindow(), 4, 4);
                    // Accessibility onboarding belongs to the fresh disposable launcher profile.
                    // ConnectScreen below is the normal native multiplayer connection entry point.
                    minecraft.setScreen(new TitleScreen());
                    phase = 1;
                    ConnectScreen.startConnecting(minecraft.screen, minecraft,
                            ServerAddress.parseString(UiEvidence.ADDRESS),
                            new ServerData("Keeper disposable fixture", UiEvidence.ADDRESS, ServerData.Type.OTHER),
                            false, null);
                }
                case 1 -> {
                    if (minecraft.level == null || minecraft.player == null || minecraft.getConnection() == null) return;
                    if (connectedAt == 0) connectedAt = System.nanoTime();
                    if (++frames < 60 || minecraft.getOverlay() != null) return;
                    require(!minecraft.hasSingleplayerServer(), "A native dedicated server connection is required");
                    JsonObject state = serverState();
                    if (!state.has("player") || !state.getAsJsonObject("player").get("present").getAsBoolean()) return;
                    require(state.getAsJsonObject("player").get("real_channel").getAsBoolean()
                                    && !state.getAsJsonObject("player").get("fake_player").getAsBoolean(),
                            "The dedicated server did not observe this real connected player");
                    if (minecraft.screen != null) {
                        // Dismiss a normal first-join modal only through its native Escape input.
                        minecraft.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
                        if (minecraft.screen != null) {
                            require(System.nanoTime() - connectedAt < 45_000_000_000L,
                                    "First-join modal cannot close through native Escape: " + currentScreen(minecraft));
                            return;
                        }
                    }
                    wasConnected = true;
                    pass("real_rendered_client_join", "Native ConnectScreen completed a real localhost multiplayer connection to the dedicated server; both sides loaded the exact packaged beta.4 JAR and no FakePlayer was used.");
                    phase = 2;
                }
                case 2 -> {
                    if (UiSettingsClient.tick(minecraft)) {
                        if(UiEvidence.compactVisual()) pass("compact_scroll_completed", "Only the previously obscured compact lower-row view was captured with the native pointer outside the panel; no prior Save/Reload/permission/gameplay case rerun.");
                        else if (UiEvidence.providerPort()) pass("settings_sequence_completed","Keeper Save, Reload, Close and native /crd dens at 1280x720 with scale 2.");
                        else pass("settings_sequence_completed", "Native settings input completed at normal and compact GUI sizes, with real server Save/Reload acknowledgements and world visibility observations.");
                        phase = 3;
                    }
                }
                case 3 -> { fixture("finish"); phase = 4; }
                case 4 -> {
                    JsonObject result = UiEvidence.read("server-results.json");
                    if (!result.has("passed")) return;
                    require(result.get("passed").getAsBoolean(), "Server did not certify the connected lifecycle");
                    pass("server_independent_completion", UiEvidence.providerPort()?"Independent server checks passed for settings and native den.":UiEvidence.compactVisual()?"Independent server confirmed that the read-only compact visual path left all settings unchanged before shutdown.":"Independent server observations certified this UI-only persistence and permission path before client shutdown.");
                    UiEvidence.write("client-results.json", report(minecraft, true));
                    System.out.println("RAIDKEEPER_UI_CLIENT_PASS");
                    phase = 99;
                    minecraft.stop();
                }
                default -> throw new IllegalStateException("Unexpected connected fixture phase " + phase);
            }
        } catch (Throwable failure) { fail(minecraft, failure); }
        finally { executingFrame = false; }
    }

    /** Actual user command entry: native chat screen and Enter key. */
    public static void command(String command) {
        Minecraft minecraft = Minecraft.getInstance();
        require(minecraft.getConnection() != null && minecraft.player != null, "Command input requires the connected player");
        require(!command.startsWith("/") && command.indexOf('\n') < 0 && command.indexOf('\r') < 0,
                "Expected one command without a leading slash");
        minecraft.setScreen(new ChatScreen("/" + command));
        require(minecraft.screen instanceof ChatScreen, "Native chat screen failed to open");
        require(minecraft.screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0), "Native chat did not accept Enter");
        commandInputs++;
    }

    /** Disposable setup/observation command only; this is never counted as product behavior. */
    public static void fixture(String command) {
        Minecraft minecraft = Minecraft.getInstance();
        require(minecraft.getConnection() != null, "Fixture command requires the real connection");
        require(command.matches("[a-z0-9_ ]{1,100}"), "Unexpected fixture command");
        minecraft.getConnection().sendCommand("keeperfixture " + command);
        fixtureCommands++;
    }

    public static void click(AbstractWidget widget) {
        Minecraft minecraft = Minecraft.getInstance();
        Screen screen = minecraft.screen;
        require(screen != null && widget.visible && widget.active, "The real screen control is not actionable");
        double x = widget.getX() + widget.getWidth() / 2.0;
        double y = widget.getY() + widget.getHeight() / 2.0;
        require(x >= 0 && x < screen.width && y >= 0 && y < screen.height, "Widget input is outside the actual GUI");
        require(screen.mouseClicked(x, y, GLFW.GLFW_MOUSE_BUTTON_LEFT), "The real screen rejected its widget click");
        screen.mouseReleased(x, y, GLFW.GLFW_MOUSE_BUTTON_LEFT);
        widgetInputs++;
    }

    public static JsonObject serverState() throws IOException { return UiEvidence.read("server-state.json"); }

    public static void pass(String id, String scope) {
        require(CHECK_NAMES.add(id), "Repeated connected-client check: " + id);
        JsonObject record = new JsonObject();
        record.addProperty("check", id);
        record.addProperty("status", "passed");
        record.addProperty("scope", scope);
        CHECKS.add(record);
        System.out.println("RAIDKEEPER_UI_CLIENT_CHECK " + id + " " + scope);
    }

    public static void capture(String name, String scope) {
        require(captureName == null && name.matches("[a-z0-9][a-z0-9._-]*\\.png") && CAPTURE_NAMES.add(name),
                "Invalid, repeated or overlapping screenshot request");
        captureName = name;
        captureScope = scope;
        captureFrames = 0;
        captureStarted = false;
        CAPTURE_WRITTEN.set(false);
    }

    private static void processCapture(Minecraft minecraft) throws Exception {
        if (!captureStarted) {
            if (++captureFrames < 4 || minecraft.getOverlay() != null) return;
            if (UiEvidence.compactVisual() && "ui-11-compact-hover-cleared-scrolled.png".equals(captureName))
                UiCompactVisualClient.assertCapture(minecraft);
            Path target = UiEvidence.directory().resolve("screenshots").resolve(captureName);
            require(!Files.exists(target), "An original capture must never be overwritten");
            Files.createDirectories(target.getParent());
            captureContext = viewport(minecraft);
            captureContext.addProperty("screenshot", captureName);
            captureContext.addProperty("scope", captureScope);
            captureContext.addProperty("client_connected", minecraft.getConnection() != null && minecraft.player != null);
            captureContext.addProperty("dimension", minecraft.level == null ? "none" : minecraft.level.dimension().location().toString());
            captureContext.add("observed_server_state", serverState());
            captureStarted = true;
            Screenshot.grab(UiEvidence.directory().toFile(), captureName, minecraft.getMainRenderTarget(), message -> {
                try {
                    require(Files.isRegularFile(target) && Files.size(target) > 33,
                            "Screenshot was not written: " + target.getFileName() + " " + message.getString());
                    CAPTURE_WRITTEN.set(true);
                } catch (Throwable failure) { CAPTURE_FAILURE.set(failure); }
            });
            return;
        }
        if (!CAPTURE_WRITTEN.get()) return;
        Path target = UiEvidence.directory().resolve("screenshots").resolve(captureName);
        captureContext.addProperty("sha256", UiEvidence.sha256(target));
        captureContext.addProperty("bytes", Files.size(target));
        CAPTURES.add(captureContext);
        captureName = null;
        captureScope = null;
        captureContext = null;
        UiEvidence.write("client-progress.json", report(minecraft, false));
    }

    private static JsonObject viewport(Minecraft minecraft) {
        JsonObject result = UiEvidence.provenance("Original rendered hosted viewport");
        result.add("ui", UiSettingsClient.viewport(minecraft));
        result.addProperty("framebuffer_width", minecraft.getWindow().getWidth());
        result.addProperty("framebuffer_height", minecraft.getWindow().getHeight());
        result.addProperty("gui_width", minecraft.getWindow().getGuiScaledWidth());
        result.addProperty("gui_height", minecraft.getWindow().getGuiScaledHeight());
        result.addProperty("gui_scale", minecraft.getWindow().getGuiScale());
        result.addProperty("screen_class", currentScreen(minecraft));
        return result;
    }

    private static String currentScreen(Minecraft minecraft) {
        return minecraft.screen == null ? "none" : minecraft.screen.getClass().getName();
    }

    private static JsonObject report(Minecraft minecraft, boolean passed) {
        JsonObject result = UiEvidence.provenance("Actual rendered Minecraft client connected to a disposable localhost dedicated server. Automated normal chat, widget, keybinding and native interaction inputs; real production packets. No synthetic settings snapshots or FakePlayers. Fixture setup supplies only a disposable landmark scene, identity and roles; no raids or previous gameplay cases are rerun.");
        result.addProperty("passed", passed);
        result.addProperty("phase", phase);
        result.addProperty("world_opened", wasConnected);
        result.addProperty("server_connected", wasConnected);
        result.addProperty("integrated_server", minecraft.hasSingleplayerServer());
        result.addProperty("synthetic_settings", false);
        if(UiEvidence.compactVisual())result.addProperty("scope", "Focused compact-scroll visual follow-up using the unchanged packaged beta.4 JAR. No previous Save, Reload, permission or gameplay cases execute. Prior beta.3 results retain run 46940652663 provenance.");
        if(UiEvidence.providerPort()) result.addProperty("scope","Rendered beta.4 operator using production chat and widgets on a loopback dedicated server with Raid Dens 0.14.5.");
        result.addProperty("command_inputs", commandInputs);
        result.addProperty("fixture_setup_commands", fixtureCommands);
        result.addProperty("settings_widget_inputs", widgetInputs);
        result.add("runtime_identity", identity);
        result.add("checks", CHECKS.deepCopy());
        result.add("scenarios", CAPTURES.deepCopy());
        result.add("settings", UiSettingsClient.evidence());
        result.add("viewport", viewport(minecraft));
        return result;
    }

    private static void fail(Minecraft minecraft, Throwable failure) {
        failure.printStackTrace();
        try {
            JsonObject result = report(minecraft, false);
            result.addProperty("error", failure.toString());
            result.add("last_server_state", serverState());
            UiEvidence.write("client-results.json", result);
        } catch (Throwable writeFailure) { writeFailure.printStackTrace(); }
        System.err.println("RAIDKEEPER_UI_CLIENT_FAIL " + failure);
        phase = 99;
        minecraft.stop();
    }

    public static void require(boolean condition, String message) { UiEvidence.require(condition, message); }
}
