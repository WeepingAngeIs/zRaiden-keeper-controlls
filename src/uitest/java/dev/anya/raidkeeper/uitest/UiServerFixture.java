package dev.anya.raidkeeper.uitest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anya.raidkeeper.net.KeeperNetwork;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.Set;

/** Owns the disposable landmark scene and observes production settings; no config setters. */
@EventBusSubscriber(modid=UiTestMod.ID)
public final class UiServerFixture {
    private static final JsonObject MARKS = new JsonObject();
    private static final JsonArray CHECKS = new JsonArray();
    private static MinecraftServer server;
    private static JsonObject identity, beforeDeop, beforeScene;
    private static boolean prepared, finished, failed;
    private static int allowedRequests, deniedRequests;

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        if (!"server".equals(System.getProperty("raidkeeper.uitest.role"))) return;
        try {
            UiEvidence.requireHosted(); server=event.getServer(); require(server instanceof DedicatedServer,"Dedicated server required");
            identity=UiEvidence.identity("ui-server");
            pass("exact_packaged_runtime","Exact hosted beta.4 archive, deployed JVM and approved dependency hashes on a native dedicated server."); publish();
        } catch(Throwable t) { fail(t); }
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        if (!"server".equals(System.getProperty("raidkeeper.uitest.role"))) return;
        event.getDispatcher().register(Commands.literal("keeperfixture")
            .requires(s->s.getEntity() instanceof ServerPlayer p && owned(p))
            .then(Commands.literal("prepare").executes(c->execute(()->prepare(c.getSource().getPlayerOrException()))))
            .then(Commands.literal("mark").then(Commands.argument("name",StringArgumentType.word()).executes(c->execute(()->mark(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"name"))))))
            .then(Commands.literal("deop").executes(c->execute(()->{
                var p=c.getSource().getPlayerOrException(); real(p); require(prepared && beforeDeop==null && p.hasPermissions(2),"One owned native de-op only");
                beforeDeop=controls();server.getPlayerList().deop(p.getGameProfile());require(!p.hasPermissions(2),"De-op did not apply");publish();
            })))
            .then(Commands.literal("finish").executes(c->execute(UiServerFixture::finish))));
    }
    private static int execute(Action action) { try { require(!failed&&!finished,"Fixture complete");action.run();return 1; }catch(Throwable t){fail(t);return 0;} }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if (server==null || event.getServer()!=server || finished || failed || server.getTickCount()%4!=0) return;
        try {publish();}catch(Throwable t){fail(t);}
    }
    public static void permissionChecked(ServerPlayer p,boolean allowed) {if(server!=null&&owned(p)&&!finished&&!failed){if(allowed)allowedRequests++;else deniedRequests++;}}
    private static boolean owned(ServerPlayer p) {return Boolean.getBoolean("raidkeeper.uitest.enabled")&&"true".equals(System.getenv("GITHUB_ACTIONS"))&&UiEvidence.PLAYER.equals(p.getGameProfile().getName());}
    private static void real(ServerPlayer p) {require(owned(p)&&!(p instanceof FakePlayer)&&p.connection.getConnection().isConnected()&&p.connection.getConnection().channel()!=null&&p.connection.hasChannel(KeeperNetwork.SnapshotPayload.TYPE),"Real owned product client required");}
    private static void prepare(ServerPlayer p) throws Exception {
        real(p);require(!prepared&&p.hasPermissions(2),"Initial owned scene setup only");
        beforeScene=controls();
        var level=server.overworld();
        for(int x=-18;x<=18;x++)for(int z=-12;z<=18;z++)level.setBlock(new BlockPos(x,199,z),((x+z)%2==0?Blocks.STONE_BRICKS:Blocks.SMOOTH_STONE).defaultBlockState(),3);
        for(int x:new int[]{-10,10})for(int y=200;y<=207;y++)for(int z=-1;z<=1;z++)
            level.setBlock(new BlockPos(x,y,z),(x<0?Blocks.RED_CONCRETE:Blocks.CYAN_CONCRETE).defaultBlockState(),3);
        for(int x=-12;x<=12;x++)level.setBlock(new BlockPos(x,204,-8),Blocks.GOLD_BLOCK.defaultBlockState(),3);
        level.setDayTime(6000);level.setWeatherParameters(100000,0,false,false);
        server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
        server.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false,server);
        if (UiEvidence.providerPort()) {
            Provider0145.before(level);
            pass("native_provider_policy","The native spawner rejected an eligible point with spawning off at rate 1. Native tier selection and per-dimension defaults matched the disposable policy. RaidRegion loaded with required mixins.");
        }
        p.teleportTo(level,0.5,200,12.5,Set.of(),180F,0F);prepared=true;
        pass("real_connected_landmark_fixture","Real OP2 client in a fresh owned static landmark scene; native blocks only, no setup command edits the running configuration.");publish();
    }
    private static JsonObject controls() throws Exception {
        JsonObject c=new JsonObject();c.addProperty("revision",KeeperService.revision());c.add("stored",KeeperService.storedValues().toJson());
        c.add("effective",KeeperService.values().toJson());c.addProperty("file_sha256",UiEvidence.sha256(KeeperService.configPath()));return c;
    }
    private static JsonObject player(ServerPlayer p) {
        JsonObject j=new JsonObject();j.addProperty("present",p!=null);if(p==null)return j;
        j.addProperty("op_level2",p.hasPermissions(2));j.addProperty("fake_player",p instanceof FakePlayer);j.addProperty("real_channel",p.connection.getConnection().channel()!=null);
        j.addProperty("connected",p.connection.getConnection().isConnected());j.addProperty("settings_channel",p.connection.hasChannel(KeeperNetwork.SnapshotPayload.TYPE));
        j.addProperty("dimension",p.level().dimension().location().toString());j.addProperty("x",p.getX());j.addProperty("y",p.getY());j.addProperty("z",p.getZ());return j;
    }
    private static JsonObject snapshot(ServerPlayer p) throws Exception {JsonObject j=new JsonObject();j.addProperty("tick",server.getTickCount());j.add("player",player(p));j.add("controls",controls());return j;}
    private static void mark(ServerPlayer p,String name) throws Exception {
        real(p);require(prepared&&!MARKS.has(name)&&(name.matches("(normal|compact)_(initial|saved|reload|closed)|compact_denied") || (UiEvidence.providerPort() && name.equals("native_den"))),"Unexpected or duplicate observation marker");
        var current=snapshot(p);MARKS.add(name,current);String mode=name.startsWith("normal")?"normal":"compact";
        if (name.equals("native_den")) {
            require(p.hasPermissions(2) && MARKS.getAsJsonObject("normal_closed").get("controls").equals(current.get("controls")), "Unexpected native command scope or settings change");
            current.add("den", Provider0145.observe(server.overworld()));
            pass("native_dens_command","One active protected Magikarp den at the requested location with no adjacent change after Keeper Save and Reload.");
        } else if(name.endsWith("_saved")) {
            var initial=MARKS.getAsJsonObject(mode+"_initial").getAsJsonObject("controls");
            var expected=initial.getAsJsonObject("stored").deepCopy();expected.getAsJsonObject("spawnRates").addProperty("minecraft:the_end",mode.equals("normal")?37:41);
            require(p.hasPermissions(2)&&expected.equals(current.getAsJsonObject("controls").getAsJsonObject("stored")),"UI save altered unexpected native controls");
            require(!initial.get("revision").equals(current.getAsJsonObject("controls").get("revision"))&&!initial.get("file_sha256").equals(current.getAsJsonObject("controls").get("file_sha256")),"Save did not change revision and disk bytes");
            pass(mode+"_save_persisted","Native UI save changed only the requested End rate and persisted its new revision/file hash.");
        } else if(name.endsWith("_reload")||name.endsWith("_closed")) {
            require(MARKS.getAsJsonObject(mode+"_saved").get("controls").equals(current.get("controls")),"Reload/Close changed saved config bytes");
            pass(name+"_preserved","Native UI refresh/close preserved all stored/effective controls and disk bytes.");
        } else if(name.equals("compact_denied")) {
            require(!p.hasPermissions(2)&&beforeDeop!=null&&beforeDeop.equals(current.get("controls"))&&deniedRequests>=1,"Compact ordinary-player Save changed data or bypassed permission");
            pass("compact_permission_guard","Real compact-form Save after native de-op was rejected by the unchanged production guard with no server mutation.");
        }
        publish();
    }
    private static void publish() throws Exception {
        var state=snapshot(server.getPlayerList().getPlayerByName(UiEvidence.PLAYER));JsonObject info=new JsonObject();info.addProperty("dedicated",server instanceof DedicatedServer);state.add("server",info);
        state.addProperty("prepared",prepared);state.addProperty("allowed_permission_checks",allowedRequests);state.addProperty("denied_permission_checks",deniedRequests);state.add("marks",MARKS.deepCopy());UiEvidence.write("server-state.json",state);
    }
    private static void finish() throws Exception {
        if(UiEvidence.compactVisual()) {
            var p=server.getPlayerList().getPlayerByName(UiEvidence.PLAYER);real(p);
            require(prepared&&p.hasPermissions(2)&&MARKS.size()==0&&beforeDeop==null&&beforeScene.equals(controls()),"Read-only visual case mutated settings or reused a completed interaction case");
            pass("visual_config_unchanged","Compact scrolling-only observation preserved every stored/effective control, revision and config file byte; no Save, Reload, de-op or raid.");
            finished=true;publish();var result=report(true);result.add("final_state",UiEvidence.read("server-state.json"));UiEvidence.write("server-results.json",result);return;
        }
        if (UiEvidence.providerPort()) {
            require(MARKS.size()==5 && MARKS.has("native_den") && MARKS.has("normal_reload")
                    && allowedRequests>=2 && deniedRequests==0, "Provider sequence incomplete");
            require(Provider0145.observe(server.overworld()).equals(MARKS.getAsJsonObject("native_den").get("den")),
                    "Native den state changed before client capture completed");
            finished=true; publish();
            var result=report(true);
            result.add("final_state",UiEvidence.read("server-state.json"));
            UiEvidence.write("server-results.json",result);
            return;
        }
        require(MARKS.size()==9&&allowedRequests>=4&&deniedRequests>=1,"New UI observation sequence incomplete");
        for(String mode:new String[]{"normal","compact"})for(String name:new String[]{"initial","saved","reload","closed"})require(MARKS.has(mode+"_"+name),"Missing UI marker");
        require(MARKS.has("compact_denied"),"Missing ordinary-player compact feedback");finished=true;publish();var result=report(true);result.add("final_state",UiEvidence.read("server-state.json"));UiEvidence.write("server-results.json",result);
    }
    private static void pass(String name,String scope){JsonObject j=new JsonObject();j.addProperty("check",name);j.addProperty("status","passed");j.addProperty("scope",scope);CHECKS.add(j);}
    private static JsonObject report(boolean passed){var j=UiEvidence.provenance(UiEvidence.providerPort()?"0.14.5 provider and native den management checks.":"Only the world-visible settings fixture; previous gameplay scenarios are preserved, not rerun.");j.addProperty("passed",passed);j.add("runtime_identity",identity);j.add("checks",CHECKS.deepCopy());j.add("marks",MARKS.deepCopy());j.addProperty("allowed_permission_checks",allowedRequests);j.addProperty("denied_permission_checks",deniedRequests);return j;}
    private static void fail(Throwable t){failed=true;t.printStackTrace();try{var j=report(false);j.addProperty("error",t.toString());UiEvidence.write("server-results.json",j);}catch(Throwable write){write.printStackTrace();}}
    private static void require(boolean c,String m){UiEvidence.require(c,m);}
    @FunctionalInterface private interface Action{void run()throws Exception;}
}
