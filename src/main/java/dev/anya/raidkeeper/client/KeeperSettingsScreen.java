package dev.anya.raidkeeper.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.anya.raidkeeper.config.KeeperValues;
import dev.anya.raidkeeper.net.KeeperNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A server snapshot editor; opening and browsing the screen never writes a setting. */
@OnlyIn(Dist.CLIENT)
public final class KeeperSettingsScreen extends Screen {
    private static final int PANEL = 0xE6161B28;
    private static final int EDGE = 0xFF596486;
    private static final int TEXT = 0xFFE7EAF5;
    private static final int MUTED = 0xFFACB7CF;
    private static final int ACCENT = 0xFFD6C2FF;
    private static final int BAD = 0xFFFFB5B5;
    // The final note ends at 300; four pixels of padding keep the tier mode
    // button fully inside the viewport at the compact layout's bottom scroll.
    private static final int CONTENT_HEIGHT = 304;
    private static final String GENERATION_HELP = "Generation changes apply to future native generation. Existing dens are not removed or moved.";
    private static final String WEIGHTS_HELP = "Native tier selection also runs when an existing den resets. Tier changes can therefore affect future raids at an existing den.";
    private static final String BREAK_HELP = "Controls ordinary raid dens only. Claims and special dungeon protections still apply. Protection turns on immediately. Enabling breaking can need a full client and server restart when native hardness was initialized as unbreakable.";

    private final Screen parent;
    private final String revision;
    private final JsonObject originalRates;
    private final JsonObject originalWeights;
    private final boolean originalCanBreak;
    private final boolean serverRestartRequired;
    private final List<DimensionDraft> dimensions = new ArrayList<>();
    private final Map<String, DimensionDraft> byId = new LinkedHashMap<>();
    private final List<PlacedWidget> contentWidgets = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private boolean enableSpawning;
    private boolean canBreak;
    private boolean pending;
    private boolean error;
    private String status;
    private int selectedDimension;
    private int left;
    private int right;
    private int top;
    private int bottom;
    private int panelTop;
    private int panelBottom;
    private int contentWidth;
    private double scroll;
    private Button saveButton;
    private Button reloadButton;
    private Label hoveredLabel;

    public KeeperSettingsScreen(JsonObject snapshot, Screen parent) {
        super(Component.literal("Raid Den Keeper Controls"));
        this.parent = parent;
        revision = snapshot.get("revision").getAsString();
        enableSpawning = snapshot.get("enableSpawning").getAsBoolean();
        canBreak = snapshot.get("canBreak").getAsBoolean();
        originalCanBreak = canBreak;
        serverRestartRequired = snapshot.get("restartRequired").getAsBoolean();
        status = string(snapshot, "status", "Edits stay here until you press Save.");
        error = snapshot.has("error") && snapshot.get("error").getAsBoolean();
        originalRates = snapshot.getAsJsonObject("spawnRates").deepCopy();
        originalWeights = snapshot.getAsJsonObject("tierWeights").deepCopy();
        for (JsonElement element : snapshot.getAsJsonArray("dimensions")) {
            JsonObject value = element.getAsJsonObject();
            DimensionDraft draft = new DimensionDraft(value, originalRates, originalWeights);
            if (byId.putIfAbsent(draft.id, draft) == null) dimensions.add(draft);
        }
        dimensions.sort(Comparator.comparing((DimensionDraft d) -> !d.present).thenComparing(d -> d.id));
        for (int i = 0; i < dimensions.size(); i++) if (dimensions.get(i).id.equals("minecraft:overworld")) selectedDimension = i;
    }

    Screen parent() { return parent; }

    boolean keepDraftAfterError(JsonObject snapshot) {
        if (snapshot.has("error") && snapshot.get("error").getAsBoolean()
                && snapshot.has("revision") && revision.equals(snapshot.get("revision").getAsString())) {
            showError(string(snapshot, "status", "The server rejected these settings."));
            return true;
        }
        return false;
    }

