package dev.anya.raidkeeper.livetest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.livetest.mixin.KeeperSettingsScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Input-driven checks against an actual dedicated-server connection. This fixture never
 * creates a Keeper snapshot/screen, invokes a server config setter, or manufactures an
 * addon request. The production buttons produce every tested Save/Reload packet.
 */
@EventBusSubscriber(modid = LiveTestMod.ID, value = Dist.CLIENT)
public final class LiveSettingsClient {
    private static final String END = "minecraft:the_end";
    private static final Set<String> FEEDBACK_KEYS = Set.of("revision", "error", "status");
    private static final List<Receipt> RECEIPTS = new ArrayList<>();
    private static final List<ChatReceipt> CHATS = new ArrayList<>();
    private static final JsonObject EVIDENCE = new JsonObject();
    private static long nextReceipt;
    private static long nextChat;
    private static String observationFailure;
    private static int phase;
    private static long phaseStarted;
    private static long responseBoundary;
    private static long lastOpenRequest;
    private static long ordinaryBoundary;
    private static long chatBoundary;
    private static int savedEndRate;
    private static int rejectedEndRate;
    private static JsonObject initialControls;
    private static JsonObject expectedStored;
    private static JsonObject savedControls;
    private static KeeperSettingsScreen requestScreen;
    private static String savedRevision;

    private LiveSettingsClient() {}

    /** Passive mixin hook; parsing failures are reported by the fixture, never thrown into the product. */
    public static synchronized void observeSnapshot(String json) {
        try {
            if (json == null || json.length() > 262_144 || RECEIPTS.size() >= 128) {
                observationFailure = "Unexpected snapshot size/count in the bounded live fixture";
                return;
            }
            RECEIPTS.add(new Receipt(++nextReceipt, JsonParser.parseString(json).getAsJsonObject().deepCopy()));
        } catch (RuntimeException failure) {
            observationFailure = "Cannot observe incoming production payload: " + failure;
        }
    }

    @SubscribeEvent
    public static synchronized void onSystemChat(ClientChatReceivedEvent.System event) {
        if (CHATS.size() >= 256) return;
        Component message = event.getMessage();
        CHATS.add(new ChatReceipt(++nextChat, message.getString(), hasCommandDenial(message)));
    }

