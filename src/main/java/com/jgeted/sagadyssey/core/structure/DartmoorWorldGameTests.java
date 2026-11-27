package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkAction;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkData;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.ChunkTickets;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarrotBlock;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.Arrays;

/** Normal dedicated-world inspection. The production jar excludes this class. */
@EventBusSubscriber(modid="sagadyssey")
public final class DartmoorWorldGameTests {
    private static final ChunkTickets.Kind VISITOR=ChunkTickets.kind("growth-observer");
    private static final ItemFingerprint FOOD=new ItemFingerprint("minecraft:carrot",0);
    private static NaturalVillageBuilding site;
    private static BlockPos found;
    private static long start, ready=-1, firstHarvest=-1, firstDelivery=-1;
    private static final boolean[] slept=new boolean[3];
    private static boolean stopped;

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void start(ServerStartedEvent event) {
        if (!"cold".equals(System.getProperty("sagadyssey.dartmoor.observe"))) return;
        MinecraftServer server=event.getServer();
        try {
            ServerLevel level=server.overworld();
            require(!(level.getChunkSource().getGenerator() instanceof FlatLevelSource)
                    && server.getWorldData().worldGenOptions().generateStructures(),"Normal terrain required");
            var registry=level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
            var entry=registry.getOrThrow(ResourceKey.create(Registries.STRUCTURE,DartmoorLayout.STRUCTURE));
            var nearest=level.getChunkSource().getGenerator().findNearestMapStructure(level,HolderSet.direct(entry),BlockPos.ZERO,32,false);
            require(nearest!=null,"No eligible A structure found in the test search radius");
            found=nearest.getFirst();
            var chunk=new ChunkPos(found);
            for(int x=chunk.x-3;x<=chunk.x+3;x++) for(int z=chunk.z-3;z<=chunk.z+3;z++) {
                var current=new ChunkPos(x,z);
                level.getChunk(x,z);
                ChunkTickets.add(level.getChunkSource(),VISITOR,current,2,current,true);
            }
            server.tickRateManager().setTickRate(240);
            start=level.getGameTime();
            Sagadyssey.LOGGER.info("DARTMOOR_VISIT seed={} located={} gameTick={} maxTicks={}",
                    server.getWorldData().worldGenOptions().seed(),found,start,96000);
        } catch(RuntimeException error) { finish(server,false,error.getMessage()); }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tick(ServerTickEvent.Post event) {
        if (found==null || stopped) return;
        var server=event.getServer();
        var level=server.overworld();
        long now=level.getGameTime();
        try {
            require(now-start<=96000,"No complete cold-start chain before the limit");
            if (site==null) {
                var life=NaturalVillageLifeData.existing(server);
                if(life!=null) for(var row:life.villages()){
                    var candidate=NaturalVillageLifeData.decode(row);
                    if(!DartmoorLayout.matches(candidate)||candidate.settlementCenter().distSqr(found)>128*128) continue;
                    if(now%400==0) Sagadyssey.LOGGER.info("DARTMOOR_INIT current={} reason={}",now,row.getStringOr("Reason",""));
                    if(row.getBooleanOr("Ready",false)) {
                        site=candidate; ready=row.getLongOr("Initialized",now);
                        require(SettlementRegistryData.get(server).building(site.buildingKey())!=null,"No structural registration");
                        var pantry=(net.minecraft.world.Container)level.getBlockEntity(NaturalVillageLayout.at(site,DartmoorLayout.PANTRY));
                        require(pantry!=null&&SupplyFlowService.count(pantry,FOOD)==DartmoorLayout.OPENING_RATIONS,"Opening stock differs");
                        require(DartmoorLayout.FARM.stream().map(local->level.getBlockState(NaturalVillageLayout.at(candidate,local)))
                                .allMatch(state->state.is(Blocks.CARROTS)&&state.getValue(CarrotBlock.AGE)<7),"Cold start must precede maturity");
                        Sagadyssey.LOGGER.info("DARTMOOR_READY tick={} anchor={} rotation={} id={} initialFood={} immaturePlots=12",
                                ready,site.buildingOrigin(),site.rotation(),site.settlementId(),DartmoorLayout.OPENING_RATIONS);
                        break;
                    }
                }
                require(site!=null||now-start<3600,"A never completed life admission");
                if (site==null) return;
            }
            var npcs=new NpcBase[3];
            var life=NpcLifeData.get(server);
            var latest=new long[3];
            for(int i=0;i<3;i++) {
                var person=NaturalVillageLifeData.person(site,i);
                require(level.getEntity(NaturalVillageLifeData.body(site,i)) instanceof NpcBase,"Original body missing at "+now);
                npcs[i]=(NpcBase)level.getEntity(NaturalVillageLifeData.body(site,i));
                require(npcs[i].isAlive()&&person.equals(npcs[i].getCharacterId())
                        && NaturalVillageLifeData.home(site).equals(HouseholdData.get(server).forMember(person).id()),"Original resident lost");
                require(NaturalVillageLayout.initialBed(site,i).equals(life.record(person).bedPosition()),"Wrong bed assignment");
                if(npcs[i].isSleeping()&&!slept[i]){
                    slept[i]=true; Sagadyssey.LOGGER.info("DARTMOOR_SLEEP tick={} person={} bed={}",now,person,npcs[i].getSleepingPos());
                }
                var needs=life.needs(person);
                latest[i]=needs==null?-1:needs.lastAteAt();
            }
            if(now%20!=0) return;
            if(firstHarvest<0) {
                var receipt=FieldworkData.get(server).receiptsFor(npcs[0].getUUID()).stream()
                        .filter(r->r.action().operation()==FieldworkAction.Operation.HARVEST
                                &&r.inventoryDeltas().stream().anyMatch(d->d.fingerprint().equals("minecraft:carrot#0")&&d.quantity()>0))
                        .findFirst().orElse(null);
                if(receipt!=null){
                    firstHarvest=receipt.committedAt();
                    Sagadyssey.LOGGER.info("DARTMOOR_HARVEST tick={} target={} result={} deltas={}",firstHarvest,
                            receipt.action().target(),receipt.resultingState(),receipt.inventoryDeltas());
                }
            }
            if(firstDelivery<0 && firstHarvest>=0) {
                var route=SupplyFlowData.get(server).routes().stream().filter(r->r.stage()==SupplyFlowData.Stage.DONE
                        && r.source().equals(com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData.storeId(site,0))
                        && r.destination().equals(com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData.storeId(site,1))).findFirst().orElse(null);
                if(route!=null){
                    firstDelivery=now; Sagadyssey.LOGGER.info("DARTMOOR_DELIVERY observedTick={} route={} quantity={}",now,route.id(),route.quantity());
                }
            }
            if(now%2400==0) {
                var clock=java.util.Arrays.stream(npcs).map(n->n.blockPosition()+":"
                        +life.needs(n.getCharacterId()).hunger()+":"
                        +com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime.data(server).active(n.getUUID())
                                .map(plan->plan.currentStep().executorId()+" "+plan.currentStep().params()).orElse("idle")).toList();
                var raw=(net.minecraft.world.Container)level.getBlockEntity(NaturalVillageLayout.at(site,DartmoorLayout.RAW));
                var pantry=(net.minecraft.world.Container)level.getBlockEntity(NaturalVillageLayout.at(site,DartmoorLayout.PANTRY));
                Sagadyssey.LOGGER.info("DARTMOOR_OBS tick={} slept={} lastAte={} harvest={} delivered={} raw={} pantry={} people={}",
                        now,Arrays.toString(slept),Arrays.toString(latest),firstHarvest,firstDelivery,
                        SupplyFlowService.count(raw,FOOD),SupplyFlowService.count(pantry,FOOD),clock);
            }
            if(firstDelivery>=0 && Arrays.stream(latest).allMatch(t->t>=ready)
                    && Arrays.stream(latest).anyMatch(t->t>=firstDelivery) && slept[0]&&slept[1]&&slept[2])
                finish(server,true,"three original people slept and ate; a natural harvest reached the family");
        } catch(RuntimeException failure) {finish(server,false,failure.getMessage());}
    }

    private static void require(boolean condition,String message) { if(!condition)throw new IllegalStateException(message); }
    private static void finish(MinecraftServer server,boolean success,String reason) {
        stopped=true;
        Sagadyssey.LOGGER.info("DARTMOOR_RESULT success={} tick={} reason={}",success,server.overworld().getGameTime(),reason);
        server.saveEverything(true,true,true);
        server.halt(false);
    }
}