    void showError(String message) {
        status = message;
        error = true;
        pending = false;
        if (saveButton != null) saveButton.active = true;
        if (reloadButton != null) reloadButton.active = true;
        positionWidgets();
    }

    @Override
    protected void init() {
        // Leave recognizable world visible even at the compact 320px GUI width.
        int panelWidth = Math.min(420, Math.max(220, width - 96));
        int panelHeight = Math.min(410, Math.max(156, height - 48));
        panelTop = (height - panelHeight) / 2;
        panelBottom = panelTop + panelHeight;
        left = (width - panelWidth) / 2;
        right = left + panelWidth;
        contentWidth = panelWidth - 28;
        top = panelTop + 36;
        bottom = panelBottom - 61;
        rebuild();
    }

    private void rebuild() {
        clearWidgets();
        contentWidgets.clear();
        labels.clear();
        int x = left + 12;
        int shortWidth = Math.min(100, Math.max(60, contentWidth / 4));
        label("Natural generation", 0, 6, TEXT);
        place(button(toggleText(enableSpawning), x + contentWidth - shortWidth, 0, shortWidth, b -> {
            enableSpawning = !enableSpawning;
            b.setMessage(toggleText(enableSpawning));
            draftChanged();
        }, GENERATION_HELP), 0);

        label("Ordinary dens breakable", 0, 30, TEXT);
        place(button(toggleText(canBreak), x + contentWidth - shortWidth, 24, shortWidth, b -> {
            canBreak = !canBreak;
            b.setMessage(toggleText(canBreak));
            draftChanged();
        }, BREAK_HELP), 24);

        label("DIMENSION", 0, 58, ACCENT);
        if (dimensions.isEmpty()) {
            label("No dimension information was returned.", 0, 80, MUTED);
        } else {
            DimensionDraft dimension = dimensions.get(selectedDimension);
            place(button(Component.literal("<"), x, 75, 22, b -> changeDimension(-1), "Previous dimension"), 75);
            place(button(Component.literal(">"), x + contentWidth - 22, 75, 22, b -> changeDimension(1), "Next dimension"), 75);
            String counter = (selectedDimension + 1) + " / " + dimensions.size();
            label(counter, contentWidth - font.width(counter), 58, MUTED);
            labels.add(new Label(dimension.id, 28, 81, TEXT, contentWidth - 56, true));
            String availability = dimension.present
                    ? "Present · " + dimension.supportedBiomes + " compatible native biomes"
                    : "Absent · saved policy stays dormant";
            label(availability, 0, 102, dimension.present ? MUTED : 0xFFFFD28C);

            place(button(dimension.mode.caption(dimension.nativeDefaultRate), x, 118, Math.min(150, contentWidth / 2), b -> {
                dimension.mode = dimension.mode.next();
                draftChanged();
                rebuild();
            }, "Enabled stores a positive 1-in-X rate; Disabled stores zero. No entry retains the native startup default: "
                    + (dimension.nativeDefaultRate > 0 ? "1 in " + dimension.nativeDefaultRate : "disabled")
                    + ". This does not add a generator or new compatible biomes."), 118);
            int rateX = x + Math.min(150, contentWidth / 2) + 8;
            label("1 in", rateX - x, 124, MUTED);
            EditBox rate = edit(rateX + 27, 118, x + contentWidth - (rateX + 27), "Generation rate for " + dimension.id,
                    dimension.mode == Policy.NATIVE ? Integer.toString(dimension.nativeDefaultRate)
                            : dimension.mode == Policy.DISABLED ? "0" : dimension.rate,
                    text -> { dimension.rate = text; draftChanged(); });
            rate.setEditable(dimension.mode == Policy.ENABLED);
            rate.active = dimension.mode == Policy.ENABLED;
            rate.setTooltip(Tooltip.create(Component.literal("A positive whole number. Larger values mean fewer native generation attempts succeed. No entry and Disabled do not use this editable value.")));
            place(rate, 118);
            label("Generation policy affects future generation.", 0, 145, MUTED);
            if (dimension.present && dimension.supportedBiomes == 0)
                label("No native den biomes here; enabling cannot add them.", 0, 157, 0xFFFFD28C);

            label("TIER WEIGHTS", 0, 182, ACCENT);
            place(button(Component.literal(dimension.weightsExplicit ? "Override" : "Native"),
                    x + contentWidth - shortWidth, 176, shortWidth, b -> {
                        if (!dimension.weightsExplicit) {
                            List<String> inherited = List.copyOf(effectiveDraftWeights(dimension));
                            dimension.weights.clear();
                            dimension.weights.addAll(inherited);
                        }
                        dimension.weightsExplicit = !dimension.weightsExplicit;
                        draftChanged();
                        rebuild();
                    }, "Native inherits the raid mod's Overworld weights. Removing the Overworld override restores its native startup defaults. Override edits this exact dimension. Weights are relative, not percentages."), 176);

            int columns = 4;
            int gap = 6;
            int cell = (contentWidth - gap * (columns - 1)) / columns;
            List<String> shownWeights = effectiveDraftWeights(dimension);
            for (int tier = 0; tier < 7; tier++) {
                int index = tier;
                int cellX = x + (tier % columns) * (cell + gap);
                int cellY = 205 + (tier / columns) * 41;
                label("Tier " + (tier + 1), cellX - x, cellY, MUTED);
                EditBox weight = edit(cellX, cellY + 11, cell, "Tier " + (tier + 1) + " weight for " + dimension.id,
                        shownWeights.get(tier), text -> { dimension.weights.set(index, text); draftChanged(); });
                weight.setEditable(dimension.weightsExplicit);
                weight.active = dimension.weightsExplicit;
                weight.setTooltip(Tooltip.create(Component.literal("Finite, non-negative weight. At least one tier must have a positive weight. " + WEIGHTS_HELP)));
                place(weight, cellY + 11);
            }
            label("Tier choices can also change at existing den resets.", 0, 291, MUTED);
        }

        int gap = 6;
        int buttonWidth = (contentWidth - 2 * gap) / 3;
        int footerY = panelBottom - 21;
        saveButton = addRenderableWidget(button(Component.literal("Save"), x, footerY, buttonWidth, b -> submit(),
                "Validate and save this draft on the server. Every request is checked by the server."));
        reloadButton = addRenderableWidget(button(Component.literal("Reload"), x + buttonWidth + gap, footerY, buttonWidth,
                b -> {
                    pending = true;
                    error = false;
                    status = "Loading saved values from the server…";
                    saveButton.active = false;
                    reloadButton.active = false;
                    positionWidgets();
                    KeeperNetwork.requestOpen();
                }, "Reload saved server values and discard this unsaved draft. This button does not run Minecraft /reload."));
        addRenderableWidget(button(Component.literal("Close"), x + 2 * (buttonWidth + gap), footerY, buttonWidth,
                b -> onClose(), "Close without saving any further changes."));
        saveButton.active = !pending;
        reloadButton.active = !pending;
        scroll = Mth.clamp(scroll, 0, maxScroll());
        positionWidgets();
    }

