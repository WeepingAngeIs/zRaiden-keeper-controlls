package dev.anya.raidkeeper.livetest;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.item.PokeBallItem;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.items.ModItems;
import com.necro.raid.dens.common.party.RaidStoreFactory;
import com.necro.raid.dens.common.raids.RaidInstance;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.RaidState;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.raids.helpers.RaidJoinHelper;
import com.necro.raid.dens.common.raids.helpers.RaidRegionHelper;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import com.necro.raid.dens.common.util.IRaidBattle;
import com.necro.raid.dens.common.util.RaidUtils;
import dev.anya.raidkeeper.livetest.mixin.LiveRaidAssignmentInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Setup and read-only observations for one real, connected fixture player.
 * No method in this class hosts, challenges, damages, finishes, catches, opens
 * rewards, returns the player from a raid, or cleans a live raid into a pass.
 */
public final class LiveRaidServer {
    public static final String SETUP_SCOPE = "Disposable setup: a separate ordinary native Magikarp den, "
            + "one native level-100 Pikachu with Thunderbolt, four Poke Balls and a small Overworld platform. "
            + "The private native assignment method selects the existing boss before interaction; "
            + "its SET_RAID and RAID_DEN_SPAWN events remain active. No boss stats, tier rules, "
            + "battle damage, outcome, reward, or raid-return state are forced.";
    private static final ResourceLocation BOSS_ID = ResourceLocation.parse("cobblemonraiddens:magikarp");
    private static final ResourceLocation POKE_BALL = ResourceLocation.parse("cobblemon:poke_ball");
    private static final BlockPos DEN = new BlockPos(-32, 200, 32);
    private static final Vec3 START = new Vec3(DEN.getX() + 0.5, DEN.getY(), DEN.getZ() + 3.5);
    private static final int BALL_SLOT = 1;
    private static final int BALL_COUNT = 4;

    private static UUID owner;
    private static UUID raidId;
    private static UUID pokemonId;
    private static UUID originalPartyId;
    private static Set<UUID> originalPc = Set.of();
    private static Map<String, Integer> originalInventory = Map.of();
    private static int originalPouchUses;
    private static int initialClears;
    private static boolean preparing;
    private static boolean ready;
    private static String error = "";
    private static RaidBoss assignedBoss;
    private static RaidSession seenSession;
    private static RaidInstance seenInstance;
    private static PokemonBattle seenBattle;
    private static boolean hosted;
    private static boolean battleStarted;
    private static boolean battleSendOut;
    private static boolean damageObserved;
    private static boolean nativeVictory;
    private static boolean rewardOffered;
    private static boolean pouchIssued;
    private static boolean completed;

    private LiveRaidServer() {}

    /** Invoked by the explicitly named disposable-fixture command, before any tested raid action. */
    public static void prepare(ServerPlayer player) {
        requireRealPlayer(player);
        check(owner == null, "The live raid fixture can be prepared only once");
        check(!RaidJoinHelper.isParticipatingOrInQueue(player, false), "Fixture player already has a raid participation");
        check(BattleRegistry.getBattleByParticipatingPlayer(player) == null, "Fixture player already has a battle");
        check(PlayerExtensionsKt.party(player).isEmpty(), "Refusing to replace an existing Pokemon party");
        check(!player.hasPermissions(2), "The native raid host fixture must remain a non-operator");
        owner = player.getUUID();
        preparing = true;
        CustomRaidRegistries.RAID_REGISTRY.requestRaidBoss(BOSS_ID, boss -> {
            try {
                prepareResolved(player, boss);
            } catch (Throwable failure) {
                error = failure.getClass().getSimpleName() + ": " + failure.getMessage();
                preparing = false;
            }
        }, (id, failure) -> {
            error = "Could not load the actual native boss " + id + ": " + failure;
            preparing = false;
        }, player.server);
    }

