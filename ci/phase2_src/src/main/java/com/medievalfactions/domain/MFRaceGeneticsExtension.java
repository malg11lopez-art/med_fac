package com.medievalfactions.domain;

import java.util.*;

/**
 * Deterministic, server-safe racial phenotype and inheritance rules.
 * Values are domain data only; callers persist the returned immutable Genome
 * in the existing lineage/person records. No client RNG or world access.
 */
public final class MFRaceGeneticsExtension {
    private MFRaceGeneticsExtension() {}

    public enum Race {
        HUMAN, ELF, DWARF, ORC, BEASTFOLK, GOBLIN, DRACONIC, VAMPIRE,
        UNDEAD, FAE, CELESTIAL, DEMON, SIRENID, CENTAUR, GIANT, HARPY
    }
    public enum Sex { FEMALE, MALE, INTERSEX }
    public enum Element { FIRE, WATER, EARTH, AIR, LIGHT, SHADOW }
    public enum Faction { SOLAR, LUNAR, NEUTRAL }
    public enum HairColor { BLACK, BROWN, BLOND, RED, WHITE, SILVER, BLUE, GREEN }
    public enum EyeColor { BROWN, BLUE, GREEN, GREY, AMBER, VIOLET, RED, GOLD }
    public enum SkinTone { PALE, FAIR, OLIVE, TAN, BROWN, DARK, ASHEN, AZURE, EMERALD, CRIMSON }
    public enum Build { SLENDER, LEAN, AVERAGE, ATHLETIC, STOUT, MUSCULAR, HEAVY }

    /** Immutable visual phenotype; values are presentation data, not combat statistics. */
    public record Phenotype(int heightCm, int buildIndex, HairColor hair, EyeColor eyes,
                            SkinTone skin, Build build, boolean wings, boolean horns,
                            boolean scales, boolean fur, int generation) {
        public Phenotype {
            if (heightCm < 90 || heightCm > 260) throw new IllegalArgumentException("height outside 90..260 cm");
            if (buildIndex < 70 || buildIndex > 130) throw new IllegalArgumentException("build index outside 70..130");
            Objects.requireNonNull(hair); Objects.requireNonNull(eyes);
            Objects.requireNonNull(skin); Objects.requireNonNull(build);
            if (generation < 0 || generation > 10_000) throw new IllegalArgumentException("invalid phenotype generation");
        }
    }
    /** Bounded presentation scale derived from inherited stature and build; never affects hitboxes or combat stats. */
    public record ModelScale(float width, float height) {
        public ModelScale {
            if (!Float.isFinite(width) || !Float.isFinite(height)
                    || width < 0.80F || width > 1.20F || height < 0.70F || height > 1.40F)
                throw new IllegalArgumentException("invalid resident model scale");
        }
    }

    public static ModelScale modelScale(Phenotype phenotype) {
        Objects.requireNonNull(phenotype, "phenotype");
        float width = 0.90F + (phenotype.buildIndex() - 70) * (0.20F / 60.0F);
        float height = Math.max(0.70F, Math.min(1.40F, phenotype.heightCm() / 170.0F));
        return new ModelScale(width, height);
    }

    /** Stable wire/storage representation used by resident entity data synchronization. */
    public static String encodePhenotype(Phenotype phenotype) {
        if (phenotype == null) return "";
        return phenotype.heightCm() + ";" + phenotype.buildIndex() + ";" + phenotype.hair().name()
                + ";" + phenotype.eyes().name() + ";" + phenotype.skin().name() + ";" + phenotype.build().name()
                + ";" + phenotype.wings() + ";" + phenotype.horns() + ";" + phenotype.scales()
                + ";" + phenotype.fur() + ";" + phenotype.generation();
    }

