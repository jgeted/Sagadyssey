package com.jgeted.sagadyssey.worldsim.lod;

import com.jgeted.sagadyssey.gametest.PortedGameTests.*;

import com.jgeted.sagadyssey.core.MinecraftApi;

import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.production.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

@GameTestHolder("sagadyssey") @PrefixGameTestTemplate(false)
public final class LodPerformanceGameTests {
    private static Boolean previousSocialActivity;

    @AfterBatch(batch = "phase10_profile")
    public static void restoreProfileConfiguration(net.minecraft.server.level.ServerLevel level) {
        if (previousSocialActivity != null) {
            com.jgeted.sagadyssey.core.config.SagadysseyConfig.ENABLE_NPC_SOCIAL_ACTIVITY.set(previousSocialActivity);
            previousSocialActivity = null;
        }
    }

    @GameTest(template="fieldwork_empty",batch="phase10_profile",timeoutTicks=78500)
    public static void hundredLoadedRealActorsHaveBoundedPlanningAndConserveActualOrders(GameTestHelper h) {
        if(!Boolean.getBoolean("sagadyssey.phase10.profile")){h.succeed();return;}
        int actorCount = Integer.getInteger("sagadyssey.phase10.profile.actors", 100);
        if (!Set.of(16, 64, 100, 128).contains(actorCount)) throw new IllegalArgumentException("Unsupported profile size");
        int columns = (int) Math.ceil(Math.sqrt(actorCount));
        int extent = (columns - 1) * 4;
        String social = System.getProperty("sagadyssey.phase10.profile.social", "");
        boolean compareSocial = social.equals("on") || social.equals("off");
        int warmup = compareSocial ? 3_000 : 6_000;
        var level=h.getLevel();var origin=h.absolutePos(new BlockPos(38000,1,38000));
        for(int x=0;x<=extent+15;x+=16)for(int z=0;z<=extent+15;z+=16)LodGameTests.force(level,origin.offset(x,0,z),true);
        LodGameTests.floor(level,origin.offset(extent/2,0,extent/2),extent/2+5);
        var actors=new ArrayList<NpcBase>();var orders=new ArrayList<ProductionOrder>();
        var positions = new ArrayList<BlockPos>();
        for (int i = 0; i < actorCount; i++) positions.add(origin.offset(i % columns * 4, 0, i / columns * 4));
        h.onEachTick(()->{
            if (!actors.isEmpty() || positions.stream().anyMatch(pos -> !level.isPositionEntityTicking(pos))) return;
            var roles=new NpcProfession[]{NpcProfession.BLACKSMITH,NpcProfession.FARMER,NpcProfession.WORKER,NpcProfession.WARRIOR};
            for(int i=0;i<actorCount;i++){var pos=positions.get(i);var n=LodGameTests.actor(level,pos,roles[i%4]);n.getPersonalInventory().setItem(0,new ItemStack(Items.BREAD,4));actors.add(n);if(i%4==0)orders.add(LodGameTests.order(n,pos,400));}
            if (compareSocial) {
                previousSocialActivity = com.jgeted.sagadyssey.core.config.SagadysseyConfig.ENABLE_NPC_SOCIAL_ACTIVITY.get();
                com.jgeted.sagadyssey.core.config.SagadysseyConfig.ENABLE_NPC_SOCIAL_ACTIVITY.set(social.equals("on"));
                var life = NpcLifeData.get(level.getServer());
                var knowledge = com.jgeted.sagadyssey.knowledge.KnowledgeStateData.get(level.getServer());
                for (int i = 0; i + 1 < actors.size(); i += 2) {
                    var first = actors.get(i);
                    var second = actors.get(i + 1);
                    life.linkRelationship(first.getCharacterId(), second.getCharacterId(),
                            com.jgeted.sagadyssey.social.life.NpcRelationKind.FRIEND, 15, "Known neighboring worker");
                    knowledge.observe(first.getCharacterId(), new com.jgeted.sagadyssey.knowledge.FactKey(
                                    first.getCharacterId(), "housing_work_opportunity", "profile"),
                            "A visible notice at the worksite", com.jgeted.sagadyssey.knowledge.PrecisionBand.CATEGORY,
                            0.8, "Visible local notice", level.getGameTime(), 24_000,
                            com.jgeted.sagadyssey.knowledge.DisclosurePolicy.SHAREABLE);
                }
            }
        });
        long[] started={0};var ticks=new HashMap<UUID,Integer>();jdk.jfr.Recording[] recording={null};
        long[] startingSize = new long[1];
        long[] startingHeap = new long[1];
        if (compareSocial) {
            h.runAtTickTime(warmup - 1, () -> {
                level.getServer().saveEverything(true, true, true);
                startingSize[0] = savedDataBytes(level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data"));
                startingHeap[0] = usedHeap();
            });
        }
        h.runAtTickTime(warmup - 100,()->{
            if (compareSocial) return;
            var flight=new jdk.jfr.Recording();flight.setMaxSize(16*1024*1024);flight.enable("jdk.GarbageCollection");flight.enable("jdk.GCPhasePause");
            for(var name:List.of("jdk.ThreadPark","jdk.JavaMonitorEnter","jdk.FileWrite"))flight.enable(name).withThreshold(java.time.Duration.ofMillis(20)).withStackTrace();
            flight.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(5));
            flight.start();recording[0]=flight;
        });
        h.runAtTickTime(warmup,()->{h.assertTrue(actors.size()==actorCount&&actors.stream().allMatch(n->!n.isNoAi()&&n.tickCount>warmup - 1000),"all profile actors are real actively ticking entities");
            LodMetrics.reset(level.getServer());started[0]=level.getGameTime();for(var n:actors)ticks.put(n.getUUID(),n.tickCount);
        });
        int duration=Boolean.getBoolean("sagadyssey.phase10.soak")?72000:compareSocial
                ? Integer.getInteger("sagadyssey.phase10.profile.sampleTicks", 2000) : 3000;
        if (duration < 2_000 || duration > 72_000) throw new IllegalArgumentException("Unsupported profile duration");
        h.runAtTickTime(warmup+duration,()->{
            var budget=NpcLodBudgets.planning(level.getServer()).snapshot();var metric=LodMetrics.snapshot(level.getServer(),LodMetrics.Kind.SERVER_TICK);
            var perception=NpcPerceptionQueue.snapshot(level.getServer());
            if (compareSocial) {
                long endingHeap = usedHeap();
                level.getServer().saveEverything(true, true, true);
                long endingSize = savedDataBytes(level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data"));
                com.jgeted.sagadyssey.Sagadyssey.LOGGER.info(
                        "NPC_SOCIAL_PROFILE actors={} enabled={} duration={} serverTick={} planning={} perception={} heapBytesBefore={} heapBytesAfter={} dataBytesBefore={} dataBytesAfter={}",
                        actorCount, social, duration, metric, budget, perception, startingHeap[0], endingHeap, startingSize[0], endingSize);
            }
            if(recording[0]!=null)try(var flight=recording[0]){flight.stop();flight.dump(level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("phase10-profile.jfr"));}catch(java.io.IOException ex){throw new IllegalStateException("save actual tick profiling evidence",ex);}
            for(var n:actors){h.assertTrue(n.isAlive()&&n.tickCount-ticks.get(n.getUUID())>=duration-2,"all actors remained loaded and active throughout the sample");
                h.assertTrue(n.getPersonalInventory().count(s->s.is(Items.BREAD))<=4&&NpcLifeData.get(MinecraftApi.server(n)).needs(n.getCharacterId()).hunger()<800,"real finite food only, survival still progresses");
                h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(n)).history(n.getUUID()).size()<=32,"bounded history");
            }
            for(var d:orders){h.assertTrue(ProductionOrderData.get(level.getServer()).byId(d.id()).orElseThrow().status()==ProductionOrderStatus.COMPLETED,"actual orders completed through entity labor");var box=(net.minecraft.world.Container)level.getBlockEntity(d.targetContainerPosition());int outputs=0;for(int i=0;i<box.getContainerSize();i++){var s=box.getItem(i);if(s.is(Items.IRON_PICKAXE))outputs+=s.getCount();}h.assertTrue(outputs==1,"one real output per order, never double settlement");}
            h.assertTrue(budget.maxAdmissions()<=8&&budget.maxWaitTicks()<=200,"hard new-plan count budget and bounded fair queue latency");
            h.assertTrue(metric.samples()>=1000&&metric.p95Nanos()<50_000_000,"actual main-thread server-tick P95 below 50ms after warmup, not only provider timing: "+metric);
            h.assertTrue(metric.over50ms()<=Math.max(3,duration/24000),"bounded isolated outliers, not repeated 50ms tick spikes: "+metric);
            h.assertTrue(NpcPerceptionQueue.snapshot(level.getServer()).maxCount()<=12&&NpcPerceptionQueue.snapshot(level.getServer()).maxWaitTicks()<=200,"autonomous perception cannot starve behind an infrequently polled Goal");
            com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("PHASE10_PROFILE actors={} realOrders={} social={} actualTicks={} serverTick={} planning={} perception={} navigation={} offline={} planningBudget={} perceptionQueue={}",actorCount,orders.size(),social,level.getGameTime()-started[0],metric,LodMetrics.snapshot(level.getServer(),LodMetrics.Kind.SELECTION),LodMetrics.snapshot(level.getServer(),LodMetrics.Kind.PERCEPTION_SCAN),LodMetrics.snapshot(level.getServer(),LodMetrics.Kind.NAVIGATION),LodMetrics.snapshot(level.getServer(),LodMetrics.Kind.OFFLINE),budget,NpcPerceptionQueue.snapshot(level.getServer()));
            actors.forEach(n->n.setNoAi(true));h.succeed();
        });
    }

    private static long usedHeap() {
        var runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static long savedDataBytes(Path data) {
        if (!Files.isDirectory(data)) return 0;
        try (var files = Files.walk(data)) {
            long bytes = 0;
            for (var file : files.filter(Files::isRegularFile).toList()) bytes += Files.size(file);
            return bytes;
        } catch (IOException error) {
            throw new IllegalStateException("Cannot measure the isolated test world's saved data", error);
        }
    }
}