    private void draftChanged() {
        if (pending) return;
        error = false;
        status = (canBreak && canBreak != originalCanBreak) || serverRestartRequired
                ? "Unsaved draft. Breaking may need a client + server restart."
                : "Unsaved draft. Press Save to apply it on the server.";
    }

    private void changeDimension(int direction) {
        selectedDimension = Math.floorMod(selectedDimension + direction, dimensions.size());
        rebuild();
    }

    /** Mirrors the submitted map order, including unsaved changes to native fallback sources. */
    private List<String> effectiveDraftWeights(DimensionDraft dimension) {
        if (dimension.weightsExplicit) return dimension.weights;
        DimensionDraft overworld = byId.get("minecraft:overworld");
        if (overworld != null && overworld.weightsExplicit) return overworld.weights;
        if (overworld != null) return overworld.nativeDefaultWeights;
        // Existing entries keep their original order when submit replaces their values.
        for (Map.Entry<String, JsonElement> entry : originalWeights.entrySet()) {
            DimensionDraft existing = byId.get(entry.getKey());
            if (existing != null && existing.weightsExplicit) return existing.weights;
            if (existing == null) {
                List<String> retained = new ArrayList<>(7);
                entry.getValue().getAsJsonArray().forEach(value -> retained.add(value.getAsString()));
                return retained;
            }
        }
        // New entries are appended in the same dimension order as submit.
        for (DimensionDraft candidate : dimensions)
            if (candidate.weightsExplicit && !originalWeights.has(candidate.id)) return candidate.weights;
        return KeeperValues.defaultsWeights().stream().map(String::valueOf).toList();
    }