    /** Returns empty for absent or malformed network data; invalid appearance never crashes a client. */
    public static Optional<Phenotype> decodePhenotype(String encoded) {
        if (encoded == null || encoded.isBlank()) return Optional.empty();
        try {
            String[] p = encoded.split(";", -1);
            if (p.length != 11) return Optional.empty();
            boolean wings = parseWireBoolean(p[6]);
            boolean horns = parseWireBoolean(p[7]);
            boolean scales = parseWireBoolean(p[8]);
            boolean fur = parseWireBoolean(p[9]);
            return Optional.of(new Phenotype(Integer.parseInt(p[0]), Integer.parseInt(p[1]),
                    HairColor.valueOf(p[2]), EyeColor.valueOf(p[3]), SkinTone.valueOf(p[4]),
                    Build.valueOf(p[5]), wings, horns, scales, fur, Integer.parseInt(p[10])));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    private static boolean parseWireBoolean(String value) {
        if ("true".equals(value)) return true;
        if ("false".equals(value)) return false;
        throw new IllegalArgumentException("invalid phenotype boolean");
    }

    /** Fictional inherited susceptibilities; these are not active diagnoses or guaranteed illnesses. */
    public enum Predisposition {
        SUNLIGHT_SENSITIVITY, BLOOD_HUNGER, ARCANE_OVERLOAD, AQUATIC_DEHYDRATION
    }

    public enum CareProtocol {
        SUNLIGHT_PROTECTION, BLOOD_SUBSTITUTE, ARCANE_STABILITY, HYDRATION
    }

    public record HereditaryProfile(Set<Predisposition> predispositions) {
        public HereditaryProfile {
            predispositions = predispositions == null || predispositions.isEmpty()
                    ? Set.of()
                    : Collections.unmodifiableSet(EnumSet.copyOf(predispositions));
        }

        /** Preventive care recommendations only; protocols do not create diagnoses or consume items. */
        public Set<CareProtocol> careProtocols() {
            if (predispositions.isEmpty()) return Set.of();
            EnumSet<CareProtocol> protocols = EnumSet.noneOf(CareProtocol.class);
            if (predispositions.contains(Predisposition.SUNLIGHT_SENSITIVITY))
                protocols.add(CareProtocol.SUNLIGHT_PROTECTION);
            if (predispositions.contains(Predisposition.BLOOD_HUNGER))
                protocols.add(CareProtocol.BLOOD_SUBSTITUTE);
            if (predispositions.contains(Predisposition.ARCANE_OVERLOAD))
                protocols.add(CareProtocol.ARCANE_STABILITY);
            if (predispositions.contains(Predisposition.AQUATIC_DEHYDRATION))
                protocols.add(CareProtocol.HYDRATION);
            return Collections.unmodifiableSet(protocols);
        }
    }

    public enum Trait {
        HEIGHT, BUILD, AGILITY, ENDURANCE, INTELLECT, WILLPOWER,
        EAR_EARLY, NIGHT_VISION, AQUATIC_ADAPTATION, WINGS, HORNS,
        SCALES, FUR, LONGEVITY, MAGIC_SENSITIVITY
    }

    public record Stats(int strength, int agility, int vitality, int intellect, int willpower, int charisma) {
        public Stats {
            int[] values = {strength, agility, vitality, intellect, willpower, charisma};
            for (int v : values) if (v < 70 || v > 130) throw new IllegalArgumentException("racial stat outside 70..130");
            if (Arrays.stream(values).sum() < 570 || Arrays.stream(values).sum() > 630)
                throw new IllegalArgumentException("racial stat budget must remain balanced");
        }
    }

    public record Genome(Race race, Sex sex, Faction affinity, Stats stats,
                         Map<Element,Integer> resistances, Set<Trait> traits,
                         UUID mother, UUID father, int generation) {
        public Genome {
            Objects.requireNonNull(race); Objects.requireNonNull(sex);
            Objects.requireNonNull(affinity); Objects.requireNonNull(stats);
            EnumMap<Element,Integer> copy = new EnumMap<>(Element.class);
            for (Element e : Element.values()) {
                int value = resistances == null ? 0 : resistances.getOrDefault(e, 0);
                if (value < 0 || value > 30) throw new IllegalArgumentException("resistance outside 0..30");
                copy.put(e, value);
            }
            resistances = Collections.unmodifiableMap(copy);
            traits = traits == null ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(traits.isEmpty() ? EnumSet.noneOf(Trait.class) : traits));
            if (generation < 0 || generation > 10_000) throw new IllegalArgumentException("invalid generation");
        }
    }

    private record Blueprint(Stats stats, Map<Element,Integer> resistance, Set<Trait> traits, int lifespan) {}
    private static final Map<Race,Blueprint> BLUEPRINTS = blueprints();

    private static Map<Race,Blueprint> blueprints() {
        EnumMap<Race,Blueprint> m = new EnumMap<>(Race.class);
        put(m,Race.HUMAN,100,100,100,100,100,100,0,0,0,0,0,0,Set.of(Trait.ENDURANCE),80);
        put(m,Race.ELF,90,115,95,110,105,95,0,0,0,0,0,0,Set.of(Trait.EAR_EARLY,Trait.MAGIC_SENSITIVITY),180);
        put(m,Race.DWARF,115,85,120,95,105,90,0,0,10,0,0,0,Set.of(Trait.ENDURANCE),140);
        put(m,Race.ORC,120,95,115,80,95,100,0,0,0,0,0,0,Set.of(Trait.ENDURANCE),75);
        put(m,Race.BEASTFOLK,105,115,105,90,95,100,0,0,0,0,0,0,Set.of(Trait.NIGHT_VISION),90);
        put(m,Race.GOBLIN,85,120,85,105,90,110,0,0,0,0,0,0,Set.of(Trait.NIGHT_VISION),65);
        put(m,Race.DRACONIC,120,95,120,100,110,85,20,0,10,0,0,0,Set.of(Trait.SCALES,Trait.MAGIC_SENSITIVITY),220);
        put(m,Race.VAMPIRE,95,120,100,110,105,90,0,0,0,0,0,0,Set.of(Trait.NIGHT_VISION,Trait.LONGEVITY),300);
        put(m,Race.UNDEAD,100,80,130,80,100,80,0,0,0,0,0,0,Set.of(Trait.LONGEVITY),0);
        put(m,Race.FAE,80,125,85,115,120,105,0,10,0,10,0,0,Set.of(Trait.WINGS,Trait.MAGIC_SENSITIVITY),250);
        put(m,Race.CELESTIAL,100,105,105,115,105,90,0,0,0,0,20,0,Set.of(Trait.WINGS,Trait.MAGIC_SENSITIVITY),400);
        put(m,Race.DEMON,115,105,110,100,105,90,20,0,0,0,0,15,Set.of(Trait.HORNS),350);
        put(m,Race.SIRENID,90,110,95,110,110,115,0,20,0,0,0,0,Set.of(Trait.AQUATIC_ADAPTATION),160);
        put(m,Race.CENTAUR,120,105,120,90,100,95,0,0,10,0,0,0,Set.of(Trait.ENDURANCE),100);
        put(m,Race.GIANT,130,75,130,85,105,75,0,0,15,0,0,0,Set.of(Trait.ENDURANCE),180);
        put(m,Race.HARPY,85,130,90,100,105,110,0,0,0,0,0,0,Set.of(Trait.WINGS),95);
        return Collections.unmodifiableMap(m);
    }

    private static void put(Map<Race,Blueprint> m, Race r, int s,int a,int v,int i,int w,int c,
                            int fire,int water,int earth,int air,int light,int shadow,Set<Trait> traits,int lifespan) {
        m.put(r,new Blueprint(new Stats(s,a,v,i,w,c),Map.of(Element.FIRE,fire,Element.WATER,water,
                Element.EARTH,earth,Element.AIR,air,Element.LIGHT,light,Element.SHADOW,shadow),traits,lifespan));
    }

    public static Genome founder(Race race, Sex sex, Faction affinity, long seed) {
        Blueprint b = BLUEPRINTS.get(Objects.requireNonNull(race));
        EnumMap<Element,Integer> resist = new EnumMap<>(Element.class);
        b.resistance().forEach((e,v) -> resist.put(e,v));
        return new Genome(race,sex,affinity,b.stats(),resist,b.traits(),null,null,0);
    }

    /** Stable race-aware founder appearance; the seed must come from a server-side identity. */
    public static Phenotype founderPhenotype(Race race, long seed) {
        Objects.requireNonNull(race);
        Random random = new Random(seed ^ 0x4D465048454E4FL);
        int[] height = switch (race) {
            case DWARF, GOBLIN, FAE -> new int[]{105, 155};
            case GIANT -> new int[]{205, 260};
            case CENTAUR, DRACONIC -> new int[]{165, 220};
            default -> new int[]{145, 205};
        };
        int heightCm = height[0] + random.nextInt(height[1] - height[0] + 1);
        int buildIndex = 85 + random.nextInt(31);
        HairColor hair = HairColor.values()[random.nextInt(HairColor.values().length)];
        EyeColor eyes = EyeColor.values()[random.nextInt(EyeColor.values().length)];
        SkinTone skin = switch (race) {
            case UNDEAD -> SkinTone.ASHEN;
            case DRACONIC -> random.nextBoolean() ? SkinTone.CRIMSON : SkinTone.EMERALD;
            case CELESTIAL -> SkinTone.PALE;
            case DEMON -> SkinTone.CRIMSON;
            case SIRENID -> SkinTone.AZURE;
            default -> new SkinTone[]{SkinTone.PALE,SkinTone.FAIR,SkinTone.OLIVE,SkinTone.TAN,SkinTone.BROWN,SkinTone.DARK}[random.nextInt(6)];
        };
        Build body = Build.values()[Math.min(Build.values().length - 1, Math.max(0, (buildIndex - 70) / 10))];
        boolean wings = race == Race.FAE || race == Race.CELESTIAL || race == Race.HARPY;
        boolean horns = race == Race.DEMON;
        boolean scales = race == Race.DRACONIC;
        boolean fur = race == Race.BEASTFOLK;
        return new Phenotype(heightCm, buildIndex, hair, eyes, skin, body, wings, horns, scales, fur, 0);
    }

    private static int[] heightRange(Race race) {
        return switch (race) {
            case DWARF, GOBLIN, FAE -> new int[]{105, 155};
            case GIANT -> new int[]{205, 260};
            case CENTAUR, DRACONIC -> new int[]{165, 220};
            default -> new int[]{145, 205};
        };
    }

    /** Parent-derived appearance with bounded variation and mandatory racial anatomy. */
    public static Phenotype inheritPhenotype(Phenotype mother, Phenotype father, Race race, long seed) {
        if (mother == null || father == null || race == null) throw new IllegalArgumentException("Both parental phenotypes and race are required");
        Random random = new Random(seed ^ 0x5048454E4F545950L);
        int[] heightRange = heightRange(race);
        int height = clamp((mother.heightCm() + father.heightCm()) / 2 + random.nextInt(13) - 6,
                heightRange[0], heightRange[1]);
        int buildIndex = clamp((mother.buildIndex() + father.buildIndex()) / 2 + random.nextInt(11) - 5, 70, 130);
        HairColor hair = random.nextBoolean() ? mother.hair() : father.hair();
        EyeColor eyes = random.nextBoolean() ? mother.eyes() : father.eyes();
        SkinTone inheritedSkin = random.nextBoolean() ? mother.skin() : father.skin();
        SkinTone skin = switch (race) {
            case UNDEAD -> SkinTone.ASHEN;
            case DRACONIC -> random.nextBoolean() ? SkinTone.CRIMSON : SkinTone.EMERALD;
            case CELESTIAL -> SkinTone.PALE;
            case DEMON -> SkinTone.CRIMSON;
            case SIRENID -> SkinTone.AZURE;
            default -> inheritedSkin;
        };
        Build body = Build.values()[Math.min(Build.values().length - 1, Math.max(0, (buildIndex - 70) / 10))];
        boolean wings = race == Race.FAE || race == Race.CELESTIAL || race == Race.HARPY
                || (mother.wings() && father.wings()) || ((mother.wings() || father.wings()) && random.nextBoolean());
        boolean horns = race == Race.DEMON || (mother.horns() && father.horns())
                || ((mother.horns() || father.horns()) && random.nextBoolean());
        boolean scales = race == Race.DRACONIC || (mother.scales() && father.scales())
                || ((mother.scales() || father.scales()) && random.nextBoolean());
        boolean fur = race == Race.BEASTFOLK || (mother.fur() && father.fur())
                || ((mother.fur() || father.fur()) && random.nextBoolean());
        return new Phenotype(height, buildIndex, hair, eyes, skin, body, wings, horns, scales, fur,
                Math.max(mother.generation(), father.generation()) + 1);
    }

    /** Compatibility is explicit: undead are created by transformation, never biological conception. */
    public static boolean biologicallyCompatible(Genome a, Genome b) {
        return a != null && b != null && a.race()!=Race.UNDEAD && b.race()!=Race.UNDEAD
                && a.generation()<10_000 && b.generation()<10_000;
    }

    /**
     * Reproducible inheritance: each parent contributes half of each numeric trait,
     * a small bounded mutation is applied, and the child's race follows a stable
     * dominant-ancestry rule. The seed must be derived from a server-side event id.
     */
    public static Optional<Genome> conceive(Genome a, Genome b, UUID mother, UUID father,
                                             Sex childSex, long seed) {
        if (!biologicallyCompatible(a,b) || mother==null || father==null || mother.equals(father)
                || childSex==null) return Optional.empty();
        Random random = new Random(seed);
        Race race = chooseRace(a,b,random);
        Blueprint baseline = BLUEPRINTS.get(race);
        Stats stats = blend(a.stats(),b.stats(),random);
        EnumMap<Element,Integer> resistance = new EnumMap<>(Element.class);
        for (Element e:Element.values()) {
            int inherited=(a.resistances().get(e)+b.resistances().get(e))/2;
            resistance.put(e,clamp(inherited+random.nextInt(5)-2,0,30));
        }
        EnumSet<Trait> traits=EnumSet.noneOf(Trait.class);
        for(Trait t:Trait.values()) {
            boolean x=a.traits().contains(t), y=b.traits().contains(t);
            if(x&&y || (x||y)&&random.nextBoolean()) traits.add(t);
        }
        // Core species traits are mandatory; only secondary inherited traits may vary.
        traits.addAll(baseline.traits());
        Faction affinity = a.affinity()==b.affinity()?a.affinity():Faction.NEUTRAL;
        return Optional.of(new Genome(race,childSex,affinity,stats,resistance,traits,mother,father,
                Math.max(a.generation(),b.generation())+1));
    }

    private static Race chooseRace(Genome a, Genome b, Random r) {
        if(a.race()==b.race()) return a.race();
        // Keep lineage legible: 50/50 parent race, no arbitrary third species.
        return r.nextBoolean()?a.race():b.race();
    }
    private static Stats blend(Stats a,Stats b,Random r) {
        int[] x={a.strength(),a.agility(),a.vitality(),a.intellect(),a.willpower(),a.charisma()};
        int[] y={b.strength(),b.agility(),b.vitality(),b.intellect(),b.willpower(),b.charisma()};
        int[] z=new int[6];
        for(int i=0;i<6;i++) z[i]=clamp((x[i]+y[i])/2+r.nextInt(7)-3,70,130);
        int sum=Arrays.stream(z).sum();
        // Normalize toward a 600-point budget without pushing any stat outside bounds.
        while(sum<600 || sum>600) {
            int i=r.nextInt(6), delta=sum<600?1:-1;
            if(z[i]+delta>=70 && z[i]+delta<=130){z[i]+=delta;sum+=delta;}
        }
        return new Stats(z[0],z[1],z[2],z[3],z[4],z[5]);
    }
    private static int clamp(int v,int min,int max){return Math.max(min,Math.min(max,v));}

    /** Biological life stages derived from simulated calendar days (365 days per game-year). */
    public enum LifeStage { INFANT, CHILD, YOUTH, ADULT, ELDER, ANCIENT, IMMORTAL }

    public record AgeProfile(long ageDays, double ageYears, int lifespanYears,
                             long expectedLifespanDays, LifeStage stage,
                             long remainingDays, double lifespanPercent) {
        public AgeProfile {
            if (ageDays < 0 || ageYears < 0 || lifespanYears < 0 || expectedLifespanDays < 0
                    || remainingDays < 0 || lifespanPercent < 0 || !Double.isFinite(ageYears)
                    || !Double.isFinite(lifespanPercent) || stage == null)
                throw new IllegalArgumentException("invalid age profile");
        }
    }

    /**
     * Pure age calculation. One simulated day is one calendar day; no NPC death or
     * mutation is performed here. Undead are ageless and must use their separate
     * transformation/decay mechanics rather than a biological lifespan.
     */
    public static AgeProfile ageProfile(Race race, long ageDays) {
        Objects.requireNonNull(race, "race");
        if (ageDays < 0) throw new IllegalArgumentException("ageDays cannot be negative");
        int years = lifespanYears(race);
        double ageYears = ageDays / 365.0D;
        if (years == 0) {
            return new AgeProfile(ageDays, ageYears, 0, 0L, LifeStage.IMMORTAL,
                    Long.MAX_VALUE, 0.0D);
        }
        long lifespanDays = years * 365L;
        double progress = ageDays * 100.0D / lifespanDays;
        double maturityYears = maturityYears(race);
        LifeStage stage;
        if (ageYears < 2.0D) stage = LifeStage.INFANT;
        else if (ageYears < 12.0D) stage = LifeStage.CHILD;
        else if (ageYears < maturityYears) stage = LifeStage.YOUTH;
        else if (progress < 75.0D) stage = LifeStage.ADULT;
        else if (progress <= 100.0D) stage = LifeStage.ELDER;
        else stage = LifeStage.ANCIENT;
        return new AgeProfile(ageDays, ageYears, years, lifespanDays, stage,
                Math.max(0L, lifespanDays - ageDays), progress);
    }

    /** Age at which a race reaches biological adulthood in simulated calendar years. */
    public static double maturityYears(Race race) {
        return switch (Objects.requireNonNull(race, "race")) {
            case HUMAN -> 18.0D;
            case ELF -> 40.0D;
            case DWARF -> 30.0D;
            case ORC -> 16.0D;
            case BEASTFOLK -> 18.0D;
            case GOBLIN -> 14.0D;
            case DRACONIC -> 60.0D;
            case VAMPIRE -> 25.0D;
            case UNDEAD -> 0.0D;
            case FAE -> 50.0D;
            case CELESTIAL -> 80.0D;
            case DEMON -> 60.0D;
            case SIRENID -> 25.0D;
            case CENTAUR -> 20.0D;
            case GIANT -> 35.0D;
            case HARPY -> 18.0D;
        };
    }

    /** Derives inherited fantasy predispositions from stable racial and genetic traits. */
    public static HereditaryProfile hereditaryProfile(Genome genome) {
        Objects.requireNonNull(genome, "genome");
        EnumSet<Predisposition> risks = EnumSet.noneOf(Predisposition.class);
        if (genome.race() == Race.VAMPIRE || genome.race() == Race.UNDEAD)
            risks.add(Predisposition.SUNLIGHT_SENSITIVITY);
        if (genome.race() == Race.VAMPIRE)
            risks.add(Predisposition.BLOOD_HUNGER);
        if (genome.traits().contains(Trait.MAGIC_SENSITIVITY))
            risks.add(Predisposition.ARCANE_OVERLOAD);
        if (genome.traits().contains(Trait.AQUATIC_ADAPTATION))
            risks.add(Predisposition.AQUATIC_DEHYDRATION);
        return new HereditaryProfile(risks);
    }

    public static int lifespanYears(Race race) { return BLUEPRINTS.get(race).lifespan(); }
    public static Set<Race> supportedRaces() { return Collections.unmodifiableSet(EnumSet.allOf(Race.class)); }
}
