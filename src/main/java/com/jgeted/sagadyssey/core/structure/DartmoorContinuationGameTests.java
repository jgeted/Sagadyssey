package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.knowledge.*;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkData;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkDepositTaskExecutor;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.growth.*;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.politics.NaturalPolityData;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.social.production.ProductionBatchData;
import com.jgeted.sagadyssey.worldsim.ChunkTickets;
import com.jgeted.sagadyssey.worldsim.rights.*;
import com.jgeted.sagadyssey.worldsim.transfer.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.List;
import java.util.UUID;

/** Uses two separately copied normally generated A worlds. Fixture actions end before the observation clock. */
@EventBusSubscriber(modid="sagadyssey")
public final class DartmoorContinuationGameTests {
    private static NaturalVillageBuilding site, source;
    private static long started=-1, loading, fullAt=-1, firstArrival=-1;
    private static long fullQualified;
    private static boolean stopped;
    private static String mode="";
    private static UUID originalHome, sourceHome;
    private static List<UUID> originalPeople, sourcePeople;
    private static final ChunkTickets.Kind TICKET=ChunkTickets.kind("development-observer");

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void start(ServerStartedEvent event) {
        mode=System.getProperty("sagadyssey.dartmoor.observe","");
        if(!mode.equals("growth")&&!mode.equals("overflow")&&!mode.equals("resume"))return;
        var s=event.getServer();
        try {
            require(java.nio.file.Files.isRegularFile(s.getServerDirectory().resolve("test-copy.marker")),
                    "A separated copy from a stopped cold-start world is required");
            var level=s.overworld();loading=level.getGameTime();
            site=NaturalVillageLifeData.get(s).villages().stream().filter(v->v.getBooleanOr("Ready",false))
                    .map(NaturalVillageLifeData::decode).filter(DartmoorLayout::matches).findFirst().orElseThrow();
            visit(level,new ChunkPos(site.settlementCenter()),3);
            originalHome=NaturalVillageLifeData.home(site);
            var home=HouseholdData.get(s).byId(originalHome);
            originalPeople=home.members().stream().map(m->m.characterId()).toList();
            require(originalPeople.size()==3,"Restored founding household size differs");
            if(mode.equals("growth")) source=placeSource(level);
            if(mode.equals("resume")) {
                source=NaturalVillageLifeData.get(s).villages().stream().filter(v->v.getBooleanOr("Ready",false))
                        .map(NaturalVillageLifeData::decode).filter(v->!DartmoorLayout.matches(v))
                        .filter(v->v.buildingOrigin().getX()==864&&v.buildingOrigin().getZ()==-2496).findFirst().orElseThrow();
                visit(level,new ChunkPos(source.buildingOrigin()),2);
                sourceHome=NaturalVillageLifeData.home(source);
                sourcePeople=HouseholdData.get(s).byId(sourceHome).members().stream().map(m->m.characterId()).toList();
                var existing=SettlementDevelopmentData.existing(s).application(sourceHome);
                require(existing!=null && (existing.getStringOr("State","").equals("BUILDING") || existing.contains("Departed")),
                        "Resume requires the original active application");
                started=existing.getLongOr("Applied",loading)-200;
                Sagadyssey.LOGGER.info("DARTMOOR_RESUMED tick={} state={} source={} people={}",loading,existing.getStringOr("State",""),sourceHome,sourcePeople);
            }
            s.tickRateManager().setTickRate(420);
            Sagadyssey.LOGGER.info("DARTMOOR_RESTORED mode={} tick={} originalHome={} originalPeople={}",mode,loading,originalHome,originalPeople);
        } catch (RuntimeException failure) { finish(s,false,failure.toString()); }
    }

    private static void visit(ServerLevel level,ChunkPos center,int radius){
        for(int x=center.x-radius;x<=center.x+radius;x++)for(int z=center.z-radius;z<=center.z+radius;z++){
            var pos=new ChunkPos(x,z);level.getChunk(x,z);ChunkTickets.add(level.getChunkSource(),TICKET,pos,2,pos,true);
        }
    }

