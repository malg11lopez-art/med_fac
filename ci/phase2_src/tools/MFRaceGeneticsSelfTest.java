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
        check(child.stats().strength()+child.stats().agility()+child.stats().vitality()
                +child.stats().intellect()+child.stats().willpower()+child.stats().charisma()==600,
                "offspring stat budget normalized");
        check(MFRaceGeneticsExtension.conceive(a,b,UUID.randomUUID(),UUID.randomUUID(),
                MFRaceGeneticsExtension.Sex.FEMALE,42L).orElseThrow().equals(child)==false,
                "sex and parent ids distinguish child records");
        var undead=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.UNDEAD,
                MFRaceGeneticsExtension.Sex.MALE,MFRaceGeneticsExtension.Faction.LUNAR,3);
        check(!MFRaceGeneticsExtension.biologicallyCompatible(a,undead),"undead cannot conceive biologically");
        check(MFRaceGeneticsExtension.conceive(a,undead,UUID.randomUUID(),UUID.randomUUID(),
                MFRaceGeneticsExtension.Sex.MALE,7).isEmpty(),"undead conception rejected");
        var vamp=MFRaceGeneticsExtension.founder(MFRaceGeneticsExtension.Race.VAMPIRE,
                MFRaceGeneticsExtension.Sex.MALE,MFRaceGeneticsExtension.Faction.LUNAR,4);
        check(MFRaceGeneticsExtension.biologicallyCompatible(a,vamp),"vampire ancestry remains biologically compatible");
        check(MFRaceGeneticsExtension.lifespanYears(MFRaceGeneticsExtension.Race.UNDEAD)==0,"undead lifespan handled separately");
        System.out.println("MFRaceGeneticsSelfTest: PASS (16 races, profiles, inheritance, compatibility)");
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
