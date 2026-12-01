package com.medievalfactions.gametest;

import com.medievalfactions.MedievalFactions;
import com.medievalfactions.data.MFAdvancedSavedData;
import com.medievalfactions.data.MFFactionSavedData;
import com.medievalfactions.data.MFWorldSavedData;
import com.medievalfactions.domain.MFCitizenSimulation;
import com.medievalfactions.domain.MFWorkstationRules;
import com.medievalfactions.domain.MFRecipeCatalog;
import com.medievalfactions.domain.MFAdvancedSystems;
import com.medievalfactions.domain.MFHorseLifecycle;
import com.medievalfactions.domain.MFAdventureSystems;
import com.medievalfactions.domain.MFCityPlanner;
import com.medievalfactions.domain.MFDragonLifecycle;
import com.medievalfactions.domain.MFFamilyCare;
import com.medievalfactions.domain.MFTacticalWarfare;
import com.medievalfactions.domain.MFCitizenState;
import com.medievalfactions.domain.MFRaceBiology;
import com.medievalfactions.domain.MFWorkOrderState;
import com.medievalfactions.domain.MFGameCatalog;
import com.medievalfactions.entity.MFResidentEntity;
import com.medievalfactions.registry.MFBlocks;
import com.medievalfactions.registry.MFEntities;
import com.medievalfactions.registry.MFItems;
import com.medievalfactions.registry.MFSounds;
import com.medievalfactions.item.MFPotionItem;
import com.medievalfactions.network.MFManagementAccessRules;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Runtime registry and persistent-data checks executed against a real NeoForge GameTestServer. */
@GameTestHolder(MedievalFactions.MOD_ID)
public final class MFRegistryGameTests {
    private MFRegistryGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void managementDashboardAccessAndThrottleAreEnforced(GameTestHelper helper) {
        helper.assertTrue(MFManagementAccessRules.canViewGlobalDashboard(true),
                "Operators must retain access to the global management dashboard");
        helper.assertTrue(!MFManagementAccessRules.canViewGlobalDashboard(false),
                "Non-operators must not receive world-wide faction and settlement data");
        helper.assertTrue(MFManagementAccessRules.mayRequest(100L, 95L),
                "A new dashboard request must be accepted after the five-tick cooldown");
        helper.assertTrue(!MFManagementAccessRules.mayRequest(99L, 95L),
                "Dashboard requests inside the cooldown must be rejected");
        helper.assertTrue(MFManagementAccessRules.mayRequest(94L, 95L),
                "A server time rollback must not lock dashboard access");
        helper.succeed();
    }

    /** Dashboard packet constructors enforce page and payload bounds before network dispatch. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void managementPacketsRejectInvalidPagesAndOversizedSnapshots(GameTestHelper helper) {
        var firstPage = new com.medievalfactions.network.MFManagementRequestPayload(0, 1);
        var lastPage = new com.medievalfactions.network.MFManagementRequestPayload(
                com.medievalfactions.network.MFManagementRequestPayload.PAGE_COUNT - 1, 2);
        helper.assertTrue(firstPage.page() == 0 && firstPage.requestId() == 1
                        && lastPage.page() == 7 && lastPage.requestId() == 2,
                "Management request must accept valid boundary pages and request ids");
        helper.assertTrue(rejectsPayload(() -> new com.medievalfactions.network.MFManagementRequestPayload(-1, 3)),
                "Management request accepted a negative page");
        helper.assertTrue(rejectsPayload(() -> new com.medievalfactions.network.MFManagementRequestPayload(8, 4)),
                "Management request accepted a page outside the dashboard");
        helper.assertTrue(rejectsPayload(() -> new com.medievalfactions.network.MFManagementRequestPayload(0, 0)),
                "Management request accepted a non-positive request id");

        var normalized = new com.medievalfactions.network.MFManagementSnapshotPayload(0, 1, null, null);
        helper.assertTrue(normalized.title().equals("MEDIEVAL FACTIONS") && normalized.body().isEmpty(),
                "Management snapshot did not normalize nullable text");
        helper.assertTrue(!rejectsPayload(() -> new com.medievalfactions.network.MFManagementSnapshotPayload(
                        7, 2, "x".repeat(com.medievalfactions.network.MFManagementSnapshotPayload.MAX_TITLE_CHARS),
                        "x".repeat(com.medievalfactions.network.MFManagementSnapshotPayload.MAX_BODY_CHARS))),
                "Management snapshot rejected payloads exactly at the documented limits");
        helper.assertTrue(rejectsPayload(() -> new com.medievalfactions.network.MFManagementSnapshotPayload(
                        0, 3, "x".repeat(com.medievalfactions.network.MFManagementSnapshotPayload.MAX_TITLE_CHARS + 1), "")),
                "Management snapshot accepted an oversized title");
        helper.assertTrue(rejectsPayload(() -> new com.medievalfactions.network.MFManagementSnapshotPayload(
                        0, 4, "Valid", "x".repeat(com.medievalfactions.network.MFManagementSnapshotPayload.MAX_BODY_CHARS + 1))),
                "Management snapshot accepted an oversized body");
        helper.assertTrue(rejectsPayload(() -> new com.medievalfactions.network.MFManagementSnapshotPayload(8, 5, "Valid", "")),
                "Management snapshot accepted an invalid page");
        helper.assertTrue(rejectsPayload(() -> new com.medievalfactions.network.MFManagementSnapshotPayload(0, 0, "Valid", "")),
                "Management snapshot accepted a non-positive request id");

        helper.assertTrue(com.medievalfactions.network.MFManagementAccessRules.matchesPendingRequest(
                        true, 3, 41, 3, 41),
                "Current management response was not accepted");
        helper.assertTrue(!com.medievalfactions.network.MFManagementAccessRules.matchesPendingRequest(
                        true, 3, 42, 3, 41),
                "Delayed response from an earlier request was accepted on the same page");
        helper.assertTrue(!com.medievalfactions.network.MFManagementAccessRules.matchesPendingRequest(
                        false, 3, 41, 3, 41),
                "Response was accepted after the request was no longer pending");
        helper.assertTrue(!com.medievalfactions.network.MFManagementAccessRules.matchesPendingRequest(
                        true, 4, 41, 3, 41),
                "Response for a different page was accepted");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void allItemsHaveRuntimeRegistrations(GameTestHelper helper) {
        var items = MFItems.all();
        helper.assertTrue(items.size() == 44, "Expected 44 registered item models, found " + items.size());
        for (var entry : items.entrySet()) {
            var item = entry.getValue().get();
            helper.assertTrue(item != null, "Missing item registration: " + entry.getKey());
            helper.assertTrue(!new ItemStack(item).isEmpty(), "Could not construct item stack: " + entry.getKey());
        }
        helper.assertTrue(MFItems.all().get("hunter_bow").get() instanceof BowItem, "hunter_bow must be a BowItem");
        helper.assertTrue(MFItems.all().get("crossbow_bolt").get() instanceof ArrowItem, "crossbow_bolt must be ArrowItem ammunition");
        helper.assertTrue(MFItems.all().get("fishing_rod").get() instanceof FishingRodItem, "fishing_rod must be functional");
        helper.assertTrue(MFItems.all().get("iron_axe").get() instanceof AxeItem, "iron_axe must be an AxeItem");
        helper.assertTrue(MFItems.all().get("iron_pickaxe").get() instanceof PickaxeItem, "iron_pickaxe must be a PickaxeItem");
        helper.assertTrue(MFItems.all().get("stone_shovel").get() instanceof ShovelItem, "stone_shovel must be a ShovelItem");
        helper.assertTrue(MFItems.all().get("iron_sword").get() instanceof SwordItem, "iron_sword must be a SwordItem");
        helper.assertTrue(MFItems.all().get("orc_shield").get() instanceof ShieldItem, "orc_shield must be a ShieldItem");
        helper.assertTrue(MFItems.all().get("healing_potion").get() instanceof MFPotionItem, "healing_potion must be consumable");
        helper.assertTrue(MFItems.all().get("fire_potion").get() instanceof MFPotionItem, "fire_potion must be consumable");
        helper.assertTrue(MFItems.all().get("blacksmith_anvil").get() instanceof BlockItem, "block item must wrap its registered block");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void everyEntityTypeCanBeConstructed(GameTestHelper helper) {
        verifyEntity(helper, MFEntities.GUARD.get(), "guard");
        verifyEntity(helper, MFEntities.RESIDENT.get(), "resident");
        verifyEntity(helper, MFEntities.HORSE.get(), "horse_mount");
        verifyEntity(helper, MFEntities.DRAGON.get(), "dragon");
        verifyEntity(helper, MFEntities.CENTAUR.get(), "centaur");
        verifyEntity(helper, MFEntities.HARPY.get(), "harpy");
        verifyEntity(helper, MFEntities.MERFOLK.get(), "merfolk");
        verifyEntity(helper, MFEntities.DRACONID.get(), "draconid");
        verifyEntity(helper, MFEntities.WOLF.get(), "giant_wolf");
        verifyEntity(helper, MFEntities.GRIFFIN.get(), "griffin");
        verifyEntity(helper, MFEntities.PHOENIX.get(), "phoenix");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void blocksAndSoundsAreRegistered(GameTestHelper helper) {
        helper.assertTrue(MFBlocks.BLACKSMITH_ANVIL.get() != null, "blacksmith_anvil missing");
        helper.assertTrue(MFBlocks.TOWN_HALL_BRICK.get() != null, "town_hall_brick missing");
        helper.assertTrue(MFBlocks.FORGE_CONTROLLER.get() != null, "forge_controller missing");
        helper.assertTrue(MFBlocks.ARCANE_WORKBENCH.get() != null, "arcane_workbench missing");
        helper.assertTrue(MFBlocks.ROYAL_BANNERS.get() != null, "royal_banners missing");
        helper.assertTrue(MFBlocks.WINDMILL.get() != null, "windmill missing");
        helper.assertTrue(MFBlocks.SUNSTEEL_ORE.get() != null, "sunsteel_ore missing");
        helper.assertTrue(MFBlocks.DEEPSLATE_SUNSTEEL_ORE.get() != null, "deepslate_sunsteel_ore missing");
        helper.assertTrue(MFSounds.COMBAT_SWORD_SWING_LIGHT.get() != null, "combat sword sound missing");
        helper.assertTrue(MFSounds.PROFESSION_MINING_PICK.get() != null, "profession mining sound missing");
        helper.assertTrue(MFSounds.CREATURE_DRAGON_ROAR.get() != null, "dragon roar sound missing");
        helper.succeed();
    }

    /**
     * Uses Minecraft's real CompoundTag and registry provider to round-trip all three
     * SavedData stores. This complements the lightweight javac stub test and catches
     * serialization incompatibilities that are invisible outside a GameTestServer.
     */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void savedDataRoundTripsAndRejectsFutureSchemas(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        UUID founder = UUID.randomUUID();

        MFFactionSavedData factions = new MFFactionSavedData();
        var faction = factions.createFaction("Persisted Keep", founder, MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create GameTest faction"));
        CompoundTag factionTag = factions.save(new CompoundTag(), registries);
        MFFactionSavedData loadedFactions = MFFactionSavedData.load(factionTag, registries);
        helper.assertTrue(loadedFactions.getFaction(faction.id()).isPresent(),
                "Faction record was lost during real NBT round-trip");
        helper.assertTrue(loadedFactions.isMember(faction.id(), founder),
                "Faction membership was lost during real NBT round-trip");

        MFWorldSavedData world = new MFWorldSavedData();
        var profile = world.createProfile(founder, MFGameCatalog.RaceFamily.HUMANS,
                MFGameCatalog.CombatClass.WARRIOR, MFGameCatalog.Profession.MINER, 0x4D465F31L)
                .orElseThrow(() -> new AssertionError("Could not create GameTest profile"));
        var settlement = world.createSettlement(faction.id(), "Persisted Hold")
                .orElseThrow(() -> new AssertionError("Could not create GameTest settlement"));
        helper.assertTrue(world.addSettlementFood(settlement.id(), 37L), "Could not seed settlement food");
        helper.assertTrue(world.adjustSettlementTreasury(settlement.id(), 275L), "Could not seed settlement treasury");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:oak_log", 2L),
                "Could not seed production ingredients");
        MFCitizenState carpenter = MFCitizenState.create(faction.id(), settlement.id(), "GameTest Carpenter",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(carpenter, faction.primaryRace()), "Could not register production worker");
        var workOrder = world.startWorkOrder(settlement.id(), carpenter.id(), "cut_planks")
                .orElseThrow(() -> new AssertionError("Could not reserve ingredients for production"));

        CompoundTag worldTag = world.save(new CompoundTag(), registries);
        MFWorldSavedData loadedWorld = MFWorldSavedData.load(worldTag, registries);
        helper.assertTrue(loadedWorld.profile(founder).map(p -> p.element() == profile.element()).orElse(false),
                "Character profile was lost during real NBT round-trip");
        helper.assertTrue(loadedWorld.settlement(settlement.id())
                        .map(s -> s.foodRations() == 37L && s.treasuryCopper() == 275L
                                && s.inventory().getOrDefault("minecraft:oak_log", 0L) == 1L)
                        .orElse(false),
                "Settlement stock/treasury or reserved input was lost during real NBT round-trip");
        helper.assertTrue(loadedWorld.citizen(carpenter.id()).isPresent(),
                "Production worker was lost during real NBT round-trip");
        helper.assertTrue(loadedWorld.workOrders(settlement.id()).stream()
                        .anyMatch(order -> order.id().equals(workOrder.id()) && order.status() == MFWorkOrderState.Status.RUNNING),
                "Running production order was lost during real NBT round-trip");
        loadedWorld.advanceOneDay();
        helper.assertTrue(loadedWorld.workOrders(settlement.id()).stream()
                        .anyMatch(order -> order.id().equals(workOrder.id()) && order.status() == MFWorkOrderState.Status.COMPLETED),
                "Restored production order did not resume to completion");
        helper.assertTrue(loadedWorld.settlement(settlement.id())
                        .map(value -> value.inventory().getOrDefault("minecraft:oak_planks", 0L) == 4L).orElse(false),
                "Restored production order did not create its output exactly once");

        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID citizenId = UUID.randomUUID();
        var schedule = new MFCitizenSimulation.CitizenSchedule(citizenId, List.of(
                new MFCitizenSimulation.ScheduleEntry(480, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint("minecraft:overworld", 12, 64, -8)),
                new MFCitizenSimulation.ScheduleEntry(1080, MFCitizenSimulation.Activity.SLEEP,
                        new MFCitizenSimulation.Waypoint("minecraft:overworld", 2, 64, 3))));
        helper.assertTrue(!advanced.storeSimulationRecord("citizen_schedules", UUID.randomUUID(), schedule,
                        MFCitizenSimulation.CitizenSchedule.class),
                "A citizen schedule was accepted under a key belonging to another resident");
        helper.assertTrue(advanced.count("citizen_schedules") == 0,
                "Rejected schedule identity unexpectedly changed persistent records");
        helper.assertTrue(!advanced.storeSimulationRecord("unknown_bucket", citizenId, schedule,
                        MFCitizenSimulation.CitizenSchedule.class),
                "Unknown advanced-data bucket was accepted");
        helper.assertTrue(advanced.storeSimulationRecord("citizen_schedules", citizenId, schedule,
                        MFCitizenSimulation.CitizenSchedule.class),
                "Could not store representative advanced record");
        CompoundTag advancedTag = advanced.save(new CompoundTag(), registries);
        MFAdvancedSavedData loadedAdvanced = MFAdvancedSavedData.load(advancedTag, registries);
        helper.assertTrue(loadedAdvanced.record("citizen_schedules", citizenId,
                        MFCitizenSimulation.CitizenSchedule.class).map(schedule::equals).orElse(false),
                "Nested advanced record was lost or changed during real NBT/JSON round-trip");
        helper.assertTrue(loadedAdvanced.removeSimulationRecord("citizen_schedules", citizenId),
                "A persisted citizen schedule could not be removed by its stable key");
        helper.assertTrue(!loadedAdvanced.removeSimulationRecord("citizen_schedules", citizenId),
                "Removing the same citizen schedule twice reported a phantom record");

        // Old unversioned files are treated as schema zero and remain readable.
        helper.assertTrue(MFFactionSavedData.load(new CompoundTag(), registries).allFactions().isEmpty(),
                "Legacy unversioned faction data should load as empty");
        helper.assertTrue(MFWorldSavedData.load(new CompoundTag(), registries).profile(founder).isEmpty(),
                "Legacy unversioned world data should load as empty");
        helper.assertTrue(MFAdvancedSavedData.load(new CompoundTag(), registries).count("citizen_schedules") == 0,
                "Legacy unversioned advanced data should load as empty");

        CompoundTag future = new CompoundTag();
        future.putInt("schema_version", 999);
        helper.assertTrue(rejectsSchema(() -> MFFactionSavedData.load(future, registries)),
                "Faction SavedData accepted a future schema version");
        helper.assertTrue(rejectsSchema(() -> MFWorldSavedData.load(future, registries)),
                "World SavedData accepted a future schema version");
        helper.assertTrue(rejectsSchema(() -> MFAdvancedSavedData.load(future, registries)),
                "Advanced SavedData accepted a future schema version");

        CompoundTag malformed = new CompoundTag();
        malformed.putString("schema_version", "2");
        helper.assertTrue(rejectsSchema(() -> MFFactionSavedData.load(malformed, registries)),
                "Faction SavedData accepted a non-integer schema marker");
        helper.assertTrue(rejectsSchema(() -> MFWorldSavedData.load(malformed, registries)),
                "World SavedData accepted a non-integer schema marker");
        helper.assertTrue(rejectsSchema(() -> MFAdvancedSavedData.load(malformed, registries)),
                "Advanced SavedData accepted a non-integer schema marker");

        helper.succeed();
    }


