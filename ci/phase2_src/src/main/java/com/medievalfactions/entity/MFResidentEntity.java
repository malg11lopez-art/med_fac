package com.medievalfactions.entity;

import com.medievalfactions.data.MFAdvancedSavedData;
import com.medievalfactions.domain.MFCitizenSimulation;
import com.medievalfactions.domain.MFCitizenState;
import com.medievalfactions.domain.MFGameCatalog.Profession;
import com.medievalfactions.data.MFWorldSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.RawAnimation;

import java.util.UUID;

/** Visible resident linked to a persistent citizen record; server plans drive vanilla path navigation. */
public final class MFResidentEntity extends MFAnimatedMob {
    private static final EntityDataAccessor<Integer> VISUAL_ROLE =
            SynchedEntityData.defineId(MFResidentEntity.class, EntityDataSerializers.INT);
    private UUID citizenId;
    private BlockPos lastNavigationTarget;
    private String activeActionTrigger;
    private long lastSocialInteractionTick = -1L;
    private long lastMealTick = -1L;
    private long lastResourceWorkTick = -1L;
    private long lastProfessionWorkTick = -1L;
    private long lastHaulDay = -1L;
    private boolean haulingCargo;
    private BlockPos haulDepotPosition;
    private BlockPos autonomousWorkTarget;
    private com.medievalfactions.domain.MFAdvancedSystems.NpcIntent autonomousWorkTargetIntent;
    private long lastAutonomousWorkSearchTick = -1L;
    private long autonomousWorkSearchNotBeforeTick = -1L;

    public MFResidentEntity(EntityType<? extends MFResidentEntity> type, Level level) { super(type, level); }

    public void bindCitizen(UUID id) {
        if (id == null) throw new IllegalArgumentException("Citizen identity required");
        this.citizenId = id;
        if (level() instanceof ServerLevel serverLevel) {
            MFWorldSavedData.get(serverLevel.getServer()).citizen(id)
                    .ifPresent(citizen -> setVisualRole(visualRoleFor(citizen.profession())));
        }
        setPersistenceRequired();
    }
    public UUID citizenId() { return citizenId; }

    /** Synchronized presentation key; authoritative profession remains in SavedData. */
    public int visualRole() { return getEntityData().get(VISUAL_ROLE); }