    /** Called only after the harness has established a real multiplayer connection. */
    public static boolean tick(Minecraft minecraft) throws Exception {
        if (phase == 99) return true;
        if (phaseStarted == 0) phaseStarted = System.nanoTime();
        require(System.nanoTime() - phaseStarted < 90_000_000_000L,
                "Live settings phase timed out: " + phase + " (" + currentDescription(minecraft) + ")");
        synchronized (LiveSettingsClient.class) {
            require(observationFailure == null, observationFailure);
            if (ordinaryBoundary != 0) {
                for (Receipt receipt : RECEIPTS) if (receipt.sequence > ordinaryBoundary)
                    require(FEEDBACK_KEYS.containsAll(receipt.payload.keySet()),
                            "An ordinary player received settings fields: " + receipt.payload.keySet());
            }
        }

        switch (phase) {
            case 0 -> {
                JsonObject player = playerState();
                if (player == null || !player.has("present") || !player.get("present").getAsBoolean()
                        || !player.has("op_level2") || !player.get("op_level2").getAsBoolean()) return false;
                responseBoundary = receiptSequence();
                LiveClientHarness.command("raidkeeper");
                lastOpenRequest = System.nanoTime();
                advance(1);
            }
            case 1 -> {
                requireNoUnexpectedError(responseBoundary);
                if (!(minecraft.screen instanceof KeeperSettingsScreen screen)) return false;
                Receipt response = fullResponseAfter(responseBoundary);
                if (response == null) return false;
                requireHealthy(screen);
                require(access(screen).raidkeeperLive$revision().equals(response.payload.get("revision").getAsString()),
                        "Opened screen revision differs from the received production payload");
                EVIDENCE.add("operator_open_payload", response.json());
                LiveClientHarness.fixture("mark settings_initial");
                advance(2);
            }
            case 2 -> {
                JsonObject mark = mark("settings_initial");
                if (mark == null) return false;
                initialControls = mark.getAsJsonObject("controls").deepCopy();
                KeeperSettingsScreen screen = screen(minecraft);
                assertScreenValues(screen, initialControls);
                EVIDENCE.add("initial_server", mark.deepCopy());
                selectDimension(screen, END);
                LiveClientHarness.pass("live_settings_operator_open",
                        "The actual OP2 client entered /raidkeeper in chat and rendered the server's production snapshot.");
                capture("live-01-operator-open.png", "Actual OP2 settings received over the dedicated-server connection; before edits.");
                advance(3);
            }
            case 3 -> {
                KeeperSettingsScreen screen = screen(minecraft);
                expectedStored = initialControls.getAsJsonObject("stored").deepCopy();
                expectedStored.addProperty("enableSpawning", !expectedStored.get("enableSpawning").getAsBoolean());
                expectedStored.addProperty("canBreak", false);
                JsonObject rates = expectedStored.getAsJsonObject("spawnRates");
                savedEndRate = rates.has(END) && rates.get(END).getAsInt() == 37 ? 41 : 37;
                rejectedEndRate = savedEndRate + 2;
                rates.addProperty(END, savedEndRate);
                setGlobalToggle(screen, 0, expectedStored.get("enableSpawning").getAsBoolean());
                setGlobalToggle(screen, 1, false);
                setEndRate(screen, savedEndRate);
                requestScreen = screen;
                responseBoundary = receiptSequence();
                LiveClientHarness.click(button(screen, "Save"));
                require(access(screen).raidkeeperLive$pending(), "Save did not enter the production pending state");
                advance(4);
            }
            case 4 -> {
                requireNoUnexpectedError(responseBoundary);
                Receipt response = fullResponseAfter(responseBoundary);
                if (response == null || minecraft.screen == requestScreen
                        || !(minecraft.screen instanceof KeeperSettingsScreen screen)) return false;
                requireHealthy(screen);
                require(response.payload.get("status").getAsString().startsWith("Saved."),
                        "Save was not acknowledged by the production server handler");
                savedRevision = access(screen).raidkeeperLive$revision();
                require(!savedRevision.equals(initialControls.get("revision").getAsString()),
                        "Successful save did not change the authoritative revision");
                require(screenStored(screen).equals(expectedStored), "Saved screen did not reflect the input draft");
                EVIDENCE.add("save_response", response.json());
                LiveClientHarness.fixture("mark settings_saved");
                advance(5);
            }
            case 5 -> {
                JsonObject mark = mark("settings_saved");
                if (mark == null) return false;
                savedControls = mark.getAsJsonObject("controls").deepCopy();
                require(savedControls.get("revision").getAsString().equals(savedRevision), "Disk/server revision differs from Save response");
                require(savedControls.getAsJsonObject("stored").equals(expectedStored), "Server persisted different values from the UI draft");
                require(!savedControls.get("file_sha256").equals(initialControls.get("file_sha256")),
                        "Save did not change the observed native configuration file");
                require(savedControls.getAsJsonObject("stored").getAsJsonObject("tierWeights")
                                .equals(initialControls.getAsJsonObject("stored").getAsJsonObject("tierWeights")),
                        "Untouched tier weights changed in the settings roundtrip");
                EVIDENCE.add("saved_server", mark.deepCopy());
                selectDimension(screen(minecraft), END);
                LiveClientHarness.pass("live_settings_save_roundtrip",
                        "Real Save input produced a new revision, a Saved server response and matching persisted raw values/file hash; untouched tier weights were retained.");
                capture("live-02-operator-saved.png", "Real Save acknowledgement and server-confirmed End policy; actual network response.");
                advance(6);
            }
            case 6 -> {
                // The production OpenPayload has a 500 ms limit shared with the initial command.
                if (System.nanoTime() - lastOpenRequest < 750_000_000L) return false;
                KeeperSettingsScreen screen = screen(minecraft);
                setEndRate(screen, rejectedEndRate);
                require(rateBox(screen, END).getValue().equals(Integer.toString(rejectedEndRate)), "Unsaved reload-control draft was not entered");
                requestScreen = screen;
                responseBoundary = receiptSequence();
                LiveClientHarness.click(button(screen, "Reload"));
                lastOpenRequest = System.nanoTime();
                require(access(screen).raidkeeperLive$pending(), "Reload did not enter the production pending state");
                advance(7);
            }
            case 7 -> {
                requireNoUnexpectedError(responseBoundary);
                Receipt response = fullResponseAfter(responseBoundary);
                if (response == null || minecraft.screen == requestScreen
                        || !(minecraft.screen instanceof KeeperSettingsScreen screen)) return false;
                requireHealthy(screen);
                require(access(screen).raidkeeperLive$revision().equals(savedRevision), "Reload did not retain the saved revision");
                require(screenStored(screen).equals(expectedStored), "Reload did not discard the unsaved draft");
                selectDimension(screen, END);
                require(rateBox(screen, END).getValue().equals(Integer.toString(savedEndRate)), "Rendered rate did not return to the saved value");
                EVIDENCE.add("reload_response", response.json());
                LiveClientHarness.fixture("mark settings_reload");
                advance(8);
            }
            case 8 -> {
                JsonObject mark = mark("settings_reload");
                if (mark == null) return false;
                assertSavedUnchanged(mark.getAsJsonObject("controls"));
                EVIDENCE.add("reloaded_server", mark.deepCopy());
                LiveClientHarness.pass("live_settings_reload_roundtrip",
                        "The real Reload button discarded an unsaved End-rate draft and rendered the same saved revision/maps; server config bytes stayed unchanged. This is the screen refresh, not Minecraft /reload or a restart.");
                capture("live-03-operator-reloaded.png", "Actual Reload response restored the saved End rate after a different unsaved draft.");
                advance(9);
            }
            case 9 -> {
                KeeperSettingsScreen screen = screen(minecraft);
                setEndRate(screen, rejectedEndRate);
                requestScreen = screen;
                LiveClientHarness.fixture("mark settings_before_deop");
                advance(10);
            }
            case 10 -> {
                JsonObject mark = mark("settings_before_deop");
                if (mark == null) return false;
                assertSavedUnchanged(mark.getAsJsonObject("controls"));
                EVIDENCE.add("before_deop_server", mark.deepCopy());
                ordinaryBoundary = receiptSequence();
                LiveClientHarness.fixture("deop");
                advance(11);
            }
            case 11 -> {
                if (playerState().get("op_level2").getAsBoolean()) return false;
                require(minecraft.screen == requestScreen, "Removing OP replaced the actual open settings form");
                responseBoundary = receiptSequence();
                LiveClientHarness.click(button(requestScreen, "Save"));
                require(access(requestScreen).raidkeeperLive$pending(), "Non-OP Save did not use the normal pending path");
                advance(12);
            }
            case 12 -> {
                Receipt response = feedbackAfter(responseBoundary);
                if (response == null || access(requestScreen).raidkeeperLive$pending()) return false;
                assertPermissionDenied(minecraft, response);
                EVIDENCE.add("nonop_save_response", response.json());
                LiveClientHarness.fixture("mark settings_denied_save");
                advance(13);
            }
            case 13 -> {
                JsonObject mark = mark("settings_denied_save");
                if (mark == null) return false;
                assertNonopUnchanged(mark);
                EVIDENCE.add("nonop_save_server", mark.deepCopy());
                LiveClientHarness.pass("live_settings_nonop_save_denied",
                        "After native de-op, Save on the same genuine screen was denied by the server; the unsaved draft survived, pending cleared, no settings were disclosed, and disk/revision stayed unchanged.");
                capture("live-04-ordinary-save-denied.png", "Actual ordinary-player Save rejection on the OP-opened form after server-side permission revocation.");
                advance(14);
            }
            case 14 -> {
                responseBoundary = receiptSequence();
                LiveClientHarness.click(button(requestScreen, "Reload"));
                require(access(requestScreen).raidkeeperLive$pending(), "Non-OP Reload did not use the normal pending path");
                advance(15);
            }
            case 15 -> {
                Receipt response = feedbackAfter(responseBoundary);
                if (response == null || access(requestScreen).raidkeeperLive$pending()) return false;
                assertPermissionDenied(minecraft, response);
                EVIDENCE.add("nonop_reload_response", response.json());
                LiveClientHarness.fixture("mark settings_denied_reload");
                advance(16);
            }
            case 16 -> {
                JsonObject mark = mark("settings_denied_reload");
                if (mark == null) return false;
                assertNonopUnchanged(mark);
                EVIDENCE.add("nonop_reload_server", mark.deepCopy());
                LiveClientHarness.pass("live_settings_nonop_reload_denied",
                        "The ordinary player's real Reload button received only permission feedback, kept its draft and cleared pending; no authoritative settings or disk changes occurred.");
                capture("live-05-ordinary-reload-denied.png", "Actual ordinary-player Reload rejection; production form and server permission response.");
                advance(17);
            }
            case 17 -> {
                LiveClientHarness.click(button(requestScreen, "Close"));
                require(!(minecraft.screen instanceof KeeperSettingsScreen), "Close did not close the settings form");
                chatBoundary = chatSequence();
                LiveClientHarness.command("raidkeeper");
                advance(18);
            }
            case 18 -> {
                ChatReceipt denial = commandDenialAfter(chatBoundary);
                if (denial == null) return false;
                require(!(minecraft.screen instanceof KeeperSettingsScreen), "Ordinary /raidkeeper opened an editor");
                EVIDENCE.add("nonop_command_response", denial.json());
                LiveClientHarness.fixture("mark settings_denied_command");
                advance(19);
            }
            case 19 -> {
                JsonObject mark = mark("settings_denied_command");
                if (mark == null) return false;
                assertNonopUnchanged(mark);
                require(!(minecraft.screen instanceof KeeperSettingsScreen), "Ordinary command unexpectedly opened an editor");
                EVIDENCE.add("nonop_command_server", mark.deepCopy());
                LiveClientHarness.pass("live_settings_nonop_command_denied",
                        "The same connected player, now non-OP, submitted /raidkeeper through the actual ChatScreen and received a real command rejection; no settings editor or configuration change followed.");
                // Open the normal chat view so the real received command error is readable in the capture.
                minecraft.setScreen(new ChatScreen(""));
                capture("live-06-ordinary-command-denied.png", "Actual received /raidkeeper command rejection for the ordinary player; normal chat history over the connected world.");
                advance(20);
            }
            case 20 -> {
                if (minecraft.screen instanceof ChatScreen chat) chat.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
                require(!(minecraft.screen instanceof KeeperSettingsScreen), "Settings screen remained after negative controls");
                require(!playerState().get("op_level2").getAsBoolean(), "Fixture must leave the real raid participant non-OP");
                EVIDENCE.addProperty("passed", true);
                phase = 99;
                return true;
            }
            default -> throw new IllegalStateException("Unexpected settings phase " + phase);
        }
        return false;
    }

