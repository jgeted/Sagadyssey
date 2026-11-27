package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkAction;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkData;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkDiscovery;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.needs.NeedRequestData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.ChunkTickets;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/** Observes real exploration and native server ticks. Omitted from the player JAR. */
@EventBusSubscriber(modid="sagadyssey")
public final class AtlasSettlementWorldGameTests {
    private static final ChunkTickets.Kind TICKET=ChunkTickets.kind("growth-observer");
    private static final List<ChunkPos> visited=new ArrayList<>();
    private static final Map<String,ChunkPos> candidates=new HashMap<>();
    private static List<String> queue=List.of();
    private static int cursor;
    private static AtlasSettlementLayout layout;
    private static BlockPos located;
    private static boolean[] slept;
    private static long began, harvest=-1;
    private static final long STABLE_WINDOW=72_000;
    private static final long OPERATIONS_BUDGET=192_000;
    private static long firstDelivery, lastDelivery;
    private static int deliveredBefore, pantryBefore, pantryConsumed;
    private static boolean full, operations, toolRecovery, stopped;
    private static BlockPos recoveryCrop;
    private static ItemStack heldOriginalHoe=ItemStack.EMPTY;
    private static boolean hoeReturned;
    private static int passed, failed;

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void start(ServerStartedEvent event) {
        var spec=System.getProperty("sagadyssey.atlas.observe", "");
        if(spec.isBlank())return;
        operations=spec.endsWith(":operations");
        toolRecovery=spec.endsWith(":hoe");
        full=operations || spec.endsWith(":life");
        var requested=spec.replace(":life", "").replace(":operations", "").replace(":hoe", "");
        queue=requested.equals("all")?AtlasSettlementLayout.all().stream().map(row->row.id().substring(11)).toList()
                :Arrays.asList(requested.split(","));
        var server=event.getServer();var level=server.overworld();
        if(level.getChunkSource().getGenerator() instanceof FlatLevelSource
                || !server.getWorldData().worldGenOptions().generateStructures())throw new IllegalStateException("Ordinary terrain required");
        server.tickRateManager().setTickRate(360);
        Sagadyssey.LOGGER.info("ATLAS_RUN seed={} cases={} fullLife={}",server.getWorldData().worldGenOptions().seed(),queue,full);
        findCandidates(level);
    }