    private void setVisualRole(int role) {
        int safeRole = role >= 0 && role <= 6 ? role : 0;
        if (getEntityData().get(VISUAL_ROLE) != safeRole) getEntityData().set(VISUAL_ROLE, safeRole);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VISUAL_ROLE, 0);
    }

    private static int visualRoleFor(Profession profession) {
        if (profession == null) return 0;
        return switch (profession) {
            case FARMER, RANCHER, SHEPHERD, HORSE_BREEDER, APICULTURIST -> 1;
            case BLACKSMITH, ARMORER, SMELTER, MASON, ENGINEER -> 2;
            case LIBRARIAN, SCRIBE, TEACHER, RESEARCHER, CARTOGRAPHER, ARCANE_RESEARCHER,
                    ELEMENTAL_MASTER, MAGICAL_ARTISAN -> 3;
            case DOCTOR, SURGEON, VETERINARIAN, PRIEST -> 4;
            case TRADER, APPRAISER, WHOLESALER, BANKER, TREASURER, MINT_MASTER,
                    ACCOUNTANT, TAX_COLLECTOR, LENDER, AUCTIONEER, TRANSPORTER,
                    CARAVANER, MESSENGER -> 5;
            case GUARD, CAPTAIN -> 6;
            default -> 0;
        };
    }

    @Override protected String idleAnimation() { return "animation.guard.idle"; }
    @Override protected String walkAnimation() { return "animation.guard.walk"; }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
    }

    @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        addLocomotionController(controllers);
        var actions = actionController()
            .triggerableAnim("resident_sleep", RawAnimation.begin().thenLoop("animation.guard.resident_sleep"))
            .triggerableAnim("resident_eat", RawAnimation.begin().thenLoop("animation.guard.resident_eat"))
            .triggerableAnim("resident_socialize", RawAnimation.begin().thenLoop("animation.guard.resident_socialize"))
            .triggerableAnim("resident_train", RawAnimation.begin().thenLoop("animation.guard.resident_train"))
            .triggerableAnim("plant", RawAnimation.begin().thenPlay("animation.guard.plant"));
        MFGuardEntity.ACTION_CLIPS.forEach((trigger, clip) -> actions.triggerableAnim(trigger, RawAnimation.begin().thenPlay(clip)));
        controllers.add(actions);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide || citizenId == null || tickCount % 10 != 0 || !(level() instanceof ServerLevel serverLevel)) return;
        var data = MFAdvancedSavedData.get(serverLevel.getServer());
        MFWorldSavedData worldData = MFWorldSavedData.get(serverLevel.getServer());
        MFCitizenState citizen = worldData.citizen(citizenId).orElse(null);
        if (citizen == null || citizen.status() != com.medievalfactions.domain.MFGameCatalog.CitizenStatus.ACTIVE) {
            getNavigation().stop(); lastNavigationTarget = null; setActionTrigger(null); return;
        }
        var plan = data.record("citizen_plans", citizenId, MFCitizenSimulation.CitizenPlan.class).orElse(null);
        // A schedule is optional: daily AI directives must still drive visible residents.
        // Use the resident's current loaded position as a local work/need anchor instead
        // of leaving spawned citizens idle until an operator authors a timetable.
        if (plan == null) {
            var directive = data.record("npc_directives", citizenId,
                    com.medievalfactions.domain.MFAdvancedSystems.NpcDirective.class).orElse(null);
            BlockPos workAnchor = resolveAutonomousWorksite(serverLevel, worldData, citizen, directive);
            plan = autonomousPlan(citizen, directive, serverLevel, workAnchor);
        }
        if (plan == null) {
            getNavigation().stop(); lastNavigationTarget = null; setActionTrigger(null); return;
        }
        if (plan.activity() == MFCitizenSimulation.Activity.SOCIALIZE) {
            var neighbours = serverLevel.getEntitiesOfClass(MFResidentEntity.class, getBoundingBox().inflate(8.0D),
                    other -> other != this && other.citizenId != null
                            && worldData.citizen(other.citizenId)
                            .map(otherCitizen -> otherCitizen.status()
                                    == com.medievalfactions.domain.MFGameCatalog.CitizenStatus.ACTIVE
                                    && otherCitizen.settlementId().equals(citizen.settlementId()))
                            .orElse(false));
            MFResidentEntity neighbour = neighbours.stream()
                    .min(java.util.Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
            if (neighbour != null) {
                getLookControl().setLookAt(neighbour, 10.0F, 40.0F);
                long now = serverLevel.getGameTime();
                boolean cooldownElapsed = lastSocialInteractionTick < 0L
                        || now < lastSocialInteractionTick || now - lastSocialInteractionTick >= 600L;
                // Only the lower UUID initiates the pair interaction, avoiding duplicate rewards
                // when both residents process their SOCIALIZE schedule in the same server tick.
                if (citizenId.compareTo(neighbour.citizenId) < 0 && cooldownElapsed
                        && worldData.socializeCitizens(citizenId, neighbour.citizenId, 1)) {
                    lastSocialInteractionTick = now;
                    serverLevel.playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.VILLAGER_YES,
                            net.minecraft.sounds.SoundSource.NEUTRAL, 0.42F,
                            0.96F + getRandom().nextFloat() * 0.08F);
                    serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                            getX(), getY() + 1.0D, getZ(), 2, 0.22D, 0.18D, 0.22D, 0.01D);
                }
            }
        }
        MFCitizenSimulation.Waypoint destination = plan.destination();
        if (!serverLevel.dimension().location().toString().equals(destination.dimension())) {
            getNavigation().stop(); lastNavigationTarget = null; return;
        }
        BlockPos target = new BlockPos(destination.x(), destination.y(), destination.z());
        if (distanceToSqr(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D) <= 2.25D) {
            getNavigation().stop();
            lastNavigationTarget = target;
            // Work orders begin only at a compatible, physically present station.
            // Waypoints may identify the workstation block itself or the standing
            // position one block above it.
            boolean workActionCompleted = false;
            String workActionTrigger = null;
            if (plan.activity() == MFCitizenSimulation.Activity.HAUL) {
                workActionTrigger = performSupplyHaul(serverLevel, worldData, citizen, target);
                workActionCompleted = workActionTrigger != null;
                if (workActionCompleted) autonomousWorkTarget = null;
            }
            if (plan.activity() == MFCitizenSimulation.Activity.WORK) {
                if (citizen.profession() == Profession.FARMER) {
                    boolean harvested = harvestMatureCrop(serverLevel, worldData, citizen, target)
                            || harvestMatureCrop(serverLevel, worldData, citizen, target.below());
                    if (harvested) {
                        workActionCompleted = true;
                    } else {
                        workActionCompleted = plantCropOnFarmland(serverLevel, worldData, citizen, target)
                                || plantCropOnFarmland(serverLevel, worldData, citizen, target.below());
                        if (workActionCompleted) workActionTrigger = "plant";
                    }
                } else {
                    String stationAtTarget = BuiltInRegistries.BLOCK.getKey(
                            serverLevel.getBlockState(target).getBlock()).toString();
                    var started = data.startResidentWorkOrder(
                            worldData, citizenId, stationAtTarget, worldData.simulatedDays());
                    if (started.isEmpty()) {
                        String stationBelow = BuiltInRegistries.BLOCK.getKey(
                                serverLevel.getBlockState(target.below()).getBlock()).toString();
                        started = data.startResidentWorkOrder(
                                worldData, citizenId, stationBelow, worldData.simulatedDays());
                    }
                    workActionCompleted = started.isPresent();
                    if (!workActionCompleted) {
                        if (citizen.profession() == Profession.FISHER) {
                            workActionTrigger = performFishingWork(serverLevel, worldData, citizen, target);
                        } else if (citizen.profession() == Profession.SHEPHERD) {
                            workActionTrigger = performShepherdWork(serverLevel, worldData, citizen, target);
                        } else if (citizen.profession() == Profession.RANCHER) {
                            workActionTrigger = performRancherWork(serverLevel, worldData, citizen, target);
                        } else if (citizen.profession() == Profession.APICULTURIST) {
                            workActionTrigger = performApiaryWork(serverLevel, worldData, citizen, target);
                        } else {
                            workActionTrigger = performPhysicalResourceWork(serverLevel, worldData, citizen, target);
                        }
                        workActionCompleted = workActionTrigger != null;
                    }
                }
            }
            boolean eatActionCompleted = false;
            if (plan.activity() == MFCitizenSimulation.Activity.EAT) {
                long now = serverLevel.getGameTime();
                boolean mealCooldownElapsed = lastMealTick < 0L || now < lastMealTick || now - lastMealTick >= 600L;
                if (mealCooldownElapsed && worldData.feedResident(citizen.settlementId(), citizenId)) {
                    lastMealTick = now;
                    eatActionCompleted = true;
                    serverLevel.playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.GENERIC_EAT,
                            net.minecraft.sounds.SoundSource.NEUTRAL, 0.48F,
                            0.94F + getRandom().nextFloat() * 0.12F);
                    serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                            getX(), getY() + 1.0D, getZ(), 2, 0.18D, 0.16D, 0.18D, 0.01D);
                } else {
                    eatActionCompleted = lastMealTick >= 0L && now >= lastMealTick && now - lastMealTick < 40L;
                }
            }
            // Work/eating animations run only after a real crop harvest, accepted station job or consumed meal.
            boolean actionSucceeded = (plan.activity() != MFCitizenSimulation.Activity.WORK || workActionCompleted)
                    && (plan.activity() != MFCitizenSimulation.Activity.EAT || eatActionCompleted)
                    && (plan.activity() != MFCitizenSimulation.Activity.HAUL || workActionCompleted);
            String action = workActionTrigger != null ? workActionTrigger
                    : actionFor(plan.activity(), citizen.profession());
            setActionTrigger(actionSucceeded ? action : null);
            data.reportResidentWaypointArrival(serverLevel, citizenId);
            return;
        }
        // Locomotion owns the animation while the resident is walking to the destination.
        setActionTrigger(null);
        if (!target.equals(lastNavigationTarget) || getNavigation().isDone()) {
            double speed = plan.directive() == MFCitizenSimulation.Directive.FLEE ? 1.25D
                    : plan.directive() == MFCitizenSimulation.Directive.SEEK_MEDIC ? 1.05D : 0.9D;
            getNavigation().moveTo(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, speed);
            lastNavigationTarget = target;
        }
    }

    /**
     * Finds a real, loaded worksite near an unscheduled resident. Searches are bounded and
     * cached so a large population does not scan the world every entity tick.
     */
    private BlockPos resolveAutonomousWorksite(ServerLevel level, MFWorldSavedData worldData,
                                                MFCitizenState citizen,
                                                com.medievalfactions.domain.MFAdvancedSystems.NpcDirective directive) {
        BlockPos origin = blockPosition();
        if (directive == null || (directive.intent()
                != com.medievalfactions.domain.MFAdvancedSystems.NpcIntent.WORK
                && directive.intent() != com.medievalfactions.domain.MFAdvancedSystems.NpcIntent.CONTINUE_WORK
                && directive.intent() != com.medievalfactions.domain.MFAdvancedSystems.NpcIntent.HAUL)) {
            autonomousWorkTarget = null;
            autonomousWorkTargetIntent = null;
            return origin;
        }
        if (directive.intent() == com.medievalfactions.domain.MFAdvancedSystems.NpcIntent.HAUL) {
            if (lastHaulDay == worldData.simulatedDays()) return origin;
            if (haulDepotPosition == null && !haulingCargo) haulDepotPosition = origin;
            if (haulingCargo && haulDepotPosition != null) return haulDepotPosition;
        }
        long now = level.getGameTime();
        // Spread the first bounded scan across a deterministic 0..90 tick window.
        // Without this phase offset, every newly spawned resident scans on the same tick.
        if (autonomousWorkSearchNotBeforeTick < 0L) {
            autonomousWorkSearchNotBeforeTick = now + Math.floorMod(citizen.id().hashCode(), 10) * 10L;
        }
        if (now < autonomousWorkSearchNotBeforeTick) return origin;
        boolean refresh = autonomousWorkTarget == null || autonomousWorkTargetIntent != directive.intent()
                || !level.hasChunkAt(autonomousWorkTarget)
                || lastAutonomousWorkSearchTick < 0L || now < lastAutonomousWorkSearchTick
                || now - lastAutonomousWorkSearchTick >= 100L;
        if (refresh) {
            autonomousWorkTarget = directive.intent() == com.medievalfactions.domain.MFAdvancedSystems.NpcIntent.HAUL
                    ? findFoodCache(level, origin) : findAutonomousWorksite(level, worldData, citizen, origin);
            lastAutonomousWorkSearchTick = now;
            autonomousWorkTargetIntent = directive.intent();
        }
        return autonomousWorkTarget == null ? origin : autonomousWorkTarget;
    }

    /** Finds the nearest loaded container with edible supplies; never loads chunks or scans beyond 8 blocks. */
    private static BlockPos findFoodCache(ServerLevel level, BlockPos origin) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos chest = origin.offset(dx, dy, dz);
                    if (!level.hasChunkAt(chest)
                            || !(level.getBlockEntity(chest) instanceof Container container)
                            || !hasEdibleSupplies(container)) continue;
                    // Stand beside the container on a real support block; pathfinders cannot
                    // reliably target the top voxel of every chest/barrel collision shape.
                    for (BlockPos side : new BlockPos[]{chest.north(), chest.south(), chest.east(), chest.west()}) {
                        BlockPos standing = side;
                        BlockPos head = standing.above();
                        BlockPos support = standing.below();
                        if (!level.hasChunkAt(standing) || !level.hasChunkAt(head) || !level.hasChunkAt(support)
                                || !level.getBlockState(standing).isAir() || !level.getBlockState(head).isAir()
                                || level.getBlockState(support).getCollisionShape(level, support).isEmpty()) continue;
                        double distance = origin.distSqr(standing);
                        if (distance < bestDistance) {
                            best = standing;
                            bestDistance = distance;
                        }
                    }
                }
            }
        }
        return best == null ? origin : best;
    }

    private static boolean hasEdibleSupplies(Container container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && isHaulFood(stack)) return true;
        }
        return false;
    }

    private static boolean isHaulFood(ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return switch (id) {
            case "minecraft:bread", "minecraft:apple", "minecraft:carrot", "minecraft:potato",
                    "minecraft:baked_potato", "minecraft:beetroot", "minecraft:beetroot_soup",
                    "minecraft:cooked_beef", "minecraft:cooked_porkchop", "minecraft:cooked_chicken",
                    "minecraft:cooked_mutton", "minecraft:cooked_rabbit", "minecraft:cooked_cod",
                    "minecraft:cooked_salmon", "minecraft:golden_apple", "minecraft:enchanted_golden_apple",
                    "minecraft:sweet_berries", "minecraft:glow_berries", "minecraft:dried_kelp",
                    "minecraft:pumpkin_pie", "minecraft:cookie", "minecraft:melon_slice",
                    "minecraft:mushroom_stew", "minecraft:rabbit_stew", "minecraft:suspicious_stew" -> true;
            default -> false;
        };
    }

    private static BlockPos findAutonomousWorksite(ServerLevel level, MFWorldSavedData worldData,
                                                     MFCitizenState citizen, BlockPos origin) {
        if (level == null || worldData == null || citizen == null || origin == null) return origin;
        var settlement = worldData.settlement(citizen.settlementId()).orElse(null);
        if (settlement == null) return origin;
        boolean farmer = citizen.profession() == Profession.FARMER;
        java.util.Set<String> acceptedStations = new java.util.HashSet<>();
        if (!farmer) {
            for (var recipe : com.medievalfactions.domain.MFRecipeCatalog.all()) {
                if (recipe.profession() != citizen.profession()
                        || !recipe.inputs().entrySet().stream().allMatch(input ->
                                settlement.inventory().getOrDefault(input.getKey(), 0L) >= input.getValue())) continue;
                acceptedStations.addAll(com.medievalfactions.domain.MFWorkstationRules.acceptedStations(recipe.id()));
            }
        }
        boolean hasSeeds = farmer && (settlement.inventory().getOrDefault("minecraft:wheat_seeds", 0L) > 0L
                || settlement.inventory().getOrDefault("minecraft:carrot", 0L) > 0L
                || settlement.inventory().getOrDefault("minecraft:potato", 0L) > 0L
                || settlement.inventory().getOrDefault("minecraft:beetroot_seeds", 0L) > 0L);
        if (!farmer && acceptedStations.isEmpty()) return origin;

        BlockPos best = null;
        int bestPriority = Integer.MAX_VALUE;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos candidate = origin.offset(dx, dy, dz);
                    if (!level.hasChunkAt(candidate)) continue;
                    var state = level.getBlockState(candidate);
                    int priority = Integer.MAX_VALUE;
                    BlockPos destination = candidate;
                    if (farmer) {
                        if (state.getBlock() instanceof CropBlock && state.hasProperty(CropBlock.AGE)) {
                            int age = state.getValue(CropBlock.AGE);
                            boolean mature = state.is(Blocks.BEETROOTS) ? age >= 3
                                    : (state.is(Blocks.WHEAT) || state.is(Blocks.CARROTS)
                                            || state.is(Blocks.POTATOES)) && age >= 7;
                            if (mature) priority = 0;
                        } else if (hasSeeds && state.isAir()
                                && level.getBlockState(candidate.below()).is(Blocks.FARMLAND)) {
                            priority = 1;
                        }
                    } else {
                        String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                        if (acceptedStations.contains(blockId)) {
                            BlockPos standing = candidate.above();
                            if (level.hasChunkAt(standing) && level.getBlockState(standing).isAir()) {
                                destination = standing;
                                priority = 0;
                            }
                        }
                    }
                    if (priority == Integer.MAX_VALUE) continue;
                    double distance = origin.distSqr(destination);
                    if (priority < bestPriority || (priority == bestPriority && distance < bestDistance)) {
                        best = destination;
                        bestPriority = priority;
                        bestDistance = distance;
                    }
                }
            }
        }
        return best == null ? origin : best;
    }

    /**
     * Resolves a safe local action from the persistent daily AI directive when no authored
     * timetable exists. Destinations stay in the resident's current dimension/chunk.
     */
    private static MFCitizenSimulation.CitizenPlan autonomousPlan(
            MFCitizenState citizen,
            com.medievalfactions.domain.MFAdvancedSystems.NpcDirective directive,
            ServerLevel level, BlockPos currentPosition) {
        if (citizen == null || directive == null || level == null || currentPosition == null
                || !citizen.id().equals(directive.citizenId()) || !level.hasChunkAt(currentPosition)) return null;
        MFCitizenSimulation.Activity activity;
        MFCitizenSimulation.Directive intent;
        switch (directive.intent()) {
            case WORK, CONTINUE_WORK -> {
                activity = MFCitizenSimulation.Activity.WORK;
                intent = MFCitizenSimulation.Directive.WORK;
            }
            case SEEK_FOOD -> {
                activity = MFCitizenSimulation.Activity.EAT;
                intent = MFCitizenSimulation.Directive.SEEK_FOOD;
            }
            case HAUL -> {
                activity = MFCitizenSimulation.Activity.HAUL;
                intent = MFCitizenSimulation.Directive.HAUL;
            }
            case DEFEND -> {
                activity = MFCitizenSimulation.Activity.GUARD;
                intent = MFCitizenSimulation.Directive.GUARD;
            }
            case REST, SEEK_MEDIC -> {
                // Do not pretend to heal without a physical clinic/doctor interaction.
                activity = MFCitizenSimulation.Activity.REST;
                intent = MFCitizenSimulation.Directive.REST;
            }
            default -> {
                // Shelter, flee and hauling require a real destination/route; never invent one.
                return null;
            }
        }
        // PathfinderMob may settle with its feet in the support block's voxel (notably
        // farmland's 15/16 height). Prefer the clear interaction cell above a solid support.
        BlockPos actionPosition = currentPosition;
        if (!level.getBlockState(currentPosition).isAir()) {
            BlockPos above = currentPosition.above();
            if (level.hasChunkAt(above)) {
                var aboveState = level.getBlockState(above);
                if (aboveState.isAir() || aboveState.getBlock() instanceof CropBlock) actionPosition = above;
            }
        }
        var waypoint = new MFCitizenSimulation.Waypoint(
                level.dimension().location().toString(),
                actionPosition.getX(), actionPosition.getY(), actionPosition.getZ());
        return new MFCitizenSimulation.CitizenPlan(citizen.id(), intent, activity, waypoint,
                directive.priority(), directive.reason());
    }

    /** Picks up one real food stack from a nearby container, carries it visibly, and returns it to the resident's depot. */
    private String performSupplyHaul(ServerLevel level, MFWorldSavedData worldData,
                                     MFCitizenState citizen, BlockPos standingPosition) {
        if (level == null || worldData == null || citizen == null || standingPosition == null
                || lastHaulDay == worldData.simulatedDays()) return null;
        long now = level.getGameTime();
        if (lastProfessionWorkTick >= 0L && now >= lastProfessionWorkTick
                && now - lastProfessionWorkTick < 40L) return null;

        if (haulingCargo) {
            ItemStack cargo = getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
            if (cargo.isEmpty() || !isHaulFood(cargo)) {
                haulingCargo = false;
                haulDepotPosition = null;
                return null;
            }
            if (haulDepotPosition == null
                    || distanceToSqr(haulDepotPosition.getX() + 0.5D, haulDepotPosition.getY(),
                            haulDepotPosition.getZ() + 0.5D) > 2.25D) return null;
            if (!worldData.addSettlementFood(citizen.settlementId(), 1L)) return null;
            cargo.shrink(1);
            setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            haulingCargo = false;
            lastHaulDay = worldData.simulatedDays();
            lastProfessionWorkTick = now;
            haulDepotPosition = null;
            level.playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.BUNDLE_DROP_CONTENTS,
                    net.minecraft.sounds.SoundSource.NEUTRAL, 0.42F,
                    0.94F + level.random.nextFloat() * 0.12F);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                    getX(), getY() + 1.0D, getZ(), 3, 0.2D, 0.16D, 0.2D, 0.01D);
            return "resident_eat";
        }

        if (haulDepotPosition == null) haulDepotPosition = blockPosition();
        if (!getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND).isEmpty()) return null;
        for (BlockPos candidate : new BlockPos[]{standingPosition.below(),
                standingPosition.below().north(), standingPosition.below().south(),
                standingPosition.below().east(), standingPosition.below().west()}) {
            if (!level.hasChunkAt(candidate)
                    || !(level.getBlockEntity(candidate) instanceof Container container)) continue;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack original = container.getItem(slot).copy();
                if (original.isEmpty() || !isHaulFood(original)) continue;
                ItemStack removed = container.removeItem(slot, 1);
                if (removed.isEmpty()) continue;
                if (haulDepotPosition == null) haulDepotPosition = blockPosition();
                setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, removed);
                haulingCargo = true;
                autonomousWorkTarget = haulDepotPosition;
                autonomousWorkTargetIntent = com.medievalfactions.domain.MFAdvancedSystems.NpcIntent.HAUL;
                container.setChanged();
                lastProfessionWorkTick = now;
                level.playSound(null, candidate, net.minecraft.sounds.SoundEvents.ITEM_PICKUP,
                        net.minecraft.sounds.SoundSource.NEUTRAL, 0.45F,
                        0.92F + level.random.nextFloat() * 0.16F);
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                        getX(), getY() + 1.0D, getZ(), 3, 0.2D, 0.16D, 0.2D, 0.01D);
                return "resident_eat";
            }
        }
        autonomousWorkTarget = null;
        return null;
    }

    /**
     * Performs one visible forestry/mining action at the resident's assigned worksite.
     * Only loaded blocks in a tiny work radius are considered; no chunk loads or bulk edits occur.
     */
    private String performPhysicalResourceWork(ServerLevel level, MFWorldSavedData worldData,
                                                MFCitizenState citizen, BlockPos worksite) {
        if (level == null || worldData == null || citizen == null || worksite == null
                || (citizen.profession() != Profession.LUMBERJACK
                    && citizen.profession() != Profession.MINER
                    && citizen.profession() != Profession.PROSPECTOR)) return null;
        long now = level.getGameTime();
        if (lastResourceWorkTick >= 0L && now >= lastResourceWorkTick
                && now - lastResourceWorkTick < 40L) return null;
        for (int dy = 1; dy >= -1; dy--) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos candidate = worksite.offset(dx, dy, dz);
                    if (!level.hasChunkAt(candidate)) continue;
                    var state = level.getBlockState(candidate);
                    String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
                    boolean log = state.is(net.minecraft.tags.BlockTags.LOGS);
                    String itemId = null;
                    if (citizen.profession() == Profession.LUMBERJACK && log) {
                        itemId = "minecraft:" + path;
                    } else if ((citizen.profession() == Profession.MINER
                            || citizen.profession() == Profession.PROSPECTOR) && path.endsWith("_ore")) {
                        if (path.contains("coal_ore")) itemId = "minecraft:coal";
                        else if (path.contains("iron_ore")) itemId = "minecraft:raw_iron";
                        else if (path.contains("copper_ore")) itemId = "minecraft:raw_copper";
                        else if (path.contains("gold_ore")) itemId = "minecraft:raw_gold";
                        else if (path.contains("diamond_ore")) itemId = "minecraft:diamond";
                        else if (path.contains("emerald_ore")) itemId = "minecraft:emerald";
                        else if (path.contains("lapis_ore")) itemId = "minecraft:lapis_lazuli";
                        else if (path.contains("redstone_ore")) itemId = "minecraft:redstone";
                    }
                    if (itemId == null) continue;
                    if (!level.setBlock(candidate, Blocks.AIR.defaultBlockState(), 3)) continue;
                    if (!worldData.creditResidentResource(citizen.settlementId(), citizen.id(),
                            itemId, 1L, 8L)) {
                        level.setBlock(candidate, state, 3);
                        continue;
                    }
                    lastResourceWorkTick = now;
                    level.playSound(null, candidate, log
                                    ? net.minecraft.sounds.SoundEvents.WOOD_BREAK
                                    : net.minecraft.sounds.SoundEvents.STONE_BREAK,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.62F,
                            0.94F + level.random.nextFloat() * 0.12F);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                            candidate.getX() + 0.5D, candidate.getY() + 0.7D, candidate.getZ() + 0.5D,
                            2, 0.16D, 0.14D, 0.16D, 0.01D);
                    return log ? "chop_wood" : "mine";
                }
            }
        }
        return null;
    }

    /**
     * Searches nearby loaded entities and shears one adult, unshorn sheep.
     * Inventory credit is validated before changing the animal.
     */
    private String performShepherdWork(ServerLevel level, MFWorldSavedData worldData,
                                       MFCitizenState citizen, BlockPos worksite) {
        if (level == null || worldData == null || citizen == null || worksite == null
                || citizen.profession() != Profession.SHEPHERD) return null;
        long now = level.getGameTime();
        if (lastProfessionWorkTick >= 0L && now >= lastProfessionWorkTick
                && now - lastProfessionWorkTick < 200L) return null;
        var sheep = level.getEntitiesOfClass(net.minecraft.world.entity.animal.Sheep.class,
                new net.minecraft.world.phys.AABB(worksite).inflate(4.0D),
                animal -> animal.isAlive() && !animal.isBaby() && animal.readyForShearing());
        var target = sheep.stream().min(java.util.Comparator.comparingDouble(
                animal -> animal.distanceToSqr(worksite.getX() + 0.5D, worksite.getY() + 0.5D, worksite.getZ() + 0.5D)))
                .orElse(null);
        if (target == null) return null;
        String woolId = "minecraft:" + target.getColor().getName() + "_wool";
        if (!worldData.creditResidentWool(citizen.settlementId(), citizen.id(), woolId, 1L, 10L)) return null;
        // Keep the settlement inventory as the single authoritative wool destination.
        target.setSheared(true);
        level.playSound(null, target.blockPosition(), net.minecraft.sounds.SoundEvents.SHEEP_SHEAR,
                net.minecraft.sounds.SoundSource.NEUTRAL, 0.7F, 0.95F + level.random.nextFloat() * 0.1F);
        lastProfessionWorkTick = now;
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD,
                target.getX(), target.getY() + 0.8D, target.getZ(), 4, 0.22D, 0.18D, 0.22D, 0.02D);
        return "shear";
    }

    /**
     * Milks one nearby adult cow. A real empty bucket must be present in settlement stock;
     * the inventory transaction converts it into a milk bucket before the action is reported.
     */
    private String performRancherWork(ServerLevel level, MFWorldSavedData worldData,
                                      MFCitizenState citizen, BlockPos worksite) {
        if (level == null || worldData == null || citizen == null || worksite == null
                || citizen.profession() != Profession.RANCHER) return null;
        long now = level.getGameTime();
        if (lastProfessionWorkTick >= 0L && now >= lastProfessionWorkTick
                && now - lastProfessionWorkTick < 200L) return null;
        var cows = level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class,
                new net.minecraft.world.phys.AABB(worksite).inflate(4.0D),
                animal -> animal.isAlive() && !animal.isBaby());
        var target = cows.stream().min(java.util.Comparator.comparingDouble(
                animal -> animal.distanceToSqr(worksite.getX() + 0.5D, worksite.getY() + 0.5D, worksite.getZ() + 0.5D)))
                .orElse(null);
        if (target == null || !worldData.creditResidentMilk(
                citizen.settlementId(), citizen.id(), 1L, 10L)) return null;
        lastProfessionWorkTick = now;
        level.playSound(null, target.blockPosition(), net.minecraft.sounds.SoundEvents.BUCKET_FILL,
                net.minecraft.sounds.SoundSource.NEUTRAL, 0.7F, 0.95F + level.random.nextFloat() * 0.1F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                target.getX(), target.getY() + 1.0D, target.getZ(), 3, 0.2D, 0.18D, 0.2D, 0.01D);
        return "harvest";
    }

    /**
     * Collects honey from a full bee nest or hive. As in vanilla, a lit campfire directly below
     * the hive is required so harvesting does not provoke its bees. A glass bottle is consumed.
     */
    private String performApiaryWork(ServerLevel level, MFWorldSavedData worldData,
                                     MFCitizenState citizen, BlockPos worksite) {
        if (level == null || worldData == null || citizen == null || worksite == null
                || citizen.profession() != Profession.APICULTURIST) return null;
        long now = level.getGameTime();
        if (lastProfessionWorkTick >= 0L && now >= lastProfessionWorkTick
                && now - lastProfessionWorkTick < 600L) return null;
        for (int dy = 1; dy >= -1; dy--) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos hivePos = worksite.offset(dx, dy, dz);
                    BlockPos smokePos = hivePos.below();
                    if (!level.hasChunkAt(hivePos) || !level.hasChunkAt(smokePos)) continue;
                    var hive = level.getBlockState(hivePos);
                    if ((!hive.is(Blocks.BEEHIVE) && !hive.is(Blocks.BEE_NEST))
                            || !hive.hasProperty(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL)
                            || hive.getValue(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL) < 5) continue;
                    var campfire = level.getBlockState(smokePos);
                    if ((!campfire.is(Blocks.CAMPFIRE) && !campfire.is(Blocks.SOUL_CAMPFIRE))
                            || !campfire.getValue(net.minecraft.world.level.block.CampfireBlock.LIT)) continue;
                    var depleted = hive.setValue(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL, 0);
                    if (!level.setBlock(hivePos, depleted, 3)) continue;
                    if (!worldData.creditResidentHoneyBottle(citizen.settlementId(), citizen.id(), 1L, 10L)) {
                        level.setBlock(hivePos, hive, 3);
                        continue;
                    }
                    lastProfessionWorkTick = now;
                    level.playSound(null, hivePos, net.minecraft.sounds.SoundEvents.BOTTLE_FILL,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.7F,
                            0.95F + level.random.nextFloat() * 0.1F);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                            hivePos.getX() + 0.5D, hivePos.getY() + 0.6D, hivePos.getZ() + 0.5D,
                            3, 0.18D, 0.15D, 0.18D, 0.01D);
                    return "harvest";
                }
            }
        }
        return null;
    }

    /**
     * Performs one fishing cast at a real water worksite. The settlement receives a fish only
     * after a loaded water source is found and the fisher-specific inventory transaction succeeds.
     */
    private String performFishingWork(ServerLevel level, MFWorldSavedData worldData,
                                      MFCitizenState citizen, BlockPos worksite) {
        if (level == null || worldData == null || citizen == null || worksite == null
                || citizen.profession() != Profession.FISHER) return null;
        long now = level.getGameTime();
        if (lastProfessionWorkTick >= 0L && now >= lastProfessionWorkTick
                && now - lastProfessionWorkTick < 100L) return null;
        BlockPos water = null;
        for (int dy = 1; dy >= -1 && water == null; dy--) {
            for (int dx = -2; dx <= 2 && water == null; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos candidate = worksite.offset(dx, dy, dz);
                    if (!level.hasChunkAt(candidate)) continue;
                    var state = level.getBlockState(candidate);
                    if (state.getFluidState().isSource()
                            && (state.is(Blocks.WATER) || state.getFluidState().is(net.minecraft.tags.FluidTags.WATER))) {
                        water = candidate;
                        break;
                    }
                }
            }
        }
        if (water == null) return null;
        // The first release uses cod as the common catch; later progression can unlock
        // biome/depth-weighted tables without changing the transaction contract.
        if (!worldData.creditResidentFish(citizen.settlementId(), citizen.id(),
                "minecraft:cod", 1L, 10L)) return null;
        // Fishing rods are reusable settlement tools: equip one for the visible cast but keep
        // the authoritative tool in stock, unlike consumable catches.
        setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                new net.minecraft.world.item.ItemStack(Items.FISHING_ROD));
        lastProfessionWorkTick = now;
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                water.getX() + 0.5D, water.getY() + 0.65D, water.getZ() + 0.5D,
                5, 0.22D, 0.12D, 0.22D, 0.04D);
        level.playSound(null, water, net.minecraft.sounds.SoundEvents.FISHING_BOBBER_RETRIEVE,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.5F,
                0.9F + level.random.nextFloat() * 0.2F);
        return "fish_cast";
    }

    private static boolean plantCropOnFarmland(ServerLevel level, MFWorldSavedData worldData,
                                                 MFCitizenState citizen, BlockPos position) {
        if (level == null || worldData == null || citizen == null || position == null
                || citizen.profession() != Profession.FARMER || !level.hasChunkAt(position)
                || !level.hasChunkAt(position.below()) || !level.getBlockState(position).isAir()
                || !level.getBlockState(position.below()).is(Blocks.FARMLAND)) return false;
        var settlement = worldData.settlement(citizen.settlementId()).orElse(null);
        if (settlement == null) return false;
        var stock = settlement.inventory();
        String seedItem;
        net.minecraft.world.level.block.state.BlockState crop;
        if (stock.getOrDefault("minecraft:wheat_seeds", 0L) > 0L) {
            seedItem = "minecraft:wheat_seeds";
            crop = Blocks.WHEAT.defaultBlockState();
        } else if (stock.getOrDefault("minecraft:carrot", 0L) > 0L) {
            seedItem = "minecraft:carrot";
            crop = Blocks.CARROTS.defaultBlockState();
        } else if (stock.getOrDefault("minecraft:potato", 0L) > 0L) {
            seedItem = "minecraft:potato";
            crop = Blocks.POTATOES.defaultBlockState();
        } else if (stock.getOrDefault("minecraft:beetroot_seeds", 0L) > 0L) {
            seedItem = "minecraft:beetroot_seeds";
            crop = Blocks.BEETROOTS.defaultBlockState();
        } else {
            return false;
        }
        if (!crop.canSurvive(level, position)) return false;
        if (!worldData.consumeResidentSeed(citizen.settlementId(), citizen.id(), seedItem)) return false;
        if (!level.setBlock(position, crop, 3)) {
            worldData.addSettlementStock(citizen.settlementId(), seedItem, 1L);
            return false;
        }
        level.playSound(null, position, net.minecraft.sounds.SoundEvents.HOE_TILL,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.55F, 0.95F + level.random.nextFloat() * 0.1F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                position.getX() + 0.5D, position.getY() + 0.55D, position.getZ() + 0.5D,
                2, 0.16D, 0.12D, 0.16D, 0.01D);
        return true;
    }

    private static boolean harvestMatureCrop(ServerLevel level, MFWorldSavedData worldData,
                                              MFCitizenState citizen, BlockPos position) {
        if (level == null || worldData == null || citizen == null || position == null
                || citizen.profession() != Profession.FARMER || !level.hasChunkAt(position)) return false;
        var original = level.getBlockState(position);
        if (!(original.getBlock() instanceof CropBlock) || !original.hasProperty(CropBlock.AGE)) return false;

        String itemId;
        long amount;
        int matureAge;
        if (original.is(Blocks.WHEAT)) {
            itemId = BuiltInRegistries.ITEM.getKey(Items.WHEAT).toString();
            amount = 1L;
            matureAge = 7;
        } else if (original.is(Blocks.CARROTS)) {
            itemId = BuiltInRegistries.ITEM.getKey(Items.CARROT).toString();
            amount = 2L;
            matureAge = 7;
        } else if (original.is(Blocks.POTATOES)) {
            itemId = BuiltInRegistries.ITEM.getKey(Items.POTATO).toString();
            amount = 2L;
            matureAge = 7;
        } else if (original.is(Blocks.BEETROOTS)) {
            itemId = BuiltInRegistries.ITEM.getKey(Items.BEETROOT).toString();
            amount = 1L;
            matureAge = 3;
        } else {
            return false;
        }

        if (original.getValue(CropBlock.AGE) < matureAge) return false;
        var replanted = original.setValue(CropBlock.AGE, 0);
        if (!level.setBlock(position, replanted, 3)) return false;
        if (!worldData.creditResidentHarvest(citizen.settlementId(), citizen.id(), itemId, amount, 12L)) {
            level.setBlock(position, original, 3);
            return false;
        }
        // Keep harvest feedback separate from block replacement: play the crop's vanilla break sound
        // and emit a small success burst without invoking the client-side block-break level event.
        level.playSound(null, position, net.minecraft.sounds.SoundEvents.CROP_BREAK,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.72F, 0.96F + level.random.nextFloat() * 0.08F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                position.getX() + 0.5D, position.getY() + 0.65D, position.getZ() + 0.5D,
                3, 0.18D, 0.12D, 0.18D, 0.01D);
        return true;
    }

    private void setActionTrigger(String nextTrigger) {
        if (java.util.Objects.equals(activeActionTrigger, nextTrigger)) return;
        if (activeActionTrigger != null) stopTriggeredAnim("action", activeActionTrigger);
        activeActionTrigger = nextTrigger;
        if (nextTrigger != null) triggerAnim("action", nextTrigger);
    }

    private static String actionFor(MFCitizenSimulation.Activity activity, Profession profession) {
        if (activity == null) return null;
        if (activity != MFCitizenSimulation.Activity.WORK) {
            return switch (activity) {
                case SLEEP, REST -> "resident_sleep";
                case EAT -> "resident_eat";
                case HAUL -> "haul_food";
                case SOCIALIZE -> "resident_socialize";
                case TRAIN -> "resident_train";
                case GUARD -> "block";
                case VISIT_MEDIC -> "heal_channel";
                case TRAVEL -> null;
                case WORK -> throw new IllegalStateException("Handled above");
            };
        }
        if (profession == null) return "craft";
        return switch (profession) {
            case MINER, STONECUTTER, PROSPECTOR -> "mine";
            case LUMBERJACK -> "chop_wood";
            case CARPENTER, SHIPWRIGHT, CARTWRIGHT -> "saw";
            case BLACKSMITH, ARMORER, SMELTER -> "hammer_slam";
            case RANGED_ARTISAN, LEATHERWORKER, TAILOR, JEWELER -> "craft";
            case MAGICAL_ARTISAN, ALCHEMIST, ARCANE_RESEARCHER, ELEMENTAL_MASTER -> "alchemy";
            case MASON, ENGINEER, BUILDER, ARCHITECT -> "build";
            case BAKER, BUTCHER, MILLER -> "cook";
            case FARMER, RANCHER, SHEPHERD, HORSE_BREEDER, APICULTURIST -> "harvest";
            case FISHER -> "fish_cast";
            case LIBRARIAN, SCRIBE, TEACHER, RESEARCHER, CARTOGRAPHER, DIPLOMAT, JUDGE -> "write";
            case DOCTOR, SURGEON, VETERINARIAN, PRIEST -> "heal_channel";
            case GUARD, CAPTAIN -> "block";
            case TRADER, APPRAISER, WHOLESALER, BANKER, TREASURER, MINT_MASTER, ACCOUNTANT,
                    TAX_COLLECTOR, LENDER, AUCTIONEER, TRANSPORTER, CARAVANER, MESSENGER,
                    SETTLEMENT_ADMINISTRATOR -> "carry";
        };
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (citizenId != null) tag.putUUID("mf_citizen_id", citizenId);
        tag.putInt("mf_visual_role", visualRole());
        tag.putLong("mf_last_social_tick", lastSocialInteractionTick);
        tag.putLong("mf_last_meal_tick", lastMealTick);
        tag.putLong("mf_last_resource_work_tick", lastResourceWorkTick);
        tag.putLong("mf_last_profession_work_tick", lastProfessionWorkTick);
        tag.putLong("mf_last_haul_day", lastHaulDay);
        tag.putBoolean("mf_hauling_cargo", haulingCargo);
        if (haulDepotPosition != null) tag.putLong("mf_haul_depot", haulDepotPosition.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        citizenId = tag.hasUUID("mf_citizen_id") ? tag.getUUID("mf_citizen_id") : null;
        int savedRole = tag.contains("mf_visual_role", net.minecraft.nbt.Tag.TAG_INT)
                ? tag.getInt("mf_visual_role") : 0;
        setVisualRole(savedRole);
        if (savedRole == 0 && citizenId != null && level() instanceof ServerLevel serverLevel) {
            MFWorldSavedData.get(serverLevel.getServer()).citizen(citizenId)
                    .ifPresent(citizen -> setVisualRole(visualRoleFor(citizen.profession())));
        }
        lastNavigationTarget = null;
        activeActionTrigger = null;
        lastSocialInteractionTick = tag.contains("mf_last_social_tick", net.minecraft.nbt.Tag.TAG_LONG)
                ? tag.getLong("mf_last_social_tick") : -1L;
        lastMealTick = tag.contains("mf_last_meal_tick", net.minecraft.nbt.Tag.TAG_LONG)
                ? tag.getLong("mf_last_meal_tick") : -1L;
        lastResourceWorkTick = tag.contains("mf_last_resource_work_tick", net.minecraft.nbt.Tag.TAG_LONG)
                ? tag.getLong("mf_last_resource_work_tick") : -1L;
        lastProfessionWorkTick = tag.contains("mf_last_profession_work_tick", net.minecraft.nbt.Tag.TAG_LONG)
                ? tag.getLong("mf_last_profession_work_tick") : -1L;
        lastHaulDay = tag.contains("mf_last_haul_day", net.minecraft.nbt.Tag.TAG_LONG)
                ? tag.getLong("mf_last_haul_day") : -1L;
        haulingCargo = tag.getBoolean("mf_hauling_cargo");
        haulDepotPosition = tag.contains("mf_haul_depot", net.minecraft.nbt.Tag.TAG_LONG)
                ? BlockPos.of(tag.getLong("mf_haul_depot")) : null;
    }
}