    private void submit() {
        JsonObject rates = originalRates.deepCopy();
        JsonObject weights = originalWeights.deepCopy();
        try {
            for (DimensionDraft dimension : dimensions) {
                switch (dimension.mode) {
                    case NATIVE -> rates.remove(dimension.id);
                    case DISABLED -> rates.addProperty(dimension.id, 0);
                    case ENABLED -> {
                        int rate;
                        try { rate = Integer.parseInt(dimension.rate.strip()); }
                        catch (NumberFormatException failure) { throw invalid(dimension, "Enter a positive whole-number generation rate."); }
                        if (rate < 1) throw invalid(dimension, "Enabled generation needs a rate of at least 1.");
                        rates.addProperty(dimension.id, rate);
                    }
                }
                if (!dimension.weightsExplicit) weights.remove(dimension.id);
                else {
                    JsonArray values = new JsonArray();
                    boolean positive = false;
                    for (String text : dimension.weights) {
                        double value;
                        try { value = Double.parseDouble(text.strip()); }
                        catch (NumberFormatException failure) { throw invalid(dimension, "Enter a number for each tier weight."); }
                        if (!Double.isFinite(value) || value < 0) throw invalid(dimension, "Tier weights must be finite and non-negative.");
                        positive |= value > 0;
                        values.add(value);
                    }
                    if (!positive) throw invalid(dimension, "At least one tier weight must be greater than zero.");
                    weights.add(dimension.id, values);
                }
            }
            JsonObject request = new JsonObject();
            request.addProperty("revision", revision);
            request.addProperty("enableSpawning", enableSpawning);
            request.addProperty("canBreak", canBreak);
            request.add("spawnRates", rates);
            request.add("tierWeights", weights);
            pending = true;
            error = false;
            status = "Saving on the server…";
            saveButton.active = false;
            reloadButton.active = false;
            positionWidgets();
            KeeperNetwork.submit(request.toString());
        } catch (IllegalArgumentException failure) {
            showError(failure.getMessage());
        }
    }

    private IllegalArgumentException invalid(DimensionDraft dimension, String detail) {
        selectedDimension = dimensions.indexOf(dimension);
        rebuild();
        return new IllegalArgumentException(dimension.id + ": " + detail);
    }

    private EditBox edit(int x, int y, int width, String narration, String text, java.util.function.Consumer<String> changed) {
        EditBox edit = new EditBox(font, x, top + y, Math.max(28, width), 18, Component.literal(narration));
        edit.setMaxLength(32);
        edit.setValue(text);
        edit.setResponder(changed);
        return edit;
    }

    private Button button(Component text, int x, int y, int width, Button.OnPress action, String help) {
        return Button.builder(text, action).bounds(x, y, width, 20)
                .tooltip(Tooltip.create(Component.literal(help))).build();
    }

    private void place(AbstractWidget widget, int y) {
        addRenderableWidget(widget);
        contentWidgets.add(new PlacedWidget(widget, y, widget.active));
    }

    private void label(String text, int x, int y, int color) {
        labels.add(new Label(text, x, y, color, contentWidth - x, false));
    }

    private int maxScroll() { return Math.max(0, CONTENT_HEIGHT - (bottom - top)); }