    private static NaturalVillageBuilding placeSource(ServerLevel level){
        var cp=new ChunkPos(new BlockPos(864,0,-2496));
        visit(level,cp,2);
        var structure=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(NaturalVillageBuilding.SUPPORTED).orElseThrow().value();
        var elementTag=new CompoundTag();
        elementTag.putString("element_type","minecraft:single_pool_element");
        elementTag.putString("location",NaturalVillageLayout.FARM_V3.toString());
        elementTag.putString("processors","minecraft:empty");
        elementTag.putString("projection","rigid");
        var element=SinglePoolElement.CODEC.codec().parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE),
                elementTag).getOrThrow();
        var base=cp.getWorldPosition();
        int height=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,base.getX()+12,base.getZ()+12)-1;
        var origin=base.atY(height);
        var manager=level.getStructureManager();
        var rotation=Rotation.NONE;
        var box=element.getBoundingBox(manager,origin,rotation);
        var piece=new PoolElementStructurePiece(manager,element,origin,element.getGroundLevelDelta(),rotation,box,LiquidSettings.IGNORE_WATERLOGGING);
        var start=new StructureStart(structure,cp,0,new PiecesContainer(List.of(piece)));
        for(int x=box.minX()>>4;x<=box.maxX()>>4;x++)for(int z=box.minZ()>>4;z<=box.maxZ()>>4;z++){
            var chunk=new ChunkPos(x,z);
            start.placeInChunk(level,level.structureManager(),level.getChunkSource().getGenerator(),RandomSource.create(44),
                    new BoundingBox(chunk.getMinBlockX(),level.getMinY(),chunk.getMinBlockZ(),chunk.getMaxBlockX(),level.getMaxY(),chunk.getMaxBlockZ()),chunk);
        }
        return new NaturalVillageBuilding(site.dimension(),NaturalVillageBuilding.SUPPORTED.toString(),base,
                origin.offset(8,0,8),NaturalVillageLayout.FARM_V3.toString(),origin,rotation);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tick(ServerTickEvent.Post event){
        if(site==null||stopped)return;
        var s=event.getServer();var l=s.overworld();long now=l.getGameTime();
        try{
            if(started<0){
                if(l.getEntity(NaturalVillageLifeData.body(site,2))==null
                        || mode.equals("growth") && (NaturalVillageLifeData.get(s).village(source.buildingKey())==null
                            || !NaturalVillageLifeData.get(s).village(source.buildingKey()).getBooleanOr("Ready",false))){
                    require(now-loading<3600,"Restored or source residents did not load");
                    return;
                }
                prepare(s,now); started=now;
                return;
            }
            if(java.nio.file.Files.exists(s.getServerDirectory().resolve("stop-dartmoor.request"))){
                finish(s,false,"Stopped for diagnostics after preserving current state"); return;
            }
            require(now-started <= (mode.equals("overflow") ? 24000 : 144000),"Continuation timeout before successful proof");
            if(mode.equals("overflow") && fullAt>=0) {
                var host=l.getEntity(NaturalVillageLifeData.body(site,2));
                var helper=l.getEntity(NaturalVillageLifeData.body(site,1));
                if(canWork(host)||canWork(helper))fullQualified++;
            }
            if(now%20!=0)return;
            for(var p:originalPeople) {
                var record=com.jgeted.sagadyssey.social.character.CharacterRegistryData.get(s).byId(p);
                require(record!=null&&record.alive()&&originalHome.equals(HouseholdData.get(s).forMember(p).id()),"Founding identity missing");
            }
            if(mode.equals("overflow")) observeOverflow(s,now);
            else observeGrowth(s,now);
        } catch(RuntimeException failure){finish(s,false,failure.toString());}
    }

    private static void prepare(MinecraftServer s,long now) {
        var l=s.overworld();var publicBox=NaturalPolityData.inventory(s,site,3);
        require(publicBox!=null,"Public material point unavailable");
        if(mode.equals("growth")){
            publicBox.setItem(1,new ItemStack(Items.COBBLESTONE,64));
            publicBox.setItem(2,new ItemStack(Items.WHITE_WOOL,9));
            publicBox.setItem(3,new ItemStack(Items.OAK_LOG,12));
            publicBox.setItem(4,new ItemStack(Items.TORCH,16));
            publicBox.setChanged();
            // Declared farmer-owned reserve for the controlled migration
            // contrast. No transfer, field work or stocking of the new pantry
            // is done by the fixture.
            var foundingRaw=NaturalPolityData.inventory(s,site,0);
            require(foundingRaw!=null&&foundingRaw.getItem(26).isEmpty(),"Controlled raw reserve slot occupied");
            foundingRaw.setItem(26,new ItemStack(Items.CARROT,32));foundingRaw.setChanged();
            var sourcePantry=NaturalPolityData.inventory(s,source,1);
            require(sourcePantry!=null,"Source pantry unavailable");
            sourcePantry.setItem(0,new ItemStack(Items.CARROT,28));sourcePantry.setChanged();
            sourceHome=NaturalVillageLifeData.home(source);
            var home=HouseholdData.get(s).byId(sourceHome);
            sourcePeople=home.members().stream().map(m->m.characterId()).toList();
            require(sourcePeople.size()==3&&sourcePeople.stream().noneMatch(originalPeople::contains),"Original source identities are distinct");
            var sourceFarmer=(NpcBase)l.getEntity(NaturalVillageLifeData.body(source,0));
            sourceFarmer.getPersonalInventory().setItem(1,new ItemStack(Items.IRON_HOE));
            // Clear only non-player decorative vegetation before the controlled
            // scenario starts. The actual construction volume must stay air.
            for(var placement: SettlementDevelopmentLayout.house(site,0)) for(var pos:placement.positions()){
                var state=l.getBlockState(pos);
                if(state.is(Blocks.SHORT_GRASS)||state.is(Blocks.TALL_GRASS)||state.is(Blocks.FERN)
                        ||state.is(Blocks.LARGE_FERN)||state.is(Blocks.VINE)
                        ||state.is(net.minecraft.tags.BlockTags.LEAVES)
                            &&state.hasProperty(LeavesBlock.PERSISTENT)&&!state.getValue(LeavesBlock.PERSISTENT))
                    l.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
            }
            for(int i=1;i<3;i++){
                var bed=NaturalVillageLayout.initialBed(source,i);
                var state=l.getBlockState(bed);
                if(state.getBlock() instanceof BedBlock){
                    var other=bed.relative(state.getValue(BedBlock.PART)==BedPart.HEAD
                            ?state.getValue(BedBlock.FACING).getOpposite():state.getValue(BedBlock.FACING));
                    l.setBlockAndUpdate(bed,Blocks.AIR.defaultBlockState());
                    l.setBlockAndUpdate(other,Blocks.AIR.defaultBlockState());
                }
            }
            // Legitimate information to the applicant. The normal admission and NPC scheduler own all subsequent changes.
            KnowledgeStateData.get(s).selfReport(home.headCharacterId(),NaturalVillageLifeData.person(site,1),
                    new FactKey(site.settlementId(),"housing_work_opportunity","v7"),site.buildingKey(),PrecisionBand.EXACT,1,now,144000,DisclosurePolicy.SHAREABLE);
            Sagadyssey.LOGGER.info("DARTMOOR_PREPARED tick={} mode={} source={} sourceOrigin={} sourcePeople={} siteFood={} controlledRaw=32 public=[64 stone,9 wool,12 logs,16 torches]",
                    now,mode,sourceHome,source.buildingOrigin(),sourcePeople,countFood(NaturalPolityData.inventory(s,site,1)));
        } else {
            var raw=NaturalPolityData.inventory(s,site,2);
            require(raw!=null&&raw.getContainerSize()==27,"Original worker's barrel unavailable");
            // Move the opening stock to a separate private fixture store,
            // retaining its owner and exact quantity. Filling the partial
            // stone/log stacks falsifies the reserve trigger, so fill with
            // unrelated material after that lawful transfer.
            var oldPosition=NaturalVillageLayout.at(site,DartmoorLayout.WOOD);
            var dimension=site.dimension();
            var actor=SubjectRef.character(NaturalVillageLifeData.person(site,2));
            var origin=com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData.storeId(site,2);
            var reservePosition=NaturalVillageLayout.at(site,DartmoorLayout.point(28,40).above());
            require(l.getBlockEntity(reservePosition) instanceof Container reserve&&reserve.isEmpty(),"The loft reserve barrel is unavailable");
            var reserve=(Container)l.getBlockEntity(reservePosition);
            var reserveId=ContainerIds.block("private_storage",dimension,reservePosition);
            var rights=RightsStateData.get(s);
            rights.ensureContext(reserveId,dimension+":"+reservePosition.asLong(),actor,actor,AccessPolicy.PRIVATE);
            var stock=new java.util.LinkedHashMap<ItemFingerprint,Integer>();
            for(int slot=0;slot<raw.getContainerSize();slot++) {
                var stack=raw.getItem(slot);
                if(!stack.isEmpty()) stock.merge(ItemFingerprint.of(stack),stack.getCount(),Integer::sum);
            }
            if(!stock.isEmpty()){
                var legs=stock.entrySet().stream().map(e->new TransferLeg(origin,reserveId,e.getKey(),e.getValue())).toList();
                var request=new TransferRequest(ContainerIds.named("dartmoor-overflow-fixture:"+site.buildingKey()),actor,
                        TransferIntent.DELIVERY,legs,List.of(new ExpectedRevision(origin,rights.context(origin).revision()),
                                new ExpectedRevision(reserveId,rights.context(reserveId).revision())),"controlled initial placement",now);
                var receipt=new TransferService(rights,TransferLedgerData.get(s)).submit(request,java.util.Map.of(
                        origin,new TransferEndpoint(origin,raw),reserveId,new TransferEndpoint(reserveId,reserve)),now);
                require(receipt.successful()&&raw.isEmpty(),"Cannot isolate original stock: "+receipt);
                Sagadyssey.LOGGER.info("DARTMOOR_STOCK_RETAINED source={} destination={} owner={} quantity={} receipt={}",oldPosition,reservePosition,actor,stock,receipt.transferId());
            }
            int filled=0;
            for(int i=0;i<raw.getContainerSize();i++){
                raw.setItem(i,new ItemStack(Items.DIRT,64));filled++;
            }
            require(FieldworkDepositTaskExecutor.capacity(raw,new ItemStack(Items.COBBLESTONE))==0
                    &&FieldworkDepositTaskExecutor.capacity(raw,new ItemStack(Items.OAK_LOG))==0,"Fixture must fill compatible stacks too");
            raw.setChanged();
            publicBox.setItem(1,new ItemStack(Items.OAK_PLANKS,6));
            publicBox.setItem(2,new ItemStack(Items.OAK_SLAB,2));
            publicBox.setItem(3,new ItemStack(Items.TORCH,16));
            publicBox.setChanged();
            // Leave the legal, genuinely mineable stone target in the world.
            // This only supplies a starting target and never creates carried output.
            var target=NaturalVillageLayout.at(site,DartmoorLayout.point(70,48));
            if(l.getBlockState(target).isAir())l.setBlockAndUpdate(target,Blocks.STONE.defaultBlockState());
            Sagadyssey.LOGGER.info("DARTMOOR_PREPARED tick={} mode={} dirtStacks={} public=[6 planks,2 slabs,16 torches] mineTarget={}",now,mode,filled,target);
        }
    }

    private static int countFood(Container box){
        return com.jgeted.sagadyssey.social.needs.SupplyFlowService.count(box,new ItemFingerprint("minecraft:carrot",0));
    }

    private static void observeGrowth(MinecraftServer s,long now){
        var d=SettlementDevelopmentData.existing(s);
        var row=d.site(site.buildingKey());
        if(row==null)return;
        var project=MinecraftApi.listOfType(row,"Projects",Tag.TAG_COMPOUND).getCompoundOrEmpty(0);
        var a=d.application(sourceHome);
        if(a!=null && a.getStringOr("State","").equals("REVIEW"))throw new IllegalStateException(a.toString());
        if(now%2400==0){
            var build=project.getCompoundOrEmpty("Jobs").getCompoundOrEmpty("BUILD");
            var builder=build.read("Body",UUIDUtil.CODEC).map(id->s.overworld().getEntity(id)).orElse(null);
            Sagadyssey.LOGGER.info("DARTMOOR_GROWTH tick={} siteReason={} project={} placed={} builder={} application={} food={}",now,
                    row.getStringOr("Reason",""),project.getStringOr("State",""),build.getIntOr("Placed",0),
                    builder instanceof NpcBase n ? n.position()+" "+SettlementSurveyNavigation.status(n)+" "+build.getStringOr("Reason","") : "none",
                    a==null?"NONE":a.getStringOr("State","")+":"+a.getStringOr("Reason",""),countFood(NaturalPolityData.inventory(s,site,1)));
        }
        if(now%1200==0 && a!=null && a.contains("Departed") && !a.contains("Arrived")){
            var destination=SettlementDevelopmentLayout.entrance(site,a.getIntOr("Lot",0));
            var travellers=MinecraftApi.listOfType(a,"People",Tag.TAG_COMPOUND).stream().map(tag->{
                var who=(CompoundTag)tag;
                var body=who.read("Body",net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
                return s.overworld().getEntity(body) instanceof NpcBase n
                        ?body+" "+n.position()+" "+SettlementDevelopmentData.gateWaypoint(n,destination)+" "+com.jgeted.sagadyssey.social.growth.SettlementSurveyNavigation.status(n)
                        :body+" unloaded";
            }).toList();
            Sagadyssey.LOGGER.info("DARTMOOR_TRAVEL tick={} entrance={} travellers={}",now,destination,travellers);
        }
        if(now%2400==0 && a!=null && "READY".equals(project.getStringOr("State",""))){
            var helper=(NpcBase)s.overworld().getEntity(NaturalVillageLifeData.body(site,1));
            var flow=com.jgeted.sagadyssey.social.needs.SupplyFlowData.get(s);
            var point=flow.point(com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData.storeId(site,0));
            var active=com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime.data(s).active(helper.getUUID())
                    .map(p->p.currentStep().executorId()+":"+p.currentStep().params()).orElse("idle");
            Sagadyssey.LOGGER.info("DARTMOOR_FOOD_AUDIT tick={} raw={} authorized={} arrivedPantry={} active={} state={}",
                    now,countFood(NaturalPolityData.inventory(s,site,0)),
                    com.jgeted.sagadyssey.social.needs.SupplyFlowService.available(s,point,SubjectRef.household(sourceHome),new ItemFingerprint("minecraft:carrot",0),now),
                    countFood((Container)s.overworld().getBlockEntity(SettlementDevelopmentLayout.pantry(site,0))),active,helper.blockPosition());
        }
        if(a==null||!List.of("ARRIVED","STABLE").contains(a.getStringOr("State","")))return;
        var home=HouseholdData.get(s).byId(sourceHome);
        require(home.settlementId().equals(site.settlementId())&&home.members().stream().map(m->m.characterId()).toList().equals(sourcePeople),
                "Arrival changed original identities");
        if(firstArrival<0){
            firstArrival=a.getLongOr("Arrived",now);
            Sagadyssey.LOGGER.info("DARTMOOR_ARRIVAL tick={} source={} people={} built={} destination={}",
                    firstArrival,sourceHome,sourcePeople,project.getLongOr("Built",0),home.sharedStorage());
        }
        if(sourcePeople.stream().allMatch(person->NpcLifeData.get(s).needs(person).lastAteAt()>firstArrival))
            finish(s,true,"Original household physically built and settled; original incoming identities have eaten after landing");
    }

    private static void observeOverflow(MinecraftServer s,long now){
        var l=s.overworld();var d=SettlementCoordinatorData.existing(s);
        var row=d==null?null:d.site(site.buildingKey());
        if(row==null)return;
        var task=row.getCompoundOrEmpty("Jobs").getCompoundOrEmpty("OVERFLOW");
        if(task.contains("FullSince")&&fullAt<0)fullAt=task.getLongOr("FullSince",now);
        require(fullQualified<=12000,"Confirmed full case exceeded its working-tick recovery deadline");
        require(!task.getBooleanOr("Review",false),"Overflow requires review: "+task);
        if(now%1200==0){
            var worker=(NpcBase)l.getEntity(NaturalVillageLifeData.body(site,2));
            var plan=worker==null?"missing":com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime.data(s).active(worker.getUUID())
                    .map(p->p.currentStep().executorId()+":"+p.currentStep().params()).orElse("idle");
            Sagadyssey.LOGGER.info("DARTMOOR_OVERFLOW_OBS tick={} state={} reason={} full={} work={} cargo={} position={} active={}",now,
                    task.getStringOr("State",""),task.getStringOr("Reason",""),task.getLongOr("FullSince",-1),
                    task.getCompoundOrEmpty("Craft").getIntOr("Work",0),
                    FieldworkData.get(s).pendingCargo(NaturalVillageLifeData.body(site,2)),worker==null?"none":worker.blockPosition(),plan);
        }
        if(!"DONE".equals(task.getStringOr("State","")))return;
        var position=NaturalVillageLayout.at(site,DartmoorLayout.OVERFLOW);
        var id=ContainerIds.block("private_storage",site.dimension(),position);
        require(l.getBlockEntity(position) instanceof Container,"No real overflow barrel");
        var context=RightsStateData.get(s).context(id);
        require(context!=null&&context.defaultBeneficialOwner().equals(SubjectRef.character(NaturalVillageLifeData.person(site,2))),"Wrong overflow title");
        var deliveries=FieldworkData.get(s).deliveriesFor(NaturalVillageLifeData.body(site,2));
        var ledger=TransferLedgerData.get(s);
        for(var delivery:deliveries) {
            if(delivery.committedAt()<fullAt)continue;
            var receipt=ledger.receipt(delivery.transferId());
            if(receipt!=null&&receipt.successful()&&receipt.lawful()&&receipt.finalRevisions().containsKey(id)){
                Sagadyssey.LOGGER.info("DARTMOOR_OVERFLOW_DELIVERY tick={} transfer={} amount={} item={}",
                        delivery.committedAt(),delivery.transferId(),delivery.quantity(),delivery.fingerprint());
                finish(s,true,"Original material went into the new owned barrel through the transfer ledger");
                return;
            }
        }
    }

    private static boolean canWork(net.minecraft.world.entity.Entity entity) {
        return entity instanceof NpcBase npc && npc.isAlive() && !npc.isSleeping() && npc.getTarget()==null
                && com.jgeted.sagadyssey.social.life.NpcSchedulePlanner.allowsWork(npc);
    }

    private static void require(boolean okay,String message){if(!okay)throw new IllegalStateException(message);}
    private static void finish(MinecraftServer s,boolean ok,String why){
        stopped=true;
        Sagadyssey.LOGGER.info("DARTMOOR_CONTINUATION mode={} success={} tick={} reason={}",mode,ok,s.overworld().getGameTime(),why);
        s.saveEverything(true,true,true);s.halt(false);
    }
}