    /** Escrowed recipe inputs are refunded exactly once when an unstarted job is cancelled. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void cancellingUnstartedProductionRefundsInputsExactlyOnce(GameTestHelper helper) {
        UUID factionId = UUID.randomUUID();
        MFWorldSavedData world = new MFWorldSavedData();
        var settlement = world.createSettlement(factionId, "Refund Test Town")
                .orElseThrow(() -> new AssertionError("Could not create refund test settlement"));
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:oak_log", 2L),
                "Could not stock the refund test settlement");
        MFCitizenState worker = MFCitizenState.create(factionId, settlement.id(), "Refund Carpenter",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(worker, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register refund test carpenter");

        var order = world.startWorkOrder(settlement.id(), worker.id(), "cut_planks")
                .orElseThrow(() -> new AssertionError("Could not start refund test production order"));
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 1L,
                "Starting the job did not escrow exactly one oak log");
        helper.assertTrue(world.cancelUnstartedWorkOrder(order.id()),
                "Unstarted production order could not be cancelled");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 2L,
                "Cancelling the job did not refund its reserved input");
        helper.assertTrue(!world.cancelUnstartedWorkOrder(order.id()),
                "Cancelling the same production order twice was not rejected");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 2L,
                "Repeated cancellation duplicated refunded materials");

        var completedOrder = world.startWorkOrder(settlement.id(), worker.id(), "cut_planks")
                .orElseThrow(() -> new AssertionError("Could not restart production after cancellation"));
        world.advanceOneDay();
        helper.assertTrue(!world.cancelUnstartedWorkOrder(completedOrder.id()),
                "A production order that has progressed was incorrectly refundable");
        helper.assertTrue(world.workOrders(settlement.id()).stream()
                        .anyMatch(value -> value.id().equals(completedOrder.id())
                                && value.status() == MFWorkOrderState.Status.COMPLETED),
                "Restarted production did not complete after one simulation day");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_planks", 0L) == 4L,
                "Restarted production did not credit its output exactly once");
        helper.succeed();
    }

    /** Residents must reach a compatible physical station before their recipe inputs are reserved. */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void autonomousResidentsRequirePhysicalWorkstations(GameTestHelper helper) {
        UUID factionId = UUID.randomUUID();
        MFWorldSavedData world = new MFWorldSavedData();
        var settlement = world.createSettlement(factionId, "Worker Test Town")
                .orElseThrow(() -> new AssertionError("Could not create worker test settlement"));
        helper.assertTrue(world.addSettlementFood(settlement.id(), 10L), "Could not provide worker food");
        var secure = world.settlement(settlement.id()).orElseThrow().withSecurityAndInfrastructure(80, 50);
        helper.assertTrue(world.replaceSettlement(secure), "Could not secure worker test settlement");

        MFCitizenState firstWorker = MFCitizenState.create(factionId, settlement.id(), "Autonomous Carpenter",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(firstWorker, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register autonomous carpenter");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:oak_log", 1L),
                "Could not stock the funded recipe");

        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        MFFactionSavedData factions = new MFFactionSavedData();
        // The real server day creates the work directive, but does not reserve
        // inputs until the resident reaches a valid physical workstation.
        advanced.advanceToDay(world, factions, 0L); // first server tick establishes the advanced-data baseline
        world.advanceOneDay();                     // MFWorldEvents.observeMinecraftDay advances core world data
        advanced.advanceToDay(world, factions, 1L);
        var directive = advanced.record("npc_directives", firstWorker.id(),
                MFAdvancedSystems.NpcDirective.class).orElse(null);
        helper.assertTrue(directive != null && directive.intent() == MFAdvancedSystems.NpcIntent.WORK,
                "Daily simulation did not schedule the carpenter to work");
        helper.assertTrue(world.workOrders(settlement.id()).isEmpty(),
                "Daily planning started an order before the resident reached a workstation");

        helper.assertTrue(!MFWorkstationRules.supports("cut_planks", "minecraft:stone"),
                "A stone block was incorrectly accepted as a carpentry station");
        helper.assertTrue(MFWorkstationRules.supports("cut_planks", "minecraft:crafting_table"),
                "Crafting table was not accepted for cut_planks");
        helper.assertTrue(MFWorkstationRules.supports("smelt_iron", "minecraft:blast_furnace"),
                "Blast furnace was not accepted for smelt_iron");
        helper.assertTrue(MFWorkstationRules.supports("forge_iron_sword", "medieval_factions:blacksmith_anvil"),
                "Registered blacksmith anvil was not accepted for forging");
        helper.assertTrue(!MFWorkstationRules.supports("recipe_not_registered", "minecraft:crafting_table"),
                "Unknown recipes must not accept arbitrary stations");
        helper.assertTrue(advanced.startResidentWorkOrder(world, firstWorker.id(), "minecraft:stone", 1L).isEmpty(),
                "Resident started work at an incompatible block");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 1L,
                "Rejected workstation consumed the resident's material");