    public static synchronized JsonObject evidence() {
        JsonObject result = EVIDENCE.deepCopy();
        if (!result.has("passed")) result.addProperty("passed", false);
        result.addProperty("phase", phase);
        result.addProperty("synthetic_settings_snapshots", false);
        result.addProperty("direct_server_config_mutations", false);
        result.addProperty("tested_requests_from_production_buttons", true);
        result.addProperty("negative_control_scope", "The real connected operator is de-opped with the same production form still open; Save, Reload and command entry are retried as an ordinary player.");
        JsonArray receipts = new JsonArray();
        RECEIPTS.forEach(receipt -> receipts.add(receipt.json()));
        result.add("received_production_payloads", receipts);
        return result;
    }

    private static JsonObject playerState() throws Exception {
        return LiveClientHarness.serverState().getAsJsonObject("player");
    }

    private static JsonObject mark(String name) throws Exception {
        JsonObject state = LiveClientHarness.serverState();
        JsonObject marks = state.getAsJsonObject("marks");
        return marks != null && marks.has(name) ? marks.getAsJsonObject(name) : null;
    }

    private static void assertScreenValues(KeeperSettingsScreen screen, JsonObject controls) {
        require(access(screen).raidkeeperLive$revision().equals(controls.get("revision").getAsString()), "Screen/server revision differs");
        require(screenStored(screen).equals(controls.getAsJsonObject("stored")), "Screen/server stored values differ");
    }