    /** Mirrors only the random-spread selection order to avoid walking thousands
     * of unrelated chunks. Verification still requires ordinary chunk placement. */
    private static void findCandidates(ServerLevel level) {
        var hints=System.getProperty("sagadyssey.atlas.hints","");
        if(!hints.isBlank()) for(var value:hints.split(";")) {
            var fields=value.split(",");
            if(fields.length!=3 || !queue.contains(fields[0])) throw new IllegalArgumentException("Invalid atlas location hint "+value);
            var chunk=new ChunkPos(Integer.parseInt(fields[1]),Integer.parseInt(fields[2]));
            if(candidates.putIfAbsent(fields[0],chunk)!=null)throw new IllegalArgumentException("Duplicate atlas location hint "+value);
            Sagadyssey.LOGGER.info("ATLAS_HINT {} {}; requires normal placement and village records",fields[0],chunk);
        }
        var set=level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET,Identifier.parse("sagadyssey:atlas_settlements"))).value();
        var placement=(RandomSpreadStructurePlacement)set.placement();
        long seed=level.getSeed();
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(150);
        int firstRing=Integer.getInteger("sagadyssey.atlas.minRing",0);
        if(firstRing<0 || firstRing>45)throw new IllegalArgumentException("Atlas scan start is out of bounds");
        for(int ring=firstRing;ring<=Math.max(35,firstRing+10)&&candidates.size()<queue.size();ring++) {
            for(int x=-ring;x<=ring;x++)for(int z=-ring;z<=ring;z++) {
                if(Math.max(Math.abs(x),Math.abs(z))!=ring)continue;
                if(System.nanoTime()>=deadline){Sagadyssey.LOGGER.info("ATLAS_SEARCH_LIMIT rings={} candidates={}",ring,candidates.size());return;}
                var chunk=placement.getPotentialStructureChunk(seed,x*placement.spacing(),z*placement.spacing());
                var random=new WorldgenRandom(new LegacyRandomSource(0L));
                random.setLargeFeatureSeed(seed,chunk.x,chunk.z);
                var entries=new ArrayList<>(set.structures());
                var ranked=new ArrayList<StructureSet.StructureSelectionEntry>();
                int total=entries.stream().mapToInt(entry->entry.weight()).sum();
                while(!entries.isEmpty()) {
                    int pick=random.nextInt(total);
                    int index=0;
                    while(pick>=entries.get(index).weight())pick-=entries.get(index++).weight();
                    var entry=entries.remove(index);
                    ranked.add(entry);
                    total-=entry.weight();
                }
                // Unwanted sites only need evaluating when a requested site is
                // eligible. Then replay all predecessors in their normal order.
                var eligibility=new HashMap<Structure,Boolean>();
                boolean anyWanted=false;
                for(var entry:ranked) {
                    var path=entry.structure().unwrapKey().orElseThrow().identifier().getPath();
                    if(!queue.contains(path)||candidates.containsKey(path))continue;
                    var value=entry.structure().value();
                    boolean fits=fits(level,chunk,value);
                    eligibility.put(value,fits);
                    if(fits){anyWanted=true;break;}
                }
                if(!anyWanted)continue;
                for(var entry:ranked) {
                    var value=entry.structure().value();
                    var path=entry.structure().unwrapKey().orElseThrow().identifier().getPath();
                    if(eligibility.computeIfAbsent(value,key->fits(level,chunk,key))) {
                        if(queue.contains(path)&&candidates.putIfAbsent(path,chunk)==null)
                            Sagadyssey.LOGGER.info("ATLAS_CANDIDATE {} chunk={} regionRing={}",path,chunk,ring);
                        break;
                    }
                }
            }
        }
    }

    private static boolean fits(ServerLevel level,ChunkPos chunk,Structure value) {
        var cache=level.getChunkSource();
        var generator=cache.getGenerator();
        var ctx=new Structure.GenerationContext(level.registryAccess(),generator,generator.getBiomeSource(),cache.randomState(),
                level.getStructureManager(),level.getSeed(),chunk,level,value.biomes()::contains);
        return value instanceof AtlasSettlementStructure atlas && atlas.findGenerationPoint(ctx).isPresent();
    }

    private static void begin(MinecraftServer server) {
        if(cursor>=queue.size()) {finish(server);return;}
        var level=server.overworld();
        var path=queue.get(cursor++);
        var id=Identifier.parse("sagadyssey:"+path);
        layout=AtlasSettlementLayout.forStructure(id);
        if(layout==null)throw new IllegalArgumentException("Unknown layout "+id);
        var center=candidates.get(path);
        if(center==null) { result(level,false,"No valid natural start in search window");return; }
        located=center.getWorldPosition();
        int radius=(Math.max(layout.width(),layout.depth())+31)/32+1;
        for(int x=center.x-radius;x<=center.x+radius;x++)for(int z=center.z-radius;z<=center.z+radius;z++){
            var chunk=new ChunkPos(x,z);
            ChunkTickets.add(level.getChunkSource(),TICKET,chunk,2,chunk,true);
            visited.add(chunk);
        }
        level.getChunk(center.x,center.z);
        began=level.getGameTime();harvest=-1;slept=new boolean[layout.beds().size()];
        firstDelivery=-1;lastDelivery=-1;deliveredBefore=0;pantryBefore=-1;pantryConsumed=0;
        recoveryCrop=null;heldOriginalHoe=ItemStack.EMPTY;hoeReturned=false;
        Sagadyssey.LOGGER.info("ATLAS_VISIT layout={} at={} budget={} operations={}",
                id,located,operations?OPERATIONS_BUDGET:toolRecovery?24000:full?96000:4800,operations);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tick(ServerTickEvent.Post event) {
        if(queue.isEmpty()||stopped)return;
        var server=event.getServer();var level=server.overworld();
        long now=level.getGameTime();
        if(now%20!=0)return;
        if(layout==null){begin(server);return;}
        var life=NaturalVillageLifeData.existing(server);
        var candidates=life==null?List.<net.minecraft.nbt.CompoundTag>of():life.villages();
        for(var row:candidates){
            var b=NaturalVillageLifeData.decode(row);
            if(!b.structureId().equals(layout.id())||b.settlementCenter().distSqr(located.atY(b.settlementCenter().getY()))>32*32)continue;
            if(!row.getBooleanOr("Ready",false)){
                if(now-began>=4800)result(level,false,row.getStringOr("Reason","no initialization message"));
                return;
            }
            if(now-row.getLongOr("Initialized",now)<100)return;
            var registry=SettlementRegistryData.get(server);
            if(registry.building(b.buildingKey())==null){result(level,false,"root registration missing");return;}
            long registered = layout.plots().stream().filter(plot -> {
                var point = AtlasSettlementLayout.at(b, plot.witness());
                var entry = registry.buildingAt(b.dimension(), point, layout.id()+"_"+plot.id());
                return entry != null && b.settlementId().equals(entry.settlementId());
            }).count();
            if (registered != layout.plots().size()) {
                if (now - began >= 4800) result(level, false, "Registered plots="+registered+"/"+layout.plots().size());
                return;
            }
            var household=HouseholdData.get(server).byId(NaturalVillageLifeData.home(b));
            if(!layout.residential()){
                result(level,household==null,"Registered physical work site; housing vouchers="+layout.beds().size());return;
            }
            if(household==null || household.members().size()!=layout.beds().size()) {result(level,false,"Founder household mismatch");return;}
            var people=new ArrayList<NpcBase>();
            for(int i=0;i<layout.beds().size();i++){
                if(!(level.getEntity(NaturalVillageLifeData.body(b,i)) instanceof NpcBase npc)||!npc.isAlive()
                        ||!npc.getCharacterId().equals(NaturalVillageLifeData.person(b,i))){
                    if(now-began>=4800) result(level,false,"Missing living founder identity "+i);
                    return;
                }
                var lifeRecord=NpcLifeData.get(server).record(npc.getCharacterId());
                if(lifeRecord==null || !AtlasSettlementLayout.at(b,layout.beds().get(i)).equals(lifeRecord.bedPosition())){
                    result(level,false,"Wrong bed identity "+i);return;
                }
                slept[i]|=npc.isSleeping();people.add(npc);
            }
            if(toolRecovery){
                observeHoeRecovery(level,b,people.getFirst(),now);
                return;
            }
            if(!full){result(level,true,"Founder household, beds and legal stores established");return;}
            String item=layout.fishing()?"minecraft:cod":"minecraft:carrot";
            int delivered=SupplyFlowData.get(server).routes().stream()
                    .filter(route->route.stage()==SupplyFlowData.Stage.DONE && route.principal().id().equals(household.id()))
                    .filter(route->{
                        var need=NeedRequestData.get(server).request(route.need());
                        return need!=null && item.equals(need.key().item().itemId());
                    }).mapToInt(SupplyFlowData.Route::quantity).sum();
            if(layout.farming()) harvest=FieldworkData.get(server).receiptsFor(people.getFirst().getUUID()).stream()
                    .filter(receipt->receipt.action().operation()==FieldworkAction.Operation.HARVEST)
                    .filter(receipt->receipt.inventoryDeltas().stream().anyMatch(delta->
                            delta.fingerprint().equals("minecraft:carrot#0") && delta.quantity()>0))
                    .mapToLong(receipt->receipt.committedAt()).min().orElse(-1);
            boolean ready=delivered>0 && (layout.fishing() || harvest>=0);
            for(int i=0;i<slept.length;i++) ready &= slept[i] && NpcLifeData.get(server).needs(people.get(i).getCharacterId()).lastAteAt()>0;
            if(operations){
                observeOperations(level,b,people,item,delivered,now,ready);
                return;
            }
            if(now%2400==0) {
                var producer=people.getFirst();
                var field=layout.crops().stream().map(point->AtlasSettlementLayout.at(b,point)).toList();
                long mature=field.stream().filter(point->{
                    var state=level.getBlockState(point);
                    return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
                }).count();
                long authorized=field.stream().filter(point->FieldworkDiscovery.allowed(producer,point)).count();
                var activity=NpcBrainRuntime.data(server).active(producer.getUUID())
                        .map(plan->plan.currentStep().executorId().toString()).orElse("-");
                Sagadyssey.LOGGER.info("ATLAS_LIFE layout={} elapsed={} visited={} slept={} harvest={} delivered={} mature={} authorized={} activity={}",
                        layout.id(),now-began,people.stream().map(NpcBase::blockPosition).toList(),Arrays.toString(slept),
                        harvest,delivered,mature,authorized,activity);
            }
            if(ready){result(level,true,"Normal work, delivered "+delivered+" "+item+"; all original residents slept and ate");return;}
            if(now-began>=96000)result(level,false,"Life deadline; slept="+Arrays.toString(slept)+" harvest="+harvest+" delivered="+delivered);
            return;
        }
        if(now-began>=4800)result(level,false,"No live registration after actual chunk loading");
    }

    /** Controlled interruption. Normal dispatch must withdraw the single original tool and use it. */
    private static void observeHoeRecovery(ServerLevel level,NaturalVillageBuilding b,NpcBase farmer,long now) {
        var bag=farmer.getPersonalInventory();
        if(recoveryCrop==null){
            if(!layout.farming()){result(level,false,"Tool recovery requires a natural crop plot");return;}
            int slot=-1;
            for(int i=0;i<bag.getContainerSize();i++)if(bag.getItem(i).is(Items.IRON_HOE)){slot=i;break;}
            if(slot<0){result(level,false,"Original starter hoe was not found");return;}
            recoveryCrop=AtlasSettlementLayout.at(b,layout.crops().getFirst());
            heldOriginalHoe=bag.removeItem(slot,1);
            level.setBlockAndUpdate(recoveryCrop,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(recoveryCrop.below(),Blocks.DIRT.defaultBlockState());
            Sagadyssey.LOGGER.info("ATLAS_TOOL_PREP tick={} person={} crop={} originalHoeHeld={}",
                    now,farmer.getCharacterId(),recoveryCrop,heldOriginalHoe);
        }
        if(!hoeReturned){
            var need=NeedRequestData.get(level.getServer()).requests().stream()
                    .filter(request->request.key().purpose().contains("industry-tool:"+farmer.getCharacterId()+":minecraft:iron_hoe")
                            && !request.status().terminal())
                    .findFirst().orElse(null);
            if(need!=null){
                var store=AtlasSettlementLayout.at(b,layout.stores().getFirst());
                if(!(level.getBlockEntity(store) instanceof net.minecraft.world.Container box)
                        || !box.getItem(0).isEmpty()){
                    result(level,false,"Original registered tool store has no test slot");return;
                }
                box.setItem(0,heldOriginalHoe);
                heldOriginalHoe=ItemStack.EMPTY;
                hoeReturned=true;
                Sagadyssey.LOGGER.info("ATLAS_TOOL_RECOVERY tick={} need={} state={} originalHoeReturnedTo={}",
                        now,need.id(),need.status(),store);
            }
        }
        var reworked=FieldworkData.get(level.getServer()).receiptsFor(farmer.getUUID()).stream().anyMatch(receipt->
                receipt.action().operation()==FieldworkAction.Operation.TILL
                        && receipt.action().target().equals(recoveryCrop.below()) && receipt.toolDamage()>0);
        if(hoeReturned && reworked && level.getBlockState(recoveryCrop.below()).is(Blocks.FARMLAND)){
            result(level,true,"Original request found; original farmer acquired the same real hoe and repaired the crop soil");
        }else if(now-began>=24000)result(level,false,"Tool recovery deadline; toolReturned="+hoeReturned+" tilled="+reworked);
    }

    private static void observeOperations(ServerLevel level,NaturalVillageBuilding b,List<NpcBase> people,
                                          String item,int delivered,long now,boolean ready) {
        var pantry=level.getBlockEntity(AtlasSettlementLayout.at(b,layout.stores().get(1)));
        if(!(pantry instanceof net.minecraft.world.Container inventory)){
            result(level,false,"Household pantry missing during operations");return;
        }
        int stock=SupplyFlowService.count(inventory,new ItemFingerprint(item,0));
        if(pantryBefore>=0)pantryConsumed+=Math.max(0,pantryBefore+delivered-deliveredBefore-stock);
        if(delivered>deliveredBefore){
            if(firstDelivery<0)firstDelivery=now;
            lastDelivery=now;
        }
        pantryBefore=stock;deliveredBefore=delivered;
        var needs=NpcLifeData.get(level.getServer());
        var peopleNeeds=people.stream().map(person->needs.needs(person.getCharacterId())).toList();
        long lastMealFloor=peopleNeeds.stream().mapToLong(need->need.lastAteAt()).min().orElse(-1);
        int worstHunger=peopleNeeds.stream().mapToInt(need->need.hunger()).max().orElse(1000);
        String facts="delivered="+delivered+" pantry="+stock+" consumed="+pantryConsumed+" harvest="+harvest
                +" firstDelivery="+firstDelivery+" lastDelivery="+lastDelivery+" latestMealForAll="+lastMealFloor
                +" hunger="+worstHunger+" slept="+Arrays.toString(slept);
        if(now%2400==0){
            Sagadyssey.LOGGER.info("ATLAS_OPERATIONS layout={} elapsed={} {}",layout.id(),now-began,facts);
            if(delivered==0 && harvest>=0 || worstHunger>=600){
                for(var person:people)Sagadyssey.LOGGER.info("ATLAS_OPERATIONS_WALK person={} at={} plan={} navigation={}",
                        person.getCharacterId(),person.blockPosition(),NpcBrainRuntime.data(level.getServer()).active(person.getUUID())
                                .map(plan->plan.currentStep().executorId()+" "+plan.currentStep().params()).orElse("-"),
                        com.jgeted.sagadyssey.social.growth.SettlementSurveyNavigation.status(person));
            }
        }
        if(ready&&firstDelivery>=0&&now-firstDelivery>=STABLE_WINDOW&&lastDelivery-firstDelivery>=24000
                &&lastMealFloor>=now-24000&&pantryConsumed>0&&worstHunger<800){
            result(level,true,"72,000 ticks after first delivery; recurring real goods and recent meals; "+facts);
        }else if(now-began>=OPERATIONS_BUDGET)result(level,false,"Sustained operations deadline; "+facts);
    }

    private static void result(ServerLevel level, boolean ok, String reason) {
        Sagadyssey.LOGGER.info("ATLAS_RESULT layout={} success={} tick={} reason={}",layout.id(),ok,level.getGameTime(),reason);
        if(ok)passed++;else failed++;
        for(var chunk:visited)ChunkTickets.remove(level.getChunkSource(),TICKET,chunk,2,chunk,true);
        visited.clear();layout=null;
    }

    private static void finish(MinecraftServer server) {
        stopped=true;
        Sagadyssey.LOGGER.info("ATLAS_SUMMARY passed={} failed={}",passed,failed);
        server.saveEverything(true,true,true);
        server.halt(false);
    }
}