    private static void prepareResolved(ServerPlayer player, RaidBoss boss) {
        requireRealPlayer(player);
        check(!boss.isAdventure() && boss.getKey().isEmpty()
                        && !CobblemonRaidDens.TIER_CONFIG.get(boss.getTier()).requiresKey(),
                "Expected the known ordinary no-key Magikarp raid");
        check(BOSS_ID.equals(boss.getId()), "Native registry returned a different boss");
        ServerLevel level = player.server.overworld();
        // Setup is confined to an unoccupied platform in this job's disposable world.
        // No protection exception or native raid-arena replacement scope is entered.
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                for (int y = -1; y <= 4; y++) {
                    BlockPos position = DEN.offset(x, y, z);
                    check(level.getBlockEntity(position) == null, "Fixture platform intersects an existing block entity");
                    check(!level.getBlockState(position).is(ModBlocks.RAID_CRYSTAL_BLOCK.value())
                                    && !level.getBlockState(position).is(ModBlocks.RAID_HOME_BLOCK.value()),
                            "Fixture platform intersects an existing raid block");
                }
            }
        }
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                level.setBlock(DEN.offset(x, -1, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                for (int y = 0; y <= 4; y++) level.setBlock(DEN.offset(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        BlockState initial = ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultBlockState()
                .setValue(RaidCrystalBlock.ACTIVE, false)
                .setValue(RaidCrystalBlock.IS_NATURAL, false)
                .setValue(RaidCrystalBlock.CAN_RESET, false);
        check(level.setBlock(DEN, initial, Block.UPDATE_ALL), "Could not place the disposable ordinary den");
        check(level.getBlockEntity(DEN) instanceof RaidCrystalBlockEntity, "Native den block entity missing");
        RaidCrystalBlockEntity crystal = (RaidCrystalBlockEntity) level.getBlockEntity(DEN);
        ((LiveRaidAssignmentInvoker) crystal).raidkeeper_livetest$generateRaid(boss, level, DEN, initial);
        check(BOSS_ID.equals(crystal.getRaidBossLocation()) && crystal.isActive(crystal.getBlockState()),
                "Native assignment did not leave an active Magikarp crystal");
        assignedBoss = crystal.getRaidBoss();
        raidId = crystal.getUuid();
        initialClears = crystal.getClears();

        PlayerPartyStore party = PlayerExtensionsKt.party(player);
        originalPartyId = party.getUuid();
        Pokemon pokemon = PokemonProperties.Companion.parse(
                "pikachu level=100 moves=thunderbolt nature=modest shiny=false").create(player);
        pokemon.heal();
        check(!RaidUtils.isPokemonBlacklisted(pokemon)
                        && !RaidUtils.isAbilityBlacklisted(pokemon.getAbility())
                        && !RaidUtils.isHeldItemBlacklisted(pokemon.heldItem()),
                "The actual native raid rules reject the supplied ordinary fixture Pokemon");
        check(party.add(pokemon), "Could not add the fixture Pokemon through the native party store");
        pokemonId = pokemon.getUuid();
        originalPc = new HashSet<>();
        for (Pokemon existing : PlayerExtensionsKt.pc(player)) originalPc.add(existing.getUuid());

        Item ball = BuiltInRegistries.ITEM.get(POKE_BALL);
        check(ball instanceof PokeBallItem, "The exact runtime has no ordinary native Poke Ball item");
        player.getInventory().setItem(0, ItemStack.EMPTY);
        player.getInventory().setItem(BALL_SLOT, new ItemStack(ball, BALL_COUNT));
        player.getInventory().selected = 0;
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(level, START.x, START.y, START.z, Set.of(), 180F, 20F);
        player.inventoryMenu.broadcastChanges();
        originalInventory = inventoryCounts(player);
        originalPouchUses = pouchUses(player);
        ready = true;
        preparing = false;
    }

    /** Called on the actual server thread. Historical flags record observations, never mutate raids. */
    public static JsonObject observe(ServerPlayer player) {
        JsonObject result = new JsonObject();
        result.addProperty("prepared", ready);
        result.addProperty("preparing", preparing);
        result.addProperty("error", error);
        result.addProperty("completed", completed);
        result.addProperty("setup_scope", SETUP_SCOPE);
        if (!ready || player == null || !player.getUUID().equals(owner)) return result;
        requireRealPlayer(player);
        result.addProperty("fixture_owner_connected", player.server.getPlayerList().getPlayer(owner) == player);
        result.addProperty("player_is_operator", player.hasPermissions(2));
        result.addProperty("dimension", player.level().dimension().location().toString());
        result.addProperty("in_raid_dimension", RaidUtils.isRaidDimension(player.level()));
        result.addProperty("generation_disabled", !CobblemonRaidDens.CONFIG.enable_spawning);
        result.addProperty("ordinary_dens_protected", !CobblemonRaidDens.CONFIG.can_break);
        result.add("den", position(DEN.getX(), DEN.getY(), DEN.getZ()));
        result.add("start", position(START.x, START.y, START.z));
        result.addProperty("raid_id", raidId.toString());
        result.addProperty("fixture_pokemon", pokemonId.toString());
        result.addProperty("ball_slot", BALL_SLOT);
        result.addProperty("initial_ball_count", BALL_COUNT);
        result.addProperty("native_boss_id", assignedBoss.getId().toString());
        result.addProperty("native_tier", assignedBoss.getTier().name());
        result.addProperty("native_format", assignedBoss.getBattleFormat().name());
        result.addProperty("native_health_multiplier", assignedBoss.getHealthMulti());
        result.addProperty("native_catch_rate", assignedBoss.getCatchRate());

        RaidSession current = RaidHelper.ACTIVE_RAIDS.get(raidId);
        if (current != null) {
            seenSession = current;
            hosted |= owner.equals(current.getHost()) && current.isPlayerIn(player)
                    && RaidJoinHelper.isParticipating(player, raidId) && RaidUtils.isRaidDimension(player.level());
            if (current.getActive() != null) seenInstance = current.getActive();
        }
        result.addProperty("session_present", current != null);
        result.addProperty("native_host_observed", hosted);
        result.addProperty("participant", RaidJoinHelper.isParticipating(player, raidId));
        result.addProperty("native_raid_state", seenSession == null ? "NOT_OBSERVED" : seenSession.getRaidState().name());
        if (seenInstance != null) {
            PokemonEntity boss = seenInstance.getBossEntity();
            result.addProperty("boss_entity_id", boss.getId());
            result.add("boss_position", position(boss.getX(), boss.getY(), boss.getZ()));
            result.addProperty("boss_present", !boss.isRemoved() && boss.level() == player.level()
                    && player.serverLevel().getEntity(boss.getId()) == boss);
            result.addProperty("boss_native_state_ready", boss.tickCount > 0 && boss.getPokemon().getEntity() == boss);
            result.addProperty("boss_current_health", seenInstance.getCurrentHealth());
            result.addProperty("boss_max_health", seenInstance.getMaxHealth());
            damageObserved |= seenInstance.getCurrentHealth() < seenInstance.getMaxHealth();
        }
        PokemonBattle currentBattle = BattleRegistry.getBattleByParticipatingPlayer(player);
        if (currentBattle != null) {
            seenBattle = currentBattle;
            battleStarted |= currentBattle.getStarted() && !currentBattle.getEnded()
                    && seenSession != null && ((IRaidBattle) currentBattle).crd_getRaidSession() == seenSession;
            if (currentBattle.getActor(player) instanceof PlayerBattleActor actor) {
                battleSendOut |= actor.getActivePokemon().stream().anyMatch(active ->
                        active.getBattlePokemon() != null && active.getBattlePokemon().getEntity() != null
                                && !active.getBattlePokemon().getEntity().isRemoved());
            }
        }
        result.addProperty("battle_present", currentBattle != null);
        result.addProperty("battle_started_observed", battleStarted);
        result.addProperty("battle_send_out_observed", battleSendOut);
        result.addProperty("native_damage_observed", damageObserved);
        if (seenBattle != null) {
            result.addProperty("battle_id", seenBattle.getBattleId().toString());
            result.addProperty("battle_turn", seenBattle.getTurn());
            result.addProperty("battle_ended", seenBattle.getEnded());
        }
        nativeVictory |= seenSession != null && seenSession.getRaidState() == RaidState.SUCCESS
                && RaidHelper.hasClearedRaid(raidId, player);
        boolean offered = RaidHelper.REWARD_QUEUE.containsKey(owner);
        rewardOffered |= offered;
        result.addProperty("native_victory", nativeVictory);
        result.addProperty("reward_pending", offered);
        result.addProperty("reward_offer_observed", rewardOffered);

        JsonArray caught = new JsonArray();
        boolean caughtMagikarp = false;
        for (Pokemon pokemon : PlayerExtensionsKt.pc(player)) {
            if (!originalPc.contains(pokemon.getUuid())) {
                String species = pokemon.getSpecies().getResourceIdentifier().toString();
                caught.add(species);
                caughtMagikarp |= "cobblemon:magikarp".equals(species);
            }
        }
        result.add("new_pc_species", caught);
        result.addProperty("native_magikarp_caught", caughtMagikarp);
        Map<String, Integer> inventory = inventoryCounts(player);
        int balls = inventory.getOrDefault(POKE_BALL.toString(), 0);
        int pouches = inventory.getOrDefault(BuiltInRegistries.ITEM.getKey(ModItems.RAID_POUCH.value()).toString(), 0);
        pouchIssued |= pouches > originalInventory.getOrDefault("cobblemonraiddens:raid_pouch", 0);
        result.addProperty("ball_count", balls);
        result.addProperty("pouch_count", pouches);
        result.addProperty("pouch_issued_observed", pouchIssued);
        result.addProperty("pouch_hotbar_slot", pouchHotbarSlot(player));
        int uses = pouchUses(player) - originalPouchUses;
        result.addProperty("native_pouch_uses", uses);
        boolean lootIncreased = inventory.entrySet().stream().anyMatch(entry ->
                !entry.getKey().equals(POKE_BALL.toString())
                        && !entry.getKey().equals("cobblemonraiddens:raid_pouch")
                        && entry.getValue() > originalInventory.getOrDefault(entry.getKey(), 0));
        result.addProperty("reward_inventory_increased", lootIncreased);
        result.add("inventory_counts", countsJson(inventory));
        result.add("setup_inventory_counts", countsJson(originalInventory));

        boolean partyRestored = !RaidStoreFactory.hasPlayerParty(owner)
                && PlayerExtensionsKt.party(player).getUuid().equals(originalPartyId)
                && PlayerExtensionsKt.party(player).get(pokemonId) != null;
        boolean returned = player.level().dimension().equals(Level.OVERWORLD)
                && player.position().distanceToSqr(START) < 4.0;
        boolean regionRemoved = RaidRegionHelper.getRegion(raidId) == null;
        var blockEntity = player.server.overworld().getBlockEntity(DEN);
        boolean denRetained = blockEntity instanceof RaidCrystalBlockEntity crystal && crystal.getUuid().equals(raidId);
        int clears = blockEntity instanceof RaidCrystalBlockEntity crystal ? crystal.getClears() : -1;
        result.addProperty("party_restored", partyRestored);
        result.addProperty("returned_to_native_home", returned);
        result.addProperty("region_cleaned", regionRemoved);
        result.addProperty("original_den_retained", denRetained);
        result.addProperty("den_clears", clears);
        result.addProperty("initial_den_clears", initialClears);
        completed = hosted && battleStarted && battleSendOut && damageObserved && nativeVictory
                && rewardOffered && caughtMagikarp && pouchIssued && uses > 0 && lootIncreased
                && !offered && currentBattle == null && current == null
                && !RaidJoinHelper.isParticipating(player, raidId) && partyRestored
                && returned && regionRemoved && denRetained && clears > initialClears;
        result.addProperty("completed", completed);
        return result;
    }

    public static boolean completed() { return completed; }

    private static int pouchHotbarSlot(ServerPlayer player) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).is(ModItems.RAID_POUCH.value())) return slot;
        }
        return -1;
    }

    private static int pouchUses(ServerPlayer player) {
        return player.getStats().getValue(Stats.ITEM_USED.get(ModItems.RAID_POUCH.value()));
    }

    private static Map<String, Integer> inventoryCounts(ServerPlayer player) {
        Map<String, Integer> counts = new TreeMap<>();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty()) counts.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), Integer::sum);
        }
        return counts;
    }

    private static JsonObject countsJson(Map<String, Integer> counts) {
        JsonObject result = new JsonObject();
        counts.forEach(result::addProperty);
        return result;
    }

    private static JsonObject position(double x, double y, double z) {
        JsonObject result = new JsonObject();
        result.addProperty("x", x);
        result.addProperty("y", y);
        result.addProperty("z", z);
        return result;
    }

    private static void requireRealPlayer(ServerPlayer player) {
        check(player != null && !(player instanceof FakePlayer), "A real connected ServerPlayer is required");
        check(player.server.isSameThread(), "Live raid observations must run on the native server thread");
        check(player.connection != null && !player.hasDisconnected()
                        && player.server.getPlayerList().getPlayer(player.getUUID()) == player,
                "The fixture player is not registered through an active native login");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