    private static JsonObject screenStored(KeeperSettingsScreen screen) {
        KeeperSettingsScreenAccessor view = access(screen);
        JsonObject result = new JsonObject();
        result.addProperty("enableSpawning", view.raidkeeperLive$enableSpawning());
        result.addProperty("canBreak", view.raidkeeperLive$canBreak());
        result.add("spawnRates", view.raidkeeperLive$originalRates().deepCopy());
        result.add("tierWeights", view.raidkeeperLive$originalWeights().deepCopy());
        return result;
    }

    private static void assertSavedUnchanged(JsonObject controls) {
        require(controls.get("revision").equals(savedControls.get("revision")), "Rejected/refresh request changed revision");
        require(controls.get("file_sha256").equals(savedControls.get("file_sha256")), "Rejected/refresh request changed native config bytes");
        require(controls.get("stored").equals(savedControls.get("stored")), "Rejected/refresh request changed stored controls");
        require(controls.get("effective").equals(savedControls.get("effective")), "Rejected/refresh request changed effective controls");
    }

    private static void assertNonopUnchanged(JsonObject mark) {
        require(!mark.getAsJsonObject("player").get("op_level2").getAsBoolean(), "Negative-control marker is not non-OP");
        assertSavedUnchanged(mark.getAsJsonObject("controls"));
    }

