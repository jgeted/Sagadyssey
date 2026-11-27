package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.gametest.PortedGameTests.*;

import com.jgeted.sagadyssey.core.MinecraftApi;
import net.minecraft.core.UUIDUtil;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.brain.fieldwork.*;
import com.jgeted.sagadyssey.npc.entity.*;
import com.jgeted.sagadyssey.npc.identity.NpcConversationAction;
import com.jgeted.sagadyssey.npc.identity.NpcConversationService;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.household.*;
import com.jgeted.sagadyssey.social.life.*;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.work.NpcWorkContext;
import com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData;
import com.jgeted.sagadyssey.worldsim.rights.*;
import com.jgeted.sagadyssey.worldsim.transfer.*;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.util.*;

/** Controlled migration proof; supported generator fixtures, never relabeled natural discovery or human play. */
@GameTestHolder("sagadyssey_p3") @PrefixGameTestTemplate(false)
@net.neoforged.fml.common.EventBusSubscriber(modid="sagadyssey")
public final class ResidentContinuityP3GameTests {
    private static final Identifier EMPTY=Identifier.parse("sagadyssey_p3:empty");
    private static CompoundTag previous;
    private static final Set<UUID> pausedAtSpawn=new HashSet<>();
    private static String phase(){return System.getProperty("sagadyssey.society.phase","");}
    @net.neoforged.bus.api.SubscribeEvent public static void originalSpawn(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e){
        if(e.getLevel() instanceof ServerLevel l&&l.getServer() instanceof GameTestServer&&phase().startsWith("p3-")&&!phase().startsWith("p3-legacy-")&&!phase().endsWith("resume")&&e.getEntity() instanceof NpcBase n&&pausedAtSpawn.add(n.getUUID()))n.setNoAi(true);
    }
    private record F(ServerLevel l,NaturalVillageBuilding source,NaturalVillageBuilding target){
        NpcBase migrant(){return NaturalVillageR1GameTests.actor(l,source,2);}
        UUID person(){return NaturalVillageLifeData.person(source,2);}
        ResidentWorkMigrationData data(){return ResidentWorkMigrationData.get(l.getServer());}
        CompoundTag app(){return data().application(person());}
        Container pantry(){return box(l,target,NaturalVillageLayout.PANTRY);}
    }
    @net.neoforged.bus.api.SubscribeEvent public static void install(net.neoforged.neoforge.event.server.ServerStartedEvent e){
        if(!(e.getServer() instanceof GameTestServer))return;
        try{var s=e.getServer();var l=s.overworld();l.getStructureManager().getOrCreate(EMPTY).load(l.holderLookup(Registries.BLOCK),TagParser.parseCompoundFully("{size:[16,6,16],entities:[],blocks:[],palette:[{Name:\"minecraft:air\"}]}"));previous=null;pausedAtSpawn.clear();
            if(!phase().startsWith("p3-")||!phase().endsWith("resume"))return;
            previous=NbtIo.readCompressed(s.getWorldPath(LevelResource.ROOT).resolve("p3-evidence.nbt"),NbtAccounter.unlimitedHeap());
            var linked=links(new F(l,NaturalVillageLifeData.decode(previous.getCompoundOrEmpty("Source")),NaturalVillageLifeData.decode(previous.getCompoundOrEmpty("Destination"))));
            check(linked.equals(previous.getCompoundOrEmpty("Links")),"original linked application, household, life, zone and property contexts restored before ticks");
            Sagadyssey.LOGGER.info("P3_RESTORE linked household/life/workzone/property/application verified before ticks stage={}",previous.getStringOr("Stage", ""));
            var saved=NbtIo.readCompressed(s.getWorldPath(LevelResource.ROOT).resolve("level.dat"),NbtAccounter.unlimitedHeap()).getCompoundOrEmpty("Data");s.getWorldData().overworldData().setGameTime(saved.getLongOr("Time", 0L)+1);s.getWorldData().overworldData().setDayTime(saved.getLongOr("DayTime", 0L)+1);
            NaturalVillageR1GameTests.visiting(l,NaturalVillageLifeData.decode(previous.getCompoundOrEmpty("Source")),true);NaturalVillageR1GameTests.visiting(l,NaturalVillageLifeData.decode(previous.getCompoundOrEmpty("Destination")),true);
        }catch(Exception ex){throw new IllegalStateException("P3 original whole-world checkpoint required",ex);}
    }
    @GameTestGenerator public static Collection<TestFunction> tests(){String p=phase();if(!p.startsWith("p3-"))return List.of();return List.of(new TestFunction("p3",p.replace('-','_'),EMPTY.toString(),p.startsWith("p3-legacy-")?80000:48000,0,true,h->{
        if(p.startsWith("p3-legacy-")){try{h.getLevel().getServer().getCommands().getDispatcher().execute("tick sprint 80000",h.getLevel().getServer().createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER).withSuppressedOutput());}catch(Exception e){throw new IllegalStateException(e);}if(p.equals("p3-legacy-caravan"))HouseholdCaravanGameTests.run(h);else NaturalVillageBoundaryGameTests.cargo(h);}
        else if(p.endsWith("resume"))resume(h);else run(h);}));}
    private static Container box(ServerLevel l,NaturalVillageBuilding b,BlockPos relative){return (Container)l.getBlockEntity(NaturalVillageLayout.at(b,relative));}
    private static void check(boolean ok,String why){if(!ok)throw new IllegalStateException(why);}
    private static int count(Container c,Item i){return SupplyFlowService.count(c,new ItemFingerprint(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i).toString(),0));}
    private static int axeDamage(NpcBase n){for(int i=0;i<n.getPersonalInventory().getContainerSize();i++)if(n.getPersonalInventory().getItem(i).is(Items.IRON_AXE))return n.getPersonalInventory().getItem(i).getDamageValue();return -1;}
    private static CompoundTag links(F f){var s=f.l().getServer();var t=new CompoundTag();t.put("Application",ResidentWorkMigrationData.get(s).save(new CompoundTag(),s.registryAccess()));
        var houses=HouseholdData.get(s);t.put("SourceHome",houses.byId(NaturalVillageLifeData.home(f.source())).save());t.put("TargetHome",houses.byId(NaturalVillageLifeData.home(f.target())).save());
        var life=NpcLifeData.get(s);t.put("Life",life.record(f.person()).save());t.put("Zone",life.workZone(f.person()).save());
        var rights=RightsStateData.get(s);t.put("SourcePrivate",rights.context(NaturalVillageEconomyData.storeId(f.source(),2)).save());t.put("Estate",rights.context(NaturalVillageEconomyData.storeId(f.target(),2)).save());return t;}
    private static void audit(F f,boolean done){var s=f.l().getServer();var n=f.migrant();var h=HouseholdData.get(s);var source=h.byId(NaturalVillageLifeData.home(f.source()));var target=h.byId(NaturalVillageLifeData.home(f.target()));
        check(n!=null&&n.getUUID().equals(NaturalVillageLifeData.body(f.source(),2))&&n.getCharacterId().equals(f.person()),"same original body and person");
        check(source.members().size()==(done?2:3)&&target.members().size()==(done?4:3),"source and destination member counts reconcile");
        check(target.members().stream().filter(m->CharacterRegistryData.get(s).byId(m.characterId()).alive()).count()==(done?3:2),"living target count excludes retained deceased historical member");
        check(h.households().stream().flatMap(x->x.members().stream()).filter(m->m.characterId().equals(f.person())).count()==1,"never dual household membership");
        check(count(box(f.l(),f.source(),NaturalVillageLayout.WOOD),Items.COBBLESTONE)==7&&count(box(f.l(),f.target(),NaturalVillageLayout.WOOD),Items.COBBLESTONE)==11&&count(n.getPersonalInventory(),Items.COBBLESTONE)==3,"personal/source/estate real stocks not inherited, copied or consumed");
        var rights=RightsStateData.get(s);check(rights.context(NaturalVillageEconomyData.storeId(f.source(),2)).defaultBeneficialOwner().equals(SubjectRef.character(f.person())),"source warehouse ownership retained");
        check(rights.context(NaturalVillageEconomyData.storeId(f.target(),2)).defaultBeneficialOwner().equals(SubjectRef.character(NaturalVillageLifeData.person(f.target(),2))),"predecessor estate ownership retained");
        check(!CharacterRegistryData.get(s).byId(NaturalVillageLifeData.person(f.target(),2)).alive(),"predecessor stays dead");
        var goods=f.data().deathGoods(NaturalVillageLifeData.person(f.target(),2));check(goods!=null&&goods.getStringOr("State", "").equals("DROPPED"),"predecessor personal goods have a real recorded disposition");
        if(f.l().getGameTime()-goods.getLongOr("At", 0L)<5000)for(var entry:MinecraftApi.listOfType(goods, "Drops",Tag.TAG_COMPOUND)){var drop=(CompoundTag)entry;check(f.l().getEntity(drop.read("Entity", UUIDUtil.CODEC).orElseThrow()) instanceof net.minecraft.world.entity.item.ItemEntity item&&ItemStack.isSameItemSameComponents(item.getItem(),MinecraftApi.parseItemOptional(s.registryAccess(),drop.getCompoundOrEmpty("Stack"))),"same predecessor-owned physical item drop persists and is not inherited");}
        if(done){check(NpcWorkContext.from(n).workplaceSettlementId().equals(f.target().settlementId())&&n.getHomeSettlementId().equals(f.target().settlementId()),"only target employment and residence active");
            var r=NpcLifeData.get(s).record(f.person());check(r.originSettlementId().equals(f.source().settlementId())&&r.institutionWorkplaceSettlementId().equals(f.target().settlementId())&&r.privateStoragePosition()==null&&r.bedPosition().equals(ResidentWorkMigrationData.bed(f.target())),"origin retained, fallback job and actual bed replaced, no estate pointer");
            check(!com.jgeted.sagadyssey.social.politics.NaturalPolityData.population(s,f.source()).contains(f.person())&&com.jgeted.sagadyssey.social.politics.NaturalPolityData.population(s,f.target()).contains(f.person()),"effective source/destination population agrees");
        }
    }
    private static boolean worked(F f){var d=FieldworkData.get(f.l().getServer());long at=f.app().getLongOr("Completed", 0L);var receipts=d.receiptsFor(f.migrant().getUUID()).stream().filter(r->r.committedAt()>=at&&r.action().operation()==FieldworkAction.Operation.CHOP).toList();
        int logs=receipts.stream().flatMap(r->r.inventoryDeltas().stream()).filter(x->x.fingerprint().equals("minecraft:oak_log#0")).mapToInt(FieldworkActionReceipt.ItemDelta::quantity).sum();
        boolean lawful=false;
        for(var entry:MinecraftApi.listOfType(d.save(new CompoundTag(),f.l().getServer().registryAccess()), "Deliveries",Tag.TAG_COMPOUND)){var delivery=(CompoundTag)entry;
            if(!delivery.read("NpcId", UUIDUtil.CODEC).orElseThrow().equals(f.migrant().getUUID())||!delivery.getStringOr("Fingerprint", "").equals("minecraft:oak_log#0")||delivery.getLongOr("CommittedAt", 0L)<at)continue;
            var receipt=TransferLedgerData.get(f.l().getServer()).receipt(delivery.read("TransferId", UUIDUtil.CODEC).orElseThrow());
            lawful=receipt!=null&&receipt.successful()&&receipt.lawful()&&receipt.finalRevisions().containsKey(NaturalVillageEconomyData.storeId(f.target(),1));
        }
        return lawful&&logs>0&&axeDamage(f.migrant())>f.app().getIntOr("InitialAxeDamage", 0)&&count(f.pantry(),Items.OAK_LOG)>0&&d.pendingCargo(f.migrant().getUUID()).getOrDefault("minecraft:oak_log#0",0)==0;
    }
    private static CompoundTag accounts(F f){var s=f.l().getServer();var out=new CompoundTag();var stores=new ListTag();var bodies=new ListTag();
        for(var b:List.of(f.source(),f.target())){for(int i=0;i<NaturalVillageLayout.stores(b).size();i++){var t=new CompoundTag();t.store("Settlement", UUIDUtil.CODEC,b.settlementId());t.store("Container", UUIDUtil.CODEC,NaturalVillageEconomyData.storeId(b,i));t.putInt("Index",i);t.put("Items",NaturalVillageEconomyData.items(box(f.l(),b,NaturalVillageLayout.stores(b).get(i)),s.registryAccess()));stores.add(t);}
            for(int i=0;i<3;i++){var t=new CompoundTag();var person=NaturalVillageLifeData.person(b,i);t.store("Person", UUIDUtil.CODEC,person);t.store("Body", UUIDUtil.CODEC,NaturalVillageLifeData.body(b,i));t.putBoolean("Alive",CharacterRegistryData.get(s).byId(person).alive());var n=NaturalVillageR1GameTests.actor(f.l(),b,i);if(n!=null){t.putLong("Position",n.blockPosition().asLong());t.put("Personal",NaturalVillageEconomyData.items(n.getPersonalInventory(),s.registryAccess()));t.put("Cargo",NaturalVillageEconomyData.items(n.getTransportInventory(),s.registryAccess()));}bodies.add(t);}}
        out.put("Stores",stores);out.put("Bodies",bodies);var a=ResidentWorkMigrationData.obligations(s,f.person(),NaturalVillageLifeData.body(f.source(),2));var d=ResidentWorkMigrationData.obligations(s,NaturalVillageLifeData.person(f.target(),2),NaturalVillageLifeData.body(f.target(),2));out.putString("ApplicantObligations",a==null?"CLEAR":a);out.putString("PredecessorObligations",d==null?"CLEAR":d);return out;
    }
    private static void save(F f,String stage){try{var s=f.l().getServer();var t=new CompoundTag();t.putString("Stage",stage);t.put("Source",NaturalVillageLifeData.get(s).village(f.source().buildingKey()));t.put("Destination",NaturalVillageLifeData.get(s).village(f.target().buildingKey()));t.put("Links",links(f));t.put("Accounts",accounts(f));t.putLong("Time",f.l().getGameTime());t.put("Migrant",MinecraftApi.saveEntity(f.migrant()));t.putInt("AxeDamage",axeDamage(f.migrant()));t.putInt("PantryLogs",count(f.pantry(),Items.OAK_LOG));t.put("Fieldwork",FieldworkData.get(s).save(new CompoundTag(),s.registryAccess()));t.put("Transfers",TransferLedgerData.get(s).save(new CompoundTag(),s.registryAccess()));
        var world=s.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();NbtIo.writeCompressed(t,world.resolve("p3-evidence.nbt"));s.saveEverything(true,true,true);
        var dst=world.resolveSibling("world-p3-snapshot");check(Files.notExists(dst),"snapshot never overwritten");
        try(var walk=Files.walk(world)){for(var p:walk.filter(Files::isRegularFile).toList()){if(p.getFileName().toString().equals("session.lock"))continue;var out=dst.resolve(world.relativize(p));Files.createDirectories(out.getParent());Files.copy(p,out);}}
        Sagadyssey.LOGGER.info("P3_SNAPSHOT stage={} person={} application={} sourceMembers={} targetMembers={} pantryLogs={} axeDamage={}",stage,f.person(),f.app().read("Id", UUIDUtil.CODEC).orElseThrow(),HouseholdData.get(s).byId(NaturalVillageLifeData.home(f.source())).members().size(),HouseholdData.get(s).byId(NaturalVillageLifeData.home(f.target())).members().size(),count(f.pantry(),Items.OAK_LOG),axeDamage(f.migrant()));
    }catch(Exception ex){throw new IllegalStateException("P3 associated world snapshot",ex);}}
    private static void run(GameTestHelper h){var f=new F(h.getLevel(), fixture(h, 0), fixture(h, 128));
        boolean[] setup={false},altered={false},restored={false};long[] began={0},blockedAt={0};CompoundTag[] unloaded={null};ItemStack[] held={ItemStack.EMPTY};net.minecraft.world.level.block.state.BlockState[] bed={null};
        TrialVisit[] trialVisit = {null};
        try{f.l().getServer().getCommands().getDispatcher().execute("tick sprint 48000",f.l().getServer().createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER).withSuppressedOutput());}catch(Exception e){throw new IllegalStateException(e);}
        h.onEachTick(()->{if(h.getTick()<120)return;var s=f.l().getServer();
            if(!setup[0]){check(f.migrant()!=null&&NaturalVillageR1GameTests.actor(f.l(),f.target(),2)!=null,"original actors initialized");
                for(int i=0;i<3;i++){NaturalVillageR1GameTests.actor(f.l(),f.source(),i).setNoAi(i==1);NaturalVillageR1GameTests.actor(f.l(),f.target(),i).setNoAi(true);}
                for(var b:List.of(f.source(),f.target())){var pantry=box(f.l(),b,NaturalVillageLayout.PANTRY);pantry.clearContent();pantry.setItem(0,new ItemStack(Items.CARROT,8));}
                box(f.l(),f.source(),NaturalVillageLayout.WOOD).clearContent();box(f.l(),f.source(),NaturalVillageLayout.WOOD).setItem(0,new ItemStack(Items.COBBLESTONE,7));box(f.l(),f.target(),NaturalVillageLayout.WOOD).clearContent();box(f.l(),f.target(),NaturalVillageLayout.WOOD).setItem(0,new ItemStack(Items.COBBLESTONE,11));f.migrant().getPersonalInventory().setItem(5,new ItemStack(Items.COBBLESTONE,3));
                var old=NaturalVillageR1GameTests.actor(f.l(),f.target(),2);
                if(phase().equals("p3-vacancy-unload")){unloaded[0]=MinecraftApi.saveEntity(old);old.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);}else {MinecraftApi.kill(old);if(phase().equals("p3-duplicate")){var before=f.data().deathGoods(old.getCharacterId());net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.living.LivingDeathEvent(old,old.damageSources().generic()));check(before.equals(f.data().deathGoods(old.getCharacterId())),"duplicate death keeps same real item disposition, no new drop or replacement");}}
                if(phase().equals("p3-food")){held[0]=f.pantry().getItem(0).copy();f.pantry().clearContent();}
                if(phase().equals("p3-food-rights")){var id=NaturalVillageEconomyData.storeId(f.target(),1);RightsStateData.get(s).putClaim(new AssetClaim(ContainerIds.named("p3-food-dispute"),id,0,new ItemFingerprint("minecraft:carrot",0),8,SubjectRef.character(f.person()),SubjectRef.household(NaturalVillageLifeData.home(f.target())),Set.of(),Set.of(),"declared disputed food negative",0));}
                if(phase().equals("p3-tool")){for(int i=0;i<f.migrant().getPersonalInventory().getContainerSize();i++)if(f.migrant().getPersonalInventory().getItem(i).is(Items.IRON_AXE)){held[0]=f.migrant().getPersonalInventory().removeItemNoUpdate(i);break;}}
                if(phase().equals("p3-retain"))NaturalVillageR1GameTests.actor(f.l(),f.source(),0).setNoAi(true);
                if(phase().equals("p3-obligation")){var id=ContainerIds.npcPersonal(f.person());var right=RightsStateData.get(s);var principal=SubjectRef.character(f.person());right.ensureContext(id,"npc:"+f.person(),principal,principal,AccessPolicy.PRIVATE);check(right.reserve(new AssetReservation(UUID.randomUUID(),id,new ItemFingerprint("minecraft:cobblestone",0),1,principal,"p3-old-obligation","pre-existing private reservation",f.l().getGameTime(),f.l().getGameTime()+2000),3,f.l().getGameTime()),"declared original reservation");}
                if (Set.of("p3-introduction-save", "p3-guarantee-save", "p3-trial-save", "p3-paid-trial-save").contains(phase()))
                    trialVisit[0] = exerciseIntroduction(f);
                else check(f.data().request(s,f.person(),f.source(),f.target()).equals("WAITING"),"formal explicit application");
                began[0]=f.l().getGameTime();setup[0]=true;
                if(phase().equals("p3-before-save")){save(f,"WAITING");h.succeed();}return;
            }
            var app=f.app();String state=app.getStringOr("State", "");long elapsed=f.l().getGameTime()-began[0];
            if (phase().equals("p3-paid-trial-save") && paidTrialCut(f).isPresent()) {
                var worker = f.migrant();
                var trial = app.getCompoundOrEmpty("PaidTrial");
                check(!trial.contains("PaidAt") && app.contains("Departed") && !state.equals("DONE"),
                        "the paid cut happens before payment and before admission");
                check(paidTrialCut(f).orElseThrow().toolDamage() == 1
                                && f.l().getBlockState(BlockPos.of(trial.getLongOr("Target", 0))).isAir()
                                && count(worker.getPersonalInventory(), Items.OAK_LOG) == 1
                                && count(f.pantry(), Items.OAK_LOG) == 0
                                && count(f.pantry(), Items.CARROT) == 6,
                        "only one real target log cut, one axe wear, and no early payment");
                audit(f, false);
                save(f, "PAID_TRIAL_CUT");
                h.succeed();
                return;
            }
            if (trialVisit[0] != null) {
                check(state.equals("WAITING") && !app.contains("Departed"), "pending trial must retain the source post");
                if (!finishTrial(f, trialVisit[0])) return;
                trialVisit[0] = null;
            }
            if(Set.of("p3-food","p3-food-rights","p3-tool","p3-retain","p3-obligation","p3-vacancy-unload").contains(phase())&&!restored[0]){
                check(state.equals("WAITING")&&HouseholdData.get(s).forMember(f.person()).id().equals(NaturalVillageLifeData.home(f.source())),"insufficient conditions keep original responsibilities and membership: "+app);
                if(elapsed<400)return;
                Sagadyssey.LOGGER.info("P3_BLOCK phase={} state={} reason={}",phase(),state,app.getStringOr("Reason", ""));
                if(phase().equals("p3-food"))f.pantry().setItem(0,held[0]);if(phase().equals("p3-tool"))f.migrant().getPersonalInventory().setItem(0,held[0]);if(phase().equals("p3-retain"))NaturalVillageR1GameTests.actor(f.l(),f.source(),0).setNoAi(false);if(phase().equals("p3-obligation"))RightsStateData.get(s).releaseReservations("p3-old-obligation");
                if(phase().equals("p3-food-rights"))RightsStateData.get(s).removeClaim(ContainerIds.named("p3-food-dispute"));
                if(phase().equals("p3-vacancy-unload")){var n=new NpcBase(NpcEntityTypes.NPC_BASE.get(),f.l());MinecraftApi.loadEntity(n, unloaded[0]);f.l().addFreshEntity(n);check(n.getCharacterId().equals(NaturalVillageLifeData.person(f.target(),2))&&CharacterRegistryData.get(s).byId(n.getCharacterId()).alive(),"same original absent worker restored alive");check(!f.app().contains("Departed")&&HouseholdData.get(s).forMember(f.person()).id().equals(NaturalVillageLifeData.home(f.source())),"no false vacancy or departure across temporary unload");save(f,"OCCUPIED_UNLOAD");Sagadyssey.LOGGER.info("P3_ACCEPT occupied original temporarily unloaded, no death or migration; existing region handoff remains authoritative");h.succeed();return;}
                restored[0]=true;
            }
            if(phase().equals("p3-timeout")){if(state.equals("WALKING")&&!altered[0]){f.l().setBlockAndUpdate(ResidentWorkMigrationData.bed(f.target()),Blocks.AIR.defaultBlockState());altered[0]=true;}if(elapsed>=24020){check(state.equals("REVIEW"),"fixed timeout preserves review, not fake arrival");audit(f,false);save(f,"REVIEW");Sagadyssey.LOGGER.info("P3_ACCEPT timeout REVIEW identity and property retained");h.succeed();}return;}
            if(phase().equals("p3-destination")&&state.equals("WALKING")&&!altered[0]){bed[0]=f.l().getBlockState(ResidentWorkMigrationData.bed(f.target()));f.l().setBlockAndUpdate(ResidentWorkMigrationData.bed(f.target()),Blocks.AIR.defaultBlockState());blockedAt[0]=f.l().getGameTime();altered[0]=true;return;}
            if(phase().equals("p3-destination")&&altered[0]&&!restored[0]){check(!state.equals("DONE"),"missing bed never commits");if(f.l().getGameTime()-blockedAt[0]<400)return;f.l().setBlockAndUpdate(ResidentWorkMigrationData.bed(f.target()),bed[0]);restored[0]=true;}
            if(phase().equals("p3-unload")&&state.equals("WALKING")&&!altered[0]){unloaded[0]=MinecraftApi.saveEntity(f.migrant());f.migrant().remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);blockedAt[0]=f.l().getGameTime();altered[0]=true;return;}
            if(phase().equals("p3-unload")&&altered[0]&&!restored[0]){check(f.migrant()==null&&CharacterRegistryData.get(s).byId(f.person()).alive()&&!state.equals("DONE"),"unloaded migrant neither dead, copied nor committed");if(f.l().getGameTime()-blockedAt[0]<400)return;var n=new NpcBase(NpcEntityTypes.NPC_BASE.get(),f.l());MinecraftApi.loadEntity(n, unloaded[0]);f.l().addFreshEntity(n);restored[0]=true;return;}
            if(Set.of("p3-walking-save", "p3-introduction-save", "p3-guarantee-save", "p3-trial-save").contains(phase())&&state.equals("WALKING")&&f.l().getGameTime()-app.getLongOr("Departed", 0L)>=40){audit(f,false);save(f,"WALKING");h.succeed();return;}
            if(phase().equals("p3-duplicate")){var id=app.read("Id", UUIDUtil.CODEC).orElseThrow();f.data().request(s,f.person(),f.source(),f.target());check(f.app().read("Id", UUIDUtil.CODEC).orElseThrow().equals(id)&&f.data().applications().size()==1,"one durable application across repeated processing");}
            if(elapsed%1000==0)Sagadyssey.LOGGER.info("P3_PROGRESS phase={} ticks={} state={} reason={} pos={} work={}",phase(),elapsed,state,app.getStringOr("Reason", ""),f.migrant()==null?"unloaded":f.migrant().blockPosition(),f.migrant()==null?"unloaded":f.migrant().getWorkActivityDetail());
            if(state.equals("DONE")){audit(f,true);if(worked(f)){save(f,"WORKED");Sagadyssey.LOGGER.info("P3_ACCEPT phase={} ticks={} samePerson={} sourceMembers=2 targetLiving=3 targetRecords=4 actualChopDeposit=true ownAxeDamage={} pantryLogs={}",phase(),elapsed,f.person(),axeDamage(f.migrant()),count(f.pantry(),Items.OAK_LOG));h.succeed();}}
        });
    }

    private static NaturalVillageBuilding fixture(GameTestHelper h, int offset) {
        if (phase().equals("p3-paid-trial-save")) {
            return NaturalVillageR1GameTests.fixture(h, offset, NaturalVillageLayout.WOOD_V2,
                    new ChunkPos(615091 + offset / 16, -784010));
        }
        return NaturalVillageR1GameTests.fixture(h, offset, NaturalVillageLayout.WOOD_V2);
    }

    private static TrialVisit exerciseIntroduction(F f) {
        var level = f.l();
        var server = level.getServer();
        var worker = f.migrant();
        var houses = HouseholdData.get(server);
        var sourceHead = CharacterRegistryData.get(server).findLoadedNpc(server,
                houses.byId(NaturalVillageLifeData.home(f.source())).headCharacterId());
        var host = CharacterRegistryData.get(server).findLoadedNpc(server,
                houses.byId(NaturalVillageLifeData.home(f.target())).headCharacterId());
        check(sourceHead != null && host != null, "the original household heads are loaded");
        var guide = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "ResidentGuide"));
        var outsider = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "WrongGuide"));
        guide.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        outsider.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var guideId = com.jgeted.sagadyssey.social.character.CharacterRegistry.ensureCurrent(guide).id();
        com.jgeted.sagadyssey.social.character.CharacterRegistry.ensureCurrent(outsider);
        guide.setPos(worker.getX() + .4, worker.getY(), worker.getZ());
        String offer = "saga household introduce-worker " + worker.getUUID() + " " + f.target().settlementId();
        int strangerResult = runAs(guide, offer);
        check(strangerResult == 0 && f.app() == null, "a stranger cannot submit an application for the resident: "
                + strangerResult + " " + f.app());
        var conversationId = UUID.randomUUID();
        var conversation = NpcConversationService.respond(guide, worker, conversationId, 0, NpcConversationAction.OPEN);
        check(!conversation.choices().isEmpty(), "the reference first meets the original worker in person");
        NpcConversationService.close(guide, conversationId);
        check(runAs(guide, offer) == 1 && runAs(guide, offer) == 1, "the command opens one durable original application");
        var application = f.app();
        String present = "saga household present-introduction " + f.person() + " ";
        guide.setPos(host.getX() + .4, host.getY(), host.getZ());
        check(runAs(guide, present + host.getUUID()) == 0, "the destination cannot accept before the source has confirmed");
        guide.setPos(sourceHead.getX() + .4, sourceHead.getY(), sourceHead.getZ());
        outsider.setPos(guide.getX(), guide.getY(), guide.getZ());
        check(runAs(outsider, present + sourceHead.getUUID()) == 0, "the wrong presenter cannot assume the reference");
        check(runAs(guide, present + sourceHead.getUUID()) == 1, "the original head confirms in person");
        check(!f.app().contains("Departed"), "the first confirmation preserves the original post and household");
        var carrots = f.pantry().getItem(0).copy();
        f.pantry().clearContent();
        guide.setPos(host.getX() + .4, host.getY(), host.getZ());
        check(runAs(guide, present + host.getUUID()) == 0, "a real shortage prevents the host from accepting");
        if (phase().equals("p3-guarantee-save")) exerciseGuarantee(f, guide, outsider, host);
        else f.pantry().setItem(0, carrots);
        if (phase().equals("p3-trial-save")) {
            String args = f.person() + " " + host.getUUID();
            check(runAs(guide, "saga household invite-work-trial " + args) == 1, "the host can request an actual trial");
            check(runAs(guide, "saga household confirm-work-trial " + args) == 0
                    && runAs(guide, present + host.getUUID()) == 0, "an empty trial cannot be verified or admit the worker");
            return new TrialVisit(guide, host);
        }
        if (phase().equals("p3-paid-trial-save")) {
            String args = f.person() + " " + host.getUUID();
            String paid = "saga household invite-paid-work-trial " + args;
            f.pantry().setItem(0, new ItemStack(Items.CARROT, 5));
            check(runAs(guide, paid) == 0 && !f.app().contains("PaidTrial"),
                    "two carrots cannot be promised from the four-carrot food floor");
            f.pantry().setItem(0, new ItemStack(Items.CARROT, 6));
            outsider.setPos(guide.getX(), guide.getY(), guide.getZ());
            check(runAs(outsider, paid) == 0 && runAs(guide, paid) == 1
                    && runAs(guide, paid) == 1 && runAs(guide, present + host.getUUID()) == 0,
                    "only the original guide can book the paid trial, and cannot switch to direct admission");
            check(!f.app().contains("Departed") && count(f.pantry(), Items.CARROT) == 6
                    && count(worker.getPersonalInventory(), Items.CARROT) == 0, "the agreement itself moves no assets");
            outsider.setPos(worker.getX() + .4, worker.getY(), worker.getZ());
            guide.setPos(outsider.getX(), outsider.getY(), outsider.getZ());
            check(!recentLifeKey(outsider, worker).contains("paid_trial")
                    && recentLifeKey(guide, worker).equals("dialogue.sagadyssey.social.recent.paid_trial_booked"),
                    "the original introducer hears the trial terms and an outsider cannot learn them");
            return null;
        }
        check(runAs(guide, present + host.getUUID()) == 1, "the actual receiving household confirms the available post");
        var completed = f.app();
        var intro = com.jgeted.sagadyssey.social.household.ResidentIntroduction.forViewer(completed, guideId);
        check(intro != null && intro.releaseAt() >= 0 && intro.admissionAt() >= intro.releaseAt()
                && completed.read("Id", UUIDUtil.CODEC).equals(application.read("Id", UUIDUtil.CODEC))
                && !completed.contains("Departed"), "both confirmations belong to one pending application");
        Sagadyssey.LOGGER.info("P3_INTRODUCTION applicant={} id={} twoConfirmations=true", f.person(),
                completed.read("Id", UUIDUtil.CODEC).orElseThrow());
        return null;
    }

    private record TrialVisit(ServerPlayer guide, NpcBase host) {}

    private static String recentLifeKey(ServerPlayer viewer, NpcBase worker) {
        var conversation = UUID.randomUUID();
        var start = NpcConversationService.respond(viewer, worker, conversation, 0, NpcConversationAction.OPEN);
        check(start.choices().contains(NpcConversationAction.RECENT_LIFE), "the worker is available for a real conversation");
        var reply = NpcConversationService.respond(viewer, worker, conversation, 1, NpcConversationAction.RECENT_LIFE);
        NpcConversationService.close(viewer, conversation);
        return ((TranslatableContents) reply.line().getContents()).getKey();
    }

    private static Optional<FieldworkActionReceipt> paidTrialCut(F f) {
        var id = f.app().read("Id", UUIDUtil.CODEC).orElseThrow();
        var plan = ContainerIds.named("resident-paid-trial-cut:" + id);
        return FieldworkData.get(f.l().getServer()).receiptsFor(f.migrant().getUUID()).stream()
                .filter(receipt -> receipt.action().planId().equals(plan)).findFirst();
    }

    private static boolean finishTrial(F f, TrialVisit visit) {
        var worker = f.migrant();
        var stock = NaturalVillageLayout.at(f.source(), NaturalVillageLayout.WOOD);
        long requested = f.app().getCompoundOrEmpty("WorkTrial").getLongOr("Requested", -1);
        var fieldwork = FieldworkData.get(f.l().getServer());
        if (fieldwork.deliveriesFor(worker.getUUID()).stream().noneMatch(
                delivery -> delivery.committedAt() > requested && delivery.fingerprint().equals("minecraft:oak_log#0"))
                || worker.blockPosition().distSqr(stock) > 9) return false;
        visit.guide().setPos(worker.getX() + .2, worker.getY(), worker.getZ() + .2);
        if (runAs(visit.guide(), "saga household inspect-work-trial " + f.person() + " " + worker.getUUID()) == 0) return false;
        visit.guide().setPos(visit.host().getX() + .4, visit.host().getY(), visit.host().getZ());
        String args = f.person() + " " + visit.host().getUUID();
        check(runAs(visit.guide(), "saga household confirm-work-trial " + args) == 1
                && runAs(visit.guide(), "saga household confirm-work-trial " + args) == 1, "real output allows idempotent trial verification");
        check(runAs(visit.guide(), "saga household present-introduction " + args) == 1,
                "the verified trial permits separate admission");
        var trial = f.app().getCompoundOrEmpty("WorkTrial");
        Sagadyssey.LOGGER.info("P3_TRIAL applicant={} receipt={} verified={}", f.person(),
                trial.read("Delivery", UUIDUtil.CODEC).orElseThrow(), trial.getLongOr("Verified", -1));
        return true;
    }

    private static void exerciseGuarantee(F f, net.minecraft.server.level.ServerPlayer guide,
                                          net.minecraft.server.level.ServerPlayer sponsor, NpcBase host) {
        var pantry = NaturalVillageLayout.at(f.target(), NaturalVillageLayout.PANTRY);
        host.setPos(pantry.getX() + 1.5, pantry.getY(), pantry.getZ() + .5);
        sponsor.setPos(pantry.getX() + 1.5, pantry.getY(), pantry.getZ() + .8);
        guide.setPos(pantry.getX() + 1.5, pantry.getY(), pantry.getZ() + .2);
        sponsor.getInventory().setItem(0, new ItemStack(Items.CARROT, 5));
        String args = f.person() + " " + host.getUUID();
        String pledge = "saga household pledge-provisions " + args;
        String delivery = "saga household deliver-provisions " + args;
        String withdraw = "saga household withdraw-provisions " + args;
        check(runAs(sponsor, pledge + " 2") == 1 && runAs(sponsor, delivery) == 0
                && runAs(sponsor, withdraw) == 1, "shortfall above the cap charges nothing and can be withdrawn");
        f.pantry().setItem(0, new ItemStack(Items.CARROT, 2));
        check(runAs(sponsor, pledge + " 4") == 1 && count(sponsor.getInventory(), Items.CARROT) == 5,
                "the third party's explicit pledge does not move assets");
        check(runAs(guide, delivery) == 0 && runAs(guide, "saga household present-introduction " + args) == 0,
                "introducer cannot spend someone else's pledge or bypass actual delivery");
        check(runAs(sponsor, delivery) == 1 && runAs(sponsor, delivery) == 1 && runAs(sponsor, withdraw) == 0
                && count(sponsor.getInventory(), Items.CARROT) == 3 && count(f.pantry(), Items.CARROT) == 4,
                "one lawful gift fills the two-carrot shortfall; replay cannot pay twice");
        var guarantee = f.app().getCompoundOrEmpty("ProvisionGuarantee");
        UUID receipt = guarantee.read("Receipt", UUIDUtil.CODEC).orElseThrow();
        check(guarantee.getIntOr("Delivered", -1) == 2 && TransferLedgerData.get(f.l().getServer()).receipt(receipt).lawful(),
                "actual delivery and proof belong to the original application");
        Sagadyssey.LOGGER.info("P3_GUARANTEE person={} receipt={} delivered=2", f.person(), receipt);
    }

    private static int runAs(net.minecraft.server.level.ServerPlayer player, String command) {
        try {
            var server = player.level().getServer();
            return server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack()
                    .withEntity(player).withLevel(player.level()).withPosition(player.position()).withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException failure) {
            throw new IllegalStateException("resident introduction command did not parse", failure);
        }
    }
    private static void resume(GameTestHelper h){check(previous!=null,"whole linked checkpoint");var f=new F(h.getLevel(),NaturalVillageLifeData.decode(previous.getCompoundOrEmpty("Source")),NaturalVillageLifeData.decode(previous.getCompoundOrEmpty("Destination")));
        try{f.l().getServer().getCommands().getDispatcher().execute("tick sprint 24000",f.l().getServer().createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER).withSuppressedOutput());}catch(Exception e){throw new IllegalStateException(e);}
        UUID[] paidReceipt = {null};
        h.onEachTick(()->{
            if (phase().equals("p3-paid-trial-resume")) {
                var worker = f.migrant();
                if (worker == null) return;
                var app = f.app();
                var trial = app.getCompoundOrEmpty("PaidTrial");
                check(previous.getStringOr("Stage", "").equals("PAID_TRIAL_CUT") && paidTrialCut(f).isPresent(),
                        "the original cut persisted across a full process restart");
                if (h.getTick() == 1) {
                    f.pantry().getItem(0).shrink(1);
                    f.pantry().setChanged();
                }
                if (h.getTick() <= 120) {
                    check(!trial.contains("PaidAt") && !app.getStringOr("State", "").equals("DONE")
                            && count(f.pantry(), Items.OAK_LOG) == 0 && count(worker.getPersonalInventory(), Items.OAK_LOG) == 1,
                            "reduced food during the trial prevents payment and admission without losing the cut log");
                    if (h.getTick() == 120) {
                        f.pantry().getItem(0).grow(1);
                        f.pantry().setChanged();
                    }
                }
                if (trial.contains("PaidAt") && paidReceipt[0] == null) {
                    paidReceipt[0] = trial.read("Payment", UUIDUtil.CODEC).orElseThrow();
                    var ledger = TransferLedgerData.get(f.l().getServer());
                    check(!app.getStringOr("State", "").equals("DONE") && ledger.receipt(paidReceipt[0]).lawful()
                            && count(f.pantry(), Items.CARROT) == 4 && count(worker.getPersonalInventory(), Items.CARROT) == 2
                            && count(f.pantry(), Items.OAK_LOG) == 1 && count(worker.getPersonalInventory(), Items.OAK_LOG) == 0,
                            "the same cut log enters the host pantry and exactly two real carrots enter the original worker's bag before admission");
                    Sagadyssey.LOGGER.info("P3_PAID_TRIAL applicant={} payment={} hostLogs=1 hostCarrots=4 workerCarrots=2",
                            f.person(), paidReceipt[0]);
                }
            }
            if(h.getTick()<100)return;var n=f.migrant();check(n!=null&&n.getCharacterId().equals(f.person()),"original body loaded, never reassigned by test");if(!f.app().getStringOr("State", "").equals("DONE"))return;audit(f,true);
            if(previous.getStringOr("Stage", "").equals("WORKED")){check(axeDamage(n)>=previous.getIntOr("AxeDamage", 0)&&count(f.pantry(),Items.OAK_LOG)>=previous.getIntOr("PantryLogs", 0),"completed work and inventory not rolled back");}
            else if(!worked(f))return;
            if (Set.of("p3-introduction-resume", "p3-guarantee-resume").contains(phase())) {
                UUID applicationId = f.app().read("Id", UUIDUtil.CODEC).orElseThrow();
                UUID guide = f.app().getCompoundOrEmpty("Introduction").read("Messenger", UUIDUtil.CODEC).orElseThrow();
                var introduction = com.jgeted.sagadyssey.social.household.ResidentIntroduction.forViewer(f.app(), guide);
                check(introduction != null && introduction.releaseAt() >= 0 && introduction.admissionAt() >= introduction.releaseAt(),
                        "the original reference and both confirmations survived the process restart");
                var memories = NpcLifeData.get(f.l().getServer()).record(f.person()).memories();
                check(memories.stream().filter(memory -> memory.type().equals("resident_introduction:" + applicationId)
                        && guide.equals(memory.subjectCharacterId())).count() == 1, "one arrival memory links the actual reference");
            }
            if (phase().equals("p3-guarantee-resume")) {
                var guarantee = f.app().getCompoundOrEmpty("ProvisionGuarantee");
                UUID receipt = guarantee.read("Receipt", UUIDUtil.CODEC).orElseThrow();
                var ledger = TransferLedgerData.get(f.l().getServer());
                check(guarantee.getIntOr("Delivered", -1) == 2 && ledger.receipt(receipt).successful()
                        && ledger.audits().stream().filter(audit -> audit.transferId().equals(receipt)).count() == 1,
                        "same paid guarantee survives restart with one transfer audit");
                Sagadyssey.LOGGER.info("P3_GUARANTEE_RESTORE person={} receipt={} delivered=2", f.person(), receipt);
            }
            if (phase().equals("p3-trial-resume")) {
                var trial = f.app().getCompoundOrEmpty("WorkTrial");
                UUID receipt = trial.read("Delivery", UUIDUtil.CODEC).orElseThrow();
                check(trial.getLongOr("Verified", -1) >= trial.getLongOr("Observed", 0)
                        && TransferLedgerData.get(f.l().getServer()).receipt(receipt).lawful(),
                        "the verified trial and physical delivery survive restart");
                Sagadyssey.LOGGER.info("P3_TRIAL_RESTORE applicant={} receipt={}", f.person(), receipt);
            }
            if (phase().equals("p3-paid-trial-paid-resume")) {
                var oldApp = MinecraftApi.listOfType(previous.getCompoundOrEmpty("Links").getCompoundOrEmpty("Application"),
                        "Applications", Tag.TAG_COMPOUND).getCompoundOrEmpty(0);
                var payment = oldApp.getCompoundOrEmpty("PaidTrial").read("Payment", UUIDUtil.CODEC).orElseThrow();
                check(previous.getStringOr("Stage", "").equals("RESTORED")
                        && f.app().getCompoundOrEmpty("PaidTrial").read("Payment", UUIDUtil.CODEC).orElseThrow().equals(payment),
                        "the final receipt remains attached to the original application after the second process restart");
                assertOneTrialPayment(f, payment);
                Sagadyssey.LOGGER.info("P3_PAID_TRIAL_RESTORE applicant={} payment={}", f.person(), payment);
            }
            if (phase().equals("p3-paid-trial-resume")) {
                UUID payment = f.app().getCompoundOrEmpty("PaidTrial").read("Payment", UUIDUtil.CODEC).orElseThrow();
                check(payment.equals(paidReceipt[0]), "the trial uses the same observed payment");
                assertOneTrialPayment(f, payment);
            }
            save(f,"RESTORED");Sagadyssey.LOGGER.info("P3_ACCEPT independent world resume from={} sameApplication={} sourceMembers=2 targetLiving=3 targetRecords=4 realLabor=true",previous.getStringOr("Stage", ""),f.app().read("Id", UUIDUtil.CODEC).orElseThrow());h.succeed();
        });
    }

    private static void assertOneTrialPayment(F f, UUID payment) {
        var ledger = TransferLedgerData.get(f.l().getServer());
        var deliveries = FieldworkData.get(f.l().getServer()).deliveriesFor(f.migrant().getUUID());
        check(ledger.receipt(payment).lawful()
                        && ledger.audits().stream().filter(audit -> audit.transferId().equals(payment)).count() == 1
                        && deliveries.stream().filter(delivery -> delivery.transferId().equals(payment)).count() == 1,
                "one payment and one output debit are retained after joining and continuing normal work");
    }
}
