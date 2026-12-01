package com.medievalfactions.domain;

import com.medievalfactions.domain.MFAdvancedSystems.Companion;
import com.medievalfactions.domain.MFAdvancedSystems.CompanionSpecies;

import java.util.Objects;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.UUID;

/** Deterministic horse genetics, owner-bound breeding and persistent foal lifecycle. */
public final class MFHorseLifecycle {
    private MFHorseLifecycle() {}

    public enum Sex { MARE, STALLION }
    public enum PregnancyStatus { PREGNANT, BORN }

    public record HorseGenome(int speed, int jump, int stamina, int health, int temperament) {
        public HorseGenome {
            if (speed < 1 || speed > 100 || jump < 1 || jump > 100 || stamina < 1 || stamina > 100
                    || health < 1 || health > 100 || temperament < 1 || temperament > 100)
                throw new IllegalArgumentException("Invalid horse genome");
        }
    }

    public record HorseProfile(UUID horseId, UUID ownerId, Sex sex, HorseGenome genome, long lastBredDay) {
        public HorseProfile {
            Objects.requireNonNull(horseId);
            Objects.requireNonNull(ownerId);
            Objects.requireNonNull(sex);
            Objects.requireNonNull(genome);
            if (lastBredDay < -1L) throw new IllegalArgumentException("Invalid horse breeding day");
        }
        public HorseProfile markBred(long day) {
            if (day < 0L) throw new IllegalArgumentException("Invalid breeding day");
            return new HorseProfile(horseId, ownerId, sex, genome, day);
        }
    }

    public record HorsePregnancy(UUID id, UUID foalId, UUID ownerId, UUID mareId, UUID stallionId,
                                 HorseGenome foalGenome, Sex foalSex, long conceptionDay, long dueDay,
                                 PregnancyStatus status) {
        public HorsePregnancy {
            Objects.requireNonNull(id);
            Objects.requireNonNull(foalId);
            Objects.requireNonNull(ownerId);
            Objects.requireNonNull(mareId);
            Objects.requireNonNull(stallionId);
            Objects.requireNonNull(foalGenome);
            Objects.requireNonNull(foalSex);
            Objects.requireNonNull(status);
            if (mareId.equals(stallionId) || conceptionDay < 0L || dueDay <= conceptionDay)
                throw new IllegalArgumentException("Invalid horse pregnancy");
        }
        public HorsePregnancy markBorn() {
            if (status != PregnancyStatus.PREGNANT) throw new IllegalStateException("Horse pregnancy already resolved");
            return new HorsePregnancy(id, foalId, ownerId, mareId, stallionId, foalGenome, foalSex,
                    conceptionDay, dueDay, PregnancyStatus.BORN);
        }
    }

    public record HorseFoal(UUID id, UUID ownerId, UUID mareId, UUID stallionId,
                            HorseGenome genome, Sex sex, long birthDay, int ageDays) {
        public HorseFoal {
            Objects.requireNonNull(id);
            Objects.requireNonNull(ownerId);
            Objects.requireNonNull(mareId);
            Objects.requireNonNull(stallionId);
            Objects.requireNonNull(genome);
            Objects.requireNonNull(sex);
            if (mareId.equals(stallionId) || birthDay < 0L || ageDays < 0 || ageDays > 3650)
                throw new IllegalArgumentException("Invalid horse foal");
        }
        public boolean mature() { return ageDays >= 30; }
        public HorseFoal advanceDay() {
            return ageDays >= 3650 ? this : new HorseFoal(id, ownerId, mareId, stallionId, genome,
                    sex, birthDay, ageDays + 1);
        }
    }

    /** Only two live, same-owner horse entities with matching mare/stallion profiles can reproduce. */
    public static Optional<HorsePregnancy> conceive(Companion mare, Companion stallion,
            HorseProfile mareProfile, HorseProfile stallionProfile, long day, long seed) {
        if (day < 0L || !validParent(mare, mareProfile, Sex.MARE)
                || !validParent(stallion, stallionProfile, Sex.STALLION)
                || !mare.ownerId().equals(stallion.ownerId()) || mare.id().equals(stallion.id())
                || (mareProfile.lastBredDay() >= 0L && day - mareProfile.lastBredDay() < 90L)
                || (stallionProfile.lastBredDay() >= 0L && day - stallionProfile.lastBredDay() < 90L))
            return Optional.empty();
        long dueDay;
        try { dueDay = Math.addExact(day, 30L); }
        catch (ArithmeticException ex) { return Optional.empty(); }
        SplittableRandom random = new SplittableRandom(seed ^ mare.id().getMostSignificantBits()
                ^ stallion.id().getLeastSignificantBits() ^ day);
        HorseGenome child = new HorseGenome(
                inherit(mareProfile.genome().speed(), stallionProfile.genome().speed(), random),
                inherit(mareProfile.genome().jump(), stallionProfile.genome().jump(), random),
                inherit(mareProfile.genome().stamina(), stallionProfile.genome().stamina(), random),
                inherit(mareProfile.genome().health(), stallionProfile.genome().health(), random),
                inherit(mareProfile.genome().temperament(), stallionProfile.genome().temperament(), random));
        Sex foalSex = random.nextBoolean() ? Sex.MARE : Sex.STALLION;
        return Optional.of(new HorsePregnancy(UUID.randomUUID(), UUID.randomUUID(), mare.ownerId(),
                mare.id(), stallion.id(), child, foalSex, day, dueDay, PregnancyStatus.PREGNANT));
    }

    public static Optional<HorseFoal> giveBirth(HorsePregnancy pregnancy, long day) {
        if (pregnancy == null || pregnancy.status() != PregnancyStatus.PREGNANT || day < pregnancy.dueDay())
            return Optional.empty();
        return Optional.of(new HorseFoal(pregnancy.foalId(), pregnancy.ownerId(), pregnancy.mareId(),
                pregnancy.stallionId(), pregnancy.foalGenome(), pregnancy.foalSex(), day, 0));
    }

    private static boolean validParent(Companion companion, HorseProfile profile, Sex expectedSex) {
        return companion != null && profile != null && companion.alive()
                && companion.species() == CompanionSpecies.HORSE
                && companion.id().equals(profile.horseId())
                && companion.ownerId().equals(profile.ownerId())
                && profile.sex() == expectedSex;
    }

    private static int inherit(int a, int b, SplittableRandom random) {
        int average = (a + b) / 2;
        return Math.max(1, Math.min(100, average + random.nextInt(-5, 6)));
    }
}
