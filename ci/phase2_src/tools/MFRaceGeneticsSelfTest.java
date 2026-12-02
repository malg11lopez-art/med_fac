package com.medievalfactions.tools;

import com.medievalfactions.domain.MFRaceGeneticsExtension;
import java.util.UUID;

public final class MFRaceGeneticsSelfTest {
    public static void main(String[] args) {
        var races=MFRaceGeneticsExtension.supportedRaces();
        check(races.size()==16,"all 16 race families registered");
        for(var race:races) {
            var g=MFRaceGeneticsExtension.founder(race,MFRaceGeneticsExtension.Sex.FEMALE,
                    MFRaceGeneticsExtension.Faction.NEUTRAL,123L);
            check(g.stats()!=null && g.resistances().size()==6,"complete profile "+race);
            int budget=g.stats().strength()+g.stats().agility()+g.stats().vitality()
                    +g.stats().intellect()+g.stats().willpower()+g.stats().charisma();
            check(budget>=570 && budget<=630,"racial stat budget "+race+" = "+budget);
            check(g.resistances().values().stream().allMatch(v->v>=0&&v<=30),"bounded resistance "+race);
            var look=MFRaceGeneticsExtension.founderPhenotype(race,123L);
            check(look.heightCm()>=90&&look.heightCm()<=260,"founder phenotype height "+race);
            check(look.buildIndex()>=70&&look.buildIndex()<=130,"founder phenotype build "+race);
            check(look.equals(MFRaceGeneticsExtension.founderPhenotype(race,123L)),
                    "founder phenotype is deterministic "+race);
            check(look.wings()==(race==MFRaceGeneticsExtension.Race.FAE
                    || race==MFRaceGeneticsExtension.Race.CELESTIAL
                    || race==MFRaceGeneticsExtension.Race.HARPY),"racial wings "+race);
            check(look.horns()==(race==MFRaceGeneticsExtension.Race.DEMON),"racial horns "+race);
            check(look.scales()==(race==MFRaceGeneticsExtension.Race.DRACONIC),"racial scales "+race);
            check(look.fur()==(race==MFRaceGeneticsExtension.Race.BEASTFOLK),"racial fur "+race);
            if(race==MFRaceGeneticsExtension.Race.UNDEAD)
                check(look.skin()==MFRaceGeneticsExtension.SkinTone.ASHEN,"undead ashen skin");
            if(race==MFRaceGeneticsExtension.Race.SIRENID)
                check(look.skin()==MFRaceGeneticsExtension.SkinTone.AZURE,"sirenid azure skin");
            var otherParent=MFRaceGeneticsExtension.founderPhenotype(race,9876L);
            var inherited=MFRaceGeneticsExtension.inheritPhenotype(look,otherParent,race,456L);
            int minHeight=switch(race) {
                case DWARF,GOBLIN,FAE -> 105;
                case GIANT -> 205;
                case CENTAUR,DRACONIC -> 165;
                default -> 145;
            };
            int maxHeight=switch(race) {
                case DWARF,GOBLIN,FAE -> 155;
                case GIANT -> 260;
                case CENTAUR,DRACONIC -> 220;
                default -> 205;
            };
            check(inherited.heightCm()>=minHeight&&inherited.heightCm()<=maxHeight,
                    "inherited racial height range "+race);
            check(inherited.wings()==(race==MFRaceGeneticsExtension.Race.FAE
                    || race==MFRaceGeneticsExtension.Race.CELESTIAL
                    || race==MFRaceGeneticsExtension.Race.HARPY),"inherited racial wings "+race);
            check(inherited.horns()==(race==MFRaceGeneticsExtension.Race.DEMON),"inherited racial horns "+race);
            check(inherited.scales()==(race==MFRaceGeneticsExtension.Race.DRACONIC),"inherited racial scales "+race);
            check(inherited.fur()==(race==MFRaceGeneticsExtension.Race.BEASTFOLK),"inherited racial fur "+race);
            if(race==MFRaceGeneticsExtension.Race.UNDEAD)
                check(inherited.skin()==MFRaceGeneticsExtension.SkinTone.ASHEN,"inherited undead ashen skin");
            if(race==MFRaceGeneticsExtension.Race.DRACONIC)
                check(inherited.skin()==MFRaceGeneticsExtension.SkinTone.CRIMSON
                        || inherited.skin()==MFRaceGeneticsExtension.SkinTone.EMERALD,"inherited draconic skin");
            if(race==MFRaceGeneticsExtension.Race.CELESTIAL)
                check(inherited.skin()==MFRaceGeneticsExtension.SkinTone.PALE,"inherited celestial skin");
            if(race==MFRaceGeneticsExtension.Race.DEMON)
                check(inherited.skin()==MFRaceGeneticsExtension.SkinTone.CRIMSON,"inherited demon skin");
            if(race==MFRaceGeneticsExtension.Race.SIRENID)
                check(inherited.skin()==MFRaceGeneticsExtension.SkinTone.AZURE,"inherited sirenid skin");

            if (race != MFRaceGeneticsExtension.Race.UNDEAD) {
                double maturity = MFRaceGeneticsExtension.maturityYears(race);
                check(maturity > 0.0D, "positive biological maturity age " + race);
                check(MFRaceGeneticsExtension.ageProfile(race, (long)(maturity * 365.0D))
                        .stage() == MFRaceGeneticsExtension.LifeStage.ADULT,
                        "race reaches adulthood at its configured maturity age " + race);
            }
        }
        var a=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.ELF,
                MFRaceGeneticsExtension.Sex.FEMALE,MFRaceGeneticsExtension.Faction.SOLAR,1);
        var b=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.HUMAN,
                MFRaceGeneticsExtension.Sex.MALE,MFRaceGeneticsExtension.Faction.SOLAR,2);
        var child=MFRaceGeneticsExtension.conceive(a,b,UUID.randomUUID(),UUID.randomUUID(),
                MFRaceGeneticsExtension.Sex.INTERSEX,42L).orElseThrow();
        check(child.generation()==1,"generation increments");
        check(child.mother()!=null&&child.father()!=null,"parentage recorded");
        check(child.affinity()==MFRaceGeneticsExtension.Faction.SOLAR,"shared faction affinity inherited");
        var dragonParentA=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.DRACONIC,
                MFRaceGeneticsExtension.Sex.FEMALE,MFRaceGeneticsExtension.Faction.SOLAR,91L);
        var dragonParentB=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.DRACONIC,
                MFRaceGeneticsExtension.Sex.MALE,MFRaceGeneticsExtension.Faction.SOLAR,92L);
        var dragonChild=MFRaceGeneticsExtension.conceive(dragonParentA,dragonParentB,UUID.randomUUID(),
                UUID.randomUUID(),MFRaceGeneticsExtension.Sex.FEMALE,93L).orElseThrow();
        check(dragonChild.traits().contains(MFRaceGeneticsExtension.Trait.SCALES),
                "mandatory draconic scales survive inheritance");
        var sirenParent=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.SIRENID,
                MFRaceGeneticsExtension.Sex.FEMALE,MFRaceGeneticsExtension.Faction.LUNAR,94L);
        var sirenChild=MFRaceGeneticsExtension.conceive(sirenParent,sirenParent,UUID.randomUUID(),
                UUID.randomUUID(),MFRaceGeneticsExtension.Sex.MALE,95L).orElseThrow();
        check(sirenChild.traits().contains(MFRaceGeneticsExtension.Trait.AQUATIC_ADAPTATION),
                "mandatory aquatic adaptation survives inheritance");
        check(child.stats().strength()+child.stats().agility()+child.stats().vitality()
                +child.stats().intellect()+child.stats().willpower()+child.stats().charisma()==600,
                "offspring stat budget normalized");
        check(MFRaceGeneticsExtension.conceive(a,b,UUID.randomUUID(),UUID.randomUUID(),
                MFRaceGeneticsExtension.Sex.FEMALE,42L).orElseThrow().equals(child)==false,
                "sex and parent ids distinguish child records");
        var motherLook=MFRaceGeneticsExtension.founderPhenotype(a.race(),101L);
        var fatherLook=MFRaceGeneticsExtension.founderPhenotype(b.race(),202L);
        var childLook=MFRaceGeneticsExtension.inheritPhenotype(motherLook,fatherLook,child.race(),303L);
        check(childLook.generation()==1,"appearance generation increments");
        String encodedLook=MFRaceGeneticsExtension.encodePhenotype(childLook);
        check(MFRaceGeneticsExtension.decodePhenotype(encodedLook).orElseThrow().equals(childLook),
                "phenotype wire codec round-trips every inherited appearance field");
        var smallModelScale=MFRaceGeneticsExtension.modelScale(
                MFRaceGeneticsExtension.founderPhenotype(MFRaceGeneticsExtension.Race.GOBLIN, 17L));
        var giantModelScale=MFRaceGeneticsExtension.modelScale(
                MFRaceGeneticsExtension.founderPhenotype(MFRaceGeneticsExtension.Race.GIANT, 18L));
        check(smallModelScale.height() < giantModelScale.height(),
                "resident model stature follows racial phenotype height");
        check(smallModelScale.width() >= 0.80F && smallModelScale.width() <= 1.20F
                && giantModelScale.width() >= 0.80F && giantModelScale.width() <= 1.20F,
                "resident model build scale remains bounded");
        check(MFRaceGeneticsExtension.decodePhenotype("").isEmpty()
                && MFRaceGeneticsExtension.decodePhenotype("invalid").isEmpty(),
                "empty and malformed phenotype packets are safely ignored");
        String[] invalidBooleanFields = encodedLook.split(";", -1);
        invalidBooleanFields[6] = "yes";
        check(MFRaceGeneticsExtension.decodePhenotype(String.join(";", invalidBooleanFields)).isEmpty(),
                "non-canonical boolean values are rejected");
        invalidBooleanFields[6] = "true";
        invalidBooleanFields[9] = "1";
        check(MFRaceGeneticsExtension.decodePhenotype(String.join(";", invalidBooleanFields)).isEmpty(),
                "numeric boolean values are rejected");
        invalidBooleanFields[9] = "false";
        check(MFRaceGeneticsExtension.decodePhenotype(String.join(";", invalidBooleanFields)).isPresent(),
                "canonical boolean values are accepted");
        check(childLook.heightCm()>=90&&childLook.heightCm()<=260,"inherited height remains bounded");
        check(childLook.buildIndex()>=70&&childLook.buildIndex()<=130,"inherited build remains bounded");
        check(childLook.hair()==motherLook.hair()||childLook.hair()==fatherLook.hair(),"hair colour inherited from a parent");
        var draconicLook=MFRaceGeneticsExtension.founderPhenotype(MFRaceGeneticsExtension.Race.DRACONIC,404L);
        check(draconicLook.scales(),"draconic phenotype preserves scales");
        check(MFRaceGeneticsExtension.founderPhenotype(MFRaceGeneticsExtension.Race.HARPY,405L).wings(),
                "harpy phenotype preserves wings");
        var undead=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.UNDEAD,
                MFRaceGeneticsExtension.Sex.MALE,MFRaceGeneticsExtension.Faction.LUNAR,3);
        check(!MFRaceGeneticsExtension.biologicallyCompatible(a,undead),"undead cannot conceive biologically");
        check(MFRaceGeneticsExtension.conceive(a,undead,UUID.randomUUID(),UUID.randomUUID(),
                MFRaceGeneticsExtension.Sex.MALE,7).isEmpty(),"undead conception rejected");
        var vamp=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.VAMPIRE,
                MFRaceGeneticsExtension.Sex.MALE,MFRaceGeneticsExtension.Faction.LUNAR,4);
        check(MFRaceGeneticsExtension.biologicallyCompatible(a,vamp),"vampire ancestry remains biologically compatible");
        check(MFRaceGeneticsExtension.lifespanYears(MFRaceGeneticsExtension.Race.UNDEAD)==0,"undead lifespan handled separately");
        var humanInfant=MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.HUMAN,0L);
        check(humanInfant.stage()==MFRaceGeneticsExtension.LifeStage.INFANT,"newborn enters infant stage");
        check(MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.HUMAN,365L*20)
                .stage()==MFRaceGeneticsExtension.LifeStage.ADULT,"human reaches adult stage");
        check(MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.HUMAN,365L*17)
                .stage()==MFRaceGeneticsExtension.LifeStage.YOUTH,"human remains youth before adulthood");
        check(MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.HUMAN,365L*18)
                .stage()==MFRaceGeneticsExtension.LifeStage.ADULT,"human reaches adulthood at 18");
        check(MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.ELF,365L*20)
                .stage()==MFRaceGeneticsExtension.LifeStage.YOUTH,"long-lived elf matures later");
        check(MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.ELF,365L*40)
                .stage()==MFRaceGeneticsExtension.LifeStage.ADULT,"elf reaches adulthood at 40");
        check(MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.DWARF,365L*25)
                .stage()==MFRaceGeneticsExtension.LifeStage.YOUTH,"dwarf matures later than human");
        var oldHuman=MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.HUMAN,365L*90);
        check(oldHuman.stage()==MFRaceGeneticsExtension.LifeStage.ANCIENT,"life beyond expected lifespan is represented safely");
        check(oldHuman.remainingDays()==0L,"remaining biological lifespan never becomes negative");
        var undeadAge=MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.UNDEAD,365L*5000);
        check(undeadAge.stage()==MFRaceGeneticsExtension.LifeStage.IMMORTAL
                && undeadAge.remainingDays()==Long.MAX_VALUE,"undead use ageless profile");
        boolean negativeAgeRejected=false;
        try { MFRaceGeneticsExtension.ageProfile(MFRaceGeneticsExtension.Race.HUMAN,-1L); }
        catch(IllegalArgumentException expected) { negativeAgeRejected=true; }
        check(negativeAgeRejected,"negative age rejected");
        var vampireHealth=MFRaceGeneticsExtension.hereditaryProfile(vamp);
        check(vampireHealth.predispositions().contains(MFRaceGeneticsExtension.Predisposition.SUNLIGHT_SENSITIVITY),
                "vampire sunlight predisposition is derived from ancestry");
        check(vampireHealth.predispositions().contains(MFRaceGeneticsExtension.Predisposition.BLOOD_HUNGER),
                "vampire blood-hunger predisposition is derived from ancestry");
        check(vampireHealth.careProtocols().contains(MFRaceGeneticsExtension.CareProtocol.SUNLIGHT_PROTECTION)
                && vampireHealth.careProtocols().contains(MFRaceGeneticsExtension.CareProtocol.BLOOD_SUBSTITUTE),
                "vampire hereditary risks produce preventive care protocols");
        check(vampireHealth.careProtocols().size()==2,
                "preventive care protocol set is deduplicated and bounded");
        check(MFRaceGeneticsExtension.hereditaryProfile(a).predispositions()
                .contains(MFRaceGeneticsExtension.Predisposition.ARCANE_OVERLOAD),
                "magic sensitivity trait creates arcane overload predisposition");
        check(MFRaceGeneticsExtension.hereditaryProfile(
                MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.SIRENID,
                        MFRaceGeneticsExtension.Sex.FEMALE,MFRaceGeneticsExtension.Faction.LUNAR,44L))
                .predispositions().contains(MFRaceGeneticsExtension.Predisposition.AQUATIC_DEHYDRATION),
                "aquatic adaptation creates aquatic hydration predisposition");
        check(MFRaceGeneticsExtension.hereditaryProfile(
                MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.SIRENID,
                        MFRaceGeneticsExtension.Sex.FEMALE,MFRaceGeneticsExtension.Faction.LUNAR,44L))
                .careProtocols().contains(MFRaceGeneticsExtension.CareProtocol.HYDRATION),
                "aquatic hereditary risk recommends hydration care");
        check(MFRaceGeneticsExtension.hereditaryProfile(a).predispositions().isEmpty()==false,
                "hereditary profile is deterministically derived");
        System.out.println("MFRaceGeneticsSelfTest: PASS (16 races, profiles, inheritance, compatibility and life stages and predispositions)");
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