        var started = advanced.startResidentWorkOrder(world, firstWorker.id(), "minecraft:crafting_table", 1L)
                .orElseThrow(() -> new AssertionError("Carpenter could not start at a compatible workstation"));
        helper.assertTrue(started.recipeId().equals("cut_planks")
                        && started.status() == MFWorkOrderState.Status.RUNNING,
                "Carpenter started an unexpected production order");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 0L,
                "Starting at the physical station did not reserve the oak log");

        // Repeated station-arrival ticks return the same active work order instead of duplicating it.
        var repeated = advanced.startResidentWorkOrder(world, firstWorker.id(), "minecraft:crafting_table", 1L)
                .orElseThrow(() -> new AssertionError("Existing station work order was not recognized"));
        helper.assertTrue(repeated.id().equals(started.id())
                        && world.workOrders(settlement.id()).stream()
                            .filter(order -> order.workerId().equals(firstWorker.id()) && order.active()).count() == 1L,
                "Repeated workstation arrival duplicated the active order");

        MFCitizenState secondWorker = MFCitizenState.create(factionId, settlement.id(), "Unfunded Carpenter",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(secondWorker, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register second carpenter");
        world.advanceOneDay();                     // advances the running production order exactly once
        advanced.advanceToDay(world, factions, 2L);
        helper.assertTrue(advanced.startResidentWorkOrder(world, secondWorker.id(), "minecraft:crafting_table", 2L).isEmpty(),
                "Carpenter without ingredients started a funded order");
        helper.assertTrue(world.workOrders(settlement.id()).stream()
                        .anyMatch(order -> order.id().equals(started.id())
                                && order.status() == MFWorkOrderState.Status.COMPLETED),
                "Station-funded production did not complete on the next simulation day");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_planks", 0L) == 4L,
                "Completed physical-station job did not create exactly four planks");
        helper.assertTrue(MFWorkstationRules.supports("cut_stone_bricks", "minecraft:stonecutter"),
                "Stonecutter recipe must require a real stonecutter");
        helper.assertTrue(MFWorkstationRules.supports("smoke_beef", "minecraft:smoker"),
                "Butcher recipe must accept a smoker");
        helper.assertTrue(!MFWorkstationRules.supports("smoke_beef", "minecraft:crafting_table"),
                "Butcher recipe must reject a crafting table");

        MFCitizenState butcher = MFCitizenState.create(factionId, settlement.id(), "Settlement Butcher",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.BUTCHER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(butcher, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register butcher");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:beef", 1L)
                        && world.addSettlementStock(settlement.id(), "minecraft:coal", 1L),
                "Could not stock butcher recipe inputs");
        advanced.advanceToDay(world, factions, 3L);
        var butcherOrder = advanced.startResidentWorkOrder(world, butcher.id(), "minecraft:smoker", 3L)
                .orElseThrow(() -> new AssertionError("Butcher could not start at a smoker"));
        helper.assertTrue(butcherOrder.recipeId().equals("smoke_beef")
                        && world.settlement(settlement.id()).orElseThrow().inventory()
                                .getOrDefault("minecraft:beef", 0L) == 0L,
                "Butcher recipe did not reserve its real ingredients at the smoker");
        world.advanceOneDay();
        advanced.advanceToDay(world, factions, 4L);
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:cooked_beef", 0L) == 1L,
                "Completed butcher work order did not create exactly one cooked beef");
        helper.assertTrue(MFWorkstationRules.supports("weave_white_carpet", "minecraft:loom"),
                "Tailor carpet recipe must accept a loom");
        helper.assertTrue(MFWorkstationRules.supports("craft_redstone_repeater", "minecraft:crafting_table"),
                "Engineer repeater recipe must accept a crafting table");
        helper.assertTrue(MFWorkstationRules.supports("craft_observer", "minecraft:crafting_table"),
                "Engineer observer recipe must accept a crafting table");
        helper.assertTrue(!MFWorkstationRules.supports("craft_observer", "minecraft:furnace"),
                "Engineer observer recipe must reject a furnace");

        MFCitizenState engineer = MFCitizenState.create(factionId, settlement.id(), "Settlement Engineer",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.ENGINEER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(engineer, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register engineer");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:redstone_torch", 2L)
                        && world.addSettlementStock(settlement.id(), "minecraft:redstone", 1L)
                        && world.addSettlementStock(settlement.id(), "minecraft:stone", 3L),
                "Could not stock engineer recipe inputs");
        advanced.advanceToDay(world, factions, 5L);
        var engineerOrder = advanced.startResidentWorkOrder(world, engineer.id(), "minecraft:crafting_table", 5L)
                .orElseThrow(() -> new AssertionError("Engineer could not start repeater recipe"));
        helper.assertTrue(engineerOrder.recipeId().equals("craft_redstone_repeater"),
                "Engineer selected an unexpected recipe");
        world.advanceOneDay();
        advanced.advanceToDay(world, factions, 6L);
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:repeater", 0L) == 1L,
                "Completed engineer order did not create exactly one repeater");

        MFCitizenState tailor = MFCitizenState.create(factionId, settlement.id(), "Settlement Tailor",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.TAILOR, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(tailor, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register tailor");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:white_wool", 2L),
                "Could not stock tailor recipe inputs");
        // Work is scheduled by the resident's daily routine; wait for an actual WORK day
        // instead of assuming every profession works on the same calendar day.
        long tailorWorkDay = 6L;
        advanced.advanceToDay(world, factions, tailorWorkDay);
        var tailorDirective = advanced.record("npc_directives", tailor.id(),
                MFAdvancedSystems.NpcDirective.class).orElse(null);
        while ((tailorDirective == null || (tailorDirective.intent() != MFAdvancedSystems.NpcIntent.WORK
                && tailorDirective.intent() != MFAdvancedSystems.NpcIntent.CONTINUE_WORK))
                && tailorWorkDay < 20L) {
            advanced.advanceToDay(world, factions, ++tailorWorkDay);
            tailorDirective = advanced.record("npc_directives", tailor.id(),
                    MFAdvancedSystems.NpcDirective.class).orElse(null);
        }
        helper.assertTrue(tailorDirective != null && (tailorDirective.intent() == MFAdvancedSystems.NpcIntent.WORK
                        || tailorDirective.intent() == MFAdvancedSystems.NpcIntent.CONTINUE_WORK),
                "Tailor was never assigned a work day by the autonomous schedule");
        var tailorOrder = advanced.startResidentWorkOrder(world, tailor.id(), "minecraft:loom", tailorWorkDay)
                .orElseThrow(() -> new AssertionError("Tailor could not start carpet recipe at loom"));
        helper.assertTrue(tailorOrder.recipeId().equals("weave_white_carpet"),
                "Tailor selected an unexpected recipe");
        world.advanceOneDay();
        advanced.advanceToDay(world, factions, 7L);
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:white_carpet", 0L) == 3L,
                "Completed tailor order did not create exactly three carpets");

        // Keep the recipe test independent from the town's housing cap: six workers
        // must not be silently admitted to a settlement whose default capacity is lower.
        var alchemistSettlement = world.createSettlement(factionId, "Alchemist Quarter")
                .orElseThrow(() -> new AssertionError("Could not create alchemist worksite"));
        helper.assertTrue(world.addSettlementFood(alchemistSettlement.id(), 20L),
                "Could not provide alchemist worksite food");
        helper.assertTrue(world.replaceSettlement(world.settlement(alchemistSettlement.id()).orElseThrow()
                .withSecurityAndInfrastructure(80, 50)), "Could not secure alchemist worksite");
        MFCitizenState alchemist = MFCitizenState.create(factionId, alchemistSettlement.id(), "Settlement Alchemist",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.ALCHEMIST, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(alchemist, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register alchemist in its own staffed worksite");
        helper.assertTrue(world.addSettlementStock(alchemistSettlement.id(), "medieval_factions:arcane_dust", 1L)
                        && world.addSettlementStock(alchemistSettlement.id(), "minecraft:glistering_melon_slice", 1L),
                "Could not stock alchemist recipe inputs");
        long alchemistWorkDay = tailorWorkDay + 2L;
        advanced.advanceToDay(world, factions, alchemistWorkDay);
        var alchemistDirective = advanced.record("npc_directives", alchemist.id(),
                MFAdvancedSystems.NpcDirective.class).orElse(null);
        while ((alchemistDirective == null || (alchemistDirective.intent() != MFAdvancedSystems.NpcIntent.WORK
                && alchemistDirective.intent() != MFAdvancedSystems.NpcIntent.CONTINUE_WORK))
                && alchemistWorkDay < tailorWorkDay + 16L) {
            advanced.advanceToDay(world, factions, ++alchemistWorkDay);
            alchemistDirective = advanced.record("npc_directives", alchemist.id(),
                    MFAdvancedSystems.NpcDirective.class).orElse(null);
        }
        helper.assertTrue(alchemistDirective != null && (alchemistDirective.intent() == MFAdvancedSystems.NpcIntent.WORK
                        || alchemistDirective.intent() == MFAdvancedSystems.NpcIntent.CONTINUE_WORK),
                "Alchemist was never assigned a work day by the autonomous schedule");
        helper.assertTrue(MFWorkstationRules.supports("brew_healing_tonic", "minecraft:brewing_stand"),
                "Alchemist healing tonic must require a brewing stand");
        helper.assertTrue(!MFWorkstationRules.supports("brew_healing_tonic", "minecraft:crafting_table"),
                "Alchemist recipe must reject a crafting table");
        var alchemistOrder = advanced.startResidentWorkOrder(world, alchemist.id(), "minecraft:brewing_stand", alchemistWorkDay)
                .orElseThrow(() -> new AssertionError("Alchemist could not start healing tonic recipe"));
        helper.assertTrue(alchemistOrder.recipeId().equals("brew_healing_tonic"),
                "Alchemist selected an unexpected recipe");
        world.advanceOneDay();
        advanced.advanceToDay(world, factions, alchemistWorkDay + 1L);
        world.advanceOneDay();
        advanced.advanceToDay(world, factions, alchemistWorkDay + 2L);
        helper.assertTrue(world.settlement(alchemistSettlement.id()).orElseThrow().inventory()
                        .getOrDefault("medieval_factions:healing_potion", 0L) == 1L,
                "Completed alchemist order did not create exactly one functional healing potion");
        helper.succeed();
    }


    /**
     * Exercises the complete server entity path: a materialized resident reaches
     * its scheduled workstation waypoint and starts the recipe from MFResidentEntity.tick().
     */
    @GameTest(template = "empty", timeoutTicks = 80)
    public static void residentEntityStartsRecipeOnPhysicalWorkstationArrival(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);

        UUID founder = UUID.randomUUID();
        var faction = factions.createFaction("Resident Work Test", founder, MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create entity-work faction"));
        var settlement = world.createSettlement(faction.id(), "Resident Worksite")
                .orElseThrow(() -> new AssertionError("Could not create entity-work settlement"));
        helper.assertTrue(world.addSettlementFood(settlement.id(), 50L), "Could not provide resident food");
        helper.assertTrue(world.replaceSettlement(world.settlement(settlement.id()).orElseThrow()
                .withSecurityAndInfrastructure(80, 50)), "Could not secure entity-work settlement");

        MFCitizenState worker = MFCitizenState.create(faction.id(), settlement.id(), "Physical Carpenter",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(worker, faction.primaryRace()), "Could not register physical carpenter");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:oak_log", 1L),
                "Could not stock physical carpenter ingredients");

        BlockPos station = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos standingPosition = station.above();
        level.setBlock(station, Blocks.CRAFTING_TABLE.defaultBlockState(), 3);
        String dimension = level.dimension().location().toString();
        var schedule = new MFCitizenSimulation.CitizenSchedule(worker.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(dimension,
                                standingPosition.getX(), standingPosition.getY(), standingPosition.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule),
                "Could not persist resident's physical workstation schedule");

        // Verify the citizen and timetable before evaluating the minute plan.
        helper.assertTrue(world.citizen(worker.id()).filter(c -> c.status() == MFGameCatalog.CitizenStatus.ACTIVE).isPresent(),
                "Carpenter must remain an active citizen before planning");
        helper.assertTrue(advanced.record("citizen_schedules", worker.id(),
                        MFCitizenSimulation.CitizenSchedule.class).isPresent(),
                "Resident schedule was not persisted");
        helper.assertTrue(advanced.storeSimulationRecord("citizen_plans", worker.id(),
                new MFCitizenSimulation.CitizenPlan(worker.id(), MFCitizenSimulation.Directive.WORK,
                        MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(dimension, standingPosition.getX(),
                                standingPosition.getY(), standingPosition.getZ()),
                        70, "GameTest physical workstation assignment"),
                MFCitizenSimulation.CitizenPlan.class),
                "Could not persist the explicit physical workstation plan");
        helper.assertTrue(advanced.storeSimulationRecord("npc_directives", worker.id(),
                new MFAdvancedSystems.NpcDirective(worker.id(), MFAdvancedSystems.NpcIntent.WORK,
                        70, 1L, "GameTest physical workstation assignment"),
                MFAdvancedSystems.NpcDirective.class),
                "Could not persist the worker's explicit WORK directive");

        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not create MFResidentEntity");
        if (resident == null) return;
        resident.bindCitizen(worker.id());
        resident.setPos(standingPosition.getX() + 0.5D, standingPosition.getY(),
                standingPosition.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add resident entity to GameTest world");

        // MFResidentEntity checks its persistent plan every 10 ticks.
        for (int i = 0; i < 10; i++) resident.tick();
        helper.assertTrue(world.workOrders(settlement.id()).stream()
                        .anyMatch(order -> order.workerId().equals(worker.id())
                                && order.recipeId().equals("cut_planks")
                                && order.status() == MFWorkOrderState.Status.RUNNING),
                "Resident entity arrival did not start the recipe at the physical crafting table");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 0L,
                "Resident entity did not reserve the crafting ingredient");

        for (int i = 0; i < 20; i++) resident.tick();
        helper.assertTrue(world.workOrders(settlement.id()).stream()
                        .filter(order -> order.workerId().equals(worker.id()) && order.active()).count() == 1L,
                "Repeated physical station ticks created duplicate production orders");
        helper.succeed();
    }

    /**
     * Serializes every registered advanced-record bucket with Minecraft's real NBT
     * implementation and Gson, then verifies exact record equality after reload.
     * This guards nested records, enums, UUIDs, collections and domain-specific buckets.
     */
    @GameTest(template = "empty", timeoutTicks = 80)
    public static void everyAdvancedSavedDataBucketRoundTrips(GameTestHelper helper) {
        MFAdvancedSavedData source = new MFAdvancedSavedData();
        Map<String, Object> expected = new java.util.LinkedHashMap<>();
        Map<String, UUID> keys = new java.util.LinkedHashMap<>();

        UUID owner = UUID.randomUUID();
        UUID factionA = UUID.randomUUID();
        UUID factionB = UUID.randomUUID();
        UUID settlementA = UUID.randomUUID();
        UUID settlementB = UUID.randomUUID();
        UUID citizenId = UUID.randomUUID();
        UUID entityId = UUID.randomUUID();
        UUID personAId = UUID.randomUUID();
        UUID personBId = UUID.randomUUID();
        UUID constructionId = UUID.randomUUID();
        UUID cityPlanId = UUID.randomUUID();
        UUID dragonId = UUID.randomUUID();
        UUID encounterId = UUID.randomUUID();
        UUID expeditionId = UUID.randomUUID();

        saveAdvancedSample(helper, source, expected, keys, "npc_directives", citizenId,
                new MFAdvancedSystems.NpcDirective(citizenId, MFAdvancedSystems.NpcIntent.WORK, 40, 1L, "Persist test"),
                MFAdvancedSystems.NpcDirective.class);
        var caravan = new MFAdvancedSystems.Caravan(UUID.randomUUID(), settlementA, settlementB, "minecraft:iron_ingot",
                4L, 80L, 2, 15, MFAdvancedSystems.CaravanStatus.IN_TRANSIT, 1L);
        saveAdvancedSample(helper, source, expected, keys, "caravans", caravan.id(), caravan,
                MFAdvancedSystems.Caravan.class);

        UUID accountId = UUID.randomUUID();
        saveAdvancedSample(helper, source, expected, keys, "bank_accounts", accountId,
                new MFAdvancedSystems.BankAccount(accountId, owner, settlementA, 250L, false),
                MFAdvancedSystems.BankAccount.class);
        var loan = new MFAdvancedSystems.Loan(UUID.randomUUID(), accountId, settlementA, 100L, 110L,
                10L, 30, 3, 0, MFAdvancedSystems.LoanStatus.ACTIVE);
        saveAdvancedSample(helper, source, expected, keys, "loans", loan.id(), loan,
                MFAdvancedSystems.Loan.class);
        var siege = new MFAdvancedSystems.Siege(UUID.randomUUID(), factionA, factionB, settlementB,
                40, 25, 300L, 250L, 85, 70, 2, MFAdvancedSystems.SiegeStatus.ACTIVE);
        saveAdvancedSample(helper, source, expected, keys, "sieges", siege.id(), siege,
                MFAdvancedSystems.Siege.class);
        var companion = new MFAdvancedSystems.Companion(UUID.randomUUID(), owner, MFAdvancedSystems.CompanionSpecies.HORSE,
                45, 2, 120L, 30, 30, 25, 30, 10, true);
        saveAdvancedSample(helper, source, expected, keys, "companions", companion.id(), companion,
                MFAdvancedSystems.Companion.class);

        long adultAge = MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS) + 100L;
        var personA = new MFAdvancedSystems.Person(personAId, factionA, MFGameCatalog.RaceFamily.HUMANS,
                MFGameCatalog.Affinity.SOLAR, MFGameCatalog.Element.FIRE, MFAdvancedSystems.Sex.FEMALE,
                adultAge, 95, "Ashford");
        var personB = new MFAdvancedSystems.Person(personBId, factionA, MFGameCatalog.RaceFamily.HUMANS,
                MFGameCatalog.Affinity.SOLAR, MFGameCatalog.Element.FIRE, MFAdvancedSystems.Sex.MALE,
                adultAge, 90, "Ashford");
        saveAdvancedSample(helper, source, expected, keys, "persons", personAId,
                personA, MFAdvancedSystems.Person.class);
        var relationship = new MFAdvancedSystems.Relationship(UUID.randomUUID(), personAId, personBId, 75,
                MFAdvancedSystems.RelationshipStatus.COURTING, true, true, 1L);
        saveAdvancedSample(helper, source, expected, keys, "relationships", relationship.id(), relationship,
                MFAdvancedSystems.Relationship.class);
        var pregnancy = new MFAdvancedSystems.Pregnancy(UUID.randomUUID(), personAId, personBId, 2L, 120,
                0x4D465F32L, MFAdvancedSystems.PregnancyStatus.ACTIVE);
        saveAdvancedSample(helper, source, expected, keys, "pregnancies", pregnancy.id(), pregnancy,
                MFAdvancedSystems.Pregnancy.class);
        UUID childId = UUID.randomUUID();
        saveAdvancedSample(helper, source, expected, keys, "lineage", childId,
                new MFAdvancedSavedData.Lineage(childId, personAId, personBId, "Ashford"),
                MFAdvancedSavedData.Lineage.class);
        var expedition = new MFAdvancedSystems.Expedition(UUID.randomUUID(), factionA, settlementA, List.of(citizenId),
                41L, 2, 3, 24L, 18, MFAdvancedSystems.ExpeditionStatus.TRAVELLING,
                "minecraft:gold_ingot", 2L);
        saveAdvancedSample(helper, source, expected, keys, "expeditions", expedition.id(), expedition,
                MFAdvancedSystems.Expedition.class);
        saveAdvancedSample(helper, source, expected, keys, "construction", constructionId,
                new MFAdvancedSystems.ConstructionProject(constructionId, settlementA, owner,
                        "minecraft:overworld", 10, 64, 10, 0, "small_house", 2,
                        MFAdvancedSystems.ConstructionStatus.BUILDING, 1L),
                MFAdvancedSystems.ConstructionProject.class);
        var dungeon = new MFAdvancedSystems.DungeonProject(UUID.randomUUID(), 77L, 2, "minecraft:overworld",
                30, 64, 30, 4, MFAdvancedSystems.DungeonBuildStatus.BUILDING);
        saveAdvancedSample(helper, source, expected, keys, "dungeons", dungeon.id(), dungeon,
                MFAdvancedSystems.DungeonProject.class);

        var waypoint = new MFCitizenSimulation.Waypoint("minecraft:overworld", 12, 64, -8);
        saveAdvancedSample(helper, source, expected, keys, "citizen_schedules", citizenId,
                new MFCitizenSimulation.CitizenSchedule(citizenId, List.of(
                        new MFCitizenSimulation.ScheduleEntry(480, MFCitizenSimulation.Activity.WORK, waypoint),
                        new MFCitizenSimulation.ScheduleEntry(1080, MFCitizenSimulation.Activity.SLEEP, waypoint))),
                MFCitizenSimulation.CitizenSchedule.class);
        saveAdvancedSample(helper, source, expected, keys, "citizen_plans", citizenId,
                new MFCitizenSimulation.CitizenPlan(citizenId, MFCitizenSimulation.Directive.WORK,
                        MFCitizenSimulation.Activity.WORK, waypoint, 60, "Trabajo asignado"),
                MFCitizenSimulation.CitizenPlan.class);
        saveAdvancedSample(helper, source, expected, keys, "resident_links", citizenId,
                new MFCitizenSimulation.ResidentEntityLink(citizenId, entityId, "minecraft:overworld"),
                MFCitizenSimulation.ResidentEntityLink.class);

        var cityBuilding = new MFCityPlanner.Building("house-1", "small_house",
                MFCityPlanner.District.RESIDENTIAL, 4, 64, 4, 5, 5, 0,
                MFCityPlanner.BuildStage.FRAME, 2, 8);
        saveAdvancedSample(helper, source, expected, keys, "city_plans", cityPlanId,
                new MFCityPlanner.CityPlan(cityPlanId, settlementA, "minecraft:overworld",
                        new MFCityPlanner.Bounds(-32, 32, -32, 32), List.of(cityBuilding), 3L),
                MFCityPlanner.CityPlan.class);
        saveAdvancedSample(helper, source, expected, keys, "city_build_links", constructionId,
                new MFCityPlanner.ConstructionLink(cityPlanId, "house-1", constructionId),
                MFCityPlanner.ConstructionLink.class);

        UUID unitAId = UUID.randomUUID();
        UUID unitBId = UUID.randomUUID();
        var unitA = new MFTacticalWarfare.Unit(unitAId, factionA, 0, 0, 30, 30, 2, 8, 1,
                80, 75, 2, MFTacticalWarfare.Stance.READY, false);
        var unitB = new MFTacticalWarfare.Unit(unitBId, factionB, 1, 0, 28, 28, 1, 7, 1,
                70, 70, 2, MFTacticalWarfare.Stance.BLOCKING, false);
        UUID battleId = UUID.randomUUID();
        saveAdvancedSample(helper, source, expected, keys, "tactical_battles", battleId,
                new MFTacticalWarfare.Battle(battleId, factionA, factionB, factionA, 1,
                        List.of(unitA, unitB), MFTacticalWarfare.BattleStatus.ACTIVE, null),
                MFTacticalWarfare.Battle.class);
        var armyColumn = new MFTacticalWarfare.ArmyColumn(UUID.randomUUID(), factionA, owner, List.of(unitAId),
                MFTacticalWarfare.Formation.LINE, 25, 100L, 80,
                List.of(waypoint, new MFCitizenSimulation.Waypoint("minecraft:overworld", 24, 64, -8)),
                0, 1L);
        saveAdvancedSample(helper, source, expected, keys, "army_columns", armyColumn.id(), armyColumn,
                MFTacticalWarfare.ArmyColumn.class);
        saveAdvancedSample(helper, source, expected, keys, "occupations", settlementB,
                new MFTacticalWarfare.Occupation(settlementB, factionB, factionA, 1L, 0L, 35, false),
                MFTacticalWarfare.Occupation.class);

        var genome = new MFDragonLifecycle.DragonGenome(MFGameCatalog.Element.FIRE, 75, 68, 80, 55, 45);
        saveAdvancedSample(helper, source, expected, keys, "dragon_genomes", dragonId,
                new MFDragonLifecycle.DragonGenomeRecord(dragonId, owner, genome),
                MFDragonLifecycle.DragonGenomeRecord.class);
        var egg = new MFDragonLifecycle.DragonEgg(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), owner,
                genome, MFDragonLifecycle.EggStatus.INCUBATING, 8, 30, 2, 65, 70);
        saveAdvancedSample(helper, source, expected, keys, "dragon_eggs", egg.id(), egg,
                MFDragonLifecycle.DragonEgg.class);
        var hatchling = new MFDragonLifecycle.Hatchling(UUID.randomUUID(), owner, genome, MFDragonLifecycle.LifeStage.HATCHLING,
                12, 28, 35, 20, 40);
        saveAdvancedSample(helper, source, expected, keys, "dragon_hatchlings", hatchling.id(), hatchling,
                MFDragonLifecycle.Hatchling.class);

        var marriage = new MFFamilyCare.Marriage(UUID.randomUUID(), personAId, personBId, personAId,
                true, false, MFFamilyCare.MarriageStatus.PROPOSED, 1L, -1L);
        saveAdvancedSample(helper, source, expected, keys, "marriages", marriage.id(), marriage,
                MFFamilyCare.Marriage.class);
        var medicalCase = new MFFamilyCare.MedicalCase(UUID.randomUUID(), citizenId, MFFamilyCare.Condition.INJURY,
                45, 5, MFFamilyCare.MedicalStatus.OPEN, 1L, -1L);
        saveAdvancedSample(helper, source, expected, keys, "medical_cases", medicalCase.id(), medicalCase,
                MFFamilyCare.MedicalCase.class);
        saveAdvancedSample(helper, source, expected, keys, "clinics", settlementA,
                new MFFamilyCare.Clinic(2, 65, 7, 4),
                MFFamilyCare.Clinic.class);

        var route = List.of(new MFAdventureSystems.RoutePoint("minecraft:overworld", 0, 64, 0),
                new MFAdventureSystems.RoutePoint("minecraft:overworld", 20, 64, 0));
        var physicalConvoy = new MFAdventureSystems.PhysicalConvoy(UUID.randomUUID(), settlementA, settlementB,
                "minecraft:iron_ingot", 12L, 10L, 120L, route, 0, 20, 15,
                MFAdventureSystems.ConvoyStatus.TRAVELLING, 91L);
        saveAdvancedSample(helper, source, expected, keys, "physical_convoys", physicalConvoy.id(), physicalConvoy,
                MFAdventureSystems.PhysicalConvoy.class);
        var boss = MFAdventureSystems.createBoss(encounterId, "test_boss", 2, 123L);
        saveAdvancedSample(helper, source, expected, keys, "boss_encounters", encounterId, boss,
                MFAdventureSystems.BossEncounter.class);
        saveAdvancedSample(helper, source, expected, keys, "boss_entities", encounterId,
                new MFAdventureSystems.BossEntityLink(encounterId, UUID.randomUUID(),
                        "minecraft:overworld", owner, 2L),
                MFAdventureSystems.BossEntityLink.class);
        var journey = new MFAdventureSystems.ExpeditionJourney(UUID.randomUUID(), expeditionId, List.of(citizenId),
                route, 0, 20L, MFAdventureSystems.JourneyStatus.OUTBOUND, 0, 1, -1L);
        saveAdvancedSample(helper, source, expected, keys, "expedition_journeys", journey.id(), journey,
                MFAdventureSystems.ExpeditionJourney.class);

        helper.assertTrue(expected.size() == 31, "Expected one representative record for all 31 advanced buckets");
        helper.assertTrue(source.count("caravans") == 1 && source.count("expedition_journeys") == 1,
                "Advanced record samples must be indexed by their stable record IDs");
        CompoundTag saved = source.save(new CompoundTag(), helper.getLevel().registryAccess());
        MFAdvancedSavedData restored = MFAdvancedSavedData.load(saved, helper.getLevel().registryAccess());
        for (Map.Entry<String, Object> entry : expected.entrySet()) {
            String bucket = entry.getKey();
            Object value = entry.getValue();
            helper.assertTrue(restored.count(bucket) == 1,
                    "Advanced SavedData bucket count changed after reload: " + bucket);
            helper.assertTrue(advancedRecordEquals(restored, bucket, keys.get(bucket), value),
                    "Advanced SavedData record changed after reload: " + bucket + " (" + value.getClass().getSimpleName() + ")");
        }
        helper.succeed();
    }

    private static <T> void saveAdvancedSample(GameTestHelper helper, MFAdvancedSavedData data,
            Map<String, Object> expected, Map<String, UUID> keys, String bucket, UUID id, T value, Class<T> type) {
        helper.assertTrue(data.storeSimulationRecord(bucket, id, value, type),
                "Could not insert advanced persistence sample: " + bucket);
        expected.put(bucket, value);
        keys.put(bucket, id);
    }

    @SuppressWarnings("unchecked")
    private static boolean advancedRecordEquals(MFAdvancedSavedData data, String bucket, UUID id, Object expected) {
        if (expected == null) return false;
        Class<Object> type = (Class<Object>) expected.getClass();
        return data.record(bucket, id, type).map(expected::equals).orElse(false);
    }


    /**
     * Corrupt advanced records are isolated: valid neighbours survive while malformed,
     * oversized, missing-ID and duplicate-ID entries are discarded independently.
     */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void advancedSavedDataSkipsCorruptRecordsWithoutLosingValidOnes(GameTestHelper helper) {
        MFAdvancedSavedData source = new MFAdvancedSavedData();
        UUID validId = UUID.randomUUID();
        var valid = new MFAdvancedSystems.NpcDirective(validId,
                MFAdvancedSystems.NpcIntent.WORK, 65, 3L, "Valid record survives");
        helper.assertTrue(source.storeSimulationRecord("npc_directives", validId, valid,
                        MFAdvancedSystems.NpcDirective.class),
                "Could not create the valid control record");

        CompoundTag saved = source.save(new CompoundTag(), helper.getLevel().registryAccess());
        CompoundTag root = saved.getCompound("advanced_records");
        var records = root.getList("npc_directives", Tag.TAG_COMPOUND);
        helper.assertTrue(records.size() == 1, "Expected exactly one valid control record before corruption injection");
        String validJson = records.getCompound(0).getString("json");

        CompoundTag malformedJson = new CompoundTag();
        malformedJson.putUUID("id", UUID.randomUUID());
        malformedJson.putString("json", "{ this is not valid JSON");
        records.add(malformedJson);

        CompoundTag oversized = new CompoundTag();
        oversized.putUUID("id", UUID.randomUUID());
        oversized.putString("json", "x".repeat(32_001));
        records.add(oversized);

        CompoundTag missingId = new CompoundTag();
        missingId.putString("json", validJson);
        records.add(missingId);

        CompoundTag duplicateId = new CompoundTag();
        duplicateId.putUUID("id", validId);
        duplicateId.putString("json", validJson);
        records.add(duplicateId);

        root.put("npc_directives", records);
        saved.put("advanced_records", root);
        MFAdvancedSavedData restored = MFAdvancedSavedData.load(saved, helper.getLevel().registryAccess());

        helper.assertTrue(restored.count("npc_directives") == 1,
                "Malformed, oversized, missing-ID or duplicate-ID entries were not isolated");
        helper.assertTrue(restored.record("npc_directives", validId, MFAdvancedSystems.NpcDirective.class)
                        .map(valid::equals).orElse(false),
                "A valid advanced record was lost while neighbouring corrupt records were discarded");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "residentAutonomousAI", timeoutTicks = 240)
    public static void unscheduledResidentNavigatesToNearbyPhysicalWorksite(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Worksite Navigation Test", UUID.randomUUID(),
                        MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create navigation test faction"));
        var settlement = world.createSettlement(faction.id(), "Distant Fields")
                .orElseThrow(() -> new AssertionError("Could not create navigation test settlement"));
        helper.assertTrue(world.addSettlementFood(settlement.id(), 20L),
                "Could not provide navigation test food");
        helper.assertTrue(world.replaceSettlement(world.settlement(settlement.id()).orElseThrow()
                        .withSecurityAndInfrastructure(80, 60)),
                "Could not secure navigation test settlement");

        MFCitizenState candidate;
        do {
            candidate = MFCitizenState.create(faction.id(), settlement.id(), "Travelling Farmer",
                    MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20,
                    MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        } while (Math.floorMod(candidate.id().hashCode(), 10) != 0);
        final MFCitizenState farmer = candidate;
        helper.assertTrue(world.addCitizen(farmer, faction.primaryRace()),
                "Could not register navigation test farmer");

        BlockPos origin = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos crop = helper.absolutePos(new BlockPos(7, 3, 2));
        for (int x = origin.getX(); x < crop.getX(); x++) {
            helper.assertTrue(level.setBlock(new BlockPos(x, origin.getY() - 1, origin.getZ()),
                            Blocks.DIRT.defaultBlockState(), 3),
                    "Could not place navigation path floor at x=" + x);
        }
        helper.assertTrue(level.setBlock(crop.below(), Blocks.FARMLAND.defaultBlockState(), 3),
                "Could not place distant farmland");
        helper.assertTrue(level.setBlock(crop,
                        Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 3),
                "Could not place distant mature wheat");
        advanced.planNpcPopulation(world, world.simulatedDays());

        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct travelling farmer");
        if (resident == null) return;
        resident.bindCitizen(farmer.id());
        resident.setPos(origin.getX() + 0.5D, origin.getY(), origin.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not spawn travelling farmer");

        helper.runAfterDelay(180, () -> {
            helper.assertTrue(level.getBlockState(crop).is(Blocks.WHEAT)
                            && level.getBlockState(crop).getValue(CropBlock.AGE) == 0,
                    "Unscheduled resident failed to navigate to and harvest the nearby worksite; ticks="
                            + resident.tickCount + ", alive=" + resident.isAlive()
                            + ", position=" + resident.blockPosition()
                            + ", targetDistance=" + resident.distanceToSqr(crop.getX() + 0.5D,
                                    crop.getY(), crop.getZ() + 0.5D)
                            + ", directive=" + advanced.record("npc_directives", farmer.id(),
                                    MFAdvancedSystems.NpcDirective.class).map(d -> d.intent().name()).orElse("missing"));
            helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                            .getOrDefault("minecraft:wheat", 0L) == 1L,
                    "Distant harvest was not committed to settlement stock");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void populationIndexScalesToLargeSettlementSnapshots(GameTestHelper helper) {
        UUID factionId = UUID.randomUUID();
        UUID settlementId = UUID.randomUUID();
        long adultAge = MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS) + 100L;
        java.util.List<MFCitizenState> population = new java.util.ArrayList<>(1_000);
        for (int i = 0; i < 1_000; i++) {
            population.add(MFCitizenState.create(factionId, settlementId, "Indexed Resident " + i,
                    MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER,
                    0L, 20, adultAge));
        }
        var index = com.medievalfactions.domain.MFPopulationIndex.build(population, java.util.List.of(), java.util.List.of());
        helper.assertTrue(index.activeCountAt(settlementId) == 1_000L,
                "Population index returned an incorrect active settlement count");
        helper.assertTrue(index.citizen(population.get(777).id()).isPresent()
                        && index.isActive(population.get(777).id()),
                "Population index failed direct lookup for a large settlement");
        helper.assertTrue(!index.isWorking(population.get(777).id())
                        && !index.isTravelling(population.get(777).id()),
                "Empty work-order or journey snapshots produced false assignments");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void bossEncounterAdvancesAndPersistsDeterministicTurns(GameTestHelper helper) {
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID encounterId = UUID.randomUUID();
        var boss = MFAdventureSystems.createBoss(encounterId, "ashen_warden", 3, 0x4D46424FL);
        helper.assertTrue(advanced.storeSimulationRecord("boss_encounters", encounterId,
                        boss, MFAdventureSystems.BossEncounter.class),
                "Could not persist boss encounter");
        var firstTurn = advanced.advanceBossEncounter(encounterId, 12)
                .orElseThrow(() -> new AssertionError("Active boss encounter did not advance"));
        helper.assertTrue(firstTurn.encounter().turn() == 1
                        && firstTurn.encounter().mechanicsResolved() == 1
                        && firstTurn.action() != null && !firstTurn.telegraph().isBlank(),
                "Boss turn did not resolve its deterministic action and telegraph");
        helper.assertTrue(advanced.record("boss_encounters", encounterId, MFAdventureSystems.BossEncounter.class)
                        .map(firstTurn.encounter()::equals).orElse(false),
                "Resolved boss turn was not saved to the encounter ledger");
        helper.assertTrue(advanced.advanceBossEncounter(UUID.randomUUID(), 12).isEmpty(),
                "Unknown boss encounter id was accepted");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void dragonGenomesRequireLiveOwnedDragonEntities(GameTestHelper helper) {
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID ownerId = UUID.randomUUID();
        UUID otherOwnerId = UUID.randomUUID();
        UUID firstDragonId = UUID.randomUUID();
        UUID secondDragonId = UUID.randomUUID();
        helper.assertTrue(advanced.registerCompanion(firstDragonId, ownerId,
                        MFAdvancedSystems.CompanionSpecies.DRAGON, 50, 100).isPresent(),
                "Could not register first dragon entity");
        helper.assertTrue(advanced.registerCompanion(secondDragonId, ownerId,
                        MFAdvancedSystems.CompanionSpecies.DRAGON, 50, 100).isPresent(),
                "Could not register second dragon entity");
        var firstGenome = new MFDragonLifecycle.DragonGenome(MFGameCatalog.Element.FIRE, 75, 68, 80, 55, 45);
        var secondGenome = new MFDragonLifecycle.DragonGenome(MFGameCatalog.Element.FIRE, 70, 72, 76, 60, 48);
        helper.assertTrue(advanced.registerDragonGenome(firstDragonId, ownerId, firstGenome),
                "Owner could not register first dragon genome");
        helper.assertTrue(advanced.registerDragonGenome(secondDragonId, ownerId, secondGenome),
                "Owner could not register second dragon genome");
        helper.assertTrue(!advanced.registerDragonGenome(firstDragonId, otherOwnerId, firstGenome),
                "A different owner was allowed to overwrite dragon genetics");
        helper.assertTrue(advanced.breedDragons(otherOwnerId, firstDragonId, secondDragonId, 42L, 10).isEmpty(),
                "A non-owner was allowed to breed another player's dragons");
        helper.assertTrue(advanced.record("dragon_genomes", firstDragonId,
                        MFDragonLifecycle.DragonGenomeRecord.class)
                        .map(record -> record.ownerId().equals(ownerId) && record.genome().equals(firstGenome))
                        .orElse(false),
                "Dragon genome ownership or traits were not preserved");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void clinicTreatmentConsumesRealMedicineExactlyOnce(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Clinic Transaction Test", UUID.randomUUID(),
                        MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create clinic test faction"));
        var settlement = world.createSettlement(faction.id(), "Healing Quarter")
                .orElseThrow(() -> new AssertionError("Could not create clinic test settlement"));
        var stocked = settlement.withInventory(Map.of("medieval_factions:healing_potion", 1L));
        helper.assertTrue(world.replaceSettlement(stocked), "Could not stock clinic medicine");

        long adultAge = MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS) + 100L;
        MFCitizenState doctor = MFCitizenState.create(faction.id(), settlement.id(), "Village Doctor",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.DOCTOR, 0L, 20, adultAge);
        MFCitizenState patient = MFCitizenState.create(faction.id(), settlement.id(), "Injured Resident",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20, adultAge)
                .withHealthAndHunger(40, 20);
        helper.assertTrue(world.addCitizen(doctor, faction.primaryRace())
                        && world.addCitizen(patient, faction.primaryRace()),
                "Could not register clinic doctor and patient");
        var medicalCase = new MFFamilyCare.MedicalCase(UUID.randomUUID(), patient.id(),
                MFFamilyCare.Condition.INJURY, 50, 0, MFFamilyCare.MedicalStatus.OPEN, 0L, -1L);
        helper.assertTrue(advanced.storeSimulationRecord("medical_cases", medicalCase.id(),
                        medicalCase, MFFamilyCare.MedicalCase.class),
                "Could not persist clinic medical case");
        helper.assertTrue(advanced.registerClinic(world, settlement.id(), 1, 1),
                "Clinic registration failed despite an active doctor and real medicine stock");

        var treatment = advanced.treatMedicalCase(world, medicalCase.id(), settlement.id(), 1L)
                .orElseThrow(() -> new AssertionError("Valid clinic treatment was rejected"));
        helper.assertTrue(treatment.medicalCase().lastTreatmentDay() == 1L
                        && treatment.clinic().medicineStock() == 0,
                "Clinic treatment did not persist its day and consume one medicine unit");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("medieval_factions:healing_potion", 0L) == 0L,
                "Clinic treatment did not consume the real settlement medicine");
        helper.assertTrue(world.citizen(patient.id()).orElseThrow().health() == 42,
                "Clinic treatment did not apply the expected health restoration");
        helper.assertTrue(advanced.treatMedicalCase(world, medicalCase.id(), settlement.id(), 1L).isEmpty(),
                "Repeated same-day treatment was allowed");
        helper.assertTrue(world.citizen(patient.id()).orElseThrow().health() == 42
                        && world.settlement(settlement.id()).orElseThrow().inventory()
                                .getOrDefault("medieval_factions:healing_potion", 0L) == 0L,
                "Rejected repeated treatment changed patient health or medicine stock");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void familyPregnancyCreatesOnePersistedChildAndLineage(GameTestHelper helper) {
        MFWorldSavedData world = new MFWorldSavedData();
        MFFactionSavedData factions = new MFFactionSavedData();
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID factionId = UUID.randomUUID();
        long adultAge = MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS) + 100L;
        var mother = new MFAdvancedSystems.Person(UUID.randomUUID(), factionId,
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Affinity.SOLAR,
                MFGameCatalog.Element.FIRE, MFAdvancedSystems.Sex.FEMALE, adultAge, 100, "López");
        var father = new MFAdvancedSystems.Person(UUID.randomUUID(), factionId,
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Affinity.SOLAR,
                MFGameCatalog.Element.FIRE, MFAdvancedSystems.Sex.MALE, adultAge, 100, "García");
        helper.assertTrue(advanced.registerPerson(mother) && advanced.registerPerson(father),
                "Could not register family parents");
        var relationship = advanced.createRelationship(mother.id(), father.id(), 85, true, true, 0L)
                .orElseThrow(() -> new AssertionError("Mutually consenting adult relationship was rejected"));
        var pregnancy = advanced.conceive(relationship.id(), 0L, 0, 0x4D464641L)
                .orElseThrow(() -> new AssertionError("Valid family pregnancy was rejected"));
        long dueDay = pregnancy.conceptionDay() + pregnancy.gestationDays();

        advanced.advanceFamilyPregnancies(world, factions, dueDay);
        var savedPregnancy = advanced.record("pregnancies", pregnancy.id(), MFAdvancedSystems.Pregnancy.class)
                .orElseThrow(() -> new AssertionError("Pregnancy record disappeared"));
        var lineage = advanced.records("lineage", MFAdvancedSavedData.Lineage.class);
        helper.assertTrue(savedPregnancy.status() == MFAdvancedSystems.PregnancyStatus.COMPLETED
                        && lineage.size() == 1,
                "Pregnancy did not complete with exactly one lineage record");
        var child = advanced.record("persons", lineage.get(0).personId(), MFAdvancedSystems.Person.class)
                .orElseThrow(() -> new AssertionError("Newborn person was not persisted"));
        helper.assertTrue(lineage.get(0).motherId().equals(mother.id())
                        && lineage.get(0).fatherId().equals(father.id())
                        && child.familyName().equals("López")
                        && child.ageDays() == 0L,
                "Newborn identity or parent lineage was not inherited correctly");

        advanced.advanceFamilyPregnancies(world, factions, dueDay);
        helper.assertTrue(advanced.records("lineage", MFAdvancedSavedData.Lineage.class).size() == 1
                        && advanced.records("persons", MFAdvancedSystems.Person.class).size() == 3,
                "Repeated pregnancy advancement duplicated the newborn or lineage");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void marriageRequiresAndPersistsMutualConsent(GameTestHelper helper) {
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID factionId = UUID.randomUUID();
        long adultAge = MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS) + 100L;
        var personA = new MFAdvancedSystems.Person(UUID.randomUUID(), factionId,
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Affinity.SOLAR,
                MFGameCatalog.Element.FIRE, MFAdvancedSystems.Sex.FEMALE, adultAge, 95, "Consent");
        var personB = new MFAdvancedSystems.Person(UUID.randomUUID(), factionId,
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Affinity.SOLAR,
                MFGameCatalog.Element.FIRE, MFAdvancedSystems.Sex.MALE, adultAge, 90, "Consent");
        helper.assertTrue(advanced.registerPerson(personA) && advanced.registerPerson(personB),
                "Could not register adult family records");
        var relationship = advanced.createRelationship(personA.id(), personB.id(), 85, true, true, 1L)
                .orElseThrow(() -> new AssertionError("Could not create consenting relationship"));
        var proposal = advanced.proposeMarriage(personA, personB, personA.id(), 2L)
                .orElseThrow(() -> new AssertionError("Valid marriage proposal was rejected"));
        var accepted = advanced.answerMarriage(proposal.id(), personB.id(), true, 3L)
                .orElseThrow(() -> new AssertionError("Respondent consent was not accepted"));
        helper.assertTrue(accepted.status() == MFFamilyCare.MarriageStatus.MARRIED,
                "Marriage was not finalized after both parties consented");
        helper.assertTrue(advanced.record("relationships", relationship.id(), MFAdvancedSystems.Relationship.class)
                        .map(value -> value.status() == MFAdvancedSystems.RelationshipStatus.MARRIED).orElse(false),
                "Relationship ledger was not synchronized with the marriage");
        helper.assertTrue(advanced.proposeMarriage(personA, personB, personA.id(), 4L).isEmpty(),
                "Already married people were allowed to create a second marriage");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void tacticalBattleOrdersPersistDamageAndTurnOwnership(GameTestHelper helper) {
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID attackerFaction = UUID.randomUUID();
        UUID defenderFaction = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID battleId = UUID.randomUUID();
        var attacker = new MFTacticalWarfare.Unit(attackerId, attackerFaction, 0, 0,
                30, 30, 0, 10, 2, 80, 80, 2, MFTacticalWarfare.Stance.READY, false);
        var defender = new MFTacticalWarfare.Unit(defenderId, defenderFaction, 1, 0,
                30, 30, 0, 6, 1, 70, 70, 2, MFTacticalWarfare.Stance.READY, false);
        var battle = new MFTacticalWarfare.Battle(battleId, attackerFaction, defenderFaction,
                attackerFaction, 1, List.of(attacker, defender),
                MFTacticalWarfare.BattleStatus.ACTIVE, null);
        helper.assertTrue(advanced.storeSimulationRecord("tactical_battles", battleId,
                        battle, MFTacticalWarfare.Battle.class),
                "Could not persist tactical battle");
        var result = advanced.applyTacticalOrder(battleId, new MFTacticalWarfare.Order(
                        attackerId, MFTacticalWarfare.Action.ATTACK, defenderId, 0, 0))
                .orElseThrow(() -> new AssertionError("Valid tactical attack order was rejected"));
        helper.assertTrue(result.damage() == 10
                        && result.battle().units().stream().filter(unit -> unit.id().equals(defenderId))
                                .findFirst().orElseThrow().health() == 20,
                "Tactical attack did not apply the expected damage");
        helper.assertTrue(advanced.record("tactical_battles", battleId, MFTacticalWarfare.Battle.class)
                        .map(result.battle()::equals).orElse(false),
                "Tactical attack result was not persisted");
        var nextTurn = advanced.endTacticalTurn(battleId)
                .orElseThrow(() -> new AssertionError("Tactical turn did not advance"));
        helper.assertTrue(nextTurn.activeFaction().equals(defenderFaction) && nextTurn.turn() == 2,
                "Tactical turn did not transfer control to the opposing faction");
        helper.assertTrue(nextTurn.units().stream().filter(unit -> unit.id().equals(defenderId))
                        .findFirst().orElseThrow().actionPoints() == 2,
                "Next faction's active unit did not receive its turn action points");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void siegeRequiresDeclaredWarAndRejectsDuplicateActiveSiege(GameTestHelper helper) {
        MFWorldSavedData world = new MFWorldSavedData();
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID attacker = UUID.randomUUID();
        UUID defender = UUID.randomUUID();
        var settlement = world.createSettlement(defender, "Siege Target")
                .orElseThrow(() -> new AssertionError("Could not create siege target"));
        helper.assertTrue(advanced.beginSiege(attacker, defender, settlement.id(),
                        40, 25, 300L, 250L, world).isEmpty(),
                "Siege started without a declared war");
        helper.assertTrue(world.declareWar(attacker, defender), "Could not declare test war");
        var siege = advanced.beginSiege(attacker, defender, settlement.id(),
                        40, 25, 300L, 250L, world)
                .orElseThrow(() -> new AssertionError("Valid siege was rejected during declared war"));
        helper.assertTrue(siege.status() == MFAdvancedSystems.SiegeStatus.ACTIVE,
                "New siege did not enter the active state");
        helper.assertTrue(advanced.beginSiege(attacker, defender, settlement.id(),
                        40, 25, 300L, 250L, world).isEmpty(),
                "A second active siege was created against the same settlement");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void horseBreedingCommandsAreRegisteredUnderManagementRoot(GameTestHelper helper) {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("mf");
        helper.assertTrue(root != null, "Main mod command root is missing");
        if (root == null) return;
        var horse = root.getChild("horse");
        helper.assertTrue(horse != null, "Horse command was not merged into the existing /mf command tree");
        if (horse == null) return;
        helper.assertTrue(horse.getChild("profile") != null && horse.getChild("breed") != null
                        && horse.getChild("foal") != null && horse.getChild("list") != null,
                "Horse profile, breeding, foal-claim or list subcommand is missing");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void horseGenomeChangesRealMountMovementAndHealth(GameTestHelper helper) {
        var horse = MFEntities.HORSE.get().create(helper.getLevel());
        helper.assertTrue(horse != null, "Could not create horse entity for genome application");
        if (horse == null) return;
        var genome = new MFHorseLifecycle.HorseGenome(80, 60, 70, 50, 45);
        horse.applyGenome(genome);
        var speed = horse.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        helper.assertTrue(speed != null && Math.abs(speed.getBaseValue() - 0.38D) < 0.0001D,
                "Horse speed genome was not applied to the real movement attribute");
        var jump = horse.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.JUMP_STRENGTH);
        helper.assertTrue(jump != null && Math.abs(jump.getBaseValue() - 0.80D) < 0.0001D,
                "Horse jump genome was not applied to the real jump-strength attribute");
        helper.assertTrue(Math.abs(horse.getMaxHealth() - 22.5F) < 0.001F,
                "Horse health genome was not applied to the real max-health attribute");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void horseBreedingInheritsTraitsAndBirthsFoalOnce(GameTestHelper helper) {
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID ownerId = UUID.randomUUID();
        UUID otherOwnerId = UUID.randomUUID();
        UUID mareId = UUID.randomUUID();
        UUID stallionId = UUID.randomUUID();
        helper.assertTrue(advanced.registerCompanion(mareId, ownerId,
                        MFAdvancedSystems.CompanionSpecies.HORSE, 30, 60).isPresent()
                        && advanced.registerCompanion(stallionId, ownerId,
                                MFAdvancedSystems.CompanionSpecies.HORSE, 30, 60).isPresent(),
                "Could not register horse breeding parents");
        var mareGenome = new MFHorseLifecycle.HorseGenome(82, 64, 78, 76, 52);
        var stallionGenome = new MFHorseLifecycle.HorseGenome(68, 86, 70, 88, 61);
        helper.assertTrue(advanced.registerHorseProfile(mareId, ownerId, MFHorseLifecycle.Sex.MARE, mareGenome)
                        && advanced.registerHorseProfile(stallionId, ownerId, MFHorseLifecycle.Sex.STALLION, stallionGenome),
                "Could not register owner-bound horse breeding profiles");
        helper.assertTrue(!advanced.registerHorseProfile(mareId, otherOwnerId,
                        MFHorseLifecycle.Sex.MARE, mareGenome),
                "Another player was allowed to register a horse profile");

        helper.assertTrue(advanced.breedHorses(otherOwnerId, mareId, stallionId, 100L, 77L).isEmpty(),
                "A different owner was allowed to breed these horses");
        var pregnancy = advanced.breedHorses(ownerId, mareId, stallionId, 100L, 77L)
                .orElseThrow(() -> new AssertionError("Valid same-owner mare/stallion pair was rejected"));
        helper.assertTrue(pregnancy.status() == MFHorseLifecycle.PregnancyStatus.PREGNANT
                        && pregnancy.dueDay() == 130L,
                "Horse pregnancy did not receive its expected gestation period");
        helper.assertTrue(advanced.breedHorses(ownerId, mareId, stallionId, 101L, 78L).isEmpty(),
                "Mare was allowed to start a second pregnancy before the first resolved");
        helper.assertTrue(advanced.record("horse_profiles", mareId, MFHorseLifecycle.HorseProfile.class)
                        .map(profile -> profile.lastBredDay() == 100L).orElse(false),
                "Mare breeding cooldown was not persisted");

        advanced.advanceHorsePregnancies(129L);
        helper.assertTrue(advanced.count("horse_foals") == 0,
                "Foal was created before the gestation due day");
        advanced.advanceHorsePregnancies(130L);
        advanced.advanceHorsePregnancies(131L);
        var foal = advanced.record("horse_foals", pregnancy.foalId(), MFHorseLifecycle.HorseFoal.class)
                .orElseThrow(() -> new AssertionError("Foal was not created at the due day"));
        helper.assertTrue(advanced.count("horse_foals") == 1
                        && foal.birthDay() == 130L && foal.ageDays() == 0
                        && foal.genome().equals(pregnancy.foalGenome()) && foal.sex() == pregnancy.foalSex(),
                "Foal birth was duplicated or did not preserve inherited genetics");
        helper.assertTrue(advanced.record("horse_pregnancies", pregnancy.id(),
                        MFHorseLifecycle.HorsePregnancy.class)
                        .map(saved -> saved.status() == MFHorseLifecycle.PregnancyStatus.BORN).orElse(false),
                "Pregnancy was not marked born after foal persistence");

        var interrupted = new MFHorseLifecycle.HorsePregnancy(pregnancy.id(), pregnancy.foalId(),
                pregnancy.ownerId(), pregnancy.mareId(), pregnancy.stallionId(), pregnancy.foalGenome(),
                pregnancy.foalSex(), pregnancy.conceptionDay(), pregnancy.dueDay(), MFHorseLifecycle.PregnancyStatus.PREGNANT);
        helper.assertTrue(advanced.storeSimulationRecord("horse_pregnancies", interrupted.id(),
                        interrupted, MFHorseLifecycle.HorsePregnancy.class),
                "Could not simulate an interrupted birth save");
        advanced.advanceHorsePregnancies(131L);
        helper.assertTrue(advanced.count("horse_foals") == 1
                        && advanced.record("horse_pregnancies", pregnancy.id(), MFHorseLifecycle.HorsePregnancy.class)
                                .map(saved -> saved.status() == MFHorseLifecycle.PregnancyStatus.BORN).orElse(false),
                "Interrupted birth recovery duplicated the foal or left pregnancy active");

        var matureFoal = new MFHorseLifecycle.HorseFoal(foal.id(), foal.ownerId(), foal.mareId(),
                foal.stallionId(), foal.genome(), foal.sex(), foal.birthDay(), 30);
        helper.assertTrue(advanced.storeSimulationRecord("horse_foals", matureFoal.id(),
                        matureFoal, MFHorseLifecycle.HorseFoal.class),
                "Could not mature foal for entity claim test");
        helper.assertTrue(advanced.claimHorseFoal(matureFoal.id(), otherOwnerId,
                        UUID.randomUUID(), 24, 60).isEmpty(),
                "A different player was allowed to claim this foal");
        UUID horseEntityId = UUID.randomUUID();
        var claimedHorse = advanced.claimHorseFoal(matureFoal.id(), ownerId, horseEntityId, 24, 60)
                .orElseThrow(() -> new AssertionError("Owner could not bind mature foal to horse entity"));
        helper.assertTrue(claimedHorse.id().equals(horseEntityId)
                        && claimedHorse.species() == MFAdvancedSystems.CompanionSpecies.HORSE
                        && advanced.record("horse_profiles", horseEntityId, MFHorseLifecycle.HorseProfile.class)
                                .map(profile -> profile.sex() == foal.sex() && profile.genome().equals(foal.genome()))
                                .orElse(false)
                        && advanced.record("horse_foals", matureFoal.id(), MFHorseLifecycle.HorseFoal.class).isEmpty(),
                "Claimed horse entity did not retain foal genetics or consume the foal record");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void horseCompanionKeepsEntityIdentityAndMountedProgression(GameTestHelper helper) {
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID ownerId = UUID.randomUUID();
        UUID horseEntityId = UUID.randomUUID();
        var horse = advanced.registerCompanion(horseEntityId, ownerId,
                        MFAdvancedSystems.CompanionSpecies.HORSE, 30, 60)
                .orElseThrow(() -> new AssertionError("Could not register horse companion"));
        helper.assertTrue(horse.id().equals(horseEntityId) && horse.ownerId().equals(ownerId)
                        && horse.species() == MFAdvancedSystems.CompanionSpecies.HORSE,
                "Horse companion did not retain the real entity identity, owner or species");
        helper.assertTrue(advanced.registerCompanion(horseEntityId, UUID.randomUUID(),
                        MFAdvancedSystems.CompanionSpecies.HORSE, 30, 60).isEmpty(),
                "A second companion registration overwrote an existing entity identity");

        advanced.advanceCompanionUpkeep(java.util.Set.of(horseEntityId));
        var mounted = advanced.record("companions", horseEntityId, MFAdvancedSystems.Companion.class)
                .orElseThrow(() -> new AssertionError("Mounted horse companion disappeared from its ledger"));
        helper.assertTrue(!mounted.equals(horse),
                "Mounted horse upkeep did not consume stamina");
        helper.assertTrue(mounted.ownerId().equals(ownerId) && mounted.alive(),
                "Mounted upkeep changed horse ownership or life state");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void physicalCaravanDeliversCargoAndSettlesEscrowExactlyOnce(GameTestHelper helper) {
        MFWorldSavedData world = new MFWorldSavedData();
        MFFactionSavedData factions = new MFFactionSavedData();
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID factionId = UUID.randomUUID();
        var seller = world.createSettlement(factionId, "Caravan Origin")
                .orElseThrow(() -> new AssertionError("Could not create caravan origin"));
        var buyer = world.createSettlement(factionId, "Caravan Destination")
                .orElseThrow(() -> new AssertionError("Could not create caravan destination"));
        helper.assertTrue(world.replaceSettlement(seller.withInventory(Map.of("minecraft:iron_ingot", 10L)))
                        && world.replaceSettlement(buyer.withTreasury(500L)),
                "Could not prepare caravan trade ledgers");
        var route = List.of(
                new MFAdventureSystems.RoutePoint("minecraft:overworld", 0, 64, 0),
                new MFAdventureSystems.RoutePoint("minecraft:overworld", 12, 64, 0));
        var convoy = advanced.dispatchPhysicalConvoy(world, seller.id(), buyer.id(),
                        "minecraft:iron_ingot", 6L, 300L, route, 20, 0, 0x4D464445L)
                .orElseThrow(() -> new AssertionError("Could not dispatch delivery test convoy"));

        advanced.advanceToDay(world, factions, 0L);
        advanced.advanceToDay(world, factions, 1L);
        var settled = advanced.record("physical_convoys", convoy.id(), MFAdventureSystems.PhysicalConvoy.class)
                .orElseThrow(() -> new AssertionError("Convoy record disappeared after arrival"));
        helper.assertTrue(settled.status() == MFAdventureSystems.ConvoyStatus.SETTLED,
                "Arrived convoy did not enter the settled state");
        helper.assertTrue(world.settlement(seller.id()).orElseThrow().treasuryCopper() == 300L,
                "Seller did not receive the exact escrow payout");
        helper.assertTrue(world.settlement(buyer.id()).orElseThrow().treasuryCopper() == 200L
                        && world.settlement(buyer.id()).orElseThrow().inventory()
                                .getOrDefault("minecraft:iron_ingot", 0L) == 6L,
                "Buyer did not receive cargo and retain the correctly debited treasury");

        advanced.advanceToDay(world, factions, 2L);
        helper.assertTrue(world.settlement(seller.id()).orElseThrow().treasuryCopper() == 300L
                        && world.settlement(buyer.id()).orElseThrow().inventory()
                                .getOrDefault("minecraft:iron_ingot", 0L) == 6L,
                "A later simulation day duplicated the caravan payout or cargo delivery");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void physicalCaravanEscrowsGoodsAndTreasuryExactlyOnce(GameTestHelper helper) {
        MFWorldSavedData world = new MFWorldSavedData();
        MFAdvancedSavedData advanced = new MFAdvancedSavedData();
        UUID factionId = UUID.randomUUID();
        var seller = world.createSettlement(factionId, "Caravan Seller")
                .orElseThrow(() -> new AssertionError("Could not create caravan seller"));
        var buyer = world.createSettlement(factionId, "Caravan Buyer")
                .orElseThrow(() -> new AssertionError("Could not create caravan buyer"));
        seller = seller.withInventory(Map.of("minecraft:iron_ingot", 20L));
        buyer = buyer.withTreasury(1_000L);
        helper.assertTrue(world.replaceSettlement(seller), "Could not stock caravan seller");
        helper.assertTrue(world.replaceSettlement(buyer), "Could not fund caravan buyer");

        var route = List.of(
                new MFAdventureSystems.RoutePoint("minecraft:overworld", 0, 64, 0),
                new MFAdventureSystems.RoutePoint("minecraft:overworld", 24, 64, 0));
        var convoy = advanced.dispatchPhysicalConvoy(world, seller.id(), buyer.id(),
                "minecraft:iron_ingot", 8L, 400L, route, 20, 0, 0x4D464341L)
                .orElseThrow(() -> new AssertionError("Valid physical caravan was not dispatched"));

        helper.assertTrue(world.settlement(seller.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:iron_ingot", 0L) == 12L,
                "Caravan goods were not reserved exactly once at dispatch");
        helper.assertTrue(world.settlement(buyer.id()).orElseThrow().treasuryCopper() == 600L,
                "Buyer escrow was not reserved exactly once at dispatch");
        helper.assertTrue(convoy.status() == MFAdventureSystems.ConvoyStatus.TRAVELLING
                        && convoy.remainingQuantity() == 8L,
                "Dispatched physical caravan has an invalid initial state");

        helper.assertTrue(advanced.dispatchPhysicalConvoy(world, seller.id(), buyer.id(),
                        "minecraft:iron_ingot", 13L, 100L, route, 20, 0, 7L).isEmpty(),
                "Caravan dispatch accepted more goods than the seller owns");
        helper.assertTrue(world.settlement(seller.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:iron_ingot", 0L) == 12L
                        && world.settlement(buyer.id()).orElseThrow().treasuryCopper() == 600L,
                "Rejected dispatch changed settlement stock or treasury");

        var sellerWithInvalidStock = world.settlement(seller.id()).orElseThrow()
                .withInventory(Map.of("minecraft:iron_ingot", 12L, "medieval_factions:missing_item", 1L));
        helper.assertTrue(world.replaceSettlement(sellerWithInvalidStock),
                "Could not prepare unknown-item validation case");
        helper.assertTrue(advanced.dispatchPhysicalConvoy(world, seller.id(), buyer.id(),
                        "medieval_factions:missing_item", 1L, 10L, route, 0, 0, 9L).isEmpty(),
                "Physical caravan accepted an item id absent from the runtime registry");
        helper.assertTrue(world.settlement(seller.id()).orElseThrow().inventory()
                        .getOrDefault("medieval_factions:missing_item", 0L) == 1L
                        && world.settlement(buyer.id()).orElseThrow().treasuryCopper() == 600L,
                "Unknown-item rejection changed goods or buyer escrow");

        var crossDimensionRoute = List.of(
                new MFAdventureSystems.RoutePoint("minecraft:overworld", 0, 64, 0),
                new MFAdventureSystems.RoutePoint("minecraft:the_nether", 24, 64, 0));
        helper.assertTrue(advanced.dispatchPhysicalConvoy(world, seller.id(), buyer.id(),
                        "minecraft:iron_ingot", 1L, 10L, crossDimensionRoute, 0, 0, 8L).isEmpty(),
                "Physical caravan accepted a route crossing dimensions without a transfer system");
        helper.assertTrue(advanced.record("physical_convoys", convoy.id(), MFAdventureSystems.PhysicalConvoy.class)
                        .map(saved -> saved.equals(convoy)).orElse(false),
                "Persisted convoy record differs from the dispatched transaction");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void residentMealConsumesFoodAndImprovesNeedsAtomically(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var factions = MFFactionSavedData.get(server);
        var world = MFWorldSavedData.get(server);
        var faction = factions.createFaction("Meal Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create meal test faction"));
        var fedSettlement = world.createSettlement(faction.id(), "Well Stocked")
                .orElseThrow(() -> new AssertionError("Could not create stocked settlement"));
        var emptySettlement = world.createSettlement(faction.id(), "Empty Pantry")
                .orElseThrow(() -> new AssertionError("Could not create empty settlement"));
        helper.assertTrue(world.addSettlementFood(fedSettlement.id(), 3L), "Could not stock meal test settlement");

        MFCitizenState hungry = MFCitizenState.create(faction.id(), fedSettlement.id(), "Hungry Resident",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS)).withHealthAndHunger(80, 60);
        MFCitizenState unfed = MFCitizenState.create(faction.id(), emptySettlement.id(), "Unfed Resident",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS)).withHealthAndHunger(80, 60);
        helper.assertTrue(world.addCitizen(hungry, faction.primaryRace()), "Could not add hungry resident");
        helper.assertTrue(world.addCitizen(unfed, faction.primaryRace()), "Could not add unfed resident");

        helper.assertTrue(world.feedResident(fedSettlement.id(), hungry.id()),
                "Resident with hunger and available food should receive a meal");
        helper.assertTrue(world.settlement(fedSettlement.id()).map(s -> s.foodRations() == 2L).orElse(false),
                "Meal must consume exactly one stored food ration");
        helper.assertTrue(world.citizen(hungry.id()).map(c -> c.hunger() == 25
                        && c.health() == 81 && c.satisfaction() == 67).orElse(false),
                "Meal must reduce hunger, restore a small amount of health and improve satisfaction");
        helper.assertTrue(!world.feedResident(emptySettlement.id(), unfed.id()),
                "A meal must not be fabricated when the settlement has no food");
        helper.assertTrue(world.citizen(unfed.id()).map(c -> c.hunger() == 60
                        && c.health() == 80 && c.satisfaction() == 65).orElse(false),
                "Rejected meal must leave resident needs unchanged");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void residentSocializationImprovesBothCitizensAtomically(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var factions = MFFactionSavedData.get(server);
        var world = MFWorldSavedData.get(server);
        var faction = factions.createFaction("Social Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create social test faction"));
        var firstSettlement = world.createSettlement(faction.id(), "Friendly Village")
                .orElseThrow(() -> new AssertionError("Could not create first social settlement"));
        var secondSettlement = world.createSettlement(faction.id(), "Distant Village")
                .orElseThrow(() -> new AssertionError("Could not create second social settlement"));

        MFCitizenState first = MFCitizenState.create(faction.id(), firstSettlement.id(), "Ari",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        MFCitizenState second = MFCitizenState.create(faction.id(), firstSettlement.id(), "Bram",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        MFCitizenState distant = MFCitizenState.create(faction.id(), secondSettlement.id(), "Cora",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.BAKER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(first, faction.primaryRace()), "Could not add first social resident");
        helper.assertTrue(world.addCitizen(second, faction.primaryRace()), "Could not add second social resident");
        helper.assertTrue(world.addCitizen(distant, faction.primaryRace()), "Could not add distant resident");

        helper.assertTrue(world.socializeCitizens(first.id(), second.id(), 1),
                "Nearby residents in one settlement should be able to socialize");
        helper.assertTrue(world.citizen(first.id()).map(c -> c.satisfaction() == 66).orElse(false),
                "First resident did not receive the social satisfaction gain");
        helper.assertTrue(world.citizen(second.id()).map(c -> c.satisfaction() == 66).orElse(false),
                "Second resident did not receive the social satisfaction gain");
        helper.assertTrue(!world.socializeCitizens(first.id(), distant.id(), 1),
                "Residents in different settlements must not receive a social interaction");
        helper.assertTrue(world.citizen(distant.id()).map(c -> c.satisfaction() == 65).orElse(false),
                "Rejected cross-settlement interaction changed the distant resident");
        helper.assertTrue(!world.socializeCitizens(first.id(), first.id(), 1),
                "A resident cannot socialize with itself");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "residentResources", timeoutTicks = 40)
    public static void lumberjackAndMinerResourceCreditsAreProfessionBound(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        UUID founder = UUID.randomUUID();
        var faction = factions.createFaction("Resource Workers", founder, MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create resource test faction"));
        var settlement = world.createSettlement(faction.id(), "Timber and Ore")
                .orElseThrow(() -> new AssertionError("Could not create resource test settlement"));
        long adultAge = MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS);
        MFCitizenState lumberjack = MFCitizenState.create(faction.id(), settlement.id(), "Lumberjack",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.LUMBERJACK, 0L, 20, adultAge);
        MFCitizenState miner = MFCitizenState.create(faction.id(), settlement.id(), "Miner",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.MINER, 0L, 20, adultAge);
        helper.assertTrue(world.addCitizen(lumberjack, faction.primaryRace()), "Could not register lumberjack");
        helper.assertTrue(world.addCitizen(miner, faction.primaryRace()), "Could not register miner");

        helper.assertTrue(world.creditResidentResource(settlement.id(), lumberjack.id(),
                "minecraft:oak_log", 1L, 8L), "Lumberjack log credit should succeed");
        helper.assertTrue(world.creditResidentResource(settlement.id(), miner.id(),
                "minecraft:raw_iron", 1L, 8L), "Miner ore credit should succeed");
        helper.assertTrue(!world.creditResidentResource(settlement.id(), lumberjack.id(),
                "minecraft:diamond", 1L, 8L), "Lumberjack must not receive mining output");
        helper.assertTrue(!world.creditResidentResource(settlement.id(), miner.id(),
                "minecraft:oak_log", 1L, 8L), "Miner must not receive forestry output");
        var stock = world.settlement(settlement.id()).orElseThrow().inventory();
        helper.assertTrue(stock.getOrDefault("minecraft:oak_log", 0L) == 1L
                        && stock.getOrDefault("minecraft:raw_iron", 0L) == 1L,
                "Rejected profession/resource combinations must not alter settlement stock");
        helper.assertTrue(world.citizen(lumberjack.id()).map(c -> c.professionXp() == 8L).orElse(false)
                        && world.citizen(miner.id()).map(c -> c.professionXp() == 8L).orElse(false),
                "Successful resource work must award profession XP exactly once");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zzResidentAnimalWork", timeoutTicks = 80)
    public static void shepherdShearsNearbySheepAndStoresWool(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Shepherd Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create shepherd test faction"));
        var settlement = world.createSettlement(faction.id(), "Sheep Pasture")
                .orElseThrow(() -> new AssertionError("Could not create shepherd test settlement"));
        MFCitizenState shepherd = MFCitizenState.create(faction.id(), settlement.id(), "Test Shepherd",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.SHEPHERD, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(shepherd, faction.primaryRace()), "Could not register shepherd");
        BlockPos standing = helper.absolutePos(new BlockPos(2, 3, 2));
        var sheep = net.minecraft.world.entity.EntityType.SHEEP.create(level);
        helper.assertTrue(sheep != null, "Could not create test sheep");
        if (sheep == null) return;
        sheep.setPos(standing.getX() + 1.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(sheep), "Could not add test sheep");
        var schedule = new MFCitizenSimulation.CitizenSchedule(shepherd.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(level.dimension().location().toString(),
                                standing.getX(), standing.getY(), standing.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule), "Could not save shepherd schedule");
        advanced.advanceToDay(world, factions, 0L);
        advanced.advanceToDay(world, factions, 1L);
        advanced.updateScheduledNpcPlans(world, 0);
        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not create shepherd resident");
        if (resident == null) return;
        resident.bindCitizen(shepherd.id());
        resident.setPos(standing.getX() + 0.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add shepherd resident");
        for (int i = 0; i < 10; i++) resident.tick();
        helper.assertTrue(sheep.isSheared(), "Shepherd did not shear the nearby sheep");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:white_wool", 0L) == 1L,
                "Sheared wool was not credited to the settlement store");
        helper.assertTrue(world.citizen(shepherd.id()).map(citizen -> citizen.professionXp() == 10L).orElse(false),
                "Successful shearing did not award exactly ten profession XP");
        for (int i = 0; i < 20; i++) resident.tick();
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:white_wool", 0L) == 1L,
                "Repeated resident ticks duplicated the same fleece");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zzzzResidentApiaryWork", timeoutTicks = 80)
    public static void apiculturistHarvestsHoneyWithSmokeAndStoresBottle(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Apiary Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create apiary test faction"));
        var settlement = world.createSettlement(faction.id(), "Honey Yard")
                .orElseThrow(() -> new AssertionError("Could not create apiary test settlement"));
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:glass_bottle", 1L),
                "Could not stock one glass bottle for the apiculturist");
        MFCitizenState apiculturist = MFCitizenState.create(faction.id(), settlement.id(), "Test Apiculturist",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.APICULTURIST, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(apiculturist, faction.primaryRace()),
                "Could not register apiculturist");
        BlockPos standing = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos hive = standing.east();
        BlockPos smoke = hive.below();
        helper.assertTrue(level.setBlock(smoke, Blocks.CAMPFIRE.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.CampfireBlock.LIT, true), 3),
                "Could not place lit smoke source below bee hive");
        helper.assertTrue(level.setBlock(hive, Blocks.BEEHIVE.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL, 5), 3),
                "Could not place a full bee hive");
        var schedule = new MFCitizenSimulation.CitizenSchedule(apiculturist.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(level.dimension().location().toString(),
                                standing.getX(), standing.getY(), standing.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule), "Could not save apiculturist schedule");
        advanced.advanceToDay(world, factions, 0L);
        advanced.advanceToDay(world, factions, 1L);
        advanced.updateScheduledNpcPlans(world, 0);
        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not create apiculturist resident");
        if (resident == null) return;
        resident.bindCitizen(apiculturist.id());
        resident.setPos(standing.getX() + 0.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add apiculturist resident");
        for (int i = 0; i < 10; i++) resident.tick();
        helper.assertTrue(level.getBlockState(hive).is(Blocks.BEEHIVE)
                        && level.getBlockState(hive).getValue(
                                net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL) == 0,
                "Apiculturist did not reset the full hive after harvesting");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:glass_bottle", 0L) == 0L
                        && world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:honey_bottle", 0L) == 1L,
                "Apiculturist did not exchange one glass bottle for one honey bottle");
        helper.assertTrue(world.citizen(apiculturist.id()).map(c -> c.professionXp() == 10L).orElse(false),
                "Successful honey collection did not award ten profession XP");
        for (int i = 0; i < 20; i++) resident.tick();
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:honey_bottle", 0L) == 1L,
                "Repeated resident ticks duplicated the honey bottle");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zzzResidentRancherWork", timeoutTicks = 80)
    public static void rancherMilksNearbyCowUsingSettlementBucket(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Rancher Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create rancher test faction"));
        var settlement = world.createSettlement(faction.id(), "Dairy Farm")
                .orElseThrow(() -> new AssertionError("Could not create rancher test settlement"));
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:bucket", 1L),
                "Could not stock one empty bucket for the rancher");
        MFCitizenState rancher = MFCitizenState.create(faction.id(), settlement.id(), "Test Rancher",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.RANCHER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(rancher, faction.primaryRace()), "Could not register rancher");
        BlockPos standing = helper.absolutePos(new BlockPos(2, 3, 2));
        var cow = EntityType.COW.create(level);
        helper.assertTrue(cow != null, "Could not create test cow");
        if (cow == null) return;
        cow.setPos(standing.getX() + 1.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(cow), "Could not add test cow");
        var schedule = new MFCitizenSimulation.CitizenSchedule(rancher.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(level.dimension().location().toString(),
                                standing.getX(), standing.getY(), standing.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule), "Could not save rancher schedule");
        advanced.advanceToDay(world, factions, 0L);
        advanced.advanceToDay(world, factions, 1L);
        advanced.updateScheduledNpcPlans(world, 0);
        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not create rancher resident");
        if (resident == null) return;
        resident.bindCitizen(rancher.id());
        resident.setPos(standing.getX() + 0.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add rancher resident");
        for (int i = 0; i < 10; i++) resident.tick();
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:bucket", 0L) == 0L
                        && world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:milk_bucket", 0L) == 1L,
                "Rancher did not exchange the stocked empty bucket for one milk bucket");
        helper.assertTrue(world.citizen(rancher.id()).map(c -> c.professionXp() == 10L).orElse(false),
                "Successful milking did not award exactly ten profession XP");
        for (int i = 0; i < 20; i++) resident.tick();
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:milk_bucket", 0L) == 1L,
                "Repeated resident ticks duplicated the same milk collection");

        MFCitizenState nonRancher = MFCitizenState.create(faction.id(), settlement.id(), "Test Farmer",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(nonRancher, faction.primaryRace()),
                "Could not register non-rancher transaction guard");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:bucket", 1L),
                "Could not stock guard-test bucket");
        helper.assertTrue(!world.creditResidentMilk(settlement.id(), nonRancher.id(), 1L, 10L),
                "A non-rancher was allowed to create milk through the rancher transaction");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:bucket", 0L) == 1L,
                "Rejected milking transaction consumed the empty bucket");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zResidentProfessionActions", timeoutTicks = 80)
    public static void fisherCatchesFishAtRealWaterWorksite(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Fisher Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create fisher test faction"));
        var settlement = world.createSettlement(faction.id(), "Harbor Village")
                .orElseThrow(() -> new AssertionError("Could not create fisher test settlement"));
        MFCitizenState fisher = MFCitizenState.create(faction.id(), settlement.id(), "Test Fisher",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FISHER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(fisher, faction.primaryRace()), "Could not register fisher");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:fishing_rod", 1L),
                "Could not stock reusable fishing rod");
        BlockPos standing = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos water = standing.east();
        helper.assertTrue(level.setBlock(water, Blocks.WATER.defaultBlockState(), 3),
                "Could not place real water source for fishing");
        var schedule = new MFCitizenSimulation.CitizenSchedule(fisher.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(level.dimension().location().toString(),
                                standing.getX(), standing.getY(), standing.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule), "Could not save fisher schedule");
        advanced.advanceToDay(world, factions, 0L);
        advanced.advanceToDay(world, factions, 1L);
        advanced.updateScheduledNpcPlans(world, 0);
        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct fisher entity");
        if (resident == null) return;
        resident.bindCitizen(fisher.id());
        resident.setPos(standing.getX() + 0.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add fisher to test world");
        for (int i = 0; i < 10; i++) resident.tick();
        helper.assertTrue(level.getBlockState(water).is(Blocks.WATER),
                "Fishing must not consume or replace the water source");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:cod", 0L) == 1L,
                "Fisher did not credit one cod to settlement inventory");
        helper.assertTrue(world.citizen(fisher.id()).map(c -> c.professionXp() == 10L).orElse(false),
                "Successful fishing did not award exactly ten profession XP");
        helper.assertTrue(resident.getMainHandItem().is(net.minecraft.world.item.Items.FISHING_ROD),
                "Fisher must visibly equip the reusable settlement fishing rod");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:fishing_rod", 0L) == 1L,
                "Reusable fishing rod must remain in settlement stock after work");
        for (int i = 0; i < 20; i++) resident.tick();
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:cod", 0L) == 1L,
                "Repeated resident ticks duplicated the fish catch");

        var untooledSettlement = world.createSettlement(faction.id(), "Untooled Harbor")
                .orElseThrow(() -> new AssertionError("Could not create untooled fisher settlement"));
        MFCitizenState untooledFisher = MFCitizenState.create(faction.id(), untooledSettlement.id(),
                "Unequipped Fisher", MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FISHER,
                0L, 20, MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(untooledFisher, faction.primaryRace()),
                "Could not register untooled fisher");
        helper.assertTrue(!world.creditResidentFish(untooledSettlement.id(), untooledFisher.id(),
                        "minecraft:cod", 1L, 10L),
                "Fisher without a stocked fishing rod must not create fish");
        helper.assertTrue(world.settlement(untooledSettlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:cod", 0L) == 0L
                        && world.citizen(untooledFisher.id()).map(c -> c.professionXp() == 0L).orElse(false),
                "Rejected untooled fishing must not credit output or XP");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "residentResourceActions", timeoutTicks = 80)
    public static void lumberjackPhysicallyFellsLogAndCreditsSettlement(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Forestry Action Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create forestry test faction"));
        var settlement = world.createSettlement(faction.id(), "Timber Camp")
                .orElseThrow(() -> new AssertionError("Could not create forestry test settlement"));
        MFCitizenState worker = MFCitizenState.create(faction.id(), settlement.id(), "Test Lumberjack",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.LUMBERJACK, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(worker, faction.primaryRace()), "Could not register lumberjack");
        BlockPos standing = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos log = standing.east();
        helper.assertTrue(level.setBlock(log, Blocks.OAK_LOG.defaultBlockState(), 3), "Could not place test log");
        var schedule = new MFCitizenSimulation.CitizenSchedule(worker.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(level.dimension().location().toString(),
                                standing.getX(), standing.getY(), standing.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule), "Could not save lumberjack schedule");
        advanced.advanceToDay(world, factions, 0L);
        advanced.advanceToDay(world, factions, 1L);
        advanced.updateScheduledNpcPlans(world, 0);
        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct lumberjack entity");
        if (resident == null) return;
        resident.bindCitizen(worker.id());
        resident.setPos(standing.getX() + 0.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add lumberjack to test world");
        for (int i = 0; i < 10; i++) resident.tick();
        helper.assertTrue(level.getBlockState(log).isAir(), "Lumberjack did not physically remove the log");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 1L,
                "Felled log was not credited to settlement inventory");
        helper.assertTrue(world.citizen(worker.id()).map(c -> c.professionXp() == 8L).orElse(false),
                "Successful felling did not award exactly eight profession XP");
        for (int i = 0; i < 20; i++) resident.tick();
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:oak_log", 0L) == 1L,
                "Repeated ticks duplicated the felled log credit");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "residentResourceActions", timeoutTicks = 80)
    public static void minerPhysicallyMinesOreAndCreditsSettlement(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Mining Action Test", UUID.randomUUID(), MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create mining test faction"));
        var settlement = world.createSettlement(faction.id(), "Ore Camp")
                .orElseThrow(() -> new AssertionError("Could not create mining test settlement"));
        MFCitizenState worker = MFCitizenState.create(faction.id(), settlement.id(), "Test Miner",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.MINER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(worker, faction.primaryRace()), "Could not register miner");
        BlockPos standing = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos ore = standing.east();
        helper.assertTrue(level.setBlock(ore, Blocks.IRON_ORE.defaultBlockState(), 3), "Could not place test ore");
        var schedule = new MFCitizenSimulation.CitizenSchedule(worker.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(level.dimension().location().toString(),
                                standing.getX(), standing.getY(), standing.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule), "Could not save miner schedule");
        advanced.advanceToDay(world, factions, 0L);
        advanced.advanceToDay(world, factions, 1L);
        advanced.updateScheduledNpcPlans(world, 0);
        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct miner entity");
        if (resident == null) return;
        resident.bindCitizen(worker.id());
        resident.setPos(standing.getX() + 0.5D, standing.getY(), standing.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add miner to test world");
        for (int i = 0; i < 10; i++) resident.tick();
        helper.assertTrue(level.getBlockState(ore).isAir(), "Miner did not physically remove the iron ore");
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:raw_iron", 0L) == 1L,
                "Mined ore was not converted to raw iron in settlement inventory");
        helper.assertTrue(world.citizen(worker.id()).map(c -> c.professionXp() == 8L).orElse(false),
                "Successful mining did not award exactly eight profession XP");
        for (int i = 0; i < 20; i++) resident.tick();
        helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                        .getOrDefault("minecraft:raw_iron", 0L) == 1L,
                "Repeated ticks duplicated the mined ore credit");
        helper.succeed();
    }

    /** HAUL residents physically collect food, return to their depot and deliver exactly once. */
    @GameTest(template = "empty", batch = "residentAutonomousAI", timeoutTicks = 240)
    public static void autonomousResidentHaulsFoodFromChestAndReturnsToDepot(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Autonomous Hauler Test", UUID.randomUUID(),
                MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create hauler faction"));
        var settlement = world.createSettlement(faction.id(), "Supply Depot")
                .orElseThrow(() -> new AssertionError("Could not create hauler settlement"));
        MFCitizenState hauler = MFCitizenState.create(faction.id(), settlement.id(), "Supply Runner",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.TRADER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(hauler, faction.primaryRace()),
                "Could not register autonomous hauler");

        BlockPos depot = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos chest = helper.absolutePos(new BlockPos(8, 3, 8));
        helper.assertTrue(level.setBlock(depot.below(), Blocks.STONE.defaultBlockState(), 3),
                "Could not prepare the resident's return depot support");
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos support = chest.below().offset(dx, 0, dz);
                helper.assertTrue(level.setBlock(support, Blocks.STONE.defaultBlockState(), 3),
                        "Could not prepare a walkable interaction cell beside the food cache");
            }
        }
        helper.assertTrue(level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3),
                "Could not place physical food cache");
        helper.assertTrue(level.getBlockEntity(chest) instanceof net.minecraft.world.Container,
                "Physical food cache did not create a container block entity");
        var container = (net.minecraft.world.Container) level.getBlockEntity(chest);
        container.setItem(0, new ItemStack(net.minecraft.world.item.Items.BREAD, 3));
        container.setChanged();
        var directive = new MFAdvancedSystems.NpcDirective(hauler.id(),
                MFAdvancedSystems.NpcIntent.HAUL, 72, world.simulatedDays(),
                "Recoge alimentos y llévalos al almacén");
        helper.assertTrue(advanced.storeSimulationRecord("npc_directives", hauler.id(), directive,
                        MFAdvancedSystems.NpcDirective.class),
                "Could not persist autonomous hauling directive");

        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct autonomous hauler entity");
        if (resident == null) return;
        resident.bindCitizen(hauler.id());
        resident.setPos(depot.getX() + 0.5D, depot.getY(), depot.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not spawn autonomous hauler");

        helper.runAfterDelay(200, () -> {
            long storedFood = world.settlement(settlement.id()).orElseThrow().foodRations();
            int remainingBread = container.countItem(net.minecraft.world.item.Items.BREAD);
            double depotDistance = resident.distanceToSqr(depot.getX() + 0.5D, depot.getY(), depot.getZ() + 0.5D);
            helper.assertTrue(storedFood == 1L && remainingBread == 2 && depotDistance <= 4.0D
                            && resident.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND).isEmpty(),
                    "Autonomous hauler did not complete one physical pickup-and-return trip: rations="
                            + storedFood + ", breadRemaining=" + remainingBread + ", depotDistance=" + depotDistance
                            + ", tickCount=" + resident.tickCount + ", position=" + resident.blockPosition()
                            + ", carrying=" + resident.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND)
                            + ", directive=" + advanced.record("npc_directives", hauler.id(),
                                    MFAdvancedSystems.NpcDirective.class).map(d -> d.intent().name()).orElse("missing")
                            + ", navigationDone=" + resident.getNavigation().isDone());
            helper.succeed();
        });
    }

    /** A resident with no manually authored timetable still executes its persisted daily AI work intent. */
    public static void residentExecutesProfessionDirectiveWithoutManualSchedule(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        var faction = factions.createFaction("Autonomous Farmer Test", UUID.randomUUID(),
                MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create autonomous farmer faction"));
        var settlement = world.createSettlement(faction.id(), "Autonomous Fields")
                .orElseThrow(() -> new AssertionError("Could not create autonomous farmer settlement"));
        helper.assertTrue(world.addSettlementFood(settlement.id(), 20L),
                "Could not provide autonomous farmer food");
        helper.assertTrue(world.replaceSettlement(world.settlement(settlement.id()).orElseThrow()
                .withSecurityAndInfrastructure(80, 60)), "Could not secure autonomous farmer settlement");
        MFCitizenState farmer = MFCitizenState.create(faction.id(), settlement.id(), "Unscheduled Farmer",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(farmer, faction.primaryRace()),
                "Could not register unscheduled farmer");

        BlockPos crop = helper.absolutePos(new BlockPos(2, 3, 2));
        helper.assertTrue(level.setBlock(crop.below(), Blocks.FARMLAND.defaultBlockState(), 3),
                "Could not place autonomous farmer farmland");
        helper.assertTrue(level.setBlock(crop,
                Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 3),
                "Could not place mature autonomous wheat");
        advanced.planNpcPopulation(world, world.simulatedDays());
        helper.assertTrue(advanced.record("npc_directives", farmer.id(), MFAdvancedSystems.NpcDirective.class)
                        .map(d -> d.intent() == MFAdvancedSystems.NpcIntent.WORK).orElse(false),
                "Daily population AI did not assign the unscheduled farmer a work directive");
        helper.assertTrue(advanced.record("citizen_plans", farmer.id(),
                        MFCitizenSimulation.CitizenPlan.class).isEmpty(),
                "Unscheduled farmer unexpectedly has a manually scheduled citizen plan");

        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct unscheduled farmer entity");
        if (resident == null) return;
        resident.bindCitizen(farmer.id());
        resident.setPos(crop.getX() + 0.5D, crop.getY(), crop.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add unscheduled farmer entity");
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(level.getBlockState(crop).is(Blocks.WHEAT)
                            && level.getBlockState(crop).getValue(CropBlock.AGE) == 0,
                    "Unscheduled farmer did not execute its autonomous harvest; ticks=" + resident.tickCount
                            + ", alive=" + resident.isAlive() + ", removed=" + resident.isRemoved()
                            + ", tracked=" + (level.getEntity(resident.getUUID()) != null)
                            + ", position=" + resident.blockPosition()
                            + ", seeds=" + world.settlement(settlement.id()).orElseThrow()
                                    .inventory().getOrDefault("minecraft:wheat_seeds", 0L)
                            + ", directive=" + advanced.record("npc_directives", farmer.id(),
                                    MFAdvancedSystems.NpcDirective.class).map(d -> d.intent().name()).orElse("missing"));
            helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                            .getOrDefault("minecraft:wheat", 0L) == 1L,
                    "Autonomous harvest did not credit exactly one wheat");
            helper.assertTrue(world.citizen(farmer.id()).map(c -> c.professionXp() == 12L).orElse(false),
                    "Autonomous harvest did not award profession experience");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", batch = "residentHarvesting", timeoutTicks = 80)
    public static void residentFarmerHarvestsMatureCropIntoSettlementStock(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);

        UUID founder = UUID.randomUUID();
        var faction = factions.createFaction("Farmer Test", founder, MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create farmer test faction"));
        var settlement = world.createSettlement(faction.id(), "Harvest Fields")
                .orElseThrow(() -> new AssertionError("Could not create farmer test settlement"));
        helper.assertTrue(world.addSettlementFood(settlement.id(), 30L), "Could not provide farmer food");
        helper.assertTrue(world.replaceSettlement(world.settlement(settlement.id()).orElseThrow()
                .withSecurityAndInfrastructure(80, 50)), "Could not secure farmer test settlement");

        MFCitizenState farmer = MFCitizenState.create(faction.id(), settlement.id(), "Mature Crop Farmer",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(farmer, faction.primaryRace()), "Could not register farmer");

        BlockPos crop = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos standing = crop.above();
        helper.assertTrue(level.setBlock(crop.below(), Blocks.FARMLAND.defaultBlockState(), 3),
                "Could not place farmer test farmland");
        helper.assertTrue(level.setBlock(crop, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7), 3),
                "Could not place mature carrot crop");
        helper.assertTrue(level.getBlockState(crop).is(Blocks.CARROTS),
                "Mature carrot crop was not present before resident arrival");

        String dimension = level.dimension().location().toString();
        var schedule = new MFCitizenSimulation.CitizenSchedule(farmer.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(dimension,
                                crop.getX(), crop.getY(), crop.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule),
                "Could not save farmer work schedule");
        // Initialize the daily plan using the same progression as the server tick.
        // Exercise the same two authoritative planning layers used by the server.
        // The daily NPC planner assigns WORK; the schedule planner supplies the
        // physical destination used by the resident entity when it performs planting.
        advanced.advanceToDay(world, factions, 0L);
        advanced.planNpcPopulation(world, 0L);
        advanced.updateScheduledNpcPlans(world, 0);
        helper.assertTrue(advanced.record("npc_directives", farmer.id(),
                        MFAdvancedSystems.NpcDirective.class)
                        .map(directive -> directive.intent() == MFAdvancedSystems.NpcIntent.WORK
                                || directive.intent() == MFAdvancedSystems.NpcIntent.CONTINUE_WORK).orElse(false),
                "Daily simulation did not authorize the farmer to work");
        helper.assertTrue(advanced.record("citizen_plans", farmer.id(),
                        MFCitizenSimulation.CitizenPlan.class)
                        .map(plan -> plan.activity() == MFCitizenSimulation.Activity.WORK).orElse(false),
                "Daily scheduler did not create farmer work plan");

        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct farmer resident entity");
        if (resident == null) return;
        resident.bindCitizen(farmer.id());
        resident.setPos(crop.getX() + 0.5D, crop.getY(), crop.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add farmer entity to GameTest world");

        // Run through the actual server entity lifecycle. The resident stands in
        // the crop's work cell (the crop has no collision), not one block above it.
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(resident.visualRole() == 1,
                    "Farmer profession was not synchronized to the resident renderer");
            helper.assertTrue(level.getBlockState(crop).is(Blocks.CARROTS)
                            && level.getBlockState(crop).getValue(CropBlock.AGE) == 0,
                    "Mature crop was not replanted to age zero after harvest; actual block: "
                            + level.getBlockState(crop));
            helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                            .getOrDefault("minecraft:carrot", 0L) == 2L,
                    "Harvest output was not credited to settlement inventory");
            helper.assertTrue(world.citizen(farmer.id()).map(value -> value.professionXp() == 12L).orElse(false),
                    "A successful physical harvest must award farmer profession experience");
            helper.runAfterDelay(30, () -> {
                helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                                .getOrDefault("minecraft:carrot", 0L) == 2L,
                        "Repeated resident ticks duplicated the same crop harvest");
                helper.assertTrue(world.citizen(farmer.id()).map(value -> value.professionXp() == 12L).orElse(false),
                        "Repeated resident ticks duplicated farmer profession experience");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "residentPlanting", timeoutTicks = 80)
    public static void residentFarmerPlantsCropUsingSettlementSeeds(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        MFFactionSavedData factions = MFFactionSavedData.get(server);
        MFWorldSavedData world = MFWorldSavedData.get(server);
        MFAdvancedSavedData advanced = MFAdvancedSavedData.get(server);
        UUID founder = UUID.randomUUID();
        var faction = factions.createFaction("Planter Test", founder, MFGameCatalog.RaceFamily.HUMANS)
                .orElseThrow(() -> new AssertionError("Could not create planter test faction"));
        var settlement = world.createSettlement(faction.id(), "Seed Fields")
                .orElseThrow(() -> new AssertionError("Could not create planter test settlement"));
        helper.assertTrue(world.addSettlementFood(settlement.id(), 30L), "Could not provide farmer food");
        helper.assertTrue(world.replaceSettlement(world.settlement(settlement.id()).orElseThrow()
                .withSecurityAndInfrastructure(80, 50)), "Could not secure planter test settlement");
        helper.assertTrue(world.addSettlementStock(settlement.id(), "minecraft:wheat_seeds", 1L),
                "Could not stock one wheat seed for the farmer");
        MFCitizenState farmer = MFCitizenState.create(faction.id(), settlement.id(), "Seed Planter",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.FARMER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(farmer, faction.primaryRace()), "Could not register planter");
        BlockPos farmland = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos crop = farmland.above();
        BlockPos standing = crop.above();
        helper.assertTrue(level.setBlock(farmland,
                        Blocks.FARMLAND.defaultBlockState().setValue(
                                net.minecraft.world.level.block.FarmBlock.MOISTURE, 7), 3),
                "Could not place hydrated planter farmland");
        helper.assertTrue(level.getBlockState(crop).isAir(), "Planter crop space must start empty");
        String dimension = level.dimension().location().toString();
        var schedule = new MFCitizenSimulation.CitizenSchedule(farmer.id(), List.of(
                new MFCitizenSimulation.ScheduleEntry(0, MFCitizenSimulation.Activity.WORK,
                        new MFCitizenSimulation.Waypoint(dimension,
                                crop.getX(), crop.getY(), crop.getZ()))));
        helper.assertTrue(advanced.saveCitizenSchedule(world, schedule),
                "Could not save planter work schedule");
        advanced.advanceToDay(world, factions, 0L);
        // Other GameTests share the server SavedData and may already have advanced
        // the global day. Re-run the idempotent population planner for this test's
        // own farmer instead of relying on a global day transition occurring here.
        advanced.planNpcPopulation(world, world.simulatedDays());
        advanced.updateScheduledNpcPlans(world, 0);
        helper.assertTrue(advanced.record("npc_directives", farmer.id(),
                        MFAdvancedSystems.NpcDirective.class)
                        .map(directive -> directive.intent() == MFAdvancedSystems.NpcIntent.WORK
                                || directive.intent() == MFAdvancedSystems.NpcIntent.CONTINUE_WORK).orElse(false),
                "Daily simulation did not authorize the planter to work");
        helper.assertTrue(advanced.record("citizen_plans", farmer.id(),
                        MFCitizenSimulation.CitizenPlan.class)
                        .map(plan -> plan.activity() == MFCitizenSimulation.Activity.WORK
                                && plan.destination().dimension().equals(dimension)
                                && plan.destination().x() == crop.getX()
                                && plan.destination().y() == crop.getY()
                                && plan.destination().z() == crop.getZ()).orElse(false),
                "Daily scheduler did not preserve the farmer's physical planting waypoint");
        helper.assertTrue(level.getBlockState(farmland).is(Blocks.FARMLAND)
                        && level.getBlockState(crop).isAir()
                        && Blocks.WHEAT.defaultBlockState().canSurvive(level, crop),
                "Planting site must be loaded, empty and valid for wheat");
        MFResidentEntity resident = MFEntities.RESIDENT.get().create(level);
        helper.assertTrue(resident != null, "Could not construct planter resident entity");
        if (resident == null) return;
        resident.bindCitizen(farmer.id());
        resident.setPos(crop.getX() + 0.5D, crop.getY(), crop.getZ() + 0.5D);
        helper.assertTrue(level.addFreshEntity(resident), "Could not add planter resident to GameTest world");
        // Let the GameTest server tick the entity normally. Calling Entity.tick()
        // directly bypasses parts of the real level lifecycle and can make this
        // integration test pass/fail differently from actual gameplay.
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(level.getBlockState(crop).is(Blocks.WHEAT),
                    "Farmer did not plant wheat on the empty farmland; resident ticks=" + resident.tickCount
                            + ", resident position=" + resident.blockPosition()
                            + ", remaining seeds=" + world.settlement(settlement.id()).orElseThrow()
                                    .inventory().getOrDefault("minecraft:wheat_seeds", 0L));
            helper.assertTrue(level.getBlockState(crop).getValue(CropBlock.AGE) == 0,
                    "Newly planted wheat must start at age zero");
            helper.assertTrue(world.settlement(settlement.id()).orElseThrow().inventory()
                            .getOrDefault("minecraft:wheat_seeds", 0L) == 0L,
                    "Planting did not consume exactly one settlement seed");
            helper.runAfterDelay(30, () -> {
                helper.assertTrue(level.getBlockState(crop).is(Blocks.WHEAT)
                                && world.settlement(settlement.id()).orElseThrow().inventory()
                                .getOrDefault("minecraft:wheat_seeds", 0L) == 0L,
                        "Repeated resident ticks duplicated or removed the planted crop");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void everyProfessionRecipeHasACompatiblePhysicalWorkstation(GameTestHelper helper) {
        var recipes = MFRecipeCatalog.all();
        helper.assertTrue(recipes.size() == 19, "Expected 19 production recipes, found " + recipes.size());
        for (var recipe : recipes) {
            var stations = MFWorkstationRules.acceptedStations(recipe.id());
            helper.assertTrue(!stations.isEmpty(), "Recipe has no physical workstation: " + recipe.id());
            for (String station : stations) {
                helper.assertTrue(MFWorkstationRules.supports(recipe.id(), station),
                        "Workstation reverse lookup rejected " + station + " for " + recipe.id());
            }
            helper.assertTrue(!recipe.inputs().isEmpty() && !recipe.outputs().isEmpty(),
                    "Recipe must consume and produce real inventory items: " + recipe.id());
            for (String itemId : recipe.inputs().keySet()) {
                var itemKey = net.minecraft.resources.ResourceLocation.parse(itemId);
                helper.assertTrue(net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(itemKey).isPresent(),
                        "Recipe input is not a registered Minecraft item: " + recipe.id() + " -> " + itemId);
            }
            for (String itemId : recipe.outputs().keySet()) {
                var itemKey = net.minecraft.resources.ResourceLocation.parse(itemId);
                helper.assertTrue(net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(itemKey).isPresent(),
                        "Recipe output is not a registered Minecraft item: " + recipe.id() + " -> " + itemId);
            }
        }
        helper.assertTrue(MFRecipeCatalog.recipe("craft_bow").map(r -> r.profession() == MFGameCatalog.Profession.RANGED_ARTISAN).orElse(false),
                "Bow production must belong to the ranged artisan");
        helper.assertTrue(MFRecipeCatalog.recipe("craft_minecart").map(r -> r.profession() == MFGameCatalog.Profession.CARTWRIGHT).orElse(false),
                "Minecart production must belong to the cartwright");
        helper.assertTrue(MFRecipeCatalog.recipe("craft_oak_boat").map(r -> r.profession() == MFGameCatalog.Profession.SHIPWRIGHT).orElse(false),
                "Boat production must belong to the shipwright");
        helper.assertTrue(MFRecipeCatalog.recipe("craft_clock").map(r -> r.profession() == MFGameCatalog.Profession.JEWELER).orElse(false),
                "Clock production must belong to the jeweler");
        helper.succeed();
    }
    /** Resource credits enforce profession and item allowlists without partial inventory or XP updates. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void residentResourceCreditsRejectInvalidTransactionsAtomically(GameTestHelper helper) {
        UUID factionId = UUID.randomUUID();
        MFWorldSavedData world = new MFWorldSavedData();
        var settlement = world.createSettlement(factionId, "Resource Transaction Test")
                .orElseThrow(() -> new AssertionError("Could not create resource transaction settlement"));
        MFCitizenState miner = MFCitizenState.create(factionId, settlement.id(), "Transaction Miner",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.MINER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        MFCitizenState carpenter = MFCitizenState.create(factionId, settlement.id(), "Transaction Carpenter",
                MFGameCatalog.RaceFamily.HUMANS, MFGameCatalog.Profession.CARPENTER, 0L, 20,
                MFRaceBiology.adultAgeDays(MFGameCatalog.RaceFamily.HUMANS));
        helper.assertTrue(world.addCitizen(miner, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register transaction miner");
        helper.assertTrue(world.addCitizen(carpenter, MFGameCatalog.RaceFamily.HUMANS),
                "Could not register transaction carpenter");

        helper.assertTrue(world.creditResidentResource(settlement.id(), miner.id(),
                        "minecraft:raw_iron", 1L, 8L),
                "Eligible miner could not credit one raw iron and profession XP");
        helper.assertTrue(!world.creditResidentResource(settlement.id(), miner.id(),
                        "minecraft:oak_log", 1L, 8L),
                "Miner was allowed to credit a lumberjack-only resource");
        helper.assertTrue(!world.creditResidentResource(settlement.id(), carpenter.id(),
                        "minecraft:raw_iron", 1L, 8L),
                "A non-miner was allowed to credit mined ore");
        helper.assertTrue(!world.creditResidentResource(settlement.id(), miner.id(),
                        "minecraft:diamond_sword", 1L, 8L),
                "Unapproved resource item was accepted");

        var stock = world.settlement(settlement.id()).orElseThrow().inventory();
        helper.assertTrue(stock.getOrDefault("minecraft:raw_iron", 0L) == 1L
                        && stock.getOrDefault("minecraft:oak_log", 0L) == 0L
                        && stock.getOrDefault("minecraft:diamond_sword", 0L) == 0L,
                "Rejected resource credits changed settlement inventory");
        helper.assertTrue(world.citizen(miner.id()).map(c -> c.professionXp() == 8L).orElse(false),
                "Rejected resource credits changed the miner's profession XP");
        helper.assertTrue(world.citizen(carpenter.id()).map(c -> c.professionXp() == 0L).orElse(false),
                "Rejected resource credits awarded XP to an incompatible profession");
        helper.succeed();
    }

    private static boolean rejectsPayload(Runnable constructor) {
        try {
            constructor.run();
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        }
    }

    private static boolean rejectsSchema(Runnable loader) {
        try {
            loader.run();
            return false;
        } catch (IllegalStateException expected) {
            return true;
        }
    }

    private static <T extends Entity> void verifyEntity(GameTestHelper helper, EntityType<T> type, String id) {
        T entity = type.create(helper.getLevel());
        helper.assertTrue(entity != null, "Could not construct entity type: " + id);
        if (entity != null) entity.discard();
    }
}