    private static void assertPermissionDenied(Minecraft minecraft, Receipt response) {
        require(minecraft.screen == requestScreen, "Permission feedback replaced the genuine form");
        KeeperSettingsScreenAccessor view = access(requestScreen);
        require(view.raidkeeperLive$error() && !view.raidkeeperLive$pending(), "Permission error did not release the pending form");
        require(view.raidkeeperLive$status().contains("operator level 2"), "Unexpected permission feedback: " + view.raidkeeperLive$status());
        require(response.payload.get("error").getAsBoolean() && FEEDBACK_KEYS.containsAll(response.payload.keySet()),
                "Permission response was not configuration-free feedback");
        require(rateBox(requestScreen, END).getValue().equals(Integer.toString(rejectedEndRate)), "Permission error lost the unsaved draft");
        require(view.raidkeeperLive$revision().equals(savedRevision), "Permission error changed the original form revision");
        require(button(requestScreen, "Save").active && button(requestScreen, "Reload").active,
                "Permission response left the form controls pending");
    }

    private static void setGlobalToggle(KeeperSettingsScreen screen, int index, boolean target) {
        scrollTop(screen);
        List<Button> toggles = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> Set.of("ON", "OFF").contains(button.getMessage().getString()))
                .sorted(Comparator.comparingInt(AbstractWidget::getY)).toList();
        require(toggles.size() == 2, "Expected exactly the natural-generation and ordinary-breaking toggles");
        Button toggle = toggles.get(index);
        if (toggle.getMessage().getString().equals("ON") != target) LiveClientHarness.click(toggle);
        require(toggle.getMessage().getString().equals(target ? "ON" : "OFF"), "Global toggle did not accept input");
    }

    private static void setEndRate(KeeperSettingsScreen screen, int rate) {
        selectDimension(screen, END);
        for (int attempts = 0; attempts < 3; attempts++) {
            Button policy = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> button.getMessage().getString().startsWith("Rule: ")
                            || button.getMessage().getString().startsWith("Native: 1 in ")
                            || button.getMessage().getString().equals("No entry (OFF)"))
                    .findFirst().orElseThrow();
            if (policy.getMessage().getString().equals("Rule: Enabled")) break;
            LiveClientHarness.click(policy);
        }
        EditBox rateBox = rateBox(screen, END);
        require(rateBox != null && rateBox.active && rateBox.visible, "End generation rate is not editable/visible");
        LiveClientHarness.click(rateBox);
        require(screen.keyPressed(GLFW.GLFW_KEY_HOME, 0, 0), "Rate input did not accept Home");
        int oldLength = rateBox.getValue().length();
        for (int i = 0; i < oldLength; i++) require(screen.keyPressed(GLFW.GLFW_KEY_DELETE, 0, 0), "Rate input rejected Delete");
        for (char character : Integer.toString(rate).toCharArray())
            require(screen.charTyped(character, 0), "Rate input rejected a typed digit");
        require(rateBox.getValue().equals(Integer.toString(rate)), "Rendered rate input has the wrong value");
        screen.setFocused(null);
    }

    private static void selectDimension(KeeperSettingsScreen screen, String id) {
        scrollTop(screen);
        for (int attempt = 0; attempt < 256; attempt++) {
            if (rateBox(screen, id) != null) return;
            LiveClientHarness.click(button(screen, ">"));
        }
        throw new IllegalStateException("Server dimension row is not reachable: " + id);
    }

    private static void scrollTop(KeeperSettingsScreen screen) {
        require(screen.mouseScrolled(screen.width / 2.0, 48, 0, 10_000), "Settings body did not accept scrolling");
    }

    private static EditBox rateBox(Screen screen, String id) {
        return screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> box.getMessage().getString().equals("Generation rate for " + id)).findFirst().orElse(null);
    }

    private static Button button(Screen screen, String label) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getMessage().getString().equals(label)).findFirst().orElseThrow();
    }

    private static KeeperSettingsScreen screen(Minecraft minecraft) {
        require(minecraft.screen instanceof KeeperSettingsScreen, "Production settings screen is absent");
        return (KeeperSettingsScreen) minecraft.screen;
    }

    private static KeeperSettingsScreenAccessor access(KeeperSettingsScreen screen) {
        return (KeeperSettingsScreenAccessor) (Object) screen;
    }

    private static void requireHealthy(KeeperSettingsScreen screen) {
        KeeperSettingsScreenAccessor view = access(screen);
        require(!view.raidkeeperLive$error() && !view.raidkeeperLive$pending(), "Screen response is an error or still pending: " + view.raidkeeperLive$status());
        require(view.raidkeeperLive$revision().matches("[0-9a-f]{64}"), "Server snapshot revision is malformed");
    }

    private static synchronized long receiptSequence() { return nextReceipt; }
    private static synchronized long chatSequence() { return nextChat; }

    private static synchronized Receipt fullResponseAfter(long boundary) {
        for (Receipt receipt : RECEIPTS) if (receipt.sequence > boundary && receipt.payload.has("enableSpawning")) return receipt;
        return null;
    }

    private static synchronized Receipt feedbackAfter(long boundary) {
        for (Receipt receipt : RECEIPTS) if (receipt.sequence > boundary && receipt.payload.has("error")
                && receipt.payload.get("error").getAsBoolean()) return receipt;
        return null;
    }

    private static void requireNoUnexpectedError(long boundary) {
        Receipt failure = feedbackAfter(boundary);
        require(failure == null, "Production server rejected an authorized UI request: "
                + (failure == null ? "" : failure.payload));
    }

    private static synchronized ChatReceipt commandDenialAfter(long boundary) {
        for (ChatReceipt chat : CHATS) if (chat.sequence > boundary && chat.commandDenial) return chat;
        return null;
    }

    private static boolean hasCommandDenial(Component message) {
        if (message.getContents() instanceof TranslatableContents translation
                && Set.of("command.unknown.command", "command.unknown.argument", "commands.generic.permission").contains(translation.getKey())) return true;
        for (Component sibling : message.getSiblings()) if (hasCommandDenial(sibling)) return true;
        String text = message.getString();
        return text.contains("Unknown or incomplete command") || text.contains("You do not have permission to use this command");
    }

    private static void capture(String name, String scope) throws Exception {
        LiveClientHarness.capture(name, scope);
    }

    private static void require(boolean condition, String message) { LiveClientHarness.require(condition, message); }
    private static void advance(int next) { phase = next; phaseStarted = System.nanoTime(); }

    private static String currentDescription(Minecraft minecraft) {
        if (minecraft.screen instanceof KeeperSettingsScreen screen) return access(screen).raidkeeperLive$status();
        return minecraft.screen == null ? "world" : minecraft.screen.getClass().getSimpleName();
    }

    private record Receipt(long sequence, JsonObject payload) {
        JsonObject json() {
            JsonObject result = new JsonObject();
            result.addProperty("sequence", sequence);
            result.add("payload", payload.deepCopy());
            return result;
        }
    }

    private record ChatReceipt(long sequence, String text, boolean commandDenial) {
        JsonObject json() {
            JsonObject result = new JsonObject();
            result.addProperty("sequence", sequence);
            result.addProperty("text", text);
            result.addProperty("command_denial", commandDenial);
            return result;
        }
    }
}
