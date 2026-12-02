package dev.anya.raidkeeper.coexistclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.anya.raidkeeper.coexist.CoexistEvidence;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;
import tschipp.carryon.client.keybinds.CarryOnKeybinds;
import tschipp.carryon.common.carry.CarryOnDataManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Normal native chat, key mapping and mouse-use inputs. No Keeper classes or payloads exist here. */
@EventBusSubscriber(modid = CoexistClientMod.ID, value = Dist.CLIENT)
public final class CoexistClient {
    private static final String[] ACTIONS = {"protected_ordinary", "protected_operator", "unprotected_native", "adventure", "chest_open", "chest_pickup", "chest_place", "placed_open"};
    private static final String[] SCREENSHOTS = {"carry-01-ordinary-protected.png", "carry-02-operator-protected.png", "carry-03-native-exclusion.png", "carry-04-adventure-protected.png", "carry-05-ordinary-chest-open.png", "carry-06-native-chest-carried.png", "carry-07-native-chest-placed.png", "carry-08-preserved-chest-inventory.png"};
    private static final JsonArray CHECKS = new JsonArray(), CAPTURES = new JsonArray();
    private static final List<Chat> CHATS = new ArrayList<>();
    private static final Set<String> CAPTURE_NAMES = new HashSet<>();
    private static final AtomicBoolean CAPTURE_WRITTEN = new AtomicBoolean();
    private static final AtomicReference<Throwable> CAPTURE_FAILURE = new AtomicReference<>();
    private static JsonObject identity, captureContext;
    private static int phase, frames, actionIndex, actionPhase, stableFrames, chatBoundary, useInputs, fixtureInputs;
    private static long started, connectedAt, stageStarted;
    private static long observedServerTick, nextCommandTick;
    private static boolean inFrame, connected;
    private static String captureName, captureScope;
    private static int captureFrames;
    private static boolean captureStarted;

    private CoexistClient() {}

    @SubscribeEvent
    public static void chat(ClientChatReceivedEvent.System event) {
        if (CHATS.size() < 128) CHATS.add(new Chat(event.getMessage().getString(), denial(event.getMessage())));
    }