    private void positionWidgets() {
        for (PlacedWidget placed : contentWidgets) {
            AbstractWidget widget = placed.widget;
            widget.setY(top + placed.y - (int) scroll);
            widget.visible = widget.getY() >= top && widget.getY() + widget.getHeight() <= bottom;
            widget.active = placed.enabled && !pending;
        }
    }

    private String pinnedDimensionId() {
        // The selector's dimension label starts 81 pixels into the scrolling body.
        return dimensions.isEmpty() || scroll <= 81 ? null : dimensions.get(selectedDimension).id;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Keep the connected world sharp: vanilla's background applies a full-screen
        // blur/dim pass. Only a disconnected parent needs that menu background.
        if (minecraft == null || minecraft.level == null)
            super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, panelTop, right, panelBottom, PANEL);
        graphics.fill(left, panelTop, right, panelTop + 1, EDGE);
        graphics.fill(left, panelTop, left + 1, panelBottom, EDGE);
        graphics.fill(right - 1, panelTop, right, panelBottom, EDGE);
        graphics.fill(left, panelBottom - 1, right, panelBottom, EDGE);
        String pinnedId = pinnedDimensionId();
        String heading = pinnedId == null ? title.getString() : pinnedId;
        int headingWidth = Math.max(1, right - left - 24);
        if (font.width(heading) > headingWidth)
            heading = font.plainSubstrByWidth(heading, Math.max(1, headingWidth - font.width("…"))) + "…";
        graphics.drawCenteredString(font, heading, width / 2, panelTop + 8, TEXT);
        String subtitle = subtitleText();
        if (font.width(subtitle) > headingWidth)
            subtitle = font.plainSubstrByWidth(subtitle, Math.max(1, headingWidth - font.width("…"))) + "…";
        graphics.drawCenteredString(font, subtitle, width / 2, panelTop + 22, serverRestartRequired ? 0xFFFFD28C : MUTED);
        graphics.fill(left + 8, top - 3, right - 8, top - 2, 0xFF303C55);
        graphics.enableScissor(left + 8, top, right - 8, bottom);
        Label hovered = null;
        for (Label label : labels) {
            int y = top + label.y - (int) scroll;
            if (y + 9 < top || y >= bottom) continue;
            String clipped = font.plainSubstrByWidth(label.text, Math.max(1, label.maxWidth));
            int x = left + 12 + label.x;
            if (label.centered) x += (label.maxWidth - font.width(clipped)) / 2;
            graphics.drawString(font, clipped, x, y, label.color, false);
            if (mouseX >= x && mouseX < x + Math.max(font.width(clipped), 1) && mouseY >= y && mouseY < y + 10)
                hovered = label;
        }
        graphics.disableScissor();
        if (maxScroll() > 0) {
            int track = bottom - top;
            int thumb = Math.max(14, track * track / CONTENT_HEIGHT);
            int thumbTop = top + (int) ((track - thumb) * scroll / maxScroll());
            graphics.fill(right - 9, top, right - 7, bottom, 0xFF303C55);
            graphics.fill(right - 9, thumbTop, right - 7, thumbTop + thumb, EDGE);
        }
        graphics.fill(left + 8, bottom + 3, right - 8, bottom + 4, 0xFF303C55);
        List<FormattedCharSequence> lines = font.split(Component.literal(status), contentWidth);
        int statusY = panelBottom - 52;
        for (int i = 0; i < Math.min(2, lines.size()); i++)
            graphics.drawString(font, lines.get(i), left + 12, statusY + i * 10, error ? BAD : MUTED, false);
        hoveredLabel = hovered;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        String pinnedId = pinnedDimensionId();
        if (pinnedId != null && font.width(pinnedId) > right - left - 24
                && mouseY >= panelTop + 7 && mouseY < panelTop + 19 && mouseX >= left + 12 && mouseX < right - 12)
            graphics.renderTooltip(font, font.split(Component.literal(pinnedId), Math.max(1, Math.min(360, width - 30))), mouseX, mouseY);
        String subtitle = subtitleText();
        if (font.width(subtitle) > right - left - 24 && mouseY >= panelTop + 20 && mouseY < panelTop + 32
                && mouseX >= left + 12 && mouseX < right - 12)
            graphics.renderTooltip(font, font.split(Component.literal(subtitle), Math.min(360, width - 30)), mouseX, mouseY);
        Label hovered = hoveredLabel;
        if (hovered != null && !hovered.text.equals(font.plainSubstrByWidth(hovered.text, Math.max(1, hovered.maxWidth))))
            graphics.renderTooltip(font, Component.literal(hovered.text), mouseX, mouseY);
        List<FormattedCharSequence> lines = font.split(Component.literal(status), contentWidth);
        int statusY = panelBottom - 52;
        if (mouseY >= statusY && mouseY < statusY + 23 && mouseX >= left + 12 && mouseX < right - 12 && lines.size() > 2)
            graphics.renderTooltip(font, font.split(Component.literal(status), Math.min(360, width - 30)), mouseX, mouseY);
    }

    private String subtitleText() {
        return serverRestartRequired ? "Hardness change: restart client + server" : "Server settings · draft until saved";
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseX >= left && mouseX <= right && mouseY >= top && mouseY <= bottom) {
            scroll = Mth.clamp(scroll - vertical * 24, 0, maxScroll());
            positionWidgets();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN || keyCode == GLFW.GLFW_KEY_PAGE_UP) {
            scroll = Mth.clamp(scroll + (keyCode == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * Math.max(24, bottom - top - 20), 0, maxScroll());
            positionWidgets();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }

    private static Component toggleText(boolean enabled) {
        return Component.literal(enabled ? "ON" : "OFF").withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY);
    }

    private static String string(JsonObject object, String key, String fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : fallback;
    }

    private enum Policy {
        NATIVE("No entry (OFF)"), ENABLED("Rule: Enabled"), DISABLED("Rule: Disabled");
        private final String label;
        Policy(String label) { this.label = label; }
        Component caption(int nativeDefaultRate) {
            return Component.literal(this == NATIVE && nativeDefaultRate > 0
                    ? "Native: 1 in " + nativeDefaultRate : label);
        }
        Policy next() { return values()[(ordinal() + 1) % values().length]; }
    }

    private static final class DimensionDraft {
        final String id;
        final boolean present;
        final int supportedBiomes;
        final int nativeDefaultRate;
        final List<String> nativeDefaultWeights = new ArrayList<>(7);
        Policy mode;
        String rate;
        boolean weightsExplicit;
        final List<String> weights = new ArrayList<>(7);

        DimensionDraft(JsonObject snapshot, JsonObject rates, JsonObject allWeights) {
            id = snapshot.get("id").getAsString();
            present = snapshot.get("present").getAsBoolean();
            supportedBiomes = snapshot.get("supportedBiomeCount").getAsInt();
            nativeDefaultRate = snapshot.get("nativeDefaultRate").getAsInt();
            for (JsonElement value : snapshot.getAsJsonArray("nativeDefaultWeights"))
                nativeDefaultWeights.add(value.getAsString());
            if (nativeDefaultWeights.size() != 7) throw new IllegalArgumentException("Expected seven native default tier weights.");
            boolean hasRate = rates.has(id);
            int actualRate = hasRate ? rates.get(id).getAsInt() : snapshot.get("rate").getAsInt();
            rate = Integer.toString(actualRate);
            mode = !hasRate ? Policy.NATIVE : actualRate == 0 ? Policy.DISABLED : Policy.ENABLED;
            weightsExplicit = allWeights.has(id);
            JsonArray values = weightsExplicit ? allWeights.getAsJsonArray(id) : snapshot.getAsJsonArray("weights");
            if (values.size() != 7) throw new IllegalArgumentException("Expected seven native tier weights.");
            for (JsonElement value : values) weights.add(value.getAsString());
        }
    }

    private record PlacedWidget(AbstractWidget widget, int y, boolean enabled) {}
    private record Label(String text, int x, int y, int color, int maxWidth, boolean centered) {}
}
