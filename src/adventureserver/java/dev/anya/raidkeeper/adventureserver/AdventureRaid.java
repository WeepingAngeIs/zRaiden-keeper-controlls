package dev.anya.raidkeeper.adventureserver;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.pokemon.stats.Stats;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.items.ModItems;
import com.necro.raid.dens.common.party.RaidStoreFactory;
import com.necro.raid.dens.common.raids.RaidInstance;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.RaidState;
import com.necro.raid.dens.common.raids.adventure.RecoverNode;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.raids.helpers.RaidJoinHelper;
import com.necro.raid.dens.common.raids.helpers.RaidRegionHelper;
import com.necro.raid.dens.common.util.IRaidBattle;
import com.necro.raid.dens.common.util.RaidUtils;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.ZipFile;

/** Pre-interaction party setup and passive observations. Never starts/finishes a raid,
 * selects a node, edits boss data/damage, supplies rewards or repairs live battle state. */
public final class AdventureRaid {
    private static UUID owner, raidId, pokemonId, originalParty;
    private static Set<UUID> originalPc = Set.of();
    private static RaidSession session;
    private static final List<Instance> INSTANCES = new ArrayList<>();
    private static final JsonArray CHOICES = new JsonArray();
    private static JsonObject resources = new JsonObject();
    private static boolean prepared, hosted, rewardOffered, pouchIssued, completed;
    private static Vec3 home;
    private static int initialUses;
    private AdventureRaid() {}