    private static boolean denial(Component component) {
        if (component.getContents() instanceof TranslatableContents translated
                && Set.of("command.unknown.command", "command.unknown.argument", "commands.generic.permission").contains(translated.getKey())) return true;
        for (Component sibling : component.getSiblings()) if (denial(sibling)) return true;
        return component.getString().contains("Unknown or incomplete command") || component.getString().contains("You do not have permission");
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (phase == 99 || inFrame) return;
        inFrame = true;
        Minecraft mc = Minecraft.getInstance();
        if (started == 0) started = System.nanoTime();
        try {
            require(System.nanoTime() - started < 720_000_000_000L, "Bounded no-addon client fixture timed out");
            JsonObject result = CoexistEvidence.read("server-results.json");
            require(!result.has("passed") || result.get("passed").getAsBoolean(), "Independent server failed: " + result.get("error"));
            if (CAPTURE_FAILURE.get() != null) throw new IllegalStateException("Original capture failed", CAPTURE_FAILURE.get());
            if (captureName != null) { captureTick(mc); return; }
            if (phase >= 2) require(mc.player != null && mc.level != null && mc.getConnection() != null && !mc.hasSingleplayerServer(),
                    "Actual dedicated connection was lost at phase " + phase + "/" + actionIndex + "/" + actionPhase + " screen=" + screen(mc));
            JsonObject state = CoexistEvidence.read("server-state.json");
            if (state.has("tick")) observedServerTick = state.get("tick").getAsLong();
            // Keep the native server spam protection active. Disposable setup and
            // observation commands must be paced just like ordinary client chat.
            // The game keeps ticking/rendering while only this input driver waits.
            if (!result.has("passed") && observedServerTick < nextCommandTick) { bounded(); return; }
            switch (phase) {
                case 0 -> {
                    if (mc.getOverlay() != null || mc.screen == null) return;
                    identity = absentIdentity();
                    mc.getTutorial().setStep(TutorialSteps.NONE);
                    mc.options.pauseOnLostFocus = false;
                    mc.options.guiScale().set(2); mc.options.renderDistance().set(4); mc.options.simulationDistance().set(4);
                    mc.options.framerateLimit().set(30); mc.resizeDisplay();
                    GLFW.glfwSetCursorPos(mc.getWindow().getWindow(), 4, 4);
                    mc.setScreen(new TitleScreen());
                    phase = 1;
                    ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString(CoexistEvidence.ADDRESS),
                            new ServerData("Keeper absent-client disposable fixture", CoexistEvidence.ADDRESS, ServerData.Type.OTHER), false, null);
                }
                case 1 -> {
                    if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
                    if (connectedAt == 0) connectedAt = System.nanoTime();
                    if (++frames < 90 || mc.getOverlay() != null || !flag(object(state, "player"), "present")) return;
                    if (mc.screen != null) {
                        mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
                        if (mc.screen != null) {
                            require(System.nanoTime() - connectedAt < 45_000_000_000L, "First-join modal cannot close normally: " + screen(mc)); return;
                        }
                    }
                    require(!mc.hasSingleplayerServer() && !flag(object(state, "player"), "settings_channel"), "Wrong connection or Keeper channel present");
                    connected = true;
                    fixture("prepare"); advance(2);
                }
                case 2 -> {
                    if (!flag(state, "prepared")) { bounded(); return; }
                    require(!ModList.get().isLoaded("raidkeeper"), "Keeper unexpectedly loaded after joining");
                    pass("no_addon_client_join", "Native ConnectScreen joined the actual Keeper dedicated server with Keeper absent from the client loader, classpath/resources and negotiated channels. Exact upstream mod archives remain loaded.");
                    capture("coexist-01-client-without-keeper.png", "Original connected world view from the client without Keeper. Runtime reports, not this image alone, establish absent mod/classes/channels.");
                    advance(3);
                }
                case 3 -> { command(mc, "raidkeeper"); advance(4); }
                case 4 -> {
                    if (!chatAfter("Install Raid Den Keeper Controls on your client to use its settings screen.", false)) { bounded(); return; }
                    require(mc.screen == null, "No-addon operator unexpectedly opened a settings screen");
                    fixture("mark operator_command"); advance(5);
                }
                case 5 -> {
                    if (!object(state, "marks").has("operator_command")) { bounded(); return; }
                    pass("no_addon_operator_feedback", "Actual /raidkeeper entered through ChatScreen returned the production install-client guidance, without disconnecting or changing server controls.");
                    mc.setScreen(new ChatScreen(""));
                    capture("coexist-02-operator-client-guidance.png", "Actual server command guidance shown in native chat to the OP2 client without Keeper. No synthetic message or settings form.");
                    advance(6);
                }
                case 6 -> { close(mc); fixture("deop"); advance(7); }
                case 7 -> {
                    if (flag(object(state, "player"), "op_level2")) { bounded(); return; }
                    command(mc, "raidkeeper"); advance(8);
                }
                case 8 -> {
                    if (!chatAfter("", true)) { bounded(); return; }
                    fixture("mark ordinary_command"); advance(9);
                }
                case 9 -> {
                    if (!object(state, "marks").has("ordinary_command")) { bounded(); return; }
                    pass("no_addon_ordinary_permission_denied", "After native OP revocation, the same real no-addon client received native command denial and the server config/revision stayed unchanged.");
                    mc.setScreen(new ChatScreen(""));
                    capture("coexist-03-ordinary-command-denied.png", "Actual ordinary-player /raidkeeper rejection in native chat, still connected without Keeper.");
                    advance(10);
                }
                case 10 -> {
                    if (actions(mc, state)) { fixture("finish"); advance(11); }
                }
                case 11 -> {
                    if (!result.has("passed")) { bounded(); return; }
                    require(result.get("passed").getAsBoolean(), "Server did not certify completion");
                    pass("independent_server_completion", "Server independently verified all eight native input scenarios, no duplication and final ordinary-player/no-carry state before client shutdown.");
                    CoexistEvidence.write("client-results.json", report(mc, true));
                    System.out.println("RAIDKEEPER_COEXIST_CLIENT_PASS"); phase = 99; mc.stop();
                }
                default -> throw new IllegalStateException("Unexpected coexistence phase " + phase);
            }
        } catch (Throwable failure) { fail(mc, failure); }
        finally { inFrame = false; }
    }

    private static JsonObject absentIdentity() throws Exception {
        JsonObject result = CoexistEvidence.upstreamIdentity(), absent = new JsonObject();
        require(!ModList.get().isLoaded("raidkeeper") && ModList.get().getModFileById("raidkeeper") == null, "Keeper must be physically absent from the client loader");
        ClassLoader loader = CoexistClient.class.getClassLoader();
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
        CoexistEvidence.write("runtime-identity-coexist-client.json", result);
        return result;
    }

    private static boolean actions(Minecraft mc, JsonObject state) throws Exception {
        if (actionIndex >= ACTIONS.length) return true;
        String name = ACTIONS[actionIndex];
        JsonObject observed = object(state, "action"), player = object(state, "player");
        boolean useKey = !Set.of("chest_open", "chest_place", "placed_open").contains(name);
        switch (actionPhase) {
            case 0 -> {
                mc.options.keyShift.setDown(false); close(mc);
                if (flag(player, "carry_key_pressed") || flag(player, "container_open")) { bounded(); return false; }
                require(CarryOnKeybinds.carryKey.isUnbound(), "Exact native Carry On should default to the player's Shift key on NeoForge");
                fixture("arm " + name); actionAdvance(1);
            }
            case 1 -> {
                if (!name.equals(string(observed, "name"))) { bounded(); return false; }
                require(flag(player, "op_level2") == name.equals("protected_operator"), "Wrong client permission scenario");
                mc.options.keyShift.setDown(useKey); actionAdvance(2);
            }
            case 2 -> {
                BlockPos target = target(observed);
                lookAt(mc, new Vec3(target.getX() + 0.5, target.getY() + (name.equals("chest_place") ? 0.99 : 0.5), target.getZ() + 0.5));
                if (flag(player, "carry_key_pressed") != useKey || CarryOnDataManager.getCarryData(mc.player).isKeyPressed() != useKey) { bounded(); return false; }
                if (!(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(target)) { stableFrames = 0; bounded(); return false; }
                if (++stableFrames < 5) return false;
                require(mc.screen == null && mc.player.getMainHandItem().isEmpty() && mc.player.getOffhandItem().isEmpty(), "Pickup/place input requires the actual world and empty hands");
                require(mc.options.keyUse.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT), "Expected native default right mouse use binding");
                // Queue exactly one native mouse-use binding click. Minecraft's normal
                // tick handles it, sends vanilla use packets, then Carry On handles its event.
                // No gameMode call, custom pickup packet, server handler or Carry data setter is used.
                KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT));
                useInputs++; actionAdvance(3);
            }
            case 3 -> {
                int calls = integer(observed, name.equals("chest_place") ? "placement_entries" : "pickup_entries");
                long entry = observed.has("last_entry_tick") ? observed.get("last_entry_tick").getAsLong() : -1;
                if (calls < 1 || entry < 0 || state.get("tick").getAsLong() - entry < 6) { bounded(); return false; }
                if (name.equals("chest_pickup") && !CarryOnDataManager.getCarryData(mc.player).isCarrying()) { bounded(); return false; }
                if (name.equals("chest_place") && CarryOnDataManager.getCarryData(mc.player).isCarrying()) { bounded(); return false; }
                if (name.endsWith("_open") && !(mc.screen instanceof ContainerScreen)) { bounded(); return false; }
                fixture("verify"); actionAdvance(4);
            }
            case 4 -> {
                if (!flag(observed, "verified") || !object(state, "actions").has(name)) { bounded(); return false; }
                var carry = CarryOnDataManager.getCarryData(mc.player);
                require(carry.isCarrying() == name.equals("chest_pickup"), "Client carried state differs from independently verified server result");
                if (name.equals("chest_pickup")) require(carry.getBlock().is(Blocks.CHEST) && mc.level.isEmptyBlock(new BlockPos(4, 200, 8)), "Client did not render synchronized native chest pickup");
                if (name.endsWith("_open")) {
                    require(mc.screen instanceof ContainerScreen, "Expected actual chest screen");
                    require(mc.player.containerMenu.getSlot(0).getItem().is(Items.EMERALD) && mc.player.containerMenu.getSlot(0).getItem().getCount() == 13
                            && mc.player.containerMenu.getSlot(5).getItem().is(Items.DIAMOND) && mc.player.containerMenu.getSlot(5).getItem().getCount() == 2, "Client chest menu did not receive sentinel inventory");
                }
                pass("client_" + name, "Actual native mouse-use input with " + (useKey ? "the normal Shift key pressed" : "Shift released") + "; server independently verified " + name + " and the client received matching carried/block/menu state.");
                capture(SCREENSHOTS[actionIndex], captureScope(name)); actionAdvance(5);
            }
            case 5 -> {
                mc.options.keyShift.setDown(false); close(mc);
                if (flag(player, "carry_key_pressed") || flag(player, "container_open")) { bounded(); return false; }
                actionIndex++; actionAdvance(0);
            }
            default -> throw new IllegalStateException("Unexpected Carry On input phase " + actionPhase);
        }
        return false;
    }

    private static String captureScope(String name) {
        return switch (name) {
            case "protected_ordinary" -> "Real ordinary client without Keeper after Shift/right-click on a protected inactive ordinary den. Server observes real Carry On entry and zero original-body entries, unchanged source/NBT and no clone/drops.";
            case "protected_operator" -> "Same real client with native OP2: the protected den still cannot be carried. OP does not bypass den protection.";
            case "unprotected_native" -> "Ordinary breaking is enabled only in this disposable fixture. Real Shift/right-click reaches Carry On's original body, whose existing native exclusion still refuses the den.";
            case "adventure" -> "Ordinary client attempts native Carry On pickup of an adventure-marked crystal while ordinary breaking is enabled. Its server protection remains intact.";
            case "chest_open" -> "Actual native chest menu opened without Shift, showing the named positive control with 13 emeralds and 2 diamonds before pickup.";
            case "chest_pickup" -> "Actual Carry On first-person chest carrying after native Shift/right-click; the real client receives carrying state and the source is removed exactly once.";
            case "chest_place" -> "Actual right-click native placement clears carrying, creates the destination chest and leaves the original source empty. Server verifies preserved contents/name and no drops.";
            default -> "Actual placed chest inventory menu: original custom name, 13 emeralds and 2 diamonds survived the native pickup/carry/place round trip.";
        };
    }

    private static void lookAt(Minecraft mc, Vec3 target) {
        Vec3 delta = target.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.x * delta.x + delta.z * delta.z))));
        mc.player.setYHeadRot(mc.player.getYRot());
    }

    private static void command(Minecraft mc, String command) {
        chatBoundary = CHATS.size(); mc.setScreen(new ChatScreen("/" + command));
        require(mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0), "Native command Enter was rejected");
        nextCommandTick = observedServerTick + 30;
    }
    private static boolean chatAfter(String expected, boolean denied) {
        return CHATS.subList(chatBoundary, CHATS.size()).stream().anyMatch(chat -> denied ? chat.denied : chat.text.contains(expected));
    }
    private static void fixture(String command) {
        require(command.matches("[a-z_ ]{1,100}"), "Invalid setup command");
        Minecraft.getInstance().getConnection().sendCommand("keepercoexist " + command); fixtureInputs++;
        nextCommandTick = observedServerTick + 30;
    }
    private static void close(Minecraft mc) {
        if (mc.screen != null) mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
        require(mc.screen == null, "Screen did not close through native Escape: " + screen(mc));
    }
    private static void advance(int next) { phase = next; stageStarted = System.nanoTime(); }
    private static void actionAdvance(int next) { actionPhase = next; stableFrames = 0; stageStarted = System.nanoTime(); }
    private static void bounded() {
        require(stageStarted == 0 || System.nanoTime() - stageStarted < 60_000_000_000L,
                "Input phase timed out: " + phase + "/" + actionIndex + "/" + actionPhase);
    }
    private static JsonObject object(JsonObject value, String key) { return value.has(key) && value.get(key).isJsonObject() ? value.getAsJsonObject(key) : new JsonObject(); }
    private static boolean flag(JsonObject value, String key) { return value.has(key) && value.get(key).getAsBoolean(); }
    private static String string(JsonObject value, String key) { return value.has(key) ? value.get(key).getAsString() : ""; }
    private static int integer(JsonObject value, String key) { return value.has(key) ? value.get(key).getAsInt() : 0; }
    private static BlockPos target(JsonObject action) { return new BlockPos(action.get("x").getAsInt(), action.get("y").getAsInt(), action.get("z").getAsInt()); }
    private static String screen(Minecraft mc) { return mc.screen == null ? "none" : mc.screen.getClass().getName(); }
    private static void require(boolean condition, String message) { CoexistEvidence.require(condition, message); }
    private record Chat(String text, boolean denied) {}

    private static void pass(String name, String scope) {
        JsonObject value = new JsonObject(); value.addProperty("check", name); value.addProperty("status", "passed"); value.addProperty("scope", scope); CHECKS.add(value);
        System.out.println("RAIDKEEPER_COEXIST_CLIENT_CHECK " + name + " " + scope);
    }
    private static void capture(String name, String scope) {
        require(captureName == null && CAPTURE_NAMES.add(name), "Overlapping or repeated original capture");
        captureName = name; captureScope = scope; captureFrames = 0; captureStarted = false; CAPTURE_WRITTEN.set(false);
    }
    private static void captureTick(Minecraft mc) throws Exception {
        Path path = CoexistEvidence.directory().resolve("screenshots").resolve(captureName);
        if (!captureStarted) {
            if (++captureFrames < 5 || mc.getOverlay() != null) return;
            require(!Files.exists(path), "Original capture cannot be overwritten"); Files.createDirectories(path.getParent());
            captureContext = CoexistEvidence.provenance(captureScope);
            captureContext.addProperty("screenshot", captureName); captureContext.addProperty("client_connected", mc.getConnection() != null && mc.player != null);
            captureContext.addProperty("framebuffer_width", mc.getWindow().getWidth()); captureContext.addProperty("framebuffer_height", mc.getWindow().getHeight());
            captureContext.addProperty("gui_scale", mc.getWindow().getGuiScale()); captureContext.addProperty("screen_class", screen(mc));
            captureContext.add("observed_server_state", CoexistEvidence.read("server-state.json"));
            captureStarted = true;
            Screenshot.grab(CoexistEvidence.directory().toFile(), captureName, mc.getMainRenderTarget(), message -> {
                try { require(Files.isRegularFile(path) && Files.size(path) > 33, "Original PNG was not written"); CAPTURE_WRITTEN.set(true); }
                catch (Throwable failure) { CAPTURE_FAILURE.set(failure); }
            });
            return;
        }
        if (!CAPTURE_WRITTEN.get()) return;
        captureContext.addProperty("sha256", CoexistEvidence.sha256(path)); captureContext.addProperty("bytes", Files.size(path));
        CAPTURES.add(captureContext); captureName = null; captureContext = null;
        CoexistEvidence.write("client-progress.json", report(mc, false));
    }
    private static JsonObject report(Minecraft mc, boolean passed) {
        JsonObject result = CoexistEvidence.provenance("Real rendered client with Keeper physically absent. Native chat and one normal mouse-use binding click per Carry On scenario; normal Shift key ticks generate Carry On's own packets. No direct pickup/place handler calls, synthesized packets, carried-data setters or copied live/archived presets.");
        result.addProperty("passed", passed); result.addProperty("phase", phase); result.addProperty("action_index", actionIndex); result.addProperty("action_phase", actionPhase);
        result.addProperty("server_connected", connected); result.addProperty("integrated_server", mc.hasSingleplayerServer());
        result.addProperty("native_use_inputs", useInputs); result.addProperty("fixture_setup_commands", fixtureInputs);
        result.add("runtime_identity", identity); result.add("checks", CHECKS.deepCopy()); result.add("scenarios", CAPTURES.deepCopy());
        JsonArray messages = new JsonArray();
        for (Chat chat : CHATS) { JsonObject value = new JsonObject(); value.addProperty("text", chat.text); value.addProperty("command_denial", chat.denied); messages.add(value); }
        result.add("actual_received_system_messages", messages); result.addProperty("screen_class", screen(mc));
        return result;
    }
    private static void fail(Minecraft mc, Throwable failure) {
        failure.printStackTrace();
        try { JsonObject result = report(mc, false); result.addProperty("error", failure.toString()); result.add("last_server_state", CoexistEvidence.read("server-state.json")); CoexistEvidence.write("client-results.json", result); }
        catch (Throwable secondary) { secondary.printStackTrace(); }
        phase = 99; mc.options.keyShift.setDown(false); mc.stop();
    }
}
