package com.medievalfactions.command;

import com.medievalfactions.MedievalFactions;
import com.medievalfactions.data.MFAdvancedSavedData;
import com.medievalfactions.data.MFWorldSavedData;
import com.medievalfactions.domain.MFHorseLifecycle;
import com.medievalfactions.entity.MFHorseEntity;
import com.medievalfactions.registry.MFEntities;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.Locale;
import java.util.UUID;

/** Survival-facing horse genetics, breeding and foal claiming commands. */
@EventBusSubscriber(modid = MedievalFactions.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class MFHorseCommands {
    private MFHorseCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var profileTemperament = Commands.argument("temperament", IntegerArgumentType.integer(1, 100))
                .executes(ctx -> registerProfile(ctx.getSource().getPlayerOrException(),
                        StringArgumentType.getString(ctx, "horse_id"),
                        StringArgumentType.getString(ctx, "sex"),
                        IntegerArgumentType.getInteger(ctx, "speed"),
                        IntegerArgumentType.getInteger(ctx, "jump"),
                        IntegerArgumentType.getInteger(ctx, "stamina"),
                        IntegerArgumentType.getInteger(ctx, "health"),
                        IntegerArgumentType.getInteger(ctx, "temperament")));
        var profileHealth = Commands.argument("health", IntegerArgumentType.integer(1, 100)).then(profileTemperament);
        var profileStamina = Commands.argument("stamina", IntegerArgumentType.integer(1, 100)).then(profileHealth);
        var profileJump = Commands.argument("jump", IntegerArgumentType.integer(1, 100)).then(profileStamina);
        var profileSpeed = Commands.argument("speed", IntegerArgumentType.integer(1, 100)).then(profileJump);
        var profileSex = Commands.argument("sex", StringArgumentType.word()).then(profileSpeed);
        var profileHorse = Commands.argument("horse_id", StringArgumentType.word()).then(profileSex);
        var profile = Commands.literal("profile").then(profileHorse);

        var breedSeed = Commands.argument("seed", LongArgumentType.longArg())
                .executes(ctx -> breed(ctx.getSource().getPlayerOrException(),
                        StringArgumentType.getString(ctx, "mare_id"),
                        StringArgumentType.getString(ctx, "stallion_id"),
                        LongArgumentType.getLong(ctx, "seed")));
        var breedStallion = Commands.argument("stallion_id", StringArgumentType.word()).then(breedSeed);
        var breedMare = Commands.argument("mare_id", StringArgumentType.word()).then(breedStallion);
        var breed = Commands.literal("breed").then(breedMare);

        var foalId = Commands.argument("foal_id", StringArgumentType.word())
                .executes(ctx -> claimFoal(ctx.getSource().getPlayerOrException(),
                        StringArgumentType.getString(ctx, "foal_id")));
        var foal = Commands.literal("foal").then(foalId);
        var list = Commands.literal("list").executes(ctx -> list(ctx.getSource().getPlayerOrException()));

        var horse = Commands.literal("horse").then(profile).then(breed).then(foal).then(list);
        event.getDispatcher().register(Commands.literal("mf").then(horse));
    }

    private static int registerProfile(ServerPlayer player, String horseIdText, String sexText,
            int speed, int jump, int stamina, int health, int temperament) {
        UUID horseId = parseUuid(player, horseIdText);
        if (horseId == null) return 0;
        Entity entity = player.serverLevel().getEntity(horseId);
        if (!(entity instanceof MFHorseEntity mount) || !player.getUUID().equals(mount.getMountOwner())) {
            player.sendSystemMessage(Component.literal("El caballo debe existir y pertenecer a tu jugador."));
            return 0;
        }
        MFHorseLifecycle.Sex sex;
        try { sex = MFHorseLifecycle.Sex.valueOf(sexText.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ex) {
            player.sendSystemMessage(Component.literal("Sexo no válido. Usa MARE o STALLION."));
            return 0;
        }
        var genome = new MFHorseLifecycle.HorseGenome(speed, jump, stamina, health, temperament);
        boolean saved = MFAdvancedSavedData.get(player.getServer()).registerHorseProfile(
                horseId, player.getUUID(), sex, genome);
        if (saved) mount.applyGenome(genome);
        player.sendSystemMessage(Component.literal(saved
                ? "Perfil genético del caballo guardado: " + horseId
                : "No se pudo guardar el perfil: comprueba que la montura esté registrada y no tenga ya perfil."));
        return saved ? 1 : 0;
    }

    private static int breed(ServerPlayer player, String mareText, String stallionText, long seed) {
        UUID mareId = parseUuid(player, mareText);
        UUID stallionId = parseUuid(player, stallionText);
        if (mareId == null || stallionId == null) return 0;
        long day = MFWorldSavedData.get(player.getServer()).simulatedDays();
        var pregnancy = MFAdvancedSavedData.get(player.getServer()).breedHorses(
                player.getUUID(), mareId, stallionId, day, seed);
        if (pregnancy.isEmpty()) {
            player.sendSystemMessage(Component.literal("Cría rechazada: necesitas una yegua y un semental vivos, tuyos, con perfiles genéticos y sin gestación/cooldown activo."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("Gestación iniciada. Potro previsto para el día "
                + pregnancy.get().dueDay() + " | genética heredada: " + pregnancy.get().foalGenome()
                + " | sexo: " + pregnancy.get().foalSex()));
        return 1;
    }

    private static int claimFoal(ServerPlayer player, String foalText) {
        UUID foalId = parseUuid(player, foalText);
        if (foalId == null) return 0;
        var data = MFAdvancedSavedData.get(player.getServer());
        var foal = data.record("horse_foals", foalId, MFHorseLifecycle.HorseFoal.class).orElse(null);
        if (foal == null || !foal.ownerId().equals(player.getUUID()) || !foal.mature()) {
            player.sendSystemMessage(Component.literal("El potro no te pertenece o todavía no tiene edad para convertirse en montura."));
            return 0;
        }
        var level = player.serverLevel();
        var horse = MFEntities.HORSE.get().create(level);
        if (horse == null) return 0;
        horse.setMountOwner(player.getUUID());
        horse.applyGenome(foal.genome());
        horse.setHealth(horse.getMaxHealth());
        horse.setPersistenceRequired();
        horse.moveTo(player.getX() + 1.5D, player.getY(), player.getZ(), player.getYRot(), 0.0F);
        if (!level.addFreshEntity(horse)) {
            horse.discard();
            player.sendSystemMessage(Component.literal("El mundo no pudo crear la montura."));
            return 0;
        }
        var claimed = data.claimHorseFoal(foalId, player.getUUID(), horse.getUUID(),
                Math.max(1, (int) horse.getMaxHealth()),
                Math.max(30, Math.min(100, 30 + foal.genome().stamina() * 7 / 10)));
        if (claimed.isEmpty()) {
            horse.discard();
            player.sendSystemMessage(Component.literal("No se pudo completar el vínculo persistente del potro."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("¡Tu potro ha crecido! Montura creada: " + horse.getUUID()
                + " | sexo " + foal.sex() + " | genética heredada conservada."));
        return 1;
    }

    private static int list(ServerPlayer player) {
        var data = MFAdvancedSavedData.get(player.getServer());
        int count = 0;
        for (var profile : data.records("horse_profiles", MFHorseLifecycle.HorseProfile.class)) {
            if (!profile.ownerId().equals(player.getUUID())) continue;
            player.sendSystemMessage(Component.literal(profile.horseId() + " | " + profile.sex()
                    + " | genética " + profile.genome() + " | último cruce " + profile.lastBredDay()));
            count++;
        }
        for (var foal : data.records("horse_foals", MFHorseLifecycle.HorseFoal.class)) {
            if (!foal.ownerId().equals(player.getUUID())) continue;
            player.sendSystemMessage(Component.literal("Potro " + foal.id() + " | " + foal.sex()
                    + " | edad " + foal.ageDays() + "/30 días | " + foal.genome()));
            count++;
        }
        if (count == 0) player.sendSystemMessage(Component.literal("No tienes perfiles de caballos ni potros registrados."));
        return count;
    }

    private static UUID parseUuid(ServerPlayer player, String value) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ex) {
            player.sendSystemMessage(Component.literal("UUID de caballo/potro no válido."));
            return null;
        }
    }
}