    public static void prepare(ServerPlayer player) throws Exception {
        prepare(player, false);
    }
    public static void prepareDefeat(ServerPlayer player) throws Exception {
        AdventureServer.require(AdventureEvidence.defeatPath(), "Weak-party setup is restricted to the normal-defeat scenario");
        prepare(player, true);
    }
    private static void prepare(ServerPlayer player, boolean defeat) throws Exception {
        AdventureServer.real(player);
        AdventureServer.require(AdventureEvidence.candidate() && !prepared && player.hasPermissions(2), "Owned adventure preparation only once");
        var den = AdventureServer.crystal(); RaidBoss boss = den.getRaidBoss();
        AdventureServer.require(boss != null && AdventureServer.AERODACTYL.equals(boss.getId().toString()) && boss.isAdventure()
                && boss.getNodes().size() == 3 && boss.getNodes().get(2) instanceof RecoverNode,
                "The exact native fossil adventure was not selected by the client's /crd command");
        AdventureServer.require(boss.getHealthMulti() == 20 && boss.getCatchRate() == 1F && !den.getBlockState().getValue(RaidCrystalBlock.CAN_RESET), "Native tier or timer setup differs");
        AdventureServer.require(PlayerExtensionsKt.party(player).isEmpty() && BattleRegistry.getBattleByParticipatingPlayer(player) == null
                && !RaidJoinHelper.isParticipatingOrInQueue(player,false), "Refusing to replace existing party/session data");
        owner=player.getUUID();raidId=den.getUuid();home=player.position();originalParty=PlayerExtensionsKt.party(player).getUuid();
        Pokemon pokemon=PokemonProperties.Companion.parse(defeat ? "magikarp level=1 nature=hardy moves=splash shiny=false" : "arceus level=100 nature=modest moves=calmmind,recover,icebeam,earthpower shiny=false").create(player);
        if (!defeat) {
            for (var stat : List.of(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)) pokemon.getIvs().set(stat,31);
            pokemon.getEvs().set(Stats.HP,252);pokemon.getEvs().set(Stats.SPECIAL_ATTACK,252);pokemon.getEvs().set(Stats.DEFENCE,4);
        }
        pokemon.heal();
        AdventureServer.require(!RaidUtils.isPokemonBlacklisted(pokemon) && !RaidUtils.isAbilityBlacklisted(pokemon.getAbility()), "Native rules reject the legal fixture party");
        AdventureServer.require(PlayerExtensionsKt.party(player).add(pokemon), "Native party add failed");pokemonId=pokemon.getUuid();
        originalPc=new HashSet<>();for(Pokemon existing:PlayerExtensionsKt.pc(player)) originalPc.add(existing.getUuid());
        var key=BuiltInRegistries.ITEM.get(ResourceLocation.parse("cobblemonraiddens:raidite"));
        var ball=BuiltInRegistries.ITEM.get(ResourceLocation.parse("cobblemon:poke_ball"));
        AdventureServer.require(key!=Items.AIR && ball!=Items.AIR,"Native key/ball unavailable");
        player.getInventory().setItem(0,new ItemStack(key,1));player.getInventory().setItem(1,new ItemStack(ball,4));player.getInventory().selected=0;
        player.inventoryMenu.broadcastChanges();
        initialUses=player.getStats().getValue(net.minecraft.stats.Stats.ITEM_USED.get(ModItems.RAID_POUCH.value()));
        Path archive=ModList.get().getModFileById("cobblemonraiddens").getFile().getFilePath();
        try(ZipFile zip=new ZipFile(archive.toFile())) {
            for(String path:List.of("data/cobblemonraiddens/raid/boss/aerodactyl.json","data/cobblemonraiddens/tags/raid/boss/fossil_basic.json","data/cobblemonraiddens/tags/raid/boss/fossil_stage_one.json")) {
                var entry=zip.getEntry(path);AdventureServer.require(entry!=null,"Embedded native resource missing: "+path);
                byte[] bytes;try(var in=zip.getInputStream(entry)){bytes=in.readAllBytes();}
                JsonObject item=new JsonObject();item.addProperty("bytes",bytes.length);item.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));resources.add(path,item);
            }
        }
        prepared=true;
    }
    public static void choice(ServerPlayer player,ResourceLocation boss,RaidSession current) {
        if(!prepared || !player.getUUID().equals(owner)) return;
        AdventureServer.real(player);AdventureServer.require(!player.hasPermissions(2) && current.getRaid().equals(raidId),"Wrong player or session at real native choice entry");
        JsonObject item=new JsonObject();item.addProperty("boss",boss.toString());item.addProperty("server_tick",player.server.getTickCount());item.addProperty("node",current.nodes().indexOf(current.currentNode()));CHOICES.add(item);
    }
    public static JsonObject observe(ServerPlayer player) {
        JsonObject result=new JsonObject();result.addProperty("prepared",prepared);result.addProperty("completed",completed);
        if(!prepared || player==null || !player.getUUID().equals(owner))return result;
        AdventureServer.real(player);
        result.addProperty("player_is_operator",player.hasPermissions(2));result.addProperty("generation_disabled",!CobblemonRaidDens.CONFIG.enable_spawning);
        result.addProperty("ordinary_dens_protected",!CobblemonRaidDens.CONFIG.can_break);result.addProperty("raid_id",raidId.toString());
        result.addProperty("fixture_pokemon",pokemonId.toString());result.addProperty("dimension",player.level().dimension().location().toString());
        result.addProperty("in_raid_dimension",RaidUtils.isRaidDimension(player.level()));result.add("native_resource_provenance",resources.deepCopy());
        result.addProperty("party_setup", AdventureEvidence.defeatPath() ? "One fully healed native level-1 hardy Magikarp with Splash supplied before deop. Native legal stats, bosses, AI, damage, moves and outcomes are unchanged. Defeat must occur through normal combat; a native healer is used through the client between visits." : "Native level-100 modest Arceus, legal 31 IVs / 252 HP + 252 SpA + 4 Def EVs; Calm Mind, Recover, Ice Beam and Earth Power. Native bosses, weights, moves, tiers and outcomes are unchanged; no balance claim.");
        RaidSession current=RaidHelper.ACTIVE_RAIDS.get(raidId);
        if(current!=null) {
            session=current;hosted|=current.isAdventure() && owner.equals(current.getHost()) && current.isPlayerIn(player)
                    && RaidJoinHelper.isParticipating(player,raidId) && RaidUtils.isRaidDimension(player.level());
            if(current.getActive()!=null && INSTANCES.stream().noneMatch(i->i.raid==current.getActive()))INSTANCES.add(new Instance(current.getActive()));
        }
        result.addProperty("session_present",current!=null);result.addProperty("native_host_observed",hosted);
        result.addProperty("participant",RaidJoinHelper.isParticipating(player,raidId));
        result.addProperty("native_raid_state",session==null?"NOT_OBSERVED":session.getRaidState().name());
        boolean recovered=session!=null && session.nodes().size()==4 && session.nodes().get(2) instanceof RecoverNode && session.nodes().get(2).isCompleted();
        result.addProperty("recovery_node_completed",recovered);result.add("native_choices",CHOICES.deepCopy());
        PokemonBattle battle=BattleRegistry.getBattleByParticipatingPlayer(player);
        result.addProperty("battle_present",battle!=null);
        if(battle!=null) {
            result.addProperty("battle_id",battle.getBattleId().toString());result.addProperty("battle_turn",battle.getTurn());
            if(battle.getActor(player) instanceof PlayerBattleActor actor) {
                for(var active:actor.getActivePokemon())if(active.getBattlePokemon()!=null) {
                    Pokemon pokemon=active.getBattlePokemon().getEffectedPokemon();
                    result.addProperty("player_pokemon_hp",pokemon.getCurrentHealth());result.addProperty("player_pokemon_max_hp",pokemon.getMaxHealth());
                }
            }
        }
        JsonArray history=new JsonArray();
        for(Instance item:INSTANCES) {
            RaidInstance instance=item.raid;PokemonEntity boss=instance.getBossEntity();
            item.damaged|=instance.getCurrentHealth()<instance.getMaxHealth();
            if(battle!=null && current!=null && current.getActive()==instance) {
                item.battleId=battle.getBattleId();item.started|=battle.getStarted() && ((IRaidBattle)battle).crd_getRaidSession()==session;
                if(battle.getActor(player) instanceof PlayerBattleActor actor)item.sent|=actor.getActivePokemon().stream().anyMatch(a->a.getBattlePokemon()!=null && a.getBattlePokemon().getEntity()!=null && !a.getBattlePokemon().getEntity().isRemoved());
            }
            JsonObject entry=new JsonObject();entry.addProperty("species",boss.getPokemon().getSpecies().getResourceIdentifier().toString());entry.addProperty("state",instance.getRaidState().name());
            entry.addProperty("battle_started",item.started);entry.addProperty("send_out",item.sent);entry.addProperty("damage_observed",item.damaged);
            if(item.battleId!=null)entry.addProperty("battle_id",item.battleId.toString());history.add(entry);
            if(current!=null && current.getActive()==instance && !instance.isFinished()) {
                result.addProperty("boss_entity_id",boss.getId());result.addProperty("boss_species",boss.getPokemon().getSpecies().getResourceIdentifier().toString());
                result.addProperty("boss_ready",boss.tickCount>0 && boss.getPokemon().getEntity()==boss && !boss.isRemoved());
                result.addProperty("boss_present",!boss.isRemoved() && boss.level()==player.level());result.addProperty("instance_index",INSTANCES.indexOf(item));
                result.addProperty("boss_current_health",instance.getCurrentHealth());result.addProperty("boss_max_health",instance.getMaxHealth());
            }
        }
        result.add("instances",history);result.addProperty("instance_count",INSTANCES.size());
        boolean won=session!=null && session.getRaidState()==RaidState.SUCCESS && RaidHelper.hasClearedRaid(raidId,player);
        boolean offered=RaidHelper.REWARD_QUEUE.containsKey(owner);rewardOffered|=offered;
        result.addProperty("native_victory",won);result.addProperty("reward_pending",offered);result.addProperty("reward_offered",rewardOffered);
        JsonArray caught=new JsonArray();boolean caughtFinal=false;
        for(Pokemon pokemon:PlayerExtensionsKt.pc(player))if(!originalPc.contains(pokemon.getUuid())) {
            String species=pokemon.getSpecies().getResourceIdentifier().toString();caught.add(species);caughtFinal|=species.equals("cobblemon:aerodactyl");
        }
        result.add("new_pc_species",caught);result.addProperty("native_final_boss_caught",caughtFinal);
        Map<String,Integer> counts=new TreeMap<>();int pouchSlot=-1;
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++) {
            ItemStack stack=player.getInventory().getItem(slot);if(!stack.isEmpty())counts.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),stack.getCount(),Integer::sum);
            if(slot<9 && stack.is(ModItems.RAID_POUCH.value()))pouchSlot=slot;
        }
        JsonObject inventory=new JsonObject();counts.forEach(inventory::addProperty);result.add("inventory",inventory);
        int pouches=counts.getOrDefault("cobblemonraiddens:raid_pouch",0),balls=counts.getOrDefault("cobblemon:poke_ball",0);pouchIssued|=pouches>0;
        int uses=player.getStats().getValue(net.minecraft.stats.Stats.ITEM_USED.get(ModItems.RAID_POUCH.value()))-initialUses;
        boolean loot=counts.entrySet().stream().anyMatch(e->!Set.of("cobblemon:poke_ball","cobblemonraiddens:raid_pouch","cobblemonraiddens:raidite").contains(e.getKey()) && e.getValue()>0);
        result.addProperty("ball_count",balls);result.addProperty("key_count",counts.getOrDefault("cobblemonraiddens:raidite",0));
        result.addProperty("pouch_count",pouches);result.addProperty("pouch_slot",pouchSlot);result.addProperty("pouch_issued",pouchIssued);result.addProperty("pouch_uses",uses);result.addProperty("loot_received",loot);
        boolean restored=!RaidStoreFactory.hasPlayerParty(owner) && PlayerExtensionsKt.party(player).getUuid().equals(originalParty) && PlayerExtensionsKt.party(player).get(pokemonId)!=null;
        boolean returned=player.level().dimension().equals(Level.OVERWORLD) && player.position().distanceToSqr(home)<4;
        boolean regionRemoved=RaidRegionHelper.getRegion(raidId)==null;
        var den=AdventureServer.crystal();boolean retained=den.getUuid().equals(raidId);int clears=den.getClears();
        result.addProperty("party_restored",restored);result.addProperty("returned_home",returned);result.addProperty("region_cleaned",regionRemoved);result.addProperty("den_retained",retained);result.addProperty("den_clears",clears);
        boolean allWon=INSTANCES.size()==3 && INSTANCES.stream().allMatch(i->i.started && i.sent && i.damaged && i.raid.getRaidState()==RaidState.SUCCESS);
        completed=hosted && allWon && CHOICES.size()==2 && recovered && won && rewardOffered && caughtFinal && balls==3 && pouchIssued && uses==1 && loot
                && !offered && battle==null && current==null && !RaidJoinHelper.isParticipating(player,raidId) && restored && returned && regionRemoved && retained && clears==1 && !player.hasPermissions(2);
        result.addProperty("completed",completed);
        return result;
    }
    public static boolean completed(){return completed;}
    private static final class Instance {
        final RaidInstance raid;boolean started,sent,damaged;UUID battleId;
        Instance(RaidInstance raid){this.raid=raid;}
    }
}
