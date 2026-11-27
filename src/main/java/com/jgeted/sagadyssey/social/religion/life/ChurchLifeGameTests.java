package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.gametest.PortedGameTests.*;

import com.jgeted.sagadyssey.core.MinecraftApi;
import net.minecraft.core.UUIDUtil;

import com.jgeted.sagadyssey.knowledge.*;
import com.jgeted.sagadyssey.npc.brain.execution.*;
import com.jgeted.sagadyssey.npc.brain.persistence.NpcBehaviorMode;
import com.jgeted.sagadyssey.npc.entity.*;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.credit.CreditLedgerData;
import com.jgeted.sagadyssey.social.credit.CreditPurpose;
import com.jgeted.sagadyssey.social.credit.CreditService;
import com.jgeted.sagadyssey.social.credit.EstateCreditSettlement;
import com.jgeted.sagadyssey.social.credit.EstateCreditSettlement.Kind;
import com.jgeted.sagadyssey.social.credit.InKindCreditService;
import com.jgeted.sagadyssey.social.institution.*;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.household.HouseholdRole;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.religion.*;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.rights.*;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.ExpectedRevision;
import com.jgeted.sagadyssey.worldsim.transfer.TransferEndpoint;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import com.jgeted.sagadyssey.worldsim.transfer.TransferService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("sagadyssey") @PrefixGameTestTemplate(false)
@net.neoforged.fml.common.EventBusSubscriber(modid="sagadyssey")
public final class ChurchLifeGameTests {
    private static CompoundTag previous;
    @net.neoforged.bus.api.SubscribeEvent public static void checkpoint(net.neoforged.neoforge.event.server.ServerStartedEvent e){if(!(e.getServer() instanceof GameTestServer))return;previous=null;long last=ChurchLifeData.get(e.getServer()).activities().stream().mapToLong(ChurchActivity::updated).max().orElse(0);e.getServer().getWorldData().overworldData().setGameTime(Math.max(e.getServer().overworld().getGameTime(),last+1));
        if (Set.of("verify", "debt-verify", "intestate-verify", "division-verify", "division-receipt",
                "cross-household-verify", "minor-verify", "institution-debt-verify", "credit-verify", "reading-verify")
                .contains(System.getProperty("sagadyssey.testament.restart", "")))
            restoreTestamentClock(e.getServer());
        if(!Boolean.getBoolean("sagadyssey.phase4.requireRestart"))return;
        try{previous=NbtIo.readCompressed(e.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("phase8-restart-checkpoint.nbt"),NbtAccounter.unlimitedHeap());e.getServer().getWorldData().overworldData().setGameTime(Math.max(e.getServer().overworld().getGameTime(),previous.getLongOr("Time", 0L)+1));}catch(Exception x){throw new IllegalStateException("phase8 mandatory previous-process checkpoint",x);}}
    @BeforeBatch(batch="phase8") public static void day(ServerLevel l){l.setDayTime(1000);for(var a:ChurchLifeData.get(l.getServer()).activities())if(!a.stage().closed()&&(previous==null||!a.id().equals(previous.read("Activity", UUIDUtil.CODEC).orElseThrow())))ChurchLifeService.cancel(l.getServer(),a,"previous isolated fixture retired");}
    @BeforeBatch(batch="phase8_restart") public static void restartDay(ServerLevel l){l.setDayTime(1000);}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=700)
    public static void actualAssemblyRequiresConsentAndReleasesVenue(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var a=schedule(h,f,ChurchActivity.Kind.RITE,null,List.of(f.guest()),1,500);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());
        h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"real completed assembly: "+d.activity(a.id()));h.assertTrue(d.record(a.id()).author().equals(f.host().getCharacterId()),"specific host authored source");h.assertTrue(d.venueFree(new ChurchActivity(UUID.randomUUID(),a.temple(),a.kind(),a.venue(),null,null,a.invited(),Set.of(),1,a.scheduled(),a.deadline(),20,null,ChurchActivity.Stage.PLANNED,0,0,a.scheduled(),0,"next")),"terminal venue released");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void invitationWithoutConsentCannotCountAsAttendance(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var a=schedule(h,f,ChurchActivity.Kind.RITE,null,List.of(f.guest()),1,300);h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.CANCELLED,"missing consent eventually cancelled");h.assertTrue(d.findRecord(a.id())==null,"no completed rite record");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void absentHostCannotBeReplacedByOfflineTimer(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);f.host().setCommand(NpcCommand.STAY);var a=schedule(h,f,ChurchActivity.Kind.RITE,null,List.of(f.guest()),1,300);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());h.succeedWhen(()->h.assertTrue(ChurchLifeData.get(MinecraftApi.server(f.host())).activity(a.id()).stage()==ChurchActivity.Stage.CANCELLED,"no host, no ritual"));}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void damagedVenueCannotProduceACompletedRite(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);h.setBlock(14,1,6,Blocks.STONE);var a=schedule(h,f,ChurchActivity.Kind.RITE,null,List.of(f.guest()),1,300);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());h.succeedWhen(()->h.assertTrue(ChurchLifeData.get(MinecraftApi.server(f.host())).activity(a.id()).stage()==ChurchActivity.Stage.CANCELLED,"real unusable venue blocks assembly"));}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=700)
    public static void lessonChangesOnlyPresentStudentKnowledge(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var source=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);var remote=npc(h,new BlockPos(30,1,7),false);var a=schedule(h,f,ChurchActivity.Kind.LESSON,source.id(),List.of(f.guest(),remote),1,500);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());
        h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"lesson actually completed: "+d.activity(a.id()));var k=KnowledgeStateData.get(MinecraftApi.server(f.host()));h.assertTrue(k.beliefsAbout(f.guest().getCharacterId(),f.temple().id()).stream().anyMatch(b->b.provenanceChain().contains(source.id())&&b.displayValue().contains("具体的灌溉知识")),"student acquired specific document-sourced belief");h.assertTrue(k.beliefsAbout(remote.getCharacterId(),f.temple().id()).isEmpty(),"absent person learns nothing");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void confidentialTextCannotBeTurnedIntoPublicLesson(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var source=source(h,f,ChurchRecord.Access.CONFIDENTIAL);boolean blocked=false;try{schedule(h,f,ChurchActivity.Kind.LESSON,source.id(),List.of(f.guest()),1,500);}catch(IllegalStateException expected){blocked=true;}h.assertTrue(blocked,"no secret disclosure through teaching");h.assertTrue(!ChurchLifeService.canRead(MinecraftApi.server(f.host()),source,f.guest().getCharacterId()),"unknown guest cannot read confidential text");h.succeed();}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=700)
    public static void copyingConsumesRealPaperInkLeatherAndProducesIdentifiableBook(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var source=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);materials(f.box());var a=schedule(h,f,ChurchActivity.Kind.COPY,source.id(),List.of(),0,500);
        h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"real copy: "+d.activity(a.id()));h.assertTrue(count(f.box(),"paper")==3&&count(f.box(),"ink_sac")==1&&count(f.box(),"leather")==1,"materials consumed exactly once");var r=d.record(a.id());h.assertTrue(r.source().equals(source.id())&&ChurchLifeService.physicalPresent(MinecraftApi.server(f.host()),r),"real output with author/source identity");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=900)
    public static void fullArchiveDefersWithoutConsumingThenCompletesOnce(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var source=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);materials(f.box());for(int i=4;i<27;i++)f.box().setItem(i,new ItemStack(Items.COBBLESTONE,64));var a=schedule(h,f,ChurchActivity.Kind.COPY,source.id(),List.of(),0,700);
        h.runAtTickTime(200,()->{h.assertTrue(count(f.box(),"paper")==6&&count(f.box(),"ink_sac")==2,"full output must not consume inputs");f.box().setItem(26,ItemStack.EMPTY);});h.succeedWhen(()->h.assertTrue(ChurchLifeData.get(MinecraftApi.server(f.host())).activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED&&count(f.box(),"paper")==3,"same labor/batch after capacity recovery"));}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void revocationStopsCopyAndReleasesMaterialPromises(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var source=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);materials(f.box());var a=schedule(h,f,ChurchActivity.Kind.COPY,source.id(),List.of(),0,500);
        h.runAtTickTime(25,()->InstitutionData.get(MinecraftApi.server(f.host())).revokeOffice(f.office().id()));h.succeedWhen(()->{h.assertTrue(ChurchLifeData.get(MinecraftApi.server(f.host())).activity(a.id()).stage()==ChurchActivity.Stage.CANCELLED,"revoke cancels unfinished copy");h.assertTrue(count(f.box(),"paper")==6&&RightsStateData.get(MinecraftApi.server(f.host())).reservationsForToken("production:"+a.id(),h.getLevel().getGameTime()).isEmpty(),"stock and reservations correct");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=850)
    public static void marriageRequiresBothConsentsWithoutForcingFamilyTruth(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var other=npc(h,new BlockPos(15,1,8),false);materials(f.box());var a=schedule(h,f,ChurchActivity.Kind.MARRIAGE,null,List.of(f.guest(),other),2,700);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());
        h.runAtTickTime(120,()->{h.assertTrue(ChurchLifeData.get(MinecraftApi.server(f.host())).activity(a.id()).work()==0,"one consent cannot start ceremony");ChurchLifeService.consent(MinecraftApi.server(other),a.id(),other);});h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"both consented and physically present");h.assertTrue(d.record(a.id()).access()==ChurchRecord.Access.PARTY_ONLY&&d.record(a.id()).text().contains("另行依法确认"),"ceremony record not forced civil marriage");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void consentingVisitDoesNotMagicallyHeal(GameTestHelper h){var f=fixture(h,TempleRecord.Role.COMMUNITY_RELIGIOUS);f.guest().setHealth(10);long now=h.getLevel().getGameTime();var a=ChurchLifeService.schedule(MinecraftApi.server(f.host()),UUID.randomUUID(),f.temple(),ChurchActivity.Kind.VISIT,f.temple().counter(),f.guest().getCharacterId(),null,List.of(f.guest().getCharacterId()),1,now,now+500,40);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"actual visit");h.assertTrue(f.guest().getHealth()<=10&&d.record(a.id()).access()==ChurchRecord.Access.PARTY_ONLY,"no heal or public health exposure");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=700)
    public static void watchmanRepairsActualMissingSupportWithOwnedMaterial(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CHAPEL_WATCHMAN);h.setBlock(14,0,6,Blocks.AIR);f.box().setItem(0,new ItemStack(Items.COBBLESTONE,2));var a=schedule(h,f,ChurchActivity.Kind.MAINTENANCE,null,List.of(),0,500);h.succeedWhen(()->{h.assertTrue(ChurchLifeData.get(MinecraftApi.server(f.host())).activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"actual maintenance");h.assertBlockPresent(Blocks.COBBLESTONE,new BlockPos(14,0,6));h.assertTrue(count(f.box(),"cobblestone")==1,"one physical repair material consumed");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void watchCreatesObservedRecordNotAnOmniscientCrimeVerdict(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CHAPEL_WATCHMAN);var a=schedule(h,f,ChurchActivity.Kind.WATCH,null,List.of(),0,500);h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED&&d.record(a.id()).text().contains("没有由后台全知"),"finite actual watch duty");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=1300)
    public static void threeScheduledRitesHaveFiniteSeatsAndDistinctRecords(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var s=MinecraftApi.server(f.host());var d=ChurchLifeData.get(s);long now=h.getLevel().getGameTime();d.put(new ChurchLifeData.Calendar(UUID.randomUUID(),f.temple().id(),f.temple().counter(),List.of(f.guest().getCharacterId()),1,220,now+20,0,3));
        h.succeedWhen(()->{for(var a:d.activities())if(a.temple().equals(f.temple().id())&&!a.stage().closed()&&!a.consent().contains(f.guest().getCharacterId()))ChurchLifeService.consent(s,a.id(),f.guest());h.assertTrue(d.activities().stream().filter(a->a.temple().equals(f.temple().id())&&a.stage()==ChurchActivity.Stage.COMPLETED).count()==3,"three distinct finite scheduled activities");h.assertTrue(d.records().stream().filter(r->r.temple().equals(f.temple().id())).count()==3,"not perpetual performance or duplicated settlement");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=1100)
    public static void plannedAttendeeActuallyWalksFromBeyondTwentyBlocks(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);f.guest().discard();var guest=npc(h,new BlockPos(38,1,6),true);long now=h.getLevel().getGameTime();var a=schedule(h,f,ChurchActivity.Kind.RITE,null,List.of(guest),1,900);ChurchLifeData.get(MinecraftApi.server(guest)).put(a.accept(guest.getCharacterId()));double initial=guest.getX();h.succeedWhen(()->{h.assertTrue(ChurchLifeData.get(MinecraftApi.server(guest)).activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"long-range actual attendee");h.assertTrue(initial-guest.getX()>18,"attendee walked, not remote ritual credit");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void funeralWithoutReportDoesNotReadGlobalCharacterTruth(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);materials(f.box());long now=h.getLevel().getGameTime();var a=ChurchLifeService.schedule(MinecraftApi.server(f.host()),UUID.randomUUID(),f.temple(),ChurchActivity.Kind.FUNERAL,f.temple().counter(),UUID.randomUUID(),null,List.of(f.guest().getCharacterId()),1,now,now+300,40);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());h.succeedWhen(()->h.assertTrue(ChurchLifeData.get(MinecraftApi.server(f.host())).activity(a.id()).stage()==ChurchActivity.Stage.CANCELLED&&count(f.box(),"paper")==6,"no known report, no paper use or invented funeral"));}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void reportedFuneralIsEvidenceNotAForcedDeathOrBurial(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);materials(f.box());UUID subject=f.guest().getCharacterId();long now=h.getLevel().getGameTime();KnowledgeStateData.get(MinecraftApi.server(f.host())).testimony(f.host().getCharacterId(),subject,new FactKey(subject,"church.death_report",""),"a fallible explicit death report",PrecisionBand.CATEGORY,.6,now,0,DisclosurePolicy.PRIVATE);var a=ChurchLifeService.schedule(MinecraftApi.server(f.host()),UUID.randomUUID(),f.temple(),ChurchActivity.Kind.FUNERAL,f.temple().counter(),subject,null,List.of(subject),1,now,now+500,40);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"report-based funeral actually held");h.assertTrue(f.guest().isAlive()&&CharacterRegistryData.get(MinecraftApi.server(f.host())).byId(subject).alive()&&d.record(a.id()).text().contains("未凭此核实死亡"),"fallible report is not registry truth or burial");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void newChurchCommandParsesNamespaceAndQuotedSelectors(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var source=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);var s=MinecraftApi.server(f.host());var p=f.temple().counter();s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"saga church schedule "+f.temple().id()+" LESSON "+p.getX()+" "+p.getY()+" "+p.getZ()+" none "+source.id()+" "+f.guest().getUUID()+" 1 20 500 40");h.assertTrue(ChurchLifeData.get(s).activities().stream().anyMatch(a->a.temple().equals(f.temple().id())&&source.id().equals(a.source())),"actual Brigadier schedule accepted full UUIDs, source and coordinates");h.succeed();}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void localHouseholdCompactRequiresBothCurrentRepresentatives(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var s=MinecraftApi.server(f.host());var inst=InstitutionData.get(s);ChapelBootstrapService.appoint(s,f.temple(),SubjectRef.institution(f.temple().id()),f.host(),TempleRecord.Role.TEMPLE_REPRESENTATIVE);var family=com.jgeted.sagadyssey.social.household.HouseholdData.get(s).create("local family",f.temple().alms().dimension(),inst.institution(f.temple().id()).settlementId(),f.guest().getCharacterId(),f.temple().counter(),h.getLevel().getGameTime());
        var c=ChurchLifeService.propose(s,UUID.randomUUID(),f.temple(),SubjectRef.household(family.id()),f.guest(),h.getLevel().getGameTime()+1000,"双方协作维护步道，家庭自愿参与");ChurchLifeService.sign(s,c.id(),f.host(),true);h.assertTrue(!ChurchLifeData.get(s).compact(c.id()).active(h.getLevel().getGameTime()),"one signature not agreement");ChurchLifeService.sign(s,c.id(),f.guest(),false);h.assertTrue(ChurchLifeData.get(s).compact(c.id()).active(h.getLevel().getGameTime())&&ChurchLifeData.get(s).record(c.id()).parties().contains(f.guest().getCharacterId()),"actual head and church representative consent, local scoped record");h.succeed();}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void specificChurchRecordCanBeChallengedInLocalForum(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var r=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);var s=MinecraftApi.server(f.host());var inst=InstitutionData.get(s);UUID court=UUID.randomUUID();InstitutionService.establish(inst,RightsStateData.get(s),court,"Local council",InstitutionKind.SETTLEMENT_COUNCIL,inst.institution(f.temple().id()).settlementId(),UUID.randomUUID(),SubjectRef.character(f.guest().getCharacterId()),Set.of(OfficeAuthority.ADJUDICATE),h.getLevel().getGameTime(),"local forum");
        var dispute=ChurchLifeService.complain(s,f.host(),r.id(),court,"教材内容疑有偏袒，应审查原书及作者");var replay=ChurchLifeService.complain(s,f.host(),r.id(),court,"教材内容疑有偏袒，应审查原书及作者");h.assertTrue(dispute.id().equals(replay.id())&&dispute.evidence().size()==1&&dispute.evidence().getFirst().recordId().equals(r.id()),"one scoped evidence reference, not reputation delta or automatic conviction");h.succeed();}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=500)
    public static void savesOriginalScribeLaborAndMaterialsForNewProcess(GameTestHelper h){
        if (Boolean.getBoolean("sagadyssey.phase4.requireRestart")) {
            h.assertTrue(previous != null, "the restart run keeps the original test checkpoint");
            h.succeed();
            return;
        }
        int shift=16384;var start=h.absolutePos(new BlockPos(shift,1,shift));force(h.getLevel(),start,start.offset(40,0,12));var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER,shift);var r=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);materials(f.box());long now=h.getLevel().getGameTime();
        // The paired fixture waits through other batches in this shared world's clock before resuming.
        var a=ChurchLifeService.schedule(MinecraftApi.server(f.host()),UUID.randomUUID(),f.temple(),ChurchActivity.Kind.COPY,f.temple().counter(),null,r.id(),List.of(),0,now,now+72_000,240);
        h.runAtTickTime(100,()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));h.assertTrue(d.activity(a.id()).work()>0&&d.activity(a.id()).work()<240,"original partial real labor");f.host().setCommand(NpcCommand.STAY);NpcBrainRuntime.cancel(f.host(),PlanCancellationReason.MANUAL,"park original scribe checkpoint");var tag=new CompoundTag();tag.store("Host", UUIDUtil.CODEC,f.host().getUUID());tag.store("Activity", UUIDUtil.CODEC,a.id());tag.store("Temple", UUIDUtil.CODEC,f.temple().id());tag.putLong("Position",f.host().blockPosition().asLong());tag.putLong("Time",h.getLevel().getGameTime());tag.putInt("Work",d.activity(a.id()).work());
            try{NbtIo.writeCompressed(tag,MinecraftApi.server(f.host()).getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("phase8-restart-checkpoint.nbt"));MinecraftApi.server(f.host()).saveEverything(true,true,true);h.succeed();}catch(Exception x){throw new IllegalStateException("stage8 checkpoint save",x);}});}
    @GameTest(template="fieldwork_empty",batch="phase8_restart",timeoutTicks=1800)
    public static void mandatoryNewProcessResumesOriginalScribeWithoutDuplicateCopy(GameTestHelper h){if(!Boolean.getBoolean("sagadyssey.phase4.requireRestart")){h.succeed();return;}h.assertTrue(previous!=null,"original stage8 checkpoint required");var pos=BlockPos.of(previous.getLongOr("Position", 0L));force(h.getLevel(),pos.offset(-16,0,-16),pos.offset(40,0,16));boolean[] resumed={false};h.succeedWhen(()->{var host=(NpcBase)h.getLevel().getEntity(previous.read("Host", UUIDUtil.CODEC).orElseThrow());h.assertTrue(host!=null,"same original scribe body loaded from disk");var d=ChurchLifeData.get(MinecraftApi.server(host));var a=d.activity(previous.read("Activity", UUIDUtil.CODEC).orElseThrow());var t=ReligionData.get(MinecraftApi.server(host)).temple(previous.read("Temple", UUIDUtil.CODEC).orElseThrow());var box=SupplyFlowService.container(MinecraftApi.server(host),t.treasury());
            if(!resumed[0]){h.assertTrue(a.work()==previous.getIntOr("Work", 0)&&count(box,"paper")==6,"saved actual partial progress and original materials");host.setCommand(NpcCommand.WORK);resumed[0]=true;}
            h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED&&count(box,"paper")==3&&count(box,"ink_sac")==1&&count(box,"leather")==1,"one manuscript after true process restart");h.assertTrue(ChurchLifeService.physicalPresent(MinecraftApi.server(host),d.record(a.id())),"same identifiable output book");});}
    @GameTest(template = "fieldwork_empty", batch = "phase8", timeoutTicks = 80)
    public static void readingAndListeningHaveSeparateRequirements(GameTestHelper h) {
        var f = fixture(h, TempleRecord.Role.SCRIBE_TEACHER);
        var server = h.getLevel().getServer();
        var languages = com.jgeted.sagadyssey.social.language.SocialLanguageData.get(server);
        var latin = com.jgeted.sagadyssey.social.language.SocialLanguageData.Language.LATIN;
        var vernacular = com.jgeted.sagadyssey.social.language.SocialLanguageData.Language.VERNACULAR;
        var speaker = f.host().getCharacterId();
        var listener = f.guest().getCharacterId();
        var counter = f.temple().counter();
        f.host().setPos(counter.getX() + 1.5, counter.getY(), counter.getZ() + 0.5);
        f.guest().setPos(counter.getX() + 0.5, counter.getY(), counter.getZ() + 1.5);
        languages.set(speaker, latin, new com.jgeted.sagadyssey.social.language.SocialLanguageData.Skills(2, 2, 3, 2));
        var document = new ChurchRecord(UUID.randomUUID(), f.temple().id(), null, null, speaker,
                f.temple().treasury().containerId(), h.getLevel().getGameTime(), "A local notice",
                "Visitors should meet at the chapel", ChurchRecord.Access.PUBLIC_TEXT, Set.of(), 0.9,
                null, "church.source_text", latin);
        ChurchLifeData.get(server).put(document);
        h.assertTrue(ChurchLifeService.canRead(server, document, speaker), "A literate speaker can read the record");
        h.assertTrue(!ChurchLifeService.canRead(server, document, listener), "Public access does not grant Latin literacy");
        ChurchLifeService.learn(server, listener, document);
        var knowledge = KnowledgeStateData.get(server);
        h.assertTrue(knowledge.beliefsAbout(listener, document.temple()).isEmpty(), "The direct learning path also checks literacy");
        try {
            ChurchLifeService.requestReading(server, document.id(), f.host(), f.guest(), latin);
            h.fail("A scribe cannot supply a translation in a language the requester cannot follow");
        } catch (IllegalStateException expected) {
            h.assertTrue(knowledge.beliefsAbout(listener, document.temple()).isEmpty(),
                    "An unsuccessful request cannot supply the document contents");
        }
        h.assertTrue(blockedEstate(() -> ChurchLifeService.requestReading(server, document.id(), f.host(), f.guest(), vernacular)),
                "a missing rendition is not replaced with the original foreign text");
        var translation = new ChurchTranslations.Text("教区告示", "来访者请在教区小堂集合。");
        ChurchLifeData.get(server).putTranslation(new ChurchTranslations.Translation(
                new ChurchTranslations.Key(document.id(), vernacular), speaker, h.getLevel().getGameTime(), translation));
        ChurchLifeService.requestReading(server, document.id(), f.host(), f.guest(), vernacular);
        var acquired = knowledge.beliefsAbout(listener, document.temple()).getFirst();
        h.assertTrue(acquired.provenanceChain().equals(List.of(document.id(), speaker))
                && acquired.source() == com.jgeted.sagadyssey.knowledge.KnowledgeSourceKind.TESTIMONY
                && acquired.displayValue().equals(translation.body()),
                "A translated reading preserves the reader and the original document");
        h.assertTrue(!languages.forPerson(listener, latin).reads(), "Hearing a reading does not grant literacy");
        var distant = npc(h, new BlockPos(36, 1, 10), false);
        var near = npc(h, new BlockPos(16, 1, 7), false);
        near.setPos(counter.getX() + 4.5, counter.getY(), counter.getZ() + 0.5);
        languages.set(listener, vernacular, new com.jgeted.sagadyssey.social.language.SocialLanguageData.Skills(0, 0, 2, 2));
        ChurchLifeService.announce(server, document.id(), f.host(), vernacular);
        h.assertTrue(!knowledge.beliefsAbout(near.getCharacterId(), document.temple()).isEmpty(),
                "A nearby listener who understands the language heard the public notice");
        h.assertTrue(knowledge.beliefsAbout(distant.getCharacterId(), document.temple()).isEmpty(),
                "A public notice does not teach distant residents");
        h.succeed();
    }

    @GameTest(template = "fieldwork_empty", batch = "phase8", timeoutTicks = 700)
    public static void completedLessonSupportsOneLocalApprenticeQualification(GameTestHelper h) {
        var f = fixture(h, TempleRecord.Role.SCRIBE_TEACHER);
        var server = h.getLevel().getServer();
        var institutions = InstitutionData.get(server);
        var teacher = SubjectRef.character(f.host().getCharacterId());
        var student = SubjectRef.character(f.guest().getCharacterId());
        var guild = InstitutionService.establish(institutions, RightsStateData.get(server), UUID.randomUUID(),
                "Local scribes", InstitutionKind.CRAFT_GUILD, institutions.institution(f.temple().id()).settlementId(),
                UUID.randomUUID(), teacher, Set.of(OfficeAuthority.CERTIFY_CRAFT),
                h.getLevel().getGameTime(), "Local apprentice instruction");
        institutions.addMembership(new InstitutionMembership(UUID.randomUUID(), guild.id(), student,
                MembershipRank.APPRENTICE, 50, h.getLevel().getGameTime(), true, "Scribal apprentice"));
        var languages = com.jgeted.sagadyssey.social.language.SocialLanguageData.get(server);
        var vernacular = com.jgeted.sagadyssey.social.language.SocialLanguageData.Language.VERNACULAR;
        languages.set(student.id(), vernacular,
                new com.jgeted.sagadyssey.social.language.SocialLanguageData.Skills(3, 3, 1, 0));
        var source = source(h, f, ChurchRecord.Access.PUBLIC_TEXT);
        var lesson = schedule(h, f, ChurchActivity.Kind.LESSON, source.id(), List.of(f.guest()), 1, 500);
        ChurchLifeService.consent(server, lesson.id(), f.guest());
        try {
            com.jgeted.sagadyssey.social.guild.GuildService.certifyScribeApprentice(server, guild.id(),
                    teacher.id(), student.id(), lesson.id(), h.getLevel().getGameTime());
            h.fail("An appointment alone must not certify an apprentice");
        } catch (IllegalStateException expected) {
            // The same request can be retried after actual attendance.
        }
        h.succeedWhen(() -> {
            h.assertTrue(ChurchLifeData.get(server).activity(lesson.id()).stage() == ChurchActivity.Stage.COMPLETED,
                    "An actual full lesson completes first");
            h.assertTrue(languages.forPerson(student.id(), vernacular).reading() == 2
                    && languages.forPerson(student.id(), vernacular).writing() == 0, "Only practiced reading improves");
            long now = h.getLevel().getGameTime();
            var qualification = com.jgeted.sagadyssey.social.guild.GuildService.certifyScribeApprentice(
                    server, guild.id(), teacher.id(), student.id(), lesson.id(), now);
            var replay = com.jgeted.sagadyssey.social.guild.GuildService.certifyScribeApprentice(
                    server, guild.id(), teacher.id(), student.id(), lesson.id(), now);
            h.assertTrue(qualification.id().equals(replay.id()) && qualification.evidenceIds().equals(List.of(lesson.id())),
                    "One qualification backed by the actual lesson, even on retry");
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "phase8", timeoutTicks = 80)
    public static void lostArchiveNewsIsCorrectedOnlyAfterTheBookReturns(GameTestHelper h) {
        var f = fixture(h, TempleRecord.Role.SCRIBE_TEACHER);
        var server = h.getLevel().getServer();
        var record = source(h, f, ChurchRecord.Access.PUBLIC_TEXT);
        var treasury = f.temple().treasury().position();
        f.host().setPos(treasury.getX() + 1.5, treasury.getY(), treasury.getZ() + 0.5);
        f.guest().setPos(treasury.getX() + 1.5, treasury.getY(), treasury.getZ() + 1.5);
        var book = f.box().removeItemNoUpdate(0);
        h.assertTrue(!ChurchLifeService.checkPublicArchive(server, record.id(), f.host()), "The actual book is missing");
        long now = h.getLevel().getGameTime();
        com.jgeted.sagadyssey.knowledge.LocalNewsService.exchange(h.getLevel(), f.host(), f.guest(), now);
        var knowledge = KnowledgeStateData.get(server);
        var heard = knowledge.beliefsAbout(f.guest().getCharacterId(), f.temple().id()).getFirst();
        h.assertTrue(heard.displayValue().equals("NOT_FOUND"), "The guest hears only a report of the missing book");
        f.box().setItem(0, book);
        h.assertTrue(ChurchLifeService.checkPublicArchive(server, record.id(), f.host()), "The physical document returned");
        h.assertTrue(knowledge.beliefsAbout(f.guest().getCharacterId(), f.temple().id()).getFirst().equals(heard),
                "Rechecking does not silently change the absent listener's knowledge");
        com.jgeted.sagadyssey.knowledge.LocalNewsService.exchange(h.getLevel(), f.host(), f.guest(), now);
        var corrected = knowledge.beliefsAbout(f.guest().getCharacterId(), f.temple().id()).getFirst();
        h.assertTrue(corrected.displayValue().equals("PRESENT") && corrected.id().equals(heard.id())
                && knowledge.isCorrection(corrected.id()), "Actual retelling updates the original source");
        h.succeed();
    }

    @GameTest(template = "fieldwork_empty", batch = "phase8", timeoutTicks = 80)
    public static void aPostponedAppointmentRequiresFreshConsent(GameTestHelper h) {
        var f = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT);
        var server = h.getLevel().getServer();
        var activity = schedule(h, f, ChurchActivity.Kind.RITE, null, List.of(f.guest()), 1, 500);
        ChurchLifeService.consent(server, activity.id(), f.guest());
        var revised = ChurchLifeService.postpone(server, activity.id(), f.host(), 200);
        h.assertTrue(revised.id().equals(activity.id()) && revised.scheduled() >= activity.scheduled() + 200
                && revised.consent().isEmpty(), "Changing the time invalidates old consent");
        h.assertTrue(ChurchLifeService.consent(server, activity.id(), f.guest()).consent().contains(f.guest().getCharacterId()),
                "An attendee can consent to the new time");
        h.succeed();
    }

    @GameTest(template = "fieldwork_empty", batch = "household_funeral", timeoutTicks = 1_500)
    public static void eyewitnessNotifiesOnlyPresentFamilyAndKnownMournersAttend(GameTestHelper h) {
        var level = h.getLevel();
        level.setDayTime(1_000);
        int shift = 768;
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)),
                h.absolutePos(new BlockPos(shift + 40, 1, shift + 12)));
        var f = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT, shift);
        var server = level.getServer();
        var deceased = npc(h, new BlockPos(shift + 31, 1, shift + 4), false);
        var witness = npc(h, new BlockPos(shift + 29, 1, shift + 4), false);
        var heir = npc(h, new BlockPos(shift + 5, 1, shift + 8), false);
        var mourner = npc(h, new BlockPos(shift + 5, 1, shift + 9), false);
        var unnotified = npc(h, new BlockPos(shift + 5, 1, shift + 10), false);
        var outsider = npc(h, new BlockPos(shift + 5, 1, shift + 7), false);
        for (var actor : List.of(witness, deceased, heir, mourner, unnotified, outsider))
            com.jgeted.sagadyssey.social.life.NpcLifeData.get(server).ensureRegistered(actor, level.getGameTime());
        var houses = com.jgeted.sagadyssey.social.household.HouseholdData.get(server);
        var home = houses.create("Chapel household", level.dimension().identifier().toString(), null,
                deceased.getCharacterId(), heir.blockPosition(), level.getGameTime());
        var role = com.jgeted.sagadyssey.social.household.HouseholdRole.KIN;
        for (var member : List.of(heir, mourner, unnotified))
            h.assertTrue(houses.addMember(home.id(), member.getCharacterId(), role, level.getGameTime()), "real family");
        var rights = RightsStateData.get(server);
        var deceasedOwner = SubjectRef.character(deceased.getCharacterId());
        var property = ContainerIds.npcPersonal(deceased.getCharacterId());
        rights.ensureContext(property, "npc:" + deceased.getCharacterId() + ":personal",
                deceasedOwner, deceasedOwner, AccessPolicy.PRIVATE);
        h.runAtTickTime(35, () -> completeHouseholdFuneralFixture(h, f, witness, deceased, heir, mourner,
                unnotified, outsider, home.id(), property, deceasedOwner));
    }

    private static void completeHouseholdFuneralFixture(GameTestHelper h, Fixture f, NpcBase witness, NpcBase deceased,
                                                        NpcBase heir, NpcBase mourner, NpcBase unnotified, NpcBase outsider,
                                                        UUID home, UUID property, SubjectRef deceasedOwner) {
        var level = h.getLevel();
        var server = level.getServer();
        UUID subject = deceased.getCharacterId();
        var knowledge = KnowledgeStateData.get(server);
        var houses = com.jgeted.sagadyssey.social.household.HouseholdData.get(server);
        var rights = RightsStateData.get(server);
        var close = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                deceased.getBoundingBox().inflate(8));
        h.assertTrue(close.contains(witness) && witness.hasLineOfSight(deceased),
                "witness fixture is locally visible: close=" + close.contains(witness) + " distance="
                        + witness.distanceToSqr(deceased) + " witness=" + witness.position()
                        + " subject=" + deceased.position() + " alive=" + witness.isAlive());
        MinecraftApi.kill(deceased);
        h.assertTrue(houses.byId(home).headCharacterId().equals(heir.getCharacterId())
                && knowledge.beliefsAbout(heir.getCharacterId(), subject).isEmpty(),
                "existing household succession runs, but an absent successor receives no death news");
        h.assertTrue(!knowledge.beliefsAbout(witness.getCharacterId(), subject).isEmpty(),
                "the nearby visible witness acquires a direct death report at the death event");

        var heirAt = heir.blockPosition();
        var meeting = heirAt.east();
        witness.setPos(meeting.getX() + .5, meeting.getY(), meeting.getZ() + .5);
        var dark = SocialLanguageData.get(server);
        dark.set(mourner.getCharacterId(), SocialLanguageData.Language.VERNACULAR,
                new SocialLanguageData.Skills(0, 0, 0, 0));
        assertNoticeBlocked(h, witness, mourner, subject);
        assertNoticeBlocked(h, witness, outsider, subject);
        dark.set(mourner.getCharacterId(), SocialLanguageData.Language.VERNACULAR,
                new SocialLanguageData.Skills(3, 3, 0, 0));
        com.jgeted.sagadyssey.social.household.HouseholdBereavement.afterConversation(level, witness, heir, level.getGameTime());
        h.assertTrue(com.jgeted.sagadyssey.social.household.HouseholdBereavement.notify(witness, mourner, subject)
                && !com.jgeted.sagadyssey.social.household.HouseholdBereavement.notify(witness, mourner, subject),
                "the eyewitness delivers a single direct, private notice");
        assertNoticeBlocked(h, heir, unnotified, subject);
        h.assertTrue(knowledge.beliefsAbout(heir.getCharacterId(), subject).getFirst().source() == KnowledgeSourceKind.TESTIMONY
                && knowledge.beliefsAbout(heir.getCharacterId(), subject).getFirst().provenanceChain().equals(List.of(witness.getCharacterId()))
                && knowledge.beliefsAbout(unnotified.getCharacterId(), subject).isEmpty(),
                "news remains private, attributed to the eyewitness and absent from the uninformed member");

        var counter = f.temple().counter();
        f.host().setPos(counter.getX() - .5, counter.getY(), counter.getZ() + .5);
        heir.setPos(counter.getX() + 1.5, counter.getY(), counter.getZ() + .5);
        mourner.setPos(counter.getX() + 2.5, counter.getY(), counter.getZ() - .5);
        mourner.setCommand(NpcCommand.WORK);
        materials(f.box());
        var a = ChurchLifeService.requestFuneral(server, f.temple(), heir, subject, f.host());
        h.assertTrue(a.invited().contains(mourner.getCharacterId()) && !a.invited().contains(unnotified.getCharacterId())
                && a.consent().equals(Set.of(heir.getCharacterId())),
                "a notified household member can arrange the rite, and invitations are separate from consent");
        h.assertTrue(ChurchLifeService.requestFuneral(server, f.temple(), heir, subject, f.host()).id().equals(a.id()),
                "the same report opens one funeral");
        var aid = ChurchLifeService.requestBereavementAid(server, f.temple(), heir, subject, 1);
        h.assertTrue(aid.id().equals(ChurchLifeService.requestBereavementAid(server, f.temple(), heir, subject, 1).id())
                && aid.stage() == AlmsCase.Stage.REQUESTED && count(heir.getPersonalInventory(), "bread") == 0,
                "in-person request opens a single ordinary alms case without issuing bread");
        h.succeedWhen(() -> {
            var d = ChurchLifeData.get(server);
            h.assertTrue(d.activity(a.id()).stage() == ChurchActivity.Stage.COMPLETED, "the reported rite was performed");
            var record = d.record(a.id());
            var lives = com.jgeted.sagadyssey.social.life.NpcLifeData.get(server);
            h.assertTrue(record.access() == ChurchRecord.Access.PARTY_ONLY && ChurchLifeService.physicalPresent(server, record)
                    && count(f.box(), "paper") == 3 && rights.context(property).defaultBeneficialOwner().equals(deceasedOwner),
                    "one private physical record, with the original private owner still on the ledger");
            h.assertTrue(lives.record(heir.getCharacterId()).memories().stream().anyMatch(memory ->
                            memory.type().equals(com.jgeted.sagadyssey.social.household.HouseholdBereavement.FUNERAL_MEMORY)
                                    && subject.equals(memory.subjectCharacterId()))
                    && lives.record(unnotified.getCharacterId()).memories().isEmpty()
                    && d.activity(a.id()).consent().contains(mourner.getCharacterId()),
                    "attendance creates a household memory, while an absent, uninformed relative learns nothing");
        });
    }

    private static void assertNoticeBlocked(GameTestHelper h, NpcBase witness, NpcBase listener, UUID deceased) {
        try {
            com.jgeted.sagadyssey.social.household.HouseholdBereavement.notify(witness, listener, deceased);
        } catch (IllegalStateException expected) {
            return;
        }
        h.fail("ineligible death notice");
    }

    @GameTest(template = "fieldwork_empty", batch = "testament", timeoutTicks = 200)
    public static void witnessedTestamentPreservesAndTransfersOneActualBequest(GameTestHelper h) {
        String restartPhase = System.getProperty("sagadyssey.testament.restart", "");
        if (restartPhase.equals("verify")) {
            resumeTestament(h);
            return;
        }
        var level = h.getLevel();
        var server = level.getServer();
        int shift = 960;
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)),
                h.absolutePos(new BlockPos(shift + 40, 1, shift + 12)));
        var f = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT, shift);
        var author = npc(h, new BlockPos(shift + 14, 1, shift + 6), false);
        var executor = npc(h, new BlockPos(shift + 15, 1, shift + 6), false);
        var beneficiary = npc(h, new BlockPos(shift + 14, 1, shift + 7), false);
        var outsider = npc(h, new BlockPos(shift + 15, 1, shift + 7), false);
        var counter = f.temple().counter();
        f.host().setCommand(NpcCommand.STAY);
        f.host().setPos(counter.getX() - .5, counter.getY(), counter.getZ() + .5);
        var original = new ItemStack(Items.IRON_AXE);
        original.setDamageValue(27);
        author.getPersonalInventory().setItem(0, original);
        h.runAtTickTime(35, () -> {
            var altar = f.temple();
            var clerk = f.host();
            UUID first = TestamentService.deposit(altar, author, clerk, executor, beneficiary,
                    author.getPersonalInventory().getItem(0), 1);
            h.assertTrue(author.getPersonalInventory().getItem(0).isEmpty()
                    && TestamentService.knownDeeds(server, outsider).isEmpty(), "custody is real and private");
            h.assertTrue(blockedEstate(() -> TestamentService.verify(first, executor, clerk)),
                    "living authors cannot be declared dead by the executor");
            UUID returned = TestamentService.withdraw(first, author, clerk);
            h.assertTrue(returned.equals(TestamentService.withdraw(first, author, clerk))
                    && author.getPersonalInventory().getItem(0).getDamageValue() == 27, "one physical return of the original stack");
            UUID deed = TestamentService.deposit(altar, author, clerk, executor, beneficiary,
                    author.getPersonalInventory().getItem(0), 1);
            h.assertTrue(TestamentService.knownDeeds(server, executor).getFirst().equals(deed),
                    "the named executor can recover the private deed ID");
            h.runAfterDelay(2, () -> {
                MinecraftApi.kill(author);
                h.assertTrue(blockedEstate(() -> TestamentService.verify(deed, outsider, clerk)),
                        "even an eyewitness cannot substitute for the named executor");
                h.assertTrue(blockedEstate(() -> TestamentService.deliver(deed, executor, beneficiary, clerk)),
                    "delivery requires probate");
                TestamentService.verify(deed, executor, clerk);
                if (restartPhase.equals("prepare")) {
                    saveTestament(h, deed, executor, beneficiary, clerk);
                    h.succeed();
                    return;
                }
                var inventory = beneficiary.getPersonalInventory();
                for (int i = 0; i < inventory.getContainerSize(); i++) inventory.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
                h.assertTrue(blockedEstate(() -> TestamentService.deliver(deed, executor, beneficiary, clerk))
                        && TestamentService.status(server, deed, executor).contains("已核验"), "a full inventory cannot lose the bequest");
                inventory.clearContent();
                UUID receipt = TestamentService.deliver(deed, executor, beneficiary, clerk);
                h.assertTrue(receipt.equals(TestamentService.deliver(deed, executor, beneficiary, clerk))
                        && inventory.getItem(0).is(Items.IRON_AXE) && inventory.getItem(0).getDamageValue() == 27
                        && SupplyFlowService.count(inventory, ItemFingerprint.of(inventory.getItem(0))) == 1,
                        "the heir receives the exact damaged item once");
                var ledger = com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData.get(server);
                h.assertTrue(ledger.receipt(receipt).lawful()
                        && ledger.audits().stream().filter(audit -> audit.transferId().equals(receipt)).count() == 1
                        && TestamentService.status(server, deed, beneficiary).contains(receipt.toString()), "one lawful probate receipt");
                var saved = TestamentData.get(server).save(new CompoundTag(), server.registryAccess());
                var loaded = TestamentData.load(saved, server.registryAccess());
                h.assertTrue(loaded.knownDeeds(executor.getCharacterId()).contains(deed)
                        && loaded.deed(deed).getStringOr("State", "").equals("DELIVERED"), "probate record survives save and load");
                h.succeed();
            });
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "intestate", timeoutTicks = 350)
    public static void privateStockPassesOnlyToTheOriginalInformedKin(GameTestHelper h) {
        intestateFixture(h, false);
    }

    @GameTest(template = "fieldwork_empty", batch = "intestate", timeoutTicks = 350)
    public static void guardianVerifiesAndCollectsAnOnlyMinorShare(GameTestHelper h) {
        intestateFixture(h, true);
    }

    private static void intestateFixture(GameTestHelper h, boolean minor) {
        String phase = System.getProperty("sagadyssey.testament.restart", "");
        if (phase.equals("intestate-verify")) {
            resumeIntestate(h);
            return;
        }
        var level = h.getLevel();
        var server = level.getServer();
        int shift = 1008;
        var at = new BlockPos(shift + 28, 1, shift + 8);
        var position = h.absolutePos(at);
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)), position);
        var f = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT, shift);
        var counter = f.temple().counter();
        f.host().setNoAi(true);
        f.host().setPos(counter.getX() - .5, counter.getY(), counter.getZ() + .5);
        var deceased = npc(h, new BlockPos(shift + 14, 1, shift + 6), false);
        var heir = npc(h, new BlockPos(shift + 29, 1, shift + 8), false);
        deceased.setNoAi(true);
        heir.setNoAi(true);
        var guide = physicalTestPlayer(h);
        var guideId = CharacterRegistry.ensureCurrent(guide).id();
        guide.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
        UUID person = deceased.getCharacterId(), heirId = heir.getCharacterId();
        long now = level.getGameTime();
        var households = HouseholdData.get(server);
        var home = households.create("intestacy fixture", level.dimension().identifier().toString(),
                InstitutionData.get(server).institution(f.temple().id()).settlementId(), person, position, now);
        h.assertTrue(households.addMember(home.id(), heirId, minor ? HouseholdRole.MINOR_CHILD : HouseholdRole.KIN, now)
                && households.addMember(home.id(), f.guest().getCharacterId(), HouseholdRole.LODGER, now), "one recorded relative and one lodger");
        if (minor) h.assertTrue(households.addMember(home.id(), guideId, HouseholdRole.DEPENDENT, now),
                "the adult household member can serve as head without becoming a beneficiary");
        String dimension = level.dimension().identifier().toString();
        h.setBlock(at.getX(), at.getY(), at.getZ(), Blocks.CHEST);
        var inventory = (Container) level.getBlockEntity(position);
        var original = new ItemStack(Items.IRON_AXE);
        original.setDamageValue(27);
        inventory.setItem(3, original);
        inventory.setItem(7, new ItemStack(Items.OAK_LOG, 6));
        var lives = NpcLifeData.get(server);
        lives.ensureRegistered(deceased, now);
        h.assertTrue(lives.assignPrivateStorage(server, person, dimension, position, now), "the NPC has a registered original private store");
        UUID source = ContainerIds.block("private_storage", dimension, position);
        var owner = SubjectRef.character(person);
        var rights = RightsStateData.get(server);
        rights.ensureContext(source, "food:" + dimension + ":" + position.asLong(), owner, owner, AccessPolicy.PRIVATE);
        var verify = "saga church intestate verify-for " + f.temple().id() + " " + person
                + " " + heir.getUUID() + " " + f.host().getUUID();
        var collect = "saga church intestate collect-for " + person + " " + heir.getUUID();
        var accompany = "saga church intestate accompany " + f.temple().id() + " " + person + " " + heir.getUUID();
        h.runAtTickTime(35, () -> {
            h.assertTrue(runEstateCommand(guide, verify) == 0, "a live owner has no intestate estate");
            MinecraftApi.kill(deceased);
            var estate = IntestateEstateData.get(server).find(person);
            h.assertTrue(estate != null && IntestateEstateService.locked(level.getBlockEntity(position)),
                    "the actual death registered and sealed the original single chest");
            h.assertTrue(com.jgeted.sagadyssey.social.household.HouseholdBereavement.report(server, guideId, person, level.getGameTime()) != null,
                    "the player actually witnessed the death");
            heir.setPos(counter.getX() + 1.5, counter.getY(), counter.getZ() + .5);
            h.assertTrue(runEstateCommand(guide, verify) == 0, "the relative has not yet heard the death report");
            h.assertTrue(runEstateCommand(guide, "saga church notify-death " + person + " " + heir.getUUID()) == 1,
                    "the actual eyewitness tells the registered relative in person");
            h.assertTrue(runEstateCommand(guide, verify.replace(heir.getUUID().toString(), f.guest().getUUID().toString())) == 0,
                    "a lodger in the same household cannot substitute for the original relative");
            guide.setPos(position.getX() - 1.5, position.getY(), position.getZ() - 1.5);
            heir.setPos(position.getX() - .5, position.getY(), position.getZ() - 1.5);
            heir.setNoAi(false);
            h.assertTrue(runEstateCommand(guide, accompany) == 1, "the informed NPC accepts a local appointment");
            guide.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
        });
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getTick() > 35 && heir.distanceToSqr(counter.getCenter()) <= 6.25
                        && ReligionService.interacting(heir, counter),
                "the heir must actually walk to the chapel")).thenExecute(() -> {
            heir.setNoAi(true);
            var pledged = ItemFingerprint.of(inventory.getItem(7));
            long deathTime = level.getGameTime();
            h.assertTrue(rights.reserve(new AssetReservation(UUID.randomUUID(), source, pledged, 1, owner,
                    "intestate-fixture", "existing delivery", deathTime, deathTime + 200), 6, deathTime)
                    && runEstateCommand(guide, verify) == 0, "a pending reservation prevents distribution");
            rights.releaseReservations("intestate-fixture");
            h.assertTrue(runEstateCommand(guide, verify) == 1 && runEstateCommand(guide, collect) == 0,
                    "ordinary player can attend probate with an informed heir, collection requires the original store");
            if (minor) {
                var estate = IntestateEstateData.get(server).find(person);
                h.assertTrue(estate.getBooleanOr("MinorGuardian", false) && TestamentData.id(estate, "Guide").equals(guideId),
                        "the sole heir retains the estate with the current household head as representative");
            }
            h.assertTrue(!inventory.isEmpty() && heir.getPersonalInventory().isEmpty(), "verification moves no items");
            if (phase.equals("intestate-prepare")) {
                saveTestament(h, person, heir, heir, f.host(), tag -> {
                    tag.store("GuideProfile", UUIDUtil.CODEC, guide.getUUID());
                    tag.store("GuideCharacter", UUIDUtil.CODEC, guideId);
                    tag.putLong("Store", position.asLong());
                });
                removePhysicalPlayer(h, guide);
                return;
            }
            finishIntestate(h, guide, heir, person, position, inventory, collect);
        }).thenSucceed();
    }

    private static void resumeIntestate(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var tag = readTestamentCheckpoint(server);
        var position = BlockPos.of(tag.getLongOr("Store", 0));
        var prior = BlockPos.of(tag.getLongOr("Position", 0));
        force(level, prior, position);
        var guide = physicalTestPlayer(h, TestamentData.id(tag, "GuideProfile"));
        h.assertTrue(CharacterRegistry.ensureCurrent(guide).id().equals(TestamentData.id(tag, "GuideCharacter")),
                "same original player character reconnected");
        guide.setPos(position.getX() - .5, position.getY(), position.getZ() + 1.5);
        boolean[] ready = {false};
        h.succeedWhen(() -> {
            var entity = level.getEntity(TestamentData.id(tag, "Beneficiary"));
            h.assertTrue(entity instanceof NpcBase && level.getBlockEntity(position) instanceof Container,
                    "original heir and chest loaded after server restart");
            var heir = (NpcBase) entity;
            UUID deceased = TestamentData.id(tag, "Deed");
            var estate = IntestateEstateData.get(server).find(deceased);
            h.assertTrue(estate != null && estate.contains("Temple") && !estate.contains("Receipt")
                    && IntestateEstateService.locked(level.getBlockEntity(position)), "verification and physical seal survived restart");
            if (!ready[0]) {
                heir.setPos(position.getX() + 1.5, position.getY(), position.getZ() + 1.5);
                ready[0] = true;
                h.fail("wait for the original body to be tracked at the saved stock");
            }
            h.assertTrue(level.getEntity(heir.getUUID()) == heir && heir.distanceToSqr(guide) <= 16,
                    "the original body is available to the local command after movement");
            finishIntestate(h, guide, heir, deceased, position, (Container) level.getBlockEntity(position),
                    "saga church intestate collect-for " + deceased + " " + heir.getUUID());
        });
    }

    private static void finishIntestate(GameTestHelper h, net.minecraft.server.level.ServerPlayer guide, NpcBase heir,
                                        UUID deceased, BlockPos position, Container stock, String collect) {
        var level = h.getLevel();
        var server = level.getServer();
        guide.setPos(position.getX() - .5, position.getY(), position.getZ() + .5);
        heir.setPos(position.getX() + 1.5, position.getY(), position.getZ() + .5);
        var bag = heir.getPersonalInventory();
        h.assertTrue(net.minecraft.world.level.block.entity.HopperBlockEntity.getContainerOrHandlerAt(
                level, position, net.minecraft.core.Direction.DOWN).isEmpty(), "the vanilla hopper path cannot reach sealed stock");
        UUID source = ContainerIds.block("private_storage", level.dimension().identifier().toString(), position);
        UUID destination = ContainerIds.npcPersonal(heir.getCharacterId());
        var rights = RightsStateData.get(server);
        var recipient = SubjectRef.character(heir.getCharacterId());
        rights.ensureContext(destination, "npc:" + heir.getCharacterId() + ":personal", recipient, recipient, AccessPolicy.PRIVATE);
        long now = level.getGameTime();
        var request = new TransferRequest(UUID.randomUUID(), SubjectRef.character(deceased), TransferIntent.GIFT,
                List.of(new TransferLeg(source, destination, ItemFingerprint.of(stock.getItem(7)), 1)),
                List.of(new ExpectedRevision(source, rights.context(source).revision()),
                        new ExpectedRevision(destination, rights.context(destination).revision())), "ordinary storage withdrawal", now);
        h.assertTrue(!new TransferService(rights, TransferLedgerData.get(server)).submit(request,
                Map.of(source, new TransferEndpoint(source, stock), destination, new TransferEndpoint(destination, bag)), now).successful()
                && stock.getItem(7).getCount() == 6, "even the normal transfer path cannot withdraw from sealed stock");
        stock.getItem(7).shrink(1);
        h.assertTrue(runEstateCommand(guide, collect) == 0 && bag.isEmpty(), "changed original contents cannot be distributed");
        stock.getItem(7).grow(1);
        for (int i = 0; i < bag.getContainerSize(); i++) bag.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        h.assertTrue(runEstateCommand(guide, collect) == 0 && stock.getItem(3).getDamageValue() == 27
                && stock.getItem(7).getCount() == 6, "full inventory preserves every item");
        bag.clearContent();
        h.assertTrue(runEstateCommand(guide, collect) == 1, "the original guide and heir can take delivery at the stock");
        var estate = IntestateEstateData.get(server).find(deceased);
        UUID receipt = TestamentData.id(estate, "Receipt");
        h.assertTrue(runEstateCommand(guide, collect) == 1 && receipt.equals(TestamentData.id(estate, "Receipt"))
                && stock.isEmpty() && !IntestateEstateService.locked(level.getBlockEntity(position))
                && !net.minecraft.world.level.block.entity.HopperBlockEntity.getContainerOrHandlerAt(
                        level, position, net.minecraft.core.Direction.DOWN).isEmpty()
                && bag.getItem(0).is(Items.IRON_AXE) && bag.getItem(0).getDamageValue() == 27
                && count(bag, "oak_log") == 6 && guide.getInventory().isEmpty(), "replay gives one receipt and the exact stock stays with the heir");
        var ledger = TransferLedgerData.get(server);
        var claim = rights.claimAt(destination, 0, ItemFingerprint.of(bag.getItem(0)));
        h.assertTrue(ledger.receipt(receipt).lawful()
                && ledger.audits().stream().filter(audit -> audit.transferId().equals(receipt)).count() == 1
                && (claim == null ? rights.context(destination).defaultBeneficialOwner() : claim.beneficialOwner()).equals(recipient),
                "the real objects have the original heir as their beneficial owner");
        com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_INTESTATE_ACCEPT deceased={} heir={} receipt={} axeDamage=27 oakLogs=6", deceased, heir.getCharacterId(), receipt);
        removePhysicalPlayer(h, guide);
    }

    private static int runEstateCommand(net.minecraft.server.level.ServerPlayer player, String command) {
        try {
            return player.level().getServer().getCommands().getDispatcher()
                    .execute(command, player.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException failure) {
            throw new AssertionError("estate command could not resolve its local actor: " + command, failure);
        }
    }

    private static void removePhysicalPlayer(GameTestHelper h, net.minecraft.server.level.ServerPlayer player) {
        testPlayers(h.getLevel().getServer()).remove(player);
        player.discard();
    }

    @GameTest(template = "fieldwork_empty", batch = "intestate_division", timeoutTicks = 240)
    public static void originalKinDivideTheWholeEstateTogether(GameTestHelper h) {
        divisionFixture(h, false);
    }

    @GameTest(template = "fieldwork_empty", batch = "intestate_division", timeoutTicks = 950)
    public static void migratedKinCanClaimTheirOriginalShare(GameTestHelper h) {
        divisionFixture(h, true);
    }

    @GameTest(template = "fieldwork_empty", batch = "intestate_division", timeoutTicks = 240)
    public static void guardianCollectsMinorShareWithoutTakingOwnership(GameTestHelper h) {
        divisionFixture(h, false, true);
    }

    private static void divisionFixture(GameTestHelper h, boolean crossHousehold) {
        divisionFixture(h, crossHousehold, false);
    }

    private static void divisionFixture(GameTestHelper h, boolean crossHousehold, boolean minor) {
        String phase = System.getProperty("sagadyssey.testament.restart", "");
        if (phase.equals("division-verify") || phase.equals("division-receipt")
                || phase.equals("cross-household-verify") || phase.equals("minor-verify")) {
            resumeDivision(h, phase.equals("division-receipt"), crossHousehold);
            return;
        }
        var level = h.getLevel();
        var server = level.getServer();
        int shift = 1008;
        var stockAt = new BlockPos(shift + 26, 1, shift + 8);
        var position = h.absolutePos(stockAt);
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)), position);
        var f = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT, shift);
        var counter = f.temple().counter();
        var roadEnd = crossHousehold ? h.absolutePos(new BlockPos(shift + 85, 1, shift + 8)) : counter;
        if (crossHousehold) {
            force(level, counter, roadEnd);
            for (int x = 33; x <= 87; x++) for (int z = 5; z <= 10; z++) {
                h.setBlock(shift + x, 0, shift + z, Blocks.STONE);
                for (int y = 1; y <= 3; y++) h.setBlock(shift + x, y, shift + z, Blocks.AIR);
            }
        }
        var deceased = npc(h, new BlockPos(shift + 14, 1, shift + 6), false);
        var heir = f.guest();
        var clerk = f.host();
        for (var actor : List.of(deceased, heir, clerk)) actor.setNoAi(true);
        heir.setPos(counter.getX() + 1.5, counter.getY(), counter.getZ() + 1.5);
        clerk.setPos(counter.getX() - .5, counter.getY(), counter.getZ() + .5);
        var player = physicalTestPlayer(h);
        player.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
        var playerId = CharacterRegistry.ensureCurrent(player).id();
        UUID original = deceased.getCharacterId(), relative = heir.getCharacterId();
        var households = HouseholdData.get(server);
        long now = level.getGameTime();
        String dimension = level.dimension().identifier().toString();
        var home = households.create("division fixture", dimension,
                InstitutionData.get(server).institution(f.temple().id()).settlementId(), original, position, now);
        h.assertTrue(households.addMember(home.id(), playerId, HouseholdRole.SPOUSE, now)
                && households.addMember(home.id(), relative, minor ? HouseholdRole.MINOR_CHILD : HouseholdRole.CHILD, now),
                "both original relatives recorded");
        var outsiderGuide = minor ? physicalTestPlayer(h) : null;
        if (minor) {
            CharacterRegistry.ensureCurrent(outsiderGuide);
            outsiderGuide.setPos(counter.getX() + 2.5, counter.getY(), counter.getZ() + .5);
            h.assertTrue(!households.setHead(home.id(), relative, now), "the minor cannot gain authority by becoming head");
        }
        var other = crossHousehold ? npc(h, new BlockPos(shift + 16, 1, shift + 6), false) : null;
        var outsider = crossHousehold ? npc(h, new BlockPos(shift + 16, 1, shift + 7), false) : null;
        if (crossHousehold) {
            other.setNoAi(true);
            outsider.setNoAi(true);
            var otherHome = households.create("different household", dimension, UUID.randomUUID(), other.getCharacterId(), position, now);
            h.assertTrue(households.addMember(otherHome.id(), outsider.getCharacterId(), HouseholdRole.KIN, now)
                    && households.transferMember(relative, home.id(), otherHome.id(), now)
                    && households.transferMember(outsider.getCharacterId(), otherHome.id(), home.id(), now),
                    "authorized moves preserve old family and record a worker arriving from another family");
            heir.setPos(position.getX() + 1.5, position.getY(), position.getZ() + .5);
        }
        h.setBlock(stockAt.getX(), stockAt.getY(), stockAt.getZ(), Blocks.BARREL);
        var stock = (Container) level.getBlockEntity(position);
        stock.setItem(1, new ItemStack(Items.OAK_LOG, 5));
        var axe = new ItemStack(Items.IRON_AXE);
        axe.setDamageValue(27);
        stock.setItem(5, axe);
        var lives = NpcLifeData.get(server);
        lives.ensureRegistered(deceased, now);
        h.assertTrue(lives.assignPrivateStorage(server, original, dimension, position, now), "original physical store assigned");
        var owner = SubjectRef.character(original);
        RightsStateData.get(server).ensureContext(ContainerIds.block("private_storage", dimension, position),
                dimension + ":" + position.asLong(), owner, owner, AccessPolicy.PRIVATE);
        h.runAtTickTime(35, () -> {
            MinecraftApi.kill(deceased);
            var data = IntestateEstateData.get(server);
            var estate = data.find(original);
            h.assertTrue(estate != null && IntestateEstateService.heirs(estate).equals(List.of(playerId, relative))
                    && IntestateEstateService.locked(level.getBlockEntity(position)), "death seals the real estate with the original two relatives");
            String prefix = "saga church intestate divide ";
            String arguments = f.temple().id() + " " + original + " ";
            h.assertTrue(runEstateCommand(player, "saga church intestate verify " + arguments + clerk.getUUID()) == 0,
                    "the single-heir command cannot claim the joint estate");
            h.assertTrue(runEstateCommand(player, prefix + "review " + arguments + clerk.getUUID()) == 1
                    && !estate.contains("DivisionTemple"), "a review shows the share without recording agreement");
            h.assertTrue(runEstateCommand(player, prefix + "confirm " + arguments + clerk.getUUID()) == 1
                    && runEstateCommand(player, prefix + "collect " + original) == 0
                    && stock.getItem(1).getCount() == 5, "one confirmation cannot cause a partial payout");
            if (minor) {
                String represent = prefix + "confirm-for " + arguments + heir.getUUID() + " " + clerk.getUUID();
                h.assertTrue(runEstateCommand(outsiderGuide, represent) == 0
                        && !estate.getListOrEmpty("Heirs").getCompoundOrEmpty(1).contains("Report"),
                        "an eyewitness outside the household cannot represent the minor");
                removePhysicalPlayer(h, outsiderGuide);
                h.assertTrue(households.byId(home.id()).headCharacterId().equals(playerId), "the surviving adult is the new head");
            }
            if (crossHousehold) {
                heir.setPos(counter.getX() + 1.5, counter.getY(), counter.getZ() + 1.5);
                h.assertTrue(com.jgeted.sagadyssey.social.household.HouseholdBereavement.report(server, relative, original, level.getGameTime()) == null
                        && runEstateCommand(player, prefix + "confirm-for " + arguments + heir.getUUID() + " " + clerk.getUUID()) == 0,
                        "a household move supplies kin evidence, while death still requires a witness");
                h.assertTrue(runEstateCommand(player, "saga church notify-death " + original + " " + heir.getUUID()) == 1,
                        "the player who saw the death can notify the registered departed heir");
                h.assertTrue(runEstateCommand(player, prefix + "confirm-for " + arguments + outsider.getUUID() + " " + clerk.getUUID()) == 0,
                        "work placement cannot give the unrelated newcomer a share");
                heir.setPos(roadEnd.getX() + .5, roadEnd.getY(), roadEnd.getZ() + .5);
                player.setPos(roadEnd.getX() - 1.5, roadEnd.getY(), roadEnd.getZ() + .5);
                heir.setNoAi(false);
                h.runAfterDelay(3, () -> {
                    h.assertTrue(heir.distanceToSqr(counter.getCenter()) > 64 * 64
                            && runEstateCommand(player, "saga church intestate accompany " + arguments + heir.getUUID()) == 1,
                            "a departed heir can start a real return journey beyond the local invitation range");
                    h.startSequence().thenWaitUntil(() -> {
                        double remaining = Math.sqrt(heir.distanceToSqr(counter.getCenter()));
                        if (remaining > 18) {
                            var ahead = heir.position().add(counter.getCenter().subtract(heir.position()).normalize().scale(7));
                            player.setPos(ahead.x, counter.getY(), ahead.z);
                        } else {
                            player.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
                        }
                        h.assertTrue(remaining <= 2.5 && ReligionService.interacting(heir, counter),
                                "the departed heir must walk all the way to the original parish. Remaining " + remaining
                                        + ", heir " + heir.position() + ", guide " + player.position()
                                        + ", visit " + IntestateEstateService.visit(heir) + ", path " + heir.getNavigation().getPath());
                    }).thenExecute(() -> {
                        heir.setNoAi(true);
                        com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_CROSS_HOUSEHOLD_WALKED deceased={} relative={}", original, relative);
                        confirmDivision(h, phase, f, player, playerId, heir, original, position, prefix, arguments);
                    });
                });
                return;
            }
            confirmDivision(h, phase, f, player, playerId, heir, original, position, prefix, arguments);
        });
    }

    private static void confirmDivision(GameTestHelper h, String phase, Fixture f, net.minecraft.server.level.ServerPlayer player,
                                        UUID playerId, NpcBase heir, UUID original, BlockPos position, String prefix, String arguments) {
            var clerk = f.host();
            h.assertTrue(runEstateCommand(player, prefix + "confirm-for " + arguments + heir.getUUID() + " " + clerk.getUUID()) == 1
                    && runEstateCommand(player, prefix + "collect " + original) == 0, "both confirm before all arrive at the original store");
            var estate = IntestateEstateData.get(h.getLevel().getServer()).find(original);
            if (HouseholdData.get(h.getLevel().getServer()).forMember(heir.getCharacterId()).roleOf(heir.getCharacterId()) == HouseholdRole.MINOR_CHILD) {
                var entry = estate.getListOrEmpty("Heirs").getCompoundOrEmpty(1);
                h.assertTrue(entry.getBooleanOr("MinorGuardian", false) && TestamentData.id(entry, "Guide").equals(playerId),
                        "the parish records the adult as guardian, keeping the minor as the beneficiary");
            }
            h.assertTrue(runEstateCommand(player, prefix + "withdraw " + arguments + clerk.getUUID()) == 1
                    && runEstateCommand(player, prefix + "collect " + original) == 0
                    && runEstateCommand(player, prefix + "confirm " + arguments + clerk.getUUID()) == 1,
                    "a relative can withdraw their own agreement and then confirm the same share again");
            if (phase.equals("division-prepare") || phase.equals("cross-household-prepare") || phase.equals("minor-prepare")) {
                saveTestament(h, original, heir, heir, clerk, tag -> {
                    tag.store("GuideProfile", UUIDUtil.CODEC, player.getUUID());
                    tag.store("GuideCharacter", UUIDUtil.CODEC, playerId);
                    tag.putLong("Store", position.asLong());
                });
                removePhysicalPlayer(h, player);
                h.succeed();
                return;
            }
            atDivisionStock(position, player, heir);
            h.runAfterDelay(3, () -> {
                finishDivision(h, player, heir, original, position);
                h.succeed();
            });
    }

    private static void resumeDivision(GameTestHelper h, boolean delivered, boolean crossHousehold) {
        var level = h.getLevel();
        var server = level.getServer();
        var tag = readTestamentCheckpoint(server);
        var position = BlockPos.of(tag.getLongOr("Store", 0));
        force(level, BlockPos.of(tag.getLongOr("Position", 0)), position);
        var player = physicalTestPlayer(h, TestamentData.id(tag, "GuideProfile"));
        h.assertTrue(CharacterRegistry.ensureCurrent(player).id().equals(TestamentData.id(tag, "GuideCharacter")),
                "the same player character is back after restarting");
        h.startSequence().thenWaitUntil(() -> h.assertTrue(level.getEntity(TestamentData.id(tag, "Beneficiary")) instanceof NpcBase,
                "wait for the original NPC")).thenExecute(() -> {
            var heir = (NpcBase) level.getEntity(TestamentData.id(tag, "Beneficiary"));
            UUID deceased = TestamentData.id(tag, "Deed");
            if (crossHousehold) {
                var households = HouseholdData.get(server);
                h.assertTrue(!households.forMember(deceased).id().equals(households.forMember(heir.getCharacterId()).id())
                        && IntestateEstateService.recordedDepartedKin(server, deceased, heir.getCharacterId())
                        && com.jgeted.sagadyssey.social.household.HouseholdBereavement.report(server, heir.getCharacterId(), deceased, level.getGameTime()) != null,
                        "the original separate household, estate eligibility and eyewitness testimony survive restart");
                com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_CROSS_HOUSEHOLD_RESTORED deceased={} departedRelative={}", deceased, heir.getCharacterId());
            }
            if (delivered) {
                UUID receipt = TestamentData.id(tag, "Receipt");
                var estate = IntestateEstateData.get(server).find(deceased);
                h.assertTrue(receipt.equals(TestamentData.id(estate, "Receipt"))
                        && !IntestateEstateService.locked(level.getBlockEntity(position))
                        && ((Container) level.getBlockEntity(position)).isEmpty()
                        && count(heir.getPersonalInventory(), "oak_log") == 2
                        && heir.getPersonalInventory().getItem(1).getDamageValue() == 27
                        && TransferLedgerData.get(server).receipt(receipt).lawful(), "second process reload retains the actual divided stock and original receipt");
                h.assertTrue(runEstateCommand(player, "saga church intestate divide collect " + deceased) == 1
                        && receipt.equals(TestamentData.id(estate, "Receipt"))
                        && player.getInventory().isEmpty()
                        && count(heir.getPersonalInventory(), "oak_log") == 2,
                        "successful delivery cannot be repeated by reconnecting");
                com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_DIVISION_RECEIPT_RESTORED deceased={} receipt={}", deceased, receipt);
                removePhysicalPlayer(h, player);
                h.succeed();
                return;
            }
            h.assertTrue(IntestateEstateService.locked(level.getBlockEntity(position)), "the original seal survived restart");
            atDivisionStock(position, player, heir);
            h.runAfterDelay(3, () -> {
                UUID receipt = finishDivision(h, player, heir, deceased, position);
                var clerk = level.getEntity(TestamentData.id(tag, "Clerk"));
                h.assertTrue(clerk instanceof NpcBase, "original clerk available for the next checkpoint");
                saveTestament(h, deceased, heir, heir, (NpcBase) clerk, checkpoint -> {
                    checkpoint.store("GuideProfile", UUIDUtil.CODEC, player.getUUID());
                    checkpoint.store("GuideCharacter", UUIDUtil.CODEC, TestamentData.id(tag, "GuideCharacter"));
                    checkpoint.store("Receipt", UUIDUtil.CODEC, receipt);
                    checkpoint.putLong("Store", position.asLong());
                });
                h.succeed();
            });
        });
    }

    private static void atDivisionStock(BlockPos position, net.minecraft.server.level.ServerPlayer player, NpcBase heir) {
        player.setPos(position.getX() - .5, position.getY(), position.getZ() + 1.5);
        heir.setPos(position.getX() + 1.5, position.getY(), position.getZ() + 1.5);
    }

    private static UUID finishDivision(GameTestHelper h, net.minecraft.server.level.ServerPlayer player, NpcBase heir,
                                       UUID deceased, BlockPos position) {
        var level = h.getLevel();
        var server = level.getServer();
        var stock = (Container) level.getBlockEntity(position);
        var bag = heir.getPersonalInventory();
        var command = "saga church intestate divide collect " + deceased;
        var estate = IntestateEstateData.get(server).find(deceased);
        var signed = estate.getListOrEmpty("Heirs").getCompoundOrEmpty(1);
        if (signed.getBooleanOr("MinorGuardian", false)) {
            var households = HouseholdData.get(server);
            var home = households.forMember(heir.getCharacterId());
            UUID previousHead = home.headCharacterId();
            h.assertTrue(households.setHead(home.id(), deceased, level.getGameTime()), "fixture changes the current head");
            h.assertTrue(runEstateCommand(player, command) == 0 && stock.getItem(1).getCount() == 5,
                    "another heir cannot complete the transfer after the recorded guardian loses authority");
            h.assertTrue(households.setHead(home.id(), previousHead, level.getGameTime()), "restore the current living head");
        }
        for (int i = 0; i < bag.getContainerSize(); i++) bag.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        h.assertTrue(runEstateCommand(player, command) == 0 && player.getInventory().isEmpty()
                && stock.getItem(1).getCount() == 5 && stock.getItem(5).getDamageValue() == 27,
                "one full pack prevents delivery to either party");
        bag.clearContent();
        h.assertTrue(runEstateCommand(player, command) == 1, "the original parties receive the complete division");
        UUID receipt = TestamentData.id(estate, "Receipt");
        h.assertTrue(runEstateCommand(player, "saga church intestate divide collect-for " + deceased + " " + heir.getUUID()) == 1
                && receipt.equals(TestamentData.id(estate, "Receipt"))
                && stock.isEmpty() && !IntestateEstateService.locked(level.getBlockEntity(position))
                && count(player.getInventory(), "oak_log") == 3 && count(bag, "oak_log") == 2
                && bag.getItem(1).is(Items.IRON_AXE) && bag.getItem(1).getDamageValue() == 27,
                "odd remainder rotates, original axe is preserved, both retries share the same receipt");
        if (signed.getBooleanOr("MinorGuardian", false)) {
            var destination = RightsStateData.get(server).context(ContainerIds.npcPersonal(heir.getCharacterId()));
            h.assertTrue(destination.defaultBeneficialOwner().equals(SubjectRef.character(heir.getCharacterId()))
                    && count(player.getInventory(), "iron_axe") == 0, "the guardian cannot take the minor's original tool");
            var equipment = new com.jgeted.sagadyssey.npc.container.NpcEquipMenu(1, player.getInventory(), heir);
            h.assertTrue(!equipment.getSlot(7).mayPickup(player) && equipment.quickMoveStack(player, 7).isEmpty()
                    && bag.getItem(1).getDamageValue() == 27, "equipment menu cannot take the minor's original tool");
            com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_MINOR_ESTATE_ACCEPT heir={} guardian={} receipt={}",
                    heir.getCharacterId(), TestamentData.id(signed, "Guide"), receipt);
        }
        var ledger = TransferLedgerData.get(server);
        h.assertTrue(ledger.receipt(receipt).lawful()
                && ledger.audits().stream().filter(audit -> audit.transferId().equals(receipt)).count() == 1,
                "both shares use a single successful transfer");
        var saved = IntestateEstateData.get(server).save(new CompoundTag(), server.registryAccess());
        h.assertTrue(receipt.equals(TestamentData.id(IntestateEstateData.load(saved, server.registryAccess()).find(deceased), "Receipt")),
                "joint receipt can be read from persistent data");
        com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_DIVISION_ACCEPT deceased={} heir={} receipt={} logs=3+2 axeDamage=27", deceased, heir.getCharacterId(), receipt);
        removePhysicalPlayer(h, player);
        return receipt;
    }

    private static void saveTestament(GameTestHelper h, UUID deed, NpcBase executor, NpcBase beneficiary, NpcBase clerk) {
        saveTestament(h, deed, executor, beneficiary, clerk, tag -> {});
    }

    private static void saveTestament(GameTestHelper h, UUID deed, NpcBase executor, NpcBase beneficiary, NpcBase clerk,
                                      java.util.function.Consumer<CompoundTag> extra) {
        var server = h.getLevel().getServer();
        var tag = new CompoundTag();
        tag.store("Deed", UUIDUtil.CODEC, deed);
        tag.store("Executor", UUIDUtil.CODEC, executor.getUUID());
        tag.store("Beneficiary", UUIDUtil.CODEC, beneficiary.getUUID());
        tag.store("Clerk", UUIDUtil.CODEC, clerk.getUUID());
        tag.putLong("Position", executor.blockPosition().asLong());
        extra.accept(tag);
        try {
            NbtIo.writeCompressed(tag, server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .resolve("p4-testament-restart.nbt"));
            server.saveEverything(true, true, true);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("cannot save testament checkpoint", failure);
        }
    }

    private static void resumeTestament(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var tag = readTestamentCheckpoint(server);
        var position = BlockPos.of(tag.getLongOr("Position", 0));
        force(level, position, position);
        h.succeedWhen(() -> {
            var executor = level.getEntity(TestamentData.id(tag, "Executor"));
            var beneficiary = level.getEntity(TestamentData.id(tag, "Beneficiary"));
            var clerk = level.getEntity(TestamentData.id(tag, "Clerk"));
            h.assertTrue(executor instanceof NpcBase && beneficiary instanceof NpcBase && clerk instanceof NpcBase,
                    "all three original bodies loaded in the restarted process");
            UUID deed = TestamentData.id(tag, "Deed");
            var recipient = (NpcBase) beneficiary;
            h.assertTrue(TestamentService.status(server, deed, (NpcBase) executor).contains("已核验")
                    && recipient.getPersonalInventory().isEmpty(), "probate and original escrow survived without early delivery");
            UUID receipt = TestamentService.deliver(deed, (NpcBase) executor, recipient, (NpcBase) clerk);
            h.assertTrue(receipt.equals(TestamentService.deliver(deed, (NpcBase) executor, recipient, (NpcBase) clerk))
                    && recipient.getPersonalInventory().getItem(0).is(Items.IRON_AXE)
                    && recipient.getPersonalInventory().getItem(0).getDamageValue() == 27,
                    "the exact original was delivered only once after restart");
            com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_TESTAMENT_RESTORE deed={} receipt={}", deed, receipt);
        });
    }

    private static CompoundTag readTestamentCheckpoint(net.minecraft.server.MinecraftServer server) {
        try {
            return NbtIo.readCompressed(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .resolve("p4-testament-restart.nbt"), NbtAccounter.unlimitedHeap());
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("cannot load original testament checkpoint", failure);
        }
    }

    private static void restoreTestamentClock(net.minecraft.server.MinecraftServer server) {
        try {
            var saved = NbtIo.readCompressed(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .resolve("level.dat"), NbtAccounter.unlimitedHeap()).getCompoundOrEmpty("Data");
            server.getWorldData().overworldData().setGameTime(saved.getLongOr("Time", 0) + 1);
            server.getWorldData().overworldData().setDayTime(saved.getLongOr("DayTime", 0) + 1);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("cannot restore the original testament world clock", failure);
        }
    }

    private static boolean blockedEstate(Runnable attempt) {
        try {
            attempt.run();
            return false;
        } catch (IllegalStateException | IllegalArgumentException expected) {
            return true;
        }
    }

    @GameTest(template = "fieldwork_empty", batch = "testament_debt", timeoutTicks = 220)
    public static void estatePaysRealEmeraldDebtBeforeDeliveringRemainder(GameTestHelper h) {
        if ("debt-verify".equals(System.getProperty("sagadyssey.testament.restart"))) {
            resumeEstateDebt(h);
            return;
        }
        exerciseEstateDebt(h, Kind.EMERALD, 5, 2);
    }

    @GameTest(template = "fieldwork_empty", batch = "testament_debt", timeoutTicks = 220)
    public static void estateCanRunOutWhileRealGoodsDebtRemains(GameTestHelper h) {
        exerciseEstateDebt(h, Kind.GOODS, 2, 4);
    }

    @GameTest(template = "fieldwork_empty", batch = "testament_debt", timeoutTicks = 250)
    public static void estatePaysTheRegisteredInstitutionTreasury(GameTestHelper h) {
        exerciseInstitutionEstate(h, false);
    }

    @GameTest(template = "fieldwork_empty", batch = "testament_debt", timeoutTicks = 250)
    public static void estateNeedsBothTransferAndTreasuryEvidence(GameTestHelper h) {
        exerciseInstitutionEstate(h, true);
    }

    private static void exerciseInstitutionEstate(GameTestHelper h, boolean interruptedAccounting) {
        String phase = System.getProperty("sagadyssey.testament.restart", "");
        if (phase.equals("institution-debt-verify")) {
            resumeInstitutionEstate(h);
            return;
        }
        var level = h.getLevel();
        var server = level.getServer();
        int shift = interruptedAccounting ? 1376 : 1184;
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)), h.absolutePos(new BlockPos(shift + 40, 1, shift + 12)));
        var f = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT, shift);
        var clerk = f.host();
        var author = npc(h, new BlockPos(shift + 14, 1, shift + 6), false);
        var beneficiary = npc(h, new BlockPos(shift + 14, 1, shift + 7), false);
        var steward = npc(h, new BlockPos(shift + 15, 1, shift + 7), false);
        var executor = physicalTestPlayer(h);
        UUID executorId = CharacterRegistry.ensureCurrent(executor).id();
        var counter = f.temple().counter();
        placeForEstate(clerk, counter, -.5, .5);
        placeForEstate(executor, counter, 1.5, .5);
        for (var npc : List.of(clerk, author, beneficiary, steward)) npc.setNoAi(true);
        var at = new BlockPos(shift + 24, 1, shift + 7);
        var position = h.absolutePos(at);
        h.setBlock(at.getX(), at.getY(), at.getZ(), Blocks.BARREL);
        var treasury = (Container) level.getBlockEntity(position);
        var institutions = InstitutionData.get(server);
        var rights = RightsStateData.get(server);
        var credits = CreditLedgerData.get(server);
        UUID guild = UUID.randomUUID();
        var owner = SubjectRef.institution(guild);
        var guildSettlement = institutions.institution(f.temple().id()).settlementId();
        var treasuryId = com.jgeted.sagadyssey.social.production.ProductionContainerIds.resolve(server,
                level.dimension().identifier().toString(), position);
        var stewardPrincipal = SubjectRef.character(steward.getCharacterId());
        InstitutionService.establish(institutions, rights, guild, "estate fixture guild", InstitutionKind.CRAFT_GUILD,
                guildSettlement, treasuryId, stewardPrincipal,
                Set.of(OfficeAuthority.MANAGE_TREASURY), level.getGameTime(), "physical local guild treasury");
        var office = institutions.officesHeld(guild, stewardPrincipal, level.getGameTime()).getFirst();
        UUID agreement = UUID.randomUUID();
        var stock = new ItemStack(Items.EMERALD, 5);
        author.getPersonalInventory().setItem(0, stock);
        h.runAtTickTime(35, () -> {
            long now = level.getGameTime();
            CreditService.issue(credits, rights, agreement, guildSettlement, owner, SubjectRef.character(author.getCharacterId()),
                    CreditPurpose.TRADE_PURCHASE, 2, now, now + 1200, List.of(), List.of(), Map.of(), "existing credit contract");
            UUID deed = TestamentService.deposit(f.temple(), author, clerk, executor, beneficiary, stock, 5);
            h.assertTrue(blockedEstate(() -> TestamentService.repayInstitution(deed, agreement, executor, steward, clerk, position)),
                    "institution cannot be paid from a living depositor's estate");
            h.runAfterDelay(3, () -> {
                MinecraftApi.kill(author);
                TestamentService.verify(deed, executor, clerk);
                h.assertTrue(TestamentService.debts(deed, executor, clerk).stream().anyMatch(line -> line.contains("repay-institution"))
                        && blockedEstate(() -> TestamentService.deliver(deed, executor, beneficiary, clerk))
                        && blockedEstate(() -> TestamentService.repay(deed, Kind.EMERALD, agreement, executor, steward, clerk)),
                        "executor can read the debt, a private payment or early inheritance cannot use the estate");
                placeForEstate(clerk, position, -.5, 1.5);
                placeForEstate(executor, position, .5, 1.5);
                placeForEstate(steward, position, 1.5, 1.5);
                h.runAfterDelay(3, () -> {
                    var command = institutionRepayment(deed, agreement, steward, clerk, position);
                    var wrongPosition = position.offset(2, 0, 0);
                    level.setBlockAndUpdate(wrongPosition, Blocks.BARREL.defaultBlockState());
                    h.assertTrue(runEstateCommand(executor, institutionRepayment(deed, agreement, steward, clerk, wrongPosition)) == 0
                            && treasury.isEmpty(), "same-room unregistered barrel cannot receive payment");
                    institutions.revokeOffice(office.id());
                    h.assertTrue(runEstateCommand(executor, command) == 0 && credits.agreement(agreement).outstandingEmeralds() == 2,
                            "revoked treasurer cannot accept on behalf of the guild");
                    InstitutionService.appoint(institutions, guild, owner, stewardPrincipal, "财库执事",
                            Set.of(OfficeAuthority.MANAGE_TREASURY), level.getGameTime(), 0);
                    for (int i = 0; i < treasury.getContainerSize(); i++) treasury.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
                    h.assertTrue(runEstateCommand(executor, command) == 0 && credits.agreement(agreement).outstandingEmeralds() == 2,
                            "a full treasury cannot reduce the debt");
                    treasury.clearContent();
                    if (interruptedAccounting) {
                        stageInstitutionPayment(h, deed, agreement, executor, steward, clerk, owner, position);
                        removePhysicalPlayer(h, executor);
                        h.succeed();
                        return;
                    }
                    h.assertTrue(runEstateCommand(executor, command) == 1 && credits.agreement(agreement).outstandingEmeralds() == 0
                            && count(treasury, "emerald") == 2 && steward.getPersonalInventory().isEmpty(),
                            "exactly two original emeralds reach the institution without entering the steward inventory");
                    var paymentRow = TestamentData.get(server).deed(deed).getListOrEmpty("DebtPayments").getCompoundOrEmpty(0);
                    UUID payment = TestamentData.id(paymentRow, "Receipt");
                    h.assertTrue(runEstateCommand(executor, command) == 1 && count(treasury, "emerald") == 2
                            && credits.payment(payment).emeralds() == 2, "replay returns the original transaction");
                    if (phase.equals("institution-debt-prepare")) {
                        saveTestament(h, deed, steward, beneficiary, clerk, tag -> {
                            tag.store("ExecutorProfile", UUIDUtil.CODEC, executor.getUUID());
                            tag.store("ExecutorCharacter", UUIDUtil.CODEC, executorId);
                            tag.store("Agreement", UUIDUtil.CODEC, agreement);
                            tag.store("Payment", UUIDUtil.CODEC, payment);
                            tag.putLong("Treasury", position.asLong());
                        });
                    } else {
                        finishInstitutionEstate(h, deed, executor, beneficiary, clerk, treasury, payment);
                    }
                    removePhysicalPlayer(h, executor);
                    h.succeed();
                });
            });
        });
    }

    private static void stageInstitutionPayment(GameTestHelper h, UUID deed, UUID agreement, net.minecraft.server.level.ServerPlayer executor,
                                                LivingEntity steward, LivingEntity clerk, SubjectRef owner, BlockPos position) {
        var server = h.getLevel().getServer();
        var data = TestamentData.get(server);
        var row = data.deed(deed);
        var credits = CreditLedgerData.get(server);
        var ledger = TransferLedgerData.get(server);
        var rights = RightsStateData.get(server);
        var endpoint = InstitutionEstatePayment.treasury(server, owner, h.getLevel().dimension().identifier().toString(), position);
        var vault = ContainerIds.named("testament-custody:" + deed);
        var destination = endpoint.context().containerId();
        var deceased = SubjectRef.character(TestamentData.id(row, "Author"));
        long now = h.getLevel().getGameTime();
        var request = new TransferRequest(UUID.randomUUID(), SubjectRef.character(TestamentService.person(executor)),
                TransferIntent.PAYMENT, List.of(new TransferLeg(vault, destination,
                com.jgeted.sagadyssey.social.credit.EstateCreditSettlement.EMERALD, 2)),
                List.of(new ExpectedRevision(vault, rights.context(vault).revision()),
                        new ExpectedRevision(destination, endpoint.context().revision())),
                com.jgeted.sagadyssey.social.credit.EstateCreditSettlement.authority(deed, Kind.EMERALD, agreement), now,
                Map.of(vault, deceased));
        var payment = new CompoundTag();
        payment.putString("Kind", Kind.EMERALD.name());
        payment.putString("CreditorType", owner.type().name());
        payment.store("Agreement", UUIDUtil.CODEC, agreement);
        payment.store("Creditor", UUIDUtil.CODEC, owner.id());
        endpoint.recordLocation(payment, TestamentService.person(steward));
        row.put("PendingDebt", payment);
        data.begin(row, request, "DEBT");
        h.assertTrue(new TransferService(rights, ledger).submit(request, Map.of(
                vault, new TransferEndpoint(vault, data.custody(row, server.registryAccess())),
                destination, new TransferEndpoint(destination, endpoint.inventory())), now).successful(),
                "the original stock moves before the credit ledger is updated");
        var command = institutionRepayment(deed, agreement, steward, clerk, position);
        h.assertTrue(runEstateCommand(executor, command) == 0
                && credits.agreement(agreement).outstandingEmeralds() == 2
                && count(endpoint.inventory(), "emerald") == 2, "accounting is held when the treasury acknowledgement is missing");
        endpoint.acknowledge(request.transferId());
        h.assertTrue(runEstateCommand(executor, command) == 1
                && credits.agreement(agreement).outstandingEmeralds() == 0
                && credits.payment(request.transferId()).emeralds() == 2
                && count(endpoint.inventory(), "emerald") == 2
                && ledger.audits().stream().filter(audit -> audit.transferId().equals(request.transferId())).count() == 1,
                "when both original proofs are present, accounting completes without moving stock again");
    }

    private static String institutionRepayment(UUID deed, UUID agreement, LivingEntity steward, LivingEntity clerk, BlockPos position) {
        return "saga church testament repay-institution " + deed + " " + agreement + " " + steward.getUUID() + " "
                + clerk.getUUID() + " " + position.getX() + " " + position.getY() + " " + position.getZ();
    }

    @GameTest(template = "fieldwork_empty", batch = "institution_credit", timeoutTicks = 220)
    public static void borrowersAcceptAndRepayPhysicalInstitutionLoans(GameTestHelper h) {
        String phase = System.getProperty("sagadyssey.testament.restart", "");
        if (phase.equals("credit-verify")) {
            resumeInstitutionLoan(h);
            return;
        }
        var level = h.getLevel();
        var server = level.getServer();
        int shift = 1540;
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)), h.absolutePos(new BlockPos(shift + 40, 1, shift + 12)));
        var fixture = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT, shift);
        var steward = fixture.guest();
        steward.setNoAi(true);
        var officer = physicalTestPlayer(h);
        var borrower = physicalTestPlayer(h);
        UUID issuer = CharacterRegistry.ensureCurrent(officer).id();
        UUID debtor = CharacterRegistry.ensureCurrent(borrower).id();
        var relative = new BlockPos(shift + 24, 1, shift + 7);
        BlockPos at = h.absolutePos(relative);
        h.setBlock(relative.getX(), relative.getY(), relative.getZ(), Blocks.BARREL);
        var treasury = (Container) level.getBlockEntity(at);
        treasury.setItem(0, new ItemStack(Items.EMERALD, 8));
        placeForEstate(officer, at, -.5, 1.5);
        placeForEstate(borrower, at, .5, 1.5);
        placeForEstate(steward, at, 1.5, 1.5);
        var institutions = InstitutionData.get(server);
        var credits = CreditLedgerData.get(server);
        UUID guild = UUID.randomUUID();
        UUID settlement = institutions.institution(fixture.temple().id()).settlementId();
        var treasuryId = com.jgeted.sagadyssey.social.production.ProductionContainerIds.resolve(server,
                level.dimension().identifier().toString(), at);
        var powers = Set.of(OfficeAuthority.MANAGE_TREASURY, OfficeAuthority.APPOINT_OFFICER);
        var issuerRef = SubjectRef.character(issuer);
        InstitutionService.establish(institutions, RightsStateData.get(server), guild, "local credit chest",
                InstitutionKind.CRAFT_GUILD, settlement, treasuryId, issuerRef, powers, level.getGameTime(), "physical loan chest");
        InstitutionService.appoint(institutions, guild, issuerRef, SubjectRef.character(steward.getCharacterId()),
                "treasurer", Set.of(OfficeAuthority.MANAGE_TREASURY), level.getGameTime(), 0);
        h.runAtTickTime(35, () -> {
            long now = level.getGameTime();
            String coords = at.getX() + " " + at.getY() + " " + at.getZ();
            String offer = "saga credit offer " + guild + " " + borrower.getUUID() + " 3 2 trade_purchase " + coords;
            h.assertTrue(runEstateCommand(borrower, offer.replace(borrower.getUUID().toString(), officer.getUUID().toString())) == 0
                    && runEstateCommand(officer, offer) == 1, "only the authorized original officer can propose");
            UUID cancelled = credits.institutionCreditIds(debtor, now).getFirst();
            h.assertTrue(runEstateCommand(borrower, "saga credit cancel " + cancelled) == 0
                    && runEstateCommand(officer, "saga credit cancel " + cancelled) == 1
                    && credits.institutionCreditIds(debtor, now).isEmpty(), "only the issuer can withdraw an unaccepted proposal");
            h.assertTrue(runEstateCommand(officer, offer) == 1, "officer may issue a fresh proposal");
            UUID id = credits.institutionCreditIds(debtor, now).getFirst();
            h.assertTrue(runEstateCommand(borrower, "saga credit mine") == 1 && runEstateCommand(borrower, "saga credit inspect " + id) == 1
                    && credits.institutionCreditIds(steward.getCharacterId(), now).isEmpty()
                    && runEstateCommand(officer, "saga credit accept " + id) == 0
                    && credits.agreement(id) == null && count(treasury, "emerald") == 8,
                    "only borrower can accept, and a proposal moves no items");
            var originalOffice = institutions.officesHeld(guild, issuerRef, now).getFirst();
            institutions.revokeOffice(originalOffice.id());
            h.assertTrue(runEstateCommand(borrower, "saga credit accept " + id) == 0 && credits.agreement(id) == null,
                    "borrower consent does not restore a revoked officer");
            InstitutionService.appoint(institutions, guild, SubjectRef.institution(guild), issuerRef, "treasurer", powers, now, 0);
            if (phase.equals("credit-prepare")) {
                saveTestament(h, id, steward, fixture.host(), fixture.host(), tag -> {
                    tag.putLong("Treasury", at.asLong());
                    tag.store("OfficerProfile", UUIDUtil.CODEC, officer.getUUID());
                    tag.store("BorrowerProfile", UUIDUtil.CODEC, borrower.getUUID());
                    tag.store("OfficerCharacter", UUIDUtil.CODEC, issuer);
                    tag.store("BorrowerCharacter", UUIDUtil.CODEC, debtor);
                });
            } else {
                completeInstitutionLoan(h, at, treasury, officer, borrower, steward, id);
            }
            removePhysicalPlayer(h, borrower);
            removePhysicalPlayer(h, officer);
            h.succeed();
        });
    }

    private static void resumeInstitutionLoan(GameTestHelper h) {
        var level = h.getLevel();
        var tag = readTestamentCheckpoint(level.getServer());
        var at = BlockPos.of(tag.getLongOr("Treasury", 0));
        force(level, at, at);
        var officer = physicalTestPlayer(h, TestamentData.id(tag, "OfficerProfile"));
        var borrower = physicalTestPlayer(h, TestamentData.id(tag, "BorrowerProfile"));
        UUID id = TestamentData.id(tag, "Deed");
        h.assertTrue(CharacterRegistry.ensureCurrent(officer).id().equals(TestamentData.id(tag, "OfficerCharacter"))
                && CharacterRegistry.ensureCurrent(borrower).id().equals(TestamentData.id(tag, "BorrowerCharacter")),
                "both original characters return after restart");
        placeForEstate(officer, at, -.5, 1.5);
        placeForEstate(borrower, at, .5, 1.5);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(level.getEntity(TestamentData.id(tag, "Executor")) instanceof NpcBase
                && level.getBlockEntity(at) instanceof Container, "wait for the original treasury and successor")).thenExecute(() -> {
            var credits = CreditLedgerData.get(level.getServer());
            h.assertTrue(credits.institutionCreditIds(TestamentData.id(tag, "BorrowerCharacter"), level.getGameTime()).contains(id)
                    && credits.agreement(id) == null, "restart restores the unaccepted terms only");
            completeInstitutionLoan(h, at, (Container) level.getBlockEntity(at), officer, borrower,
                    (NpcBase) level.getEntity(TestamentData.id(tag, "Executor")), id);
            removePhysicalPlayer(h, borrower);
            removePhysicalPlayer(h, officer);
        }).thenSucceed();
    }

    private static void completeInstitutionLoan(GameTestHelper h, BlockPos at, Container treasury,
                                                net.minecraft.server.level.ServerPlayer officer,
                                                net.minecraft.server.level.ServerPlayer borrower, NpcBase steward, UUID id) {
        var credits = CreditLedgerData.get(h.getLevel().getServer());
        String accept = "saga credit accept " + id;
        String repay = "saga credit repay " + id + " " + steward.getUUID();
        var inventory = borrower.getInventory();
        for (int i = 0; i < inventory.getNonEquipmentItems().size(); i++) inventory.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        h.assertTrue(runEstateCommand(borrower, accept) == 0 && credits.agreement(id) == null
                && count(treasury, "emerald") == 8 && count(inventory, "emerald") == 0,
                "a full backpack cannot receive emeralds in equipment slots or incur a debt");
        inventory.clearContent();
        placeForEstate(officer, at, -6.5, 1.5);
        h.assertTrue(runEstateCommand(borrower, accept) == 0 && credits.agreement(id) == null, "original issuer must be present");
        placeForEstate(officer, at, -.5, 1.5);
        h.assertTrue(runEstateCommand(borrower, accept) == 1 && runEstateCommand(borrower, accept) == 1
                && count(treasury, "emerald") == 5 && count(inventory, "emerald") == 3, "finance the borrower once");
        var agreement = credits.agreement(id);
        h.assertTrue(agreement.principalEmeralds() == 3 && agreement.outstandingEmeralds() == 3
                && agreement.dueAt() - agreement.issuedAt() == 48_000 && agreement.creditor().type() == SubjectRef.SubjectType.INSTITUTION
                && EstateCreditSettlement.debt(credits, Kind.EMERALD, id, agreement.debtor().id()).outstanding() == 3,
                "the same physical loan appears in estate accounting with the original terms");
        for (int i = 0; i < treasury.getContainerSize(); i++) treasury.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        h.assertTrue(runEstateCommand(borrower, repay) == 0 && credits.agreement(id).outstandingEmeralds() == 3
                && count(inventory, "emerald") == 3, "a full treasury cannot reduce the principal");
        treasury.clearContent();
        treasury.setItem(0, new ItemStack(Items.EMERALD, 5));
        h.assertTrue(runEstateCommand(officer, repay) == 0 && runEstateCommand(borrower, repay) == 1
                && runEstateCommand(borrower, repay) == 1 && credits.agreement(id).outstandingEmeralds() == 0
                && count(inventory, "emerald") == 0 && count(treasury, "emerald") == 8
                && count(steward.getPersonalInventory(), "emerald") == 0, "original borrower repays the real chest once");
    }

    private static void placeForEstate(LivingEntity actor, BlockPos position, double x, double z) {
        actor.setPos(position.getX() + x, position.getY(), position.getZ() + z);
    }

    private static void resumeInstitutionEstate(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var tag = readTestamentCheckpoint(server);
        var position = BlockPos.of(tag.getLongOr("Treasury", 0));
        force(level, position, position);
        var executor = physicalTestPlayer(h, TestamentData.id(tag, "ExecutorProfile"));
        h.assertTrue(CharacterRegistry.ensureCurrent(executor).id().equals(TestamentData.id(tag, "ExecutorCharacter")),
                "the same executor returns after restart");
        placeForEstate(executor, position, .5, 1.5);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(level.getEntity(TestamentData.id(tag, "Executor")) instanceof NpcBase
                && level.getEntity(TestamentData.id(tag, "Beneficiary")) instanceof NpcBase
                && level.getEntity(TestamentData.id(tag, "Clerk")) instanceof NpcBase
                && level.getBlockEntity(position) instanceof Container, "wait for the original parties and original treasury")).thenExecute(() -> {
            var steward = (NpcBase) level.getEntity(TestamentData.id(tag, "Executor"));
            var beneficiary = (NpcBase) level.getEntity(TestamentData.id(tag, "Beneficiary"));
            var clerk = (NpcBase) level.getEntity(TestamentData.id(tag, "Clerk"));
            UUID deed = TestamentData.id(tag, "Deed"), payment = TestamentData.id(tag, "Payment");
            UUID agreement = TestamentData.id(tag, "Agreement");
            var treasury = (Container) level.getBlockEntity(position);
            h.assertTrue(CreditLedgerData.get(server).agreement(agreement).outstandingEmeralds() == 0
                    && count(treasury, "emerald") == 2 && steward.getPersonalInventory().isEmpty(), "same treasury, payment and balance on reload");
            h.assertTrue(runEstateCommand(executor, institutionRepayment(deed, agreement, steward, clerk, position)) == 1
                    && count(treasury, "emerald") == 2, "replay never adds another deposit");
            finishInstitutionEstate(h, deed, executor, beneficiary, clerk, treasury, payment);
            removePhysicalPlayer(h, executor);
        }).thenSucceed();
    }

    private static void finishInstitutionEstate(GameTestHelper h, UUID deed, LivingEntity executor, NpcBase beneficiary,
                                                NpcBase clerk, Container treasury, UUID payment) {
        var server = h.getLevel().getServer();
        var row = TestamentData.get(server).deed(deed);
        var temple = ReligionData.get(server).temple(TestamentData.id(row, "Temple"));
        placeForEstate(clerk, temple.counter(), -.5, .5);
        placeForEstate(executor, temple.counter(), 1.5, .5);
        TestamentService.deliver(deed, executor, beneficiary, clerk);
        h.assertTrue(count(treasury, "emerald") == 2 && count(beneficiary.getPersonalInventory(), "emerald") == 3
                && TestamentData.id(row.getListOrEmpty("DebtPayments").getCompoundOrEmpty(0), "Receipt").equals(payment),
                "the beneficiary receives only the three-emerald remainder");
        com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_INSTITUTION_ESTATE_ACCEPT deed={} payment={} treasury=2 bequest=3", deed, payment);
    }

    private static void exerciseEstateDebt(GameTestHelper h, Kind kind, int deposit, int principal) {
        var level = h.getLevel();
        var server = level.getServer();
        int shift = kind == Kind.EMERALD ? 1120 : 1280;
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)),
                h.absolutePos(new BlockPos(shift + 40, 1, shift + 12)));
        var f = fixture(h, TempleRecord.Role.CLERGY_OFFICIANT, shift);
        var clerk = f.host();
        var author = npc(h, new BlockPos(shift + 14, 1, shift + 6), false);
        var executor = npc(h, new BlockPos(shift + 15, 1, shift + 6), false);
        var beneficiary = npc(h, new BlockPos(shift + 14, 1, shift + 7), false);
        var creditor = npc(h, new BlockPos(shift + 15, 1, shift + 7), false);
        var counter = f.temple().counter();
        clerk.setCommand(NpcCommand.STAY);
        clerk.setPos(counter.getX() - .5, counter.getY(), counter.getZ() + .5);
        var type = kind == Kind.EMERALD ? Items.EMERALD : Items.BREAD;
        var item = ItemFingerprint.of(new ItemStack(type));
        author.getPersonalInventory().setItem(0, new ItemStack(type, deposit));
        h.runAtTickTime(35, () -> {
            UUID agreement = openTestEstateDebt(f, author, creditor, kind, type, principal);
            UUID deed = TestamentService.deposit(f.temple(), author, clerk, executor, beneficiary,
                    author.getPersonalInventory().getItem(0), deposit);
            h.assertTrue(blockedEstate(() -> TestamentService.repay(deed, kind, agreement, executor, creditor, clerk)),
                    "no payment while the original debtor is alive");
            h.runAfterDelay(3, () -> {
                MinecraftApi.kill(author);
                TestamentService.verify(deed, executor, clerk);
                h.assertTrue(TestamentService.debts(deed, executor, clerk).getFirst().contains(agreement.toString())
                                && blockedEstate(() -> TestamentService.debts(deed, beneficiary, clerk))
                                && blockedEstate(() -> TestamentService.deliver(deed, executor, beneficiary, clerk))
                                && blockedEstate(() -> TestamentService.repay(deed, kind, agreement, executor, beneficiary, clerk)),
                        "only the executor sees the debt, the wrong creditor cannot receive it, and inheritance waits");
                var credits = CreditLedgerData.get(server);
                var creditorBag = creditor.getPersonalInventory();
                for (int i = 0; i < creditorBag.getContainerSize(); i++) creditorBag.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
                h.assertTrue(blockedEstate(() -> TestamentService.repay(deed, kind, agreement, executor, creditor, clerk))
                                && com.jgeted.sagadyssey.social.credit.EstateCreditSettlement.debt(
                                        credits, kind, agreement, author.getCharacterId()).outstanding() == principal,
                        "a full creditor bag leaves the debt untouched");
                creditorBag.clearContent();
                UUID payment = TestamentService.repay(deed, kind, agreement, executor, creditor, clerk);
                int paid = Math.min(deposit, principal);
                var ledger = TransferLedgerData.get(server);
                h.assertTrue(payment.equals(TestamentService.repay(deed, kind, agreement, executor, creditor, clerk))
                                && ledger.receipt(payment).lawful() && SupplyFlowService.count(creditorBag, item) == paid
                                && com.jgeted.sagadyssey.social.credit.EstateCreditSettlement.debt(
                                        credits, kind, agreement, author.getCharacterId()).outstanding() == principal - paid,
                        "only one real transfer and one credit debit occur");
                if (kind == Kind.EMERALD && "debt-prepare".equals(System.getProperty("sagadyssey.testament.restart"))) {
                    saveEstateDebt(h, deed, executor, beneficiary, clerk, creditor, agreement, payment);
                    h.succeed();
                    return;
                }
                if (deposit > principal) {
                    TestamentService.deliver(deed, executor, beneficiary, clerk);
                    h.assertTrue(SupplyFlowService.count(beneficiary.getPersonalInventory(), item) == deposit - principal,
                            "the beneficiary only receives the remainder");
                } else {
                    h.assertTrue(blockedEstate(() -> TestamentService.deliver(deed, executor, beneficiary, clerk))
                                    && beneficiary.getPersonalInventory().isEmpty()
                                    && TestamentService.debts(deed, executor, clerk).getFirst().contains("尚欠 " + (principal - paid)),
                            "an exhausted estate preserves the unpaid balance without charging the beneficiary");
                }
                var loaded = TestamentData.load(TestamentData.get(server).save(new CompoundTag(), server.registryAccess()), server.registryAccess());
                h.assertTrue(loaded.deed(deed).getListOrEmpty("DebtPayments").size() == 1, "one debt receipt survives serialization");
                h.succeed();
            });
        });
    }

    private static void saveEstateDebt(GameTestHelper h, UUID deed, NpcBase executor, NpcBase beneficiary,
                                       NpcBase clerk, NpcBase creditor, UUID agreement, UUID payment) {
        saveTestament(h, deed, executor, beneficiary, clerk, tag -> {
            tag.store("Creditor", UUIDUtil.CODEC, creditor.getUUID());
            tag.store("Agreement", UUIDUtil.CODEC, agreement);
            tag.store("Payment", UUIDUtil.CODEC, payment);
        });
    }

    private static void resumeEstateDebt(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var tag = readTestamentCheckpoint(server);
        var position = BlockPos.of(tag.getLongOr("Position", 0));
        force(level, position, position);
        h.succeedWhen(() -> {
            var executor = level.getEntity(TestamentData.id(tag, "Executor"));
            var beneficiary = level.getEntity(TestamentData.id(tag, "Beneficiary"));
            var clerk = level.getEntity(TestamentData.id(tag, "Clerk"));
            var creditor = level.getEntity(TestamentData.id(tag, "Creditor"));
            h.assertTrue(executor instanceof NpcBase && beneficiary instanceof NpcBase && clerk instanceof NpcBase
                    && creditor instanceof NpcBase, "the original parties loaded after restart");
            UUID deed = TestamentData.id(tag, "Deed"), agreement = TestamentData.id(tag, "Agreement");
            UUID payment = TestamentData.id(tag, "Payment");
            var executorNpc = (NpcBase) executor;
            var beneficiaryNpc = (NpcBase) beneficiary;
            var clerkNpc = (NpcBase) clerk;
            var creditorNpc = (NpcBase) creditor;
            h.assertTrue(CreditLedgerData.get(server).agreement(agreement).outstandingEmeralds() == 0
                            && CreditLedgerData.get(server).payment(payment).emeralds() == 2
                            && count(creditorNpc.getPersonalInventory(), "emerald") == 2
                            && beneficiaryNpc.getPersonalInventory().isEmpty(),
                    "the original payment and stock survived without an early inheritance");
            h.assertTrue(payment.equals(TestamentService.repay(deed, Kind.EMERALD, agreement, executorNpc, creditorNpc, clerkNpc)),
                    "replay returns the old payment");
            UUID release = TestamentService.deliver(deed, executorNpc, beneficiaryNpc, clerkNpc);
            h.assertTrue(count(creditorNpc.getPersonalInventory(), "emerald") == 2
                            && count(beneficiaryNpc.getPersonalInventory(), "emerald") == 3,
                    "the beneficiary receives only the preserved remainder");
            com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("P4_ESTATE_DEBT_RESTORE deed={} debtReceipt={} legacyReceipt={}",
                    deed, payment, release);
        });
    }

    private static UUID openTestEstateDebt(Fixture f, NpcBase author, NpcBase creditor, Kind kind, Item type, int principal) {
        var server = MinecraftApi.server(author);
        long now = author.level().getGameTime();
        var credits = CreditLedgerData.get(server);
        var rights = RightsStateData.get(server);
        var debtor = SubjectRef.character(author.getCharacterId());
        var lender = SubjectRef.character(creditor.getCharacterId());
        UUID agreement = UUID.randomUUID();
        if (kind == Kind.EMERALD) {
            var place = InstitutionData.get(server).institution(f.temple().id()).settlementId();
            CreditService.issue(credits, rights, agreement, place, lender, debtor,
                    CreditPurpose.TRADE_PURCHASE, principal, now, now + 1200, List.of(), List.of(), Map.of(), "fixture purchase");
        } else {
            UUID from = ContainerIds.npcPersonal(lender.id()), to = ContainerIds.npcPersonal(debtor.id());
            var source = rights.ensureContext(from, "creditor", lender, lender, AccessPolicy.PRIVATE);
            var target = rights.ensureContext(to, "debtor", debtor, debtor, AccessPolicy.PRIVATE);
            creditor.getPersonalInventory().setItem(0, new ItemStack(type, principal));
            long due = now + 1200;
            var request = new TransferRequest(agreement, lender, TransferIntent.DELIVERY,
                    List.of(new TransferLeg(from, to, ItemFingerprint.of(new ItemStack(type)), principal)),
                    List.of(new ExpectedRevision(from, source.revision()), new ExpectedRevision(to, target.revision())),
                    "goods_credit:" + due, now);
            var transfers = TransferLedgerData.get(server);
            new TransferService(rights, transfers).submit(request, Map.of(
                    from, new TransferEndpoint(from, creditor.getPersonalInventory()),
                    to, new TransferEndpoint(to, author.getPersonalInventory())), now);
            InKindCreditService.confirmDelivery(credits, transfers, request, lender.id(), debtor.id(), due);
        }
        return agreement;
    }

    @GameTest(template = "fieldwork_empty", batch = "phase8", timeoutTicks = 1_400)
    public static void dictationRequiresConfirmationAndProducesOnePhysicalCopy(GameTestHelper h) {
        var f = fixture(h, TempleRecord.Role.SCRIBE_TEACHER);
        var server = h.getLevel().getServer();
        var counter = f.temple().counter();
        f.host().setPos(counter.getX() + 1.5, counter.getY(), counter.getZ() + 0.5);
        f.guest().setPos(counter.getX() + 0.5, counter.getY(), counter.getZ() + 1.5);
        materials(f.box());
        var draft = ChurchLifeService.dictate(server, f.temple(), f.guest(), f.host(),
                com.jgeted.sagadyssey.social.language.SocialLanguageData.Language.VERNACULAR,
                "Request for a witness", "Please come to the chapel after the market.");
        var data = ChurchLifeData.get(server);
        h.assertTrue(data.activities().stream().noneMatch(activity -> draft.id().equals(activity.source()))
                && count(f.box(), "paper") == 6, "Dictation alone does not start the job or consume stock");
        var activity = ChurchLifeService.confirmDictation(server, draft.id(), f.guest());
        h.assertTrue(activity.id().equals(ChurchLifeService.confirmDictation(server, draft.id(), f.guest()).id()),
                "Confirming twice retains one work order");
        h.succeedWhen(() -> {
            h.assertTrue(data.activity(activity.id()).stage() == ChurchActivity.Stage.COMPLETED,
                    "The clerk completed a real manuscript " + data.activity(activity.id()));
            var copy = data.record(activity.id());
            h.assertTrue(copy.source().equals(draft.id()) && copy.text().equals(draft.text())
                    && copy.parties().contains(f.guest().getCharacterId()) && ChurchLifeService.physicalPresent(server, copy),
                    "The real copy retains the agreed statement and access");
            h.assertTrue(count(f.box(), "paper") == 3 && count(f.box(), "ink_sac") == 1
                    && count(f.box(), "leather") == 1, "One set of materials was consumed");
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "phase8", timeoutTicks = 1_400)
    public static void paidDictationSettlesTheFrozenQuoteAndTheOriginalBookOnce(GameTestHelper h) {
        var f = fixture(h, TempleRecord.Role.SCRIBE_TEACHER);
        var server = h.getLevel().getServer();
        var counter = f.temple().counter();
        f.host().setPos(counter.getX() + 1.5, counter.getY(), counter.getZ() + 0.5);
        var buyer = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "DictationBuyer"));
        buyer.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        buyer.setPos(counter.getX() + 0.5, counter.getY(), counter.getZ() + 1.5);
        com.jgeted.sagadyssey.social.character.CharacterRegistry.ensureCurrent(buyer);
        buyer.getInventory().setItem(0, new ItemStack(Items.EMERALD, 5));
        materials(f.box());
        var data = ChurchLifeData.get(server);
        data.dictationRate(f.temple().id(), 2);
        var draft = ChurchLifeService.dictate(server, f.temple(), buyer, f.host(),
                com.jgeted.sagadyssey.social.language.SocialLanguageData.Language.VERNACULAR,
                "Delivery statement", "I will come to collect the original.");
        data.dictationRate(f.temple().id(), 4);
        h.assertTrue(DictationFees.quoted(server, draft.id()) == 2, "Later tariffs cannot change this quote");
        var job = ChurchLifeService.confirmDictation(server, draft.id(), buyer);
        h.assertTrue(count(buyer.getInventory(), "emerald") == 5, "Confirmation does not charge before delivery");
        h.succeedWhen(() -> {
            h.assertTrue(data.activity(job.id()).stage() == ChurchActivity.Stage.COMPLETED,
                    "The actual commissioned manuscript is completed");
            var book = data.record(job.id());
            var treasury = f.temple().treasury().position();
            buyer.setPos(treasury.getX() + 1.5, treasury.getY(), treasury.getZ() + 0.5);
            var receipt = DictationFees.collect(server, draft.id(), buyer);
            var replay = DictationFees.collect(server, draft.id(), buyer);
            h.assertTrue(receipt.transferId().equals(replay.transferId()) && count(buyer.getInventory(), "emerald") == 3
                    && count(f.box(), "emerald") == 2, "One original quote and one actual payment");
            h.assertTrue(SupplyFlowService.count(buyer.getInventory(), book.physical()) == 1
                            && SupplyFlowService.count(f.box(), book.physical()) == 0
                            && ChurchLifeService.canRead(server, book, ReligionService.currentCharacter(buyer)),
                    "The original component-bearing manuscript moved from the archive and is now readable by its buyer");
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "commissioned_reading", timeoutTicks = 240)
    public static void commissionedTranslationChecksConsentAndPaysTheOriginalFee(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        String phase = System.getProperty("sagadyssey.testament.restart", "");
        if (phase.equals("reading-verify")) {
            resumeReading(h);
            return;
        }
        int shift = 1696;
        force(level, h.absolutePos(new BlockPos(shift, 1, shift)), h.absolutePos(new BlockPos(shift + 40, 1, shift + 12)));
        var fixture = fixture(h, TempleRecord.Role.SCRIBE_TEACHER, shift);
        var scribe = fixture.host();
        scribe.setNoAi(true);
        var buyer = physicalTestPlayer(h);
        var outsider = physicalTestPlayer(h);
        UUID listener = CharacterRegistry.ensureCurrent(buyer).id();
        UUID visitor = CharacterRegistry.ensureCurrent(outsider).id();
        var temple = fixture.temple();
        var shelf = temple.treasury().position();
        if (phase.isEmpty()) level.setBlockAndUpdate(shelf, Blocks.SHULKER_BOX.defaultBlockState());
        var archive = (Container) level.getBlockEntity(shelf);
        var orders = ReadingOrders.get(server);
        var language = SocialLanguageData.Language.LATIN;
        var skills = SocialLanguageData.get(server);
        skills.set(scribe.getCharacterId(), language, new SocialLanguageData.Skills(2, 2, 3, 2));
        var draft = new ChurchRecord(UUID.randomUUID(), temple.id(), null, null, scribe.getCharacterId(),
                temple.treasury().containerId(), level.getGameTime(), "Market petition", "Meet at the south door at dusk.",
                ChurchRecord.Access.PUBLIC_TEXT, Set.of(), 0.9, null, "church.source_text", language);
        archive.setItem(0, ChurchLifeClientFixture.intakeBook(draft));
        var original = ChurchLifeService.catalogue(server, temple, 0, ChurchRecord.Access.PUBLIC_TEXT, language);
        InstitutionService.appoint(InstitutionData.get(server), temple.id(), SubjectRef.institution(temple.id()),
                SubjectRef.character(listener), "treasurer", Set.of(OfficeAuthority.MANAGE_TREASURY), level.getGameTime(), 0);
        h.runAtTickTime(35, () -> {
            String fee = "saga church reading-fee " + temple.id() + " ";
            var counter = temple.counter();
            placeForEstate(buyer, counter, .5, .5);
            placeForEstate(outsider, counter, 1.5, .5);
            h.assertTrue(runEstateCommand(outsider, fee + "3") == 0 && runEstateCommand(buyer, fee + "2") == 1,
                    "only the current treasury manager can set a fee in person");
            placeForEstate(scribe, shelf, -.5, 1.5);
            placeForEstate(buyer, shelf, .5, 1.5);
            placeForEstate(outsider, shelf, 1.5, 1.5);
            String request = "saga church request-reading " + original.id() + " " + scribe.getUUID() + " ";
            h.assertTrue(runEstateCommand(buyer, request + "LATIN") == 0
                    && runEstateCommand(buyer, "saga church read " + original.id()) == 0, "the text and request language require independent skills");
            h.assertTrue(runEstateCommand(buyer, request + "VERNACULAR") == 0 && orders.mine(buyer).isEmpty(),
                    "no quote is created in a missing rendition");
            String register = "saga church register-translation " + original.id() + " VERNACULAR \"市集请愿\" 请在黄昏到南门集合。";
            h.assertTrue(runEstateCommand(outsider, register) == 0, "an unrelated visitor cannot register an interpretation");
            InstitutionService.appoint(InstitutionData.get(server), temple.id(), SubjectRef.institution(temple.id()),
                    SubjectRef.character(visitor), "translator", Set.of(OfficeAuthority.MANAGE_LIBRARY), level.getGameTime(), 0);
            h.assertTrue(runEstateCommand(outsider, register) == 0, "an appointed writer must still be able to read the original");
            skills.set(visitor, language, new SocialLanguageData.Skills(2, 2, 3, 2));
            h.assertTrue(runEstateCommand(outsider, register) == 1, "an authorized bilingual writer registers the actual rendition");
            h.assertTrue(runEstateCommand(buyer, request + "VERNACULAR") == 1 && orders.mine(buyer).size() == 1,
                    "the ordinary command quotes a translation into a language the listener understands");
            var first = orders.mine(buyer).getFirst();
            h.assertTrue(runEstateCommand(outsider, "saga church confirm-reading " + first.id()) == 0 && orders.mine(outsider).isEmpty()
                    && runEstateCommand(buyer, "saga church cancel-reading " + first.id()) == 1
                    && runEstateCommand(buyer, "saga church confirm-reading " + first.id()) == 0,
                    "a nearby bystander cannot take over the order, and the listener can cancel without paying");
            h.assertTrue(runEstateCommand(buyer, request + "VERNACULAR") == 1 && runEstateCommand(buyer, "saga church my-readings") == 1
                    && orders.mine(buyer).getFirst().emeralds() == 2 && count(archive, "emerald") == 0
                    && KnowledgeStateData.get(server).beliefsAbout(listener, temple.id()).isEmpty(),
                    "before consent, there is neither a fee nor a learned document");
            var order = orders.mine(buyer).getFirst();
            placeForEstate(buyer, counter, .5, .5);
            h.assertTrue(runEstateCommand(buyer, fee + "4") == 1, "the later fee can change");
            placeForEstate(buyer, shelf, .5, 1.5);
            if (phase.equals("reading-prepare")) {
                saveTestament(h, order.id(), scribe, fixture.guest(), scribe, tag -> {
                    tag.store("ListenerProfile", UUIDUtil.CODEC, buyer.getUUID());
                    tag.store("ListenerCharacter", UUIDUtil.CODEC, listener);
                    tag.store("Document", UUIDUtil.CODEC, original.id());
                });
            } else {
                finishReading(h, buyer, scribe, original, order.id(), archive);
                h.assertTrue(KnowledgeStateData.get(server).beliefsAbout(visitor, temple.id()).isEmpty(),
                        "a bystander near a commissioned reading never acquires its contents");
                var free = new ChurchRecord(UUID.randomUUID(), temple.id(), null, null, scribe.getCharacterId(),
                        temple.treasury().containerId(), level.getGameTime(), "Parish notice", "Meet next morning.",
                        ChurchRecord.Access.PUBLIC_TEXT, Set.of(), 0.9, null, "church.source_text");
                ChurchLifeData.get(server).put(free);
                placeForEstate(buyer, counter, .5, 1.5);
                placeForEstate(scribe, counter, 1.5, 1.5);
                h.assertTrue(runEstateCommand(buyer, request.replace(original.id().toString(), free.id().toString()) + "VERNACULAR") == 1,
                        "an oral reading at the counter is still available");
                var freeOrder = orders.mine(buyer).stream().filter(row -> row.document().equals(free.id())).findFirst().orElseThrow();
                h.assertTrue(freeOrder.emeralds() == 0 && runEstateCommand(buyer, "saga church confirm-reading " + freeOrder.id()) == 1
                        && orders.mine(buyer).stream().anyMatch(row -> row.id().equals(freeOrder.id()) && row.completed())
                        && count(archive, "emerald") == 2, "the separate free route makes a receipt with no transfer");
            }
            removePhysicalPlayer(h, outsider);
            removePhysicalPlayer(h, buyer);
            h.succeed();
        });
    }

    private static void resumeReading(GameTestHelper h) {
        var level = h.getLevel();
        var tag = readTestamentCheckpoint(level.getServer());
        var original = ChurchLifeData.get(level.getServer()).record(TestamentData.id(tag, "Document"));
        var treasury = ReligionData.get(level.getServer()).temple(original.temple()).treasury().position();
        force(level, treasury, treasury);
        var buyer = physicalTestPlayer(h, TestamentData.id(tag, "ListenerProfile"));
        h.assertTrue(CharacterRegistry.ensureCurrent(buyer).id().equals(TestamentData.id(tag, "ListenerCharacter")),
                "the original listener returns in the new process");
        placeForEstate(buyer, treasury, .5, 1.5);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(level.getEntity(TestamentData.id(tag, "Executor")) instanceof NpcBase
                        && level.getBlockEntity(treasury) instanceof Container, "original scribe and treasury are loaded"))
                .thenExecute(() -> {
                    finishReading(h, buyer, (NpcBase) level.getEntity(TestamentData.id(tag, "Executor")), original,
                            TestamentData.id(tag, "Deed"), (Container) level.getBlockEntity(treasury));
                    removePhysicalPlayer(h, buyer);
                }).thenSucceed();
    }

    private static void finishReading(GameTestHelper h, net.minecraft.server.level.ServerPlayer buyer, NpcBase scribe,
                                      ChurchRecord original, UUID id, Container treasury) {
        var server = h.getLevel().getServer();
        var listener = ReligionService.currentCharacter(buyer);
        var knowledge = KnowledgeStateData.get(server);
        var orders = ReadingOrders.get(server);
        var order = orders.mine(buyer).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
        String confirm = "saga church confirm-reading " + id;
        h.assertTrue(order.emeralds() == 2 && !order.completed(), "the original fee is frozen");
        h.assertTrue(runEstateCommand(buyer, confirm) == 0 && count(treasury, "emerald") == 0
                && knowledge.beliefsAbout(listener, original.temple()).isEmpty(), "failed payment gives no contents");
        buyer.getInventory().setItem(0, new ItemStack(Items.EMERALD, 5));
        var shelf = ReligionData.get(server).temple(original.temple()).treasury().position();
        placeForEstate(scribe, shelf, -.5, 5.5);
        h.assertTrue(runEstateCommand(buyer, confirm) == 0 && count(buyer.getInventory(), "emerald") == 5,
                "the scribe must still be in range");
        placeForEstate(scribe, shelf, -.5, 1.5);
        var saved = treasury.removeItemNoUpdate(0);
        h.assertTrue(runEstateCommand(buyer, confirm) == 0 && knowledge.beliefsAbout(listener, original.temple()).isEmpty(),
                "a missing original cannot be translated or charged");
        treasury.setItem(0, saved);
        h.assertTrue(runEstateCommand(buyer, confirm) == 1, "the actual document is translated after payment");
        var complete = orders.mine(buyer).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
        var payment = TransferLedgerData.get(server).receipt(complete.receipt());
        var learned = knowledge.beliefsAbout(listener, original.temple());
        h.assertTrue(learned.size() == 1 && learned.getFirst().displayValue().equals("请在黄昏到南门集合。")
                && learned.getFirst().provenanceChain().equals(List.of(original.id(), scribe.getCharacterId()))
                && !ChurchLifeService.canRead(server, original, listener), "actual hearing records one source and never grants literacy");
        h.assertTrue(complete.completed() && payment != null && payment.successful() && payment.lawful()
                && runEstateCommand(buyer, confirm) == 1 && learned.equals(knowledge.beliefsAbout(listener, original.temple()))
                && count(buyer.getInventory(), "emerald") == 3 && count(treasury, "emerald") == 2
                && SupplyFlowService.count(treasury, original.physical()) == 1, "a replay returns one receipt with no extra charge or disclosure");
    }

    private record Fixture(TempleRecord temple,NpcBase host,NpcBase guest,Container box,InstitutionOffice office){}
    /** A physical server-side student, not a network/UI test. No real-client login handlers are run. */
    private static net.minecraft.server.level.ServerPlayer physicalTestPlayer(GameTestHelper h){return physicalTestPlayer(h,UUID.randomUUID());}
    private static net.minecraft.server.level.ServerPlayer physicalTestPlayer(GameTestHelper h,UUID profileId){var s=h.getLevel().getServer();var profile=new com.mojang.authlib.GameProfile(profileId,"p8student");var p=new net.minecraft.server.level.ServerPlayer(s,h.getLevel(),profile,net.minecraft.server.level.ClientInformation.createDefault());var connection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);new io.netty.channel.embedded.EmbeddedChannel(connection);p.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(s,connection,p,net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false)){
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet){}
            
        };testPlayers(s).add(p);h.getLevel().addNewPlayer(p);h.runAtTickTime(1999,()->{testPlayers(s).remove(p);p.discard();});return p;}
    /** PlayerList exposes an immutable view; this isolated test fixture bypasses only login transport. */
    @SuppressWarnings("unchecked") private static List<net.minecraft.server.level.ServerPlayer> testPlayers(net.minecraft.server.MinecraftServer s){try{var field=net.minecraft.server.players.PlayerList.class.getDeclaredField("players");field.setAccessible(true);return (List<net.minecraft.server.level.ServerPlayer>)field.get(s.getPlayerList());}catch(ReflectiveOperationException e){throw new IllegalStateException("physical student fixture unavailable",e);}}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void nativeBookInterfaceCannotBypassPrivateArchivePolicy(GameTestHelper h) {
        var f = fixture(h, TempleRecord.Role.SCRIBE_TEACHER);
        var server = h.getLevel().getServer();
        var source = source(h, f, ChurchRecord.Access.CONFIDENTIAL);
        var player = new net.minecraft.server.level.ServerPlayer(server, h.getLevel(),
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "p8reader"),
                net.minecraft.server.level.ClientInformation.createDefault());
        UUID person = ReligionService.character(player);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        var book = f.box().getItem(0).copy();
        var legacyDraft = new ChurchRecord(UUID.randomUUID(), f.temple().id(), null, null, UUID.randomUUID(),
                f.temple().treasury().containerId(), h.getLevel().getGameTime(), "旧书原题", "仅在服务端保存的正文。",
                ChurchRecord.Access.CONFIDENTIAL, Set.of(), .9, null, "church.source_text");
        var oldStack = ChurchLifeClientFixture.intakeBook(legacyDraft);
        var oldIdentity = ItemFingerprint.of(oldStack);
        f.box().setItem(3, oldStack.copy());
        var archived = ChurchLifeService.catalogue(server, f.temple(), 3, ChurchRecord.Access.CONFIDENTIAL);
        h.assertTrue(archived.physical().equals(oldIdentity), "cataloguing preserves the original physical identity");
        assertSafeBookSerialization(h, oldStack, oldIdentity, legacyDraft);
        assertSafeBookSerialization(h, book, source.physical(), source);
        player.getInventory().setItem(0, book);
        var held = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem(player, hand);
        ChurchLifeEvents.book(held);
        h.assertTrue(held.isCanceled(), "A native book cannot expose a restricted text");

        var at = h.absolutePos(new BlockPos(18, 1, 6));
        h.getLevel().setBlockAndUpdate(at, Blocks.LECTERN.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LecternBlock.HAS_BOOK, true));
        var lectern = (net.minecraft.world.level.block.entity.LecternBlockEntity) h.getLevel().getBlockEntity(at);
        lectern.setBook(book);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at),
                net.minecraft.core.Direction.UP, at, false);
        var mounted = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(player, hand, at, hit);
        ChurchLifeEvents.lectern(mounted);
        h.assertTrue(mounted.isCanceled() && KnowledgeStateData.get(server).beliefsAbout(person, f.temple().id()).isEmpty(),
                "A lectern must apply the same authorization and cannot create knowledge");
        h.succeed();
    }

    private static void assertSafeBookSerialization(GameTestHelper h, ItemStack original, ItemFingerprint identity, ChurchRecord record) {
        var registries = h.getLevel().registryAccess();
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), registries);
        try {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, original);
            var clientStack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
            h.assertTrue(identity.matches(clientStack), "inventory synchronization preserves the original item identity");
            var cover = clientStack.get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT);
            h.assertTrue(cover != null && !cover.title().raw().equals(record.title())
                    && cover.pages().stream().noneMatch(page -> page.raw().getString().contains(record.text())),
                    "inventory synchronization carries the cover without the restricted title and text");
            var disk = ItemStack.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), original).getOrThrow();
            h.assertTrue(!disk.toString().contains(record.text()) && !disk.toString().contains(record.title()),
                    "NBT item serialization shares the same cover and omits the confidential text");
        } finally {
            buffer.release();
        }
    }
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void plannedReligiousRolesDoNotRunLegacyBardMoraleAura(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);h.assertTrue(!new com.jgeted.sagadyssey.npc.ai.BardSupportGoal(f.host()).canUse(),"BARD is capability compatibility, not a religious morale aura");h.succeed();}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void explicitClientFixtureDoesNotOverwriteStockAndCannotBeDuplicated(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var s=MinecraftApi.server(f.host());var player=new net.minecraft.server.level.ServerPlayer(s,h.getLevel(),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"p8client"),net.minecraft.server.level.ClientInformation.createDefault());var pos=f.temple().counter();player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);f.box().setItem(26,new ItemStack(Items.DIAMOND,7));int before=CharacterRegistryData.get(s).allCharacters().size();
        ChurchLifeClientFixture.prepare(player,f.temple());int after=CharacterRegistryData.get(s).allCharacters().size();h.assertTrue(after>=before+6&&count(f.box(),"paper")==12&&f.box().getItem(26).is(Items.DIAMOND)&&f.box().getItem(26).getCount()==7,"explicit six new fixture bodies and debug stock; existing stock untouched");ChurchLifeClientFixture.prepare(player,f.temple());h.assertTrue(CharacterRegistryData.get(s).allCharacters().size()==after&&count(f.box(),"paper")==12,"same fixture intent does not spawn/donate twice");h.assertTrue(!ChurchLifeData.get(s).activity(ChurchLifeClientFixture.id(f.temple().id(),"lesson")).consent().contains(ReligionService.character(player)),"OP demo never signs consent for a player");h.succeed();}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=2000)
    public static void concentratedClientFixtureCompletesAllTenJobsForActuallyPresentStudent(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var s=MinecraftApi.server(f.host());var player=physicalTestPlayer(h);var pos=f.temple().counter();player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);ChurchLifeClientFixture.prepare(player,f.temple());var d=ChurchLifeData.get(s);UUID lesson=ChurchLifeClientFixture.id(f.temple().id(),"lesson"),person=ReligionService.character(player);ChurchLifeService.consent(s,lesson,player);
        h.succeedWhen(()->{for(String key:ChurchLifeClientFixture.JOBS){var a=d.activity(ChurchLifeClientFixture.id(f.temple().id(),key));h.assertTrue(a.stage()==ChurchActivity.Stage.COMPLETED,"concentrated actual fixture "+key+": "+a.stage()+" "+a.work()+" "+a.detail());}h.assertTrue(d.exposure(lesson,person)==40&&KnowledgeStateData.get(s).beliefsAbout(person,f.temple().id()).stream().anyMatch(b->b.displayValue().contains("灌溉知识示例")),"present student really attended and learned the actual source");h.assertTrue(count(f.box(),"paper")==3&&count(f.box(),"ink_sac")==1&&count(f.box(),"leather")==1,"three manuscripts consumed exact real materials once");int bodies=CharacterRegistryData.get(s).allCharacters().size();ChurchLifeClientFixture.prepare(player,f.temple());h.assertTrue(CharacterRegistryData.get(s).allCharacters().size()==bodies&&count(f.box(),"paper")==3,"completed fixture replay cannot add bodies or materials");testPlayers(s).remove(player);player.discard();});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void lateStudentDoesNotReceiveAnEntireCourseAtSettlement(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var r=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);var late=npc(h,new BlockPos(15,1,8),false);var a=schedule(h,f,ChurchActivity.Kind.LESSON,r.id(),List.of(f.guest(),late),1,500);ChurchLifeService.consent(MinecraftApi.server(f.host()),a.id(),f.guest());h.succeedWhen(()->{var d=ChurchLifeData.get(MinecraftApi.server(f.host()));if(d.activity(a.id()).work()>=20&&!d.activity(a.id()).consent().contains(late.getCharacterId()))ChurchLifeService.consent(MinecraftApi.server(late),a.id(),late);h.assertTrue(d.activity(a.id()).stage()==ChurchActivity.Stage.COMPLETED,"lesson done");h.assertTrue(d.exposure(a.id(),late.getCharacterId())<40&&KnowledgeStateData.get(MinecraftApi.server(late)).beliefsAbout(late.getCharacterId(),f.temple().id()).stream().noneMatch(b->b.provenanceChain().contains(r.id())),"late arrival is not full teaching credit");});}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=650)
    public static void hostDeathReleasesUnfinishedMaterialsWithoutProducingABook(GameTestHelper h){var f=fixture(h,TempleRecord.Role.SCRIBE_TEACHER);var r=source(h,f,ChurchRecord.Access.PUBLIC_TEXT);materials(f.box());var a=schedule(h,f,ChurchActivity.Kind.COPY,r.id(),List.of(),0,500);h.runAtTickTime(20,()->{ChurchLifeTask.onDeath(f.host());f.host().discard();});h.succeedWhen(()->h.assertTrue(ChurchLifeData.get(h.getLevel().getServer()).activity(a.id()).stage()==ChurchActivity.Stage.CANCELLED&&count(f.box(),"paper")==6&&RightsStateData.get(h.getLevel().getServer()).reservationsForToken("production:"+a.id(),h.getLevel().getGameTime()).isEmpty(),"unfinished author death cancels and frees real inputs"));}
    @GameTest(template="fieldwork_empty",batch="phase8",timeoutTicks=100)
    public static void localGuildCooperationAndConflictDoNotOverwriteCharacterFaction(GameTestHelper h){var f=fixture(h,TempleRecord.Role.CLERGY_OFFICIANT);var s=MinecraftApi.server(f.host());var inst=InstitutionData.get(s);ChapelBootstrapService.appoint(s,f.temple(),SubjectRef.institution(f.temple().id()),f.host(),TempleRecord.Role.TEMPLE_REPRESENTATIVE);UUID guild=UUID.randomUUID();InstitutionService.establish(inst,RightsStateData.get(s),guild,"local guild",InstitutionKind.CRAFT_GUILD,inst.institution(f.temple().id()).settlementId(),UUID.randomUUID(),SubjectRef.character(f.guest().getCharacterId()),Set.of(OfficeAuthority.NEGOTIATE_TREATY),h.getLevel().getGameTime(),"local reciprocal access");String faction=CharacterRegistryData.get(s).byId(f.guest().getCharacterId()).factionId();var c=ChurchLifeService.propose(s,UUID.randomUUID(),f.temple(),SubjectRef.institution(guild),f.guest(),h.getLevel().getGameTime()+1000,"行会与教堂共同安排教学时段，各自保有物资产权");ChurchLifeService.sign(s,c.id(),f.host(),true);ChurchLifeService.sign(s,c.id(),f.guest(),false);h.assertTrue(inst.relation(f.temple().id(),guild,h.getLevel().getGameTime()).kind()==InstitutionRelationKind.TRADE_COMPACT,"specific local collaboration");var dispute=ChurchLifeService.complain(s,f.guest(),c.id(),guild,"教学时段义务疑未履行，应核对双方签名和现场记录");h.assertTrue(dispute.claimant().equals(SubjectRef.institution(guild))&&inst.relation(f.temple().id(),guild,h.getLevel().getGameTime()).kind()==InstitutionRelationKind.JURISDICTION_DISPUTE&&CharacterRegistryData.get(s).byId(f.guest().getCharacterId()).factionId().equals(faction),"specific evidence and bilateral dispute; no global faction/identity rewrite");h.succeed();}
    private static Fixture fixture(GameTestHelper h,TempleRecord.Role role){return fixture(h,role,0);}
    private static Fixture fixture(GameTestHelper h,TempleRecord.Role role,int shift){for(int x=0;x<40;x++)for(int z=0;z<12;z++)h.setBlock(x+shift,0,z+shift,Blocks.STONE);
        if(shift>=1000)for(int x=0;x<40;x++)for(int z=0;z<12;z++)for(int y=1;y<=6;y++)h.setBlock(x+shift,y,z+shift,Blocks.AIR);
        var s=h.getLevel().getServer();var anchor=h.absolutePos(new BlockPos(shift,1,shift));String dim=h.getLevel().dimension().identifier().toString();var registry=SettlementRegistryData.get(s);registry.registerGeneratedBuilding(s,dim,anchor,"sagadyssey:chapel_misty_moon","church","small",h.getLevel().getGameTime());var building=registry.buildingAt(dim,anchor,"sagadyssey:chapel_misty_moon");
        h.setBlock(shift+12,1,shift+4,Blocks.BARREL);h.setBlock(shift+4,1,shift+5,Blocks.BARREL);var owner=SubjectRef.character(UUID.randomUUID());var t=ChapelBootstrapService.bind(s,building.key(),h.absolutePos(new BlockPos(shift+12,1,shift+4)),h.absolutePos(new BlockPos(shift+4,1,shift+5)),h.absolutePos(new BlockPos(shift+14,1,shift+6)),owner,2,3);var host=npc(h,new BlockPos(shift+12,1,shift+5),true);var office=ChapelBootstrapService.appoint(s,t,owner,host,role);var guest=npc(h,new BlockPos(shift+14,1,shift+8),false);return new Fixture(t,host,guest,(Container)com.jgeted.sagadyssey.gametest.PortedGameTests.blockEntity(h, new BlockPos(shift+12,1,shift+4)),office);}
    private static NpcBase npc(GameTestHelper h,BlockPos p,boolean work){var n=h.spawn(NpcEntityTypes.NPC_BASE.get(),p);n.setCharacterId(UUID.randomUUID());n.setProfession(NpcProfession.BARD);n.setCommand(work?NpcCommand.WORK:NpcCommand.STAY);n.setPersistenceRequired();n.getPersonalInventory().clearContent();n.getTransportInventory().clearContent();n.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);n.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);var d=CharacterRegistryData.get(MinecraftApi.server(n));d.ensureNpcCharacter(n.getCharacterId(),"phase8",n.getSocialClass(),n.getOffice(),"sagadyssey:church",h.getLevel().getGameTime());d.bindNpcBody(n.getCharacterId(),h.getLevel().dimension().identifier().toString(),n.getUUID(),h.getLevel().getGameTime());NpcBrainRuntime.setMode(n,NpcBehaviorMode.PLANNED);return n;}
    private static ChurchActivity schedule(GameTestHelper h,Fixture f,ChurchActivity.Kind kind,UUID source,List<NpcBase> people,int min,int window){long now=h.getLevel().getGameTime();return ChurchLifeService.schedule(MinecraftApi.server(f.host()),UUID.randomUUID(),f.temple(),kind,f.temple().counter(),null,source,people.stream().map(NpcBase::getCharacterId).toList(),min,now,now+window,40);}
    private static ChurchRecord source(GameTestHelper h,Fixture f,ChurchRecord.Access access){var r=new ChurchRecord(UUID.randomUUID(),f.temple().id(),null,null,f.host().getCharacterId(),f.temple().treasury().containerId(),h.getLevel().getGameTime(),"实际教材","具体的灌溉知识：水渠应当连接农田。",access,Set.of(),.7,null,"church.source_text");f.box().setItem(0,ChurchLifeClientFixture.intakeBook(r));return ChurchLifeService.catalogue(MinecraftApi.server(f.host()),f.temple(),0,access);}
    private static void materials(Container c){c.setItem(1,new ItemStack(Items.PAPER,6));c.setItem(2,new ItemStack(Items.INK_SAC,2));c.setItem(3,new ItemStack(Items.LEATHER,2));}
    private static int count(Container c,String id){return SupplyFlowService.count(c,new ItemFingerprint("minecraft:"+id,0));}
    private static void force(ServerLevel l,BlockPos from,BlockPos to){for(int x=(Math.min(from.getX(),to.getX())>>4)-1;x<=(Math.max(from.getX(),to.getX())>>4)+1;x++)for(int z=(Math.min(from.getZ(),to.getZ())>>4)-1;z<=(Math.max(from.getZ(),to.getZ())>>4)+1;z++){l.setChunkForced(x,z,true);l.getChunk(x,z);}}
}
