package dev.anya.raidkeeper.visualtest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.verification.PackagedRuntimeProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Render the production screen in a disposable hosted Minecraft client.
 * No world is opened, no server is connected, and Save/Reload are never invoked.
 * The JSON values below are deliberately synthetic layout fixtures, not a preset.
 */
@EventBusSubscriber(modid = KeeperVisualTestMod.ID, value = Dist.CLIENT)
public final class KeeperVisualFixtures {
    private static final boolean ENABLED = Boolean.getBoolean("raidkeeper.visualtest");
    private static final List<Integer> NATIVE_WEIGHTS = List.of(9, 15, 25, 25, 20, 5, 1);
    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("01-roomy-overworld-top", 960, 600, 2, 2, "minecraft:overworld", View.TOP, false, false),
            new Scenario("02-roomy-overworld-weights", 960, 600, 2, 2, "minecraft:overworld", View.BOTTOM, false, false),
            // Vanilla clamps a requested scale of 3 to 2 at 640x480 (320x240 minimum GUI).
            new Scenario("03-compact-end-controls", 640, 480, 3, 2, "minecraft:the_end", View.CONTROLS, false, false),
            new Scenario("04-compact-absent-aether-controls", 640, 480, 3, 2, "aether:the_aether", View.CONTROLS, false, false),
            new Scenario("05-compact-absent-aether-weights", 640, 480, 3, 2, "aether:the_aether", View.BOTTOM, false, false),
            // This window is large enough to exercise an actual effective scale of 3.
            new Scenario("06-scale3-absent-starlight-controls", 960, 720, 3, 3, "eternal_starlight:starlight", View.CONTROLS, false, false),
            new Scenario("07-scale3-native-weights-error", 960, 720, 3, 3, "eternal_starlight:starlight", View.BOTTOM, true, false),
            new Scenario("08-scale3-overworld-native-rate", 960, 720, 3, 3, "minecraft:overworld", View.CONTROLS, false, true),
            new Scenario("09-scale3-overworld-native-weights", 960, 720, 3, 3, "minecraft:overworld", View.BOTTOM, false, true));
    private static final JsonArray RESULTS = new JsonArray();
    private static final AtomicBoolean CAPTURE_FINISHED = new AtomicBoolean();
    private static final AtomicReference<Throwable> CAPTURE_FAILURE = new AtomicReference<>();
    private static long started;
    private static int scenarioIndex;
    private static int stage;
    private static int frames;
    private static List<Rectangle> initialFooter;

    private KeeperVisualFixtures() {}

    @SubscribeEvent
    public static void afterFrame(RenderFrameEvent.Post event) {
        if (!ENABLED || stage == 99) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (started == 0) started = System.nanoTime();
        try {
            require(System.nanoTime() - started < 360_000_000_000L, "Hosted visual fixtures timed out");
            require(minecraft.level == null && minecraft.player == null && minecraft.getConnection() == null,
                    "Visual fixtures must stay disconnected and must not open a world");
            Throwable captureFailure = CAPTURE_FAILURE.get();
            if (captureFailure != null) throw new IOException("Screenshot writer failed", captureFailure);
            Scenario scenario = SCENARIOS.get(scenarioIndex);
            switch (stage) {
                case 0 -> {
                    if (minecraft.getOverlay() != null || minecraft.screen == null) return;
                    PackagedRuntimeProbe.capture("visual", KeeperSettingsScreen.class);
                    minecraft.getTutorial().setStep(TutorialSteps.NONE);
                    // A fresh options directory may show accessibility onboarding first.
                    // Establish a normal title parent after resource loading has completed.
                    minecraft.setScreen(new TitleScreen());
                    advance(1);
                }
                case 1 -> {
                    if (++frames < 12 || minecraft.getOverlay() != null) return;
                    GLFW.glfwSetWindowSize(minecraft.getWindow().getWindow(), scenario.windowWidth, scenario.windowHeight);
                    GLFW.glfwSetCursorPos(minecraft.getWindow().getWindow(), 4, 4);
                    advance(2);
                }
                case 2 -> {
                    frames++;
                    // Window resizing is asynchronous. The guiScale option validates against
                    // the current framebuffer, so setting 3 while the old 640x480 window is
                    // still active can clamp the stored option to 2 permanently.
                    if (minecraft.getWindow().getWidth() != scenario.windowWidth
                            || minecraft.getWindow().getHeight() != scenario.windowHeight) {
                        require(frames < 180, "Framebuffer did not resize: " + scenario.name + " " + observedViewport(minecraft));
                        return;
                    }
                    if (frames < 12) return;
                    minecraft.options.guiScale().set(scenario.requestedScale);
                    minecraft.resizeDisplay();
                    advance(6);
                }
                case 6 -> {
                    frames++;
                    if (minecraft.getWindow().getGuiScaledWidth() != scenario.windowWidth / scenario.effectiveScale
                            || minecraft.getWindow().getGuiScaledHeight() != scenario.windowHeight / scenario.effectiveScale
                            || minecraft.getWindow().getGuiScale() != scenario.effectiveScale) {
                        require(frames < 180, "GUI scale did not settle: " + scenario.name + " " + observedViewport(minecraft));
                        if (frames % 12 == 0) {
                            minecraft.options.guiScale().set(scenario.requestedScale);
                            minecraft.resizeDisplay();
                        }
                        return;
                    }
                    if (frames < 12) return;
                    JsonObject snapshot = snapshot(scenario.error, scenario.nativeOverworldDefaults);
                    if (scenario.nativeOverworldDefaults) {
                        require(!snapshot.getAsJsonObject("spawnRates").has("minecraft:overworld")
                                        && !snapshot.getAsJsonObject("tierWeights").has("minecraft:overworld"),
                                "Native Overworld visual fixture must omit both raw Overworld entries");
                    }
                    minecraft.setScreen(new KeeperSettingsScreen(snapshot, new TitleScreen()));
                    advance(3);
                }
                case 3 -> {
                    if (++frames < 12) return;
                    KeeperSettingsScreen screen = screen(minecraft);
                    selectDimension(screen, scenario.dimension);
                    initialFooter = footer(screen);
                    if (scenario.view != View.TOP) {
                        double amount = scenario.view == View.BOTTOM ? -10_000 : -3;
                        require(screen.mouseScrolled(screen.width / 2.0, 55, 0, amount), "Screen rejected a body scroll");
                    }
                    screen.setFocused(null);
                    advance(4);
                }
                case 4 -> {
                    if (++frames < 12) return;
                    JsonObject checked = checkLayout(minecraft, scenario);
                    checked.addProperty("screenshot", scenario.name + ".png");
                    RESULTS.add(checked);
                    capture(minecraft, scenario.name + ".png");
                    advance(5);
                }
                case 5 -> {
                    if (!CAPTURE_FINISHED.get()) return;
                    if (++scenarioIndex < SCENARIOS.size()) advance(1);
                    else finish(minecraft);
                }
                default -> throw new IllegalStateException("Unexpected visual fixture stage " + stage);
            }
        } catch (Throwable failure) {
            fail(minecraft, failure);
        }
    }

    private static KeeperSettingsScreen screen(Minecraft minecraft) {
        require(minecraft.screen instanceof KeeperSettingsScreen, "Production settings screen is missing");
        return (KeeperSettingsScreen) minecraft.screen;
    }

    private static void selectDimension(KeeperSettingsScreen screen, String id) {
        for (int count = 0; count < 8; count++) {
            if (rateBox(screen, id) != null) return;
            Button next = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> button.getMessage().getString().equals(">")).findFirst().orElseThrow();
            require(next.active && next.visible, "Dimension navigation is inaccessible");
            double x = next.getX() + next.getWidth() / 2.0;
            double y = next.getY() + next.getHeight() / 2.0;
            require(screen.mouseClicked(x, y, 0), "Dimension navigation rejected a click");
            screen.mouseReleased(x, y, 0);
        }
        throw new IllegalStateException("Dimension fixture not reachable: " + id);
    }

    private static EditBox rateBox(Screen screen, String id) {
        return screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> box.getMessage().getString().equals("Generation rate for " + id)).findFirst().orElse(null);
    }

    private static JsonObject checkLayout(Minecraft minecraft, Scenario scenario) throws ReflectiveOperationException {
        KeeperSettingsScreen screen = screen(minecraft);
        require(screen.width == scenario.windowWidth / scenario.effectiveScale
                && screen.height == scenario.windowHeight / scenario.effectiveScale, "Incorrect effective GUI size");
        require(footer(screen).equals(initialFooter), "Save/Reload/Close moved while the content scrolled");
        List<Rectangle> rectangles = new ArrayList<>();
        int visibleInputs = 0;
        int visibleWidgets = 0;
        for (var child : screen.children()) {
            if (!(child instanceof AbstractWidget widget) || !widget.visible) continue;
            String label = widget.getMessage().getString();
            require(widget.getWidth() > 0 && widget.getHeight() > 0 && widget.getX() >= 0 && widget.getY() >= 0
                            && widget.getX() + widget.getWidth() <= screen.width
                            && widget.getY() + widget.getHeight() <= screen.height,
                    "Visible widget is clipped by the window: " + label);
            Rectangle current = rectangle(widget);
            for (Rectangle previous : rectangles)
                require(!current.intersects(previous), "Visible widgets overlap: " + previous.label + " / " + label);
            rectangles.add(current);
            visibleWidgets++;
            if (widget instanceof EditBox) visibleInputs++;
        }
        EditBox rate = rateBox(screen, scenario.dimension);
        require(rate != null, "Selected dimension was not retained");
        if (scenario.view == View.CONTROLS) {
            require(rate.visible, "Dimension generation input was not revealed by scrolling");
            boolean expectedEnabled = scenario.dimension.equals("aether:the_aether");
            require(rate.active == expectedEnabled, "Generation input does not match the fixture's enabled/disabled policy");
        }
        if (scenario.view == View.BOTTOM) {
            Button tierMode = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> button.getMessage().getString().equals("Native")
                            || button.getMessage().getString().equals("Override")).findFirst().orElseThrow();
            require(tierMode.visible && tierMode.active, "Native/Override control is clipped at the bottom scroll");
            for (int tier = 1; tier <= 7; tier++) {
                String label = "Tier " + tier + " weight for " + scenario.dimension;
                EditBox weight = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                        .filter(box -> box.getMessage().getString().equals(label)).findFirst().orElseThrow();
                require(weight.visible, "Tier weight is unreachable at the bottom: " + tier);
                require(weight.active == (!scenario.nativeOverworldDefaults
                                && !scenario.dimension.equals("eternal_starlight:starlight")),
                        "Native/override input state is incorrect");
                if (scenario.dimension.equals("eternal_starlight:starlight"))
                    require(Double.parseDouble(weight.getValue()) == 8 - tier,
                            "Native weights must display the customized 0.14.2 Overworld fallback");
            }
        }
        boolean nativeRateVisible = false;
        boolean nativeWeightsVisible = true;
        if (scenario.nativeOverworldDefaults) {
            Button nativeRate = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> button.getMessage().getString().equals("Native: 1 in 256"))
                    .findFirst().orElseThrow(() -> new IllegalStateException("Omitted Overworld rate did not display Native: 1 in 256"));
            nativeRateVisible = nativeRate.visible;
            require(!rate.active && rate.getValue().equals("256"), "Native Overworld rate must be read-only and show 256");
            if (scenario.view == View.CONTROLS)
                require(nativeRate.visible && rate.visible, "Native Overworld rate controls are not visible in their capture");
            for (int tier = 1; tier <= 7; tier++) {
                String label = "Tier " + tier + " weight for minecraft:overworld";
                EditBox weight = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                        .filter(box -> box.getMessage().getString().equals(label)).findFirst().orElseThrow();
                require(!weight.active && Double.parseDouble(weight.getValue()) == NATIVE_WEIGHTS.get(tier - 1),
                        "Omitted Overworld weights must display native defaults without editable inputs: tier " + tier);
                nativeWeightsVisible &= weight.visible;
            }
            if (scenario.view == View.BOTTOM)
                require(screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                                .anyMatch(button -> button.visible && button.getMessage().getString().equals("Native")),
                        "Native weight mode is not visible in the native-default weights capture");
        }
        double scroll = number(screen, "scroll").doubleValue();
        require(scenario.view == View.TOP ? scroll == 0 : scroll > 0, "Requested scroll view was not reached");
        JsonObject result = new JsonObject();
        result.addProperty("name", scenario.name);
        result.addProperty("requestedWindowWidth", scenario.windowWidth);
        result.addProperty("requestedWindowHeight", scenario.windowHeight);
        result.addProperty("actualFramebufferWidth", minecraft.getWindow().getWidth());
        result.addProperty("actualFramebufferHeight", minecraft.getWindow().getHeight());
        result.addProperty("requestedGuiScale", scenario.requestedScale);
        result.addProperty("effectiveGuiScale", minecraft.getWindow().getGuiScale());
        result.addProperty("guiWidth", screen.width);
        result.addProperty("guiHeight", screen.height);
        result.addProperty("dimension", scenario.dimension);
        result.addProperty("optionalDimensionAbsent", scenario.dimension.startsWith("aether:") || scenario.dimension.startsWith("eternal_starlight:"));
        result.addProperty("view", scenario.view.name());
        result.addProperty("scroll", scroll);
        result.addProperty("visibleWidgets", visibleWidgets);
        result.addProperty("visibleInputs", visibleInputs);
        result.addProperty("footerStayedFixed", true);
        result.addProperty("syntheticErrorAndRestartWarning", scenario.error);
        result.addProperty("nativeOverworldEntriesOmitted", scenario.nativeOverworldDefaults);
        if (scenario.nativeOverworldDefaults) {
            result.addProperty("nativeDefaultRate", 256);
            result.addProperty("nativeRateCaption", "Native: 1 in 256");
            result.addProperty("nativeRateCaptionVisible", nativeRateVisible);
            result.addProperty("nativeDefaultWeightsReadOnly", true);
            result.addProperty("allNativeDefaultWeightsVisible", nativeWeightsVisible);
            result.add("nativeDefaultWeights", nativeWeights());
        }
        return result;
    }

    private static List<Rectangle> footer(Screen screen) {
        List<Rectangle> result = new ArrayList<>();
        for (String label : List.of("Save", "Reload", "Close")) {
            Button button = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(widget -> widget.getMessage().getString().equals(label)).findFirst().orElseThrow();
            require(button.visible && button.active, "Fixed footer action is inaccessible: " + label);
            result.add(rectangle(button));
        }
        return List.copyOf(result);
    }

    private static Rectangle rectangle(AbstractWidget widget) {
        return new Rectangle(widget.getX(), widget.getY(), widget.getX() + widget.getWidth(),
                widget.getY() + widget.getHeight(), widget.getMessage().getString());
    }

    private static Number number(Object target, String name) throws ReflectiveOperationException {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (Number) field.get(target);
    }

    private static void capture(Minecraft minecraft, String name) throws IOException {
        Path screenshot = minecraft.gameDirectory.toPath().resolve("screenshots").resolve(name);
        Files.createDirectories(screenshot.getParent());
        Files.deleteIfExists(screenshot);
        CAPTURE_FINISHED.set(false);
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(), message -> {
            try {
                require(Files.isRegularFile(screenshot) && Files.size(screenshot) > 0,
                        "Screenshot was not written: " + name + " (" + message.getString() + ")");
                CAPTURE_FINISHED.set(true);
            } catch (Throwable failure) {
                CAPTURE_FAILURE.set(failure);
            }
        });
    }

    private static void finish(Minecraft minecraft) throws IOException {
        screen(minecraft).onClose();
        require(minecraft.screen instanceof TitleScreen, "Closing the editor did not restore its parent");
        JsonObject result = result(true);
        result.addProperty("closeRestoredParent", true);
        writeResult(minecraft, result);
        System.out.println("RAIDKEEPER_VISUAL_FIXTURES_PASS " + result);
        stage = 99;
        minecraft.stop();
    }

    private static void fail(Minecraft minecraft, Throwable failure) {
        JsonObject result = result(false);
        result.addProperty("stage", stage);
        result.addProperty("scenarioIndex", scenarioIndex);
        result.addProperty("failure", failure.toString());
        result.add("observedViewport", observedViewport(minecraft));
        if (scenarioIndex >= 0 && scenarioIndex < SCENARIOS.size()) {
            Scenario scenario = SCENARIOS.get(scenarioIndex);
            result.addProperty("requestedWindowWidth", scenario.windowWidth);
            result.addProperty("requestedWindowHeight", scenario.windowHeight);
            result.addProperty("requestedGuiScale", scenario.requestedScale);
            result.addProperty("expectedEffectiveGuiScale", scenario.effectiveScale);
        }
        stage = 99;
        System.err.println("RAIDKEEPER_VISUAL_FIXTURES_FAIL " + result);
        failure.printStackTrace();
        try { writeResult(minecraft, result); }
        catch (IOException writeFailure) { writeFailure.printStackTrace(); }
        System.exit(1);
    }

    private static JsonObject result(boolean passed) {
        JsonObject result = new JsonObject();
        result.addProperty("passed", passed);
        result.addProperty("fixtureOnly", true);
        result.addProperty("syntheticSettings", true);
        result.addProperty("worldOpened", false);
        result.addProperty("serverConnected", false);
        result.addProperty("networkActionsInvoked", 0);
        result.add("runtime_identity", PackagedRuntimeProbe.latest());
        result.addProperty("scope", "Production screen layout only; not evidence of permissions, persistence, generation, protection or raid behavior.");
        result.add("scenarios", RESULTS);
        return result;
    }

    private static JsonObject observedViewport(Minecraft minecraft) {
        JsonObject observed = new JsonObject();
        observed.addProperty("framebufferWidth", minecraft.getWindow().getWidth());
        observed.addProperty("framebufferHeight", minecraft.getWindow().getHeight());
        observed.addProperty("guiWidth", minecraft.getWindow().getGuiScaledWidth());
        observed.addProperty("guiHeight", minecraft.getWindow().getGuiScaledHeight());
        observed.addProperty("effectiveGuiScale", minecraft.getWindow().getGuiScale());
        observed.addProperty("configuredGuiScale", minecraft.options.guiScale().get());
        observed.addProperty("screen", minecraft.screen == null ? "none" : minecraft.screen.getClass().getName());
        return observed;
    }

    private static void writeResult(Minecraft minecraft, JsonObject result) throws IOException {
        Path path = minecraft.gameDirectory.toPath().resolve("visual-fixtures-result.json");
        Files.createDirectories(path.getParent());
        Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
    }

    private static JsonObject snapshot(boolean error, boolean nativeOverworldDefaults) {
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("revision", "synthetic-visual-fixture-not-a-server-revision");
        snapshot.addProperty("enableSpawning", true);
        snapshot.addProperty("canBreak", error);
        snapshot.addProperty("restartRequired", error);
        snapshot.addProperty("error", error);
        snapshot.addProperty("status", error
                ? "Layout fixture: example server validation error. No setting was saved; review this dimension and reload saved values before trying again."
                : "Layout fixture only · disconnected · synthetic settings");
        JsonObject rates = new JsonObject();
        if (!nativeOverworldDefaults) rates.addProperty("minecraft:overworld", 37);
        rates.addProperty("minecraft:the_end", 0);
        rates.addProperty("aether:the_aether", 83);
        snapshot.add("spawnRates", rates);
        JsonObject weights = new JsonObject();
        if (!nativeOverworldDefaults) weights.add("minecraft:overworld", weights(7, 6, 5, 4, 3, 2, 1));
        weights.add("aether:the_aether", weights(1, 2, 3, 4, 5, 6, 7));
        snapshot.add("tierWeights", weights);
        JsonArray dimensions = new JsonArray();
        dimensions.add(dimension("minecraft:overworld", true, 17, rates, weights));
        dimensions.add(dimension("minecraft:the_end", true, 0, rates, weights));
        dimensions.add(dimension("aether:the_aether", false, 0, rates, weights));
        dimensions.add(dimension("eternal_starlight:starlight", false, 0, rates, weights));
        snapshot.add("dimensions", dimensions);
        return snapshot;
    }

    private static JsonObject dimension(String id, boolean present, int biomes, JsonObject rates, JsonObject weights) {
        JsonObject dimension = new JsonObject();
        dimension.addProperty("id", id);
        dimension.addProperty("present", present);
        dimension.addProperty("supportedBiomeCount", biomes);
        int nativeRate = id.equals("minecraft:overworld") ? 256 : 0;
        dimension.addProperty("nativeDefaultRate", nativeRate);
        dimension.add("nativeDefaultWeights", nativeWeights());
        dimension.addProperty("hasRate", rates.has(id));
        dimension.addProperty("rate", rates.has(id) ? rates.get(id).getAsInt() : nativeRate);
        dimension.addProperty("weightsExplicit", weights.has(id));
        dimension.add("weights", weights.has(id) ? weights.get(id).deepCopy()
                : weights.has("minecraft:overworld") ? weights.get("minecraft:overworld").deepCopy() : nativeWeights());
        return dimension;
    }

    private static JsonArray weights(int... values) {
        JsonArray array = new JsonArray();
        for (int value : values) array.add(value);
        return array;
    }

    private static JsonArray nativeWeights() {
        JsonArray array = new JsonArray();
        NATIVE_WEIGHTS.forEach(array::add);
        return array;
    }

    private static void advance(int next) { stage = next; frames = 0; }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private enum View { TOP, CONTROLS, BOTTOM }
    private record Scenario(String name, int windowWidth, int windowHeight, int requestedScale,
                            int effectiveScale, String dimension, View view, boolean error, boolean nativeOverworldDefaults) {}
    private record Rectangle(int x, int y, int right, int bottom, String label) {
        boolean intersects(Rectangle other) {
            return x < other.right && right > other.x && y < other.bottom && bottom > other.y;
        }
    }
}
