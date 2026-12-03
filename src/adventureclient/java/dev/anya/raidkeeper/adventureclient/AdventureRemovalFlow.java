package dev.anya.raidkeeper.adventureclient;

import com.cobblemon.mod.common.client.CobblemonClient;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.client.gui.RaidDenGuiManager;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** Native attack binding, actual PauseScreen Disconnect and same-profile ConnectScreen.
 * No direct game-mode destruction, block update, fabricated packet or repair. */
public final class AdventureRemovalFlow {
    private static final BlockPos DEN = new BlockPos(8,200,8);
    private static final JsonArray INPUTS = new JsonArray();
    private static int phase, frames;
    private static long began, phaseBegan;
    private static String profileId;
    private static Object originalConnection;
    private AdventureRemovalFlow() {}
    public static boolean disconnectWindow() { return phase >= 5 && phase <= 7; }

    public static boolean tick(Minecraft mc,JsonObject raid) throws Exception {
        if (began == 0) { began=System.nanoTime(); phaseBegan=began; }
        frames++;
        require(System.nanoTime()-began < 240_000_000_000L && System.nanoTime()-phaseBegan < 90_000_000_000L,
                "Removal/reconnect phase stalled: "+phase+" screen="+AdventureClient.screen(mc));
        JsonObject removal = object(raid,"removal");
        switch (phase) {
            case 0 -> {
                if (mc.screen != null || !flag(removal,"seed_ready") || !volumeLoaded(mc)) return false;
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                if (!(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(DEN) || frames < 10) return false;
                require(flag(removal,"ordinary_breaking_enabled") && flag(removal,"natural_generation_disabled") && flag(removal,"ordinary_player"), "Wrong synthetic controls or player permission");
                require(integer(removal,"before_den_blocks")==1 && integer(removal,"before_den_block_entities")==1, "Expected one seeded ordinary den");
                require(mc.player.getMainHandItem().is(Items.NETHERITE_PICKAXE) && mc.player.getMainHandItem().getDamageValue()==0, "Expected the initial undamaged mining tool");
                JsonObject client=clientVolume(mc); require(integer(client,"den_blocks")==1 && integer(client,"den_block_entities")==1, "Client did not receive the seeded den");
                profileId=mc.player.getUUID().toString(); originalConnection=mc.getConnection();
                record(mc,removal,"before_native_mining","One idle breakable natural den; setup is not fresh-placement evidence");
                AdventureClient.capture("removal-01-before.png","Original no-addon client facing the fixture-seeded ordinary Magikarp den before one normal Survival mining action. Natural generation is disabled and ordinary breaking is enabled only in this disposable startup configuration."); next(1);
            }
            case 1 -> {
                require(mc.screen==null && mc.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(DEN), "Mining must target the original den through the world crosshair");
                require(mc.options.keyAttack.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT), "Unexpected native attack binding");
                record(mc,removal,"native_left_mouse_press","One continuous normal mining input; no direct removal method or command");
                mc.options.keyAttack.setDown(true); KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT)); next(2);
            }
            case 2 -> {
                require(mc.screen==null, "A menu interrupted normal mining");
                if (!mc.level.isEmptyBlock(DEN) && !flag(removal,"source_air")) {
                    AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN)); return false;
                }
                mc.options.keyAttack.setDown(false);
                record(mc,removal,"native_left_mouse_release","Release when the target disappears, before any neighboring block is mined"); next(3);
            }
            case 3 -> {
                if (integer(removal,"pre_disconnect_stable_ticks")<100 || !volumeLoaded(mc)) return false;
                requireAbsent(mc,removal);
                AdventureClient.pass("native_manual_den_removal","One native left-mouse mining action by an ordinary Survival player removed the idle natural den. Independent server event/state observations and real client chunks show zero den blocks/entities, no den item and unchanged neighbors for at least 100 ticks.");
                record(mc,removal,"removed_before_disconnect","Actual client chunk and block-entity state before disconnect");
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                AdventureClient.capture("removal-02-removed.png","Original rendered location after ordinary native mining. The target is absent before disconnect; independent server observations establish zero den blocks/entities, no item drop for this natural den and 2022 unchanged neighbors."); next(4);
            }
            case 4 -> {
                if (mc.screen==null) { mc.pauseGame(false); return false; }
                require(mc.screen instanceof PauseScreen, "Expected the native pause menu");
                Screen screen=mc.screen; AbstractWidget button=disconnectButton(screen);
                record(mc,removal,"native_disconnect_button","Actual PauseScreen Disconnect after confirmed removal"); next(5); click(screen,button);
            }
            case 5 -> {
                if (mc.player!=null || mc.level!=null || mc.getConnection()!=null || mc.getOverlay()!=null
                        || integer(removal,"logout_count")!=1 || integer(removal,"offline_server_ticks")<100) return false;
                require(CobblemonClient.INSTANCE.getBattle()==null && !RaidDenGuiManager.hasPartyOverlay() && !RaidDenGuiManager.hasQueue(), "Unexpected stale native raid UI after logout");
                record(mc,removal,"offline_observed","The actual client is disconnected; zero-den offline observations are server JSON/log evidence, not a screenshot claim"); next(6);
            }
            case 6 -> {
                require(mc.player==null && mc.level==null && mc.getConnection()==null, "Unexpected connection before native reconnect");
                record(mc,removal,"native_connect_screen","Same disposable profile/server; no new world, restart, setup or repair");
                ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString(AdventureEvidence.ADDRESS),new ServerData("Disposable removed-den reconnect",AdventureEvidence.ADDRESS,ServerData.Type.OTHER),false,null); next(7);
            }
            case 7 -> {
                if (mc.player==null || mc.level==null || mc.getConnection()==null || mc.getOverlay()!=null || mc.screen!=null || !volumeLoaded(mc)) return false;
                require(profileId.equals(mc.player.getUUID().toString()) && mc.getConnection()!=originalConnection, "Reconnect did not use the same profile with a new connection");
                if (!flag(removal,"completed")) return false;
                requireAbsent(mc,removal);
                require(integer(removal,"logout_count")==1 && integer(removal,"reconnect_count")==1
                        && integer(removal,"post_reconnect_stable_ticks")>=100, "Reconnect observation incomplete");
                require(CobblemonClient.INSTANCE.getBattle()==null && !RaidDenGuiManager.hasPartyOverlay() && !RaidDenGuiManager.hasQueue(), "Unexpected stale raid UI after reconnect");
                AdventureClient.pass("same_profile_reconnect_no_ghost_den","Native Disconnect and ConnectScreen reload the same profile into a fresh connection. Client chunks and block entities remain empty at the removed target, with zero dens in the bounded volume; the server independently observes 100 offline and 100 post-reconnect ticks without recreation, duplication, neighbor changes or repair.");
                AdventureClient.lookAt(mc,Vec3.atCenterOf(DEN));
                record(mc,removal,"reconnected_without_ghost_den","Fresh actual client world/chunks and same profile after independent stable observation");
                AdventureClient.capture("removal-03-reconnected.png","Original in-game view after the same profile reconnects to the disposable dedicated server. The previously removed den remains absent; client block/entity counts and independent server snapshots establish no ghost/duplicate den in the scanned volume. No server restart or private pack parity is claimed."); next(8);
            }
            case 8 -> {
                requireAbsent(mc,removal); require(flag(removal,"completed"), "Completed removal/reconnect state changed");
                record(mc,removal,"completed","One mining action, one clean reconnect, no repeated suite"); return true;
            }
            default -> throw new IllegalStateException("Unknown removal/reconnect phase");
        }
        return false;
    }

    private static boolean volumeLoaded(Minecraft mc) {
        if (mc.level==null) return false;
        for (int x:new int[]{0,16}) for (int z:new int[]{0,16}) if (!mc.level.hasChunkAt(new BlockPos(x,200,z))) return false;
        return true;
    }
    private static JsonObject clientVolume(Minecraft mc) {
        JsonObject value=new JsonObject(); value.addProperty("connected",mc.player!=null && mc.level!=null && mc.getConnection()!=null);
        if (mc.level==null || mc.player==null) return value;
        int blocks=0,entities=0;
        for (int x=0;x<=16;x++) for (int y=199;y<=205;y++) for (int z=0;z<=16;z++) {
            BlockPos pos=new BlockPos(x,y,z);
            if (mc.level.getBlockState(pos).is(ModBlocks.RAID_CRYSTAL_BLOCK.value())) blocks++;
            if (mc.level.getBlockEntity(pos) instanceof RaidCrystalBlockEntity) entities++;
        }
        value.addProperty("den_blocks",blocks); value.addProperty("den_block_entities",entities);
        value.addProperty("source_air",mc.level.isEmptyBlock(DEN)); value.addProperty("source_block_entity_absent",mc.level.getBlockEntity(DEN)==null);
        value.addProperty("scanned_blocks",2023); value.addProperty("volume_loaded",volumeLoaded(mc));
        value.addProperty("profile_uuid",mc.player.getUUID().toString()); value.addProperty("dimension",mc.level.dimension().location().toString());
        value.addProperty("new_connection",originalConnection!=null && mc.getConnection()!=originalConnection);
        value.addProperty("tool_damage",mc.player.getMainHandItem().getDamageValue());
        return value;
    }
    private static void requireAbsent(Minecraft mc,JsonObject removal) {
        JsonObject client=clientVolume(mc);
        require(flag(client,"volume_loaded") && flag(client,"source_air") && flag(client,"source_block_entity_absent")
                && integer(client,"den_blocks")==0 && integer(client,"den_block_entities")==0 && mc.level.dimension().equals(Level.OVERWORLD), "Client retained a ghost/duplicate den");
        require(flag(removal,"source_air") && integer(removal,"den_blocks")==0 && integer(removal,"den_block_entities")==0
                && flag(removal,"original_block_entity_removed") && flag(removal,"neighbors_unchanged")
                && integer(removal,"native_break_calls")==1 && integer(removal,"inventory_den_items")==0 && integer(removal,"world_den_items")==0,
                "Independent server removal observation differs");
        require(mc.player.getMainHandItem().is(Items.NETHERITE_PICKAXE) && mc.player.getMainHandItem().getDamageValue()==1, "Native mining tool state did not synchronize");
    }
    private static AbstractWidget disconnectButton(Screen screen) {
        return screen.children().stream().filter(c -> c instanceof AbstractWidget).map(c -> (AbstractWidget)c)
                .filter(w -> w.active && w.visible && w.getMessage().getString().equals(Component.translatable("menu.disconnect").getString()))
                .findFirst().orElseThrow(() -> new IllegalStateException("Native Disconnect widget unavailable"));
    }
    private static void click(Screen screen,AbstractWidget button) {
        double x=button.getX()+button.getWidth()/2.0,y=button.getY()+button.getHeight()/2.0;
        require(x>=0 && y>=0 && x<screen.width && y<screen.height, "Native control outside viewport");
        require(screen.mouseClicked(x,y,0), "Native GUI rejected click"); screen.mouseReleased(x,y,0);
    }
    private static void record(Minecraft mc,JsonObject removal,String input,String scope) throws Exception {
        JsonObject event=new JsonObject(); event.addProperty("phase",phase); event.addProperty("input",input); event.addProperty("scope",scope);
        event.addProperty("screen_class",AdventureClient.screen(mc)); event.add("client_observation",clientVolume(mc)); event.add("server_observation",removal.deepCopy()); INPUTS.add(event);
        JsonObject report=AdventureEvidence.provenance("Actual native mining, Disconnect and ConnectScreen inputs; no removal packet, setter or repair");
        report.add("inputs",INPUTS.deepCopy()); AdventureEvidence.write("client-removal-reconnect-inputs.json",report);
        System.out.println("RAIDKEEPER_REMOVAL_INPUT "+phase+" "+input);
    }
    private static void next(int next) { phase=next; frames=0; phaseBegan=System.nanoTime(); }
    private static JsonObject object(JsonObject o,String k) { return AdventureClient.object(o,k); }
    private static boolean flag(JsonObject o,String k) { return AdventureClient.flag(o,k); }
    private static int integer(JsonObject o,String k) { return AdventureClient.integer(o,k); }
    private static void require(boolean value,String message) { AdventureEvidence.require(value,message); }
}
