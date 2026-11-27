package com.jgeted.sagadyssey.worldsim.lod;

import com.jgeted.sagadyssey.gametest.PortedGameTests.*;

import com.jgeted.sagadyssey.core.MinecraftApi;
import net.minecraft.core.UUIDUtil;

import com.jgeted.sagadyssey.npc.brain.execution.*;
import com.jgeted.sagadyssey.npc.brain.persistence.*;
import com.jgeted.sagadyssey.npc.entity.*;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcSchedulePlanner;
import com.jgeted.sagadyssey.social.production.*;
import com.jgeted.sagadyssey.worldsim.rights.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("sagadyssey") @PrefixGameTestTemplate(false)
@net.neoforged.fml.common.EventBusSubscriber(modid="sagadyssey")
public final class LodGameTests {
    private static CompoundTag previous;
    @net.neoforged.bus.api.SubscribeEvent public static void read(net.neoforged.neoforge.event.server.ServerStartedEvent e) {
        if(!(e.getServer() instanceof GameTestServer))return;previous=null;
        if(Boolean.getBoolean("sagadyssey.phase4.requireRestart"))try {previous=NbtIo.readCompressed(e.getServer().getWorldPath(LevelResource.ROOT).resolve("phase10-originals.nbt"),NbtAccounter.unlimitedHeap());}catch(Exception ex){throw new IllegalStateException("mandatory phase10 original migration checkpoint",ex);}
    }
    static NpcBase actor(ServerLevel level,BlockPos pos,NpcProfession role) {
        var n=new NpcBase(NpcEntityTypes.NPC_BASE.get(),level);n.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);n.setProfession(role);n.getPersonalInventory().clearContent();n.setPersistenceRequired();n.setCommand(NpcCommand.WORK);level.addFreshEntity(n);NpcLifeData.get(MinecraftApi.server(n)).ensureRegistered(n,level.getGameTime());NpcBrainRuntime.setMode(n,NpcBehaviorMode.PLANNED);return n;
    }
    static void force(ServerLevel level,BlockPos pos,boolean forced) {for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){level.setChunkForced((pos.getX()>>4)+x,(pos.getZ()>>4)+z,forced);if(forced)level.getChunk((pos.getX()>>4)+x,(pos.getZ()>>4)+z);}}
    static void floor(ServerLevel level,BlockPos pos,int radius){for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++)level.setBlock(pos.offset(x,-1,z),Blocks.STONE.defaultBlockState(),3);}
    static ProductionOrder order(NpcBase n,BlockPos pos,int work) {
        var order = declareOrder(n, pos, work);
        NpcBrainRuntime.createBlacksmithOrderPlan(n, order.id());
        return order;
    }
    private static ProductionOrder declareOrder(NpcBase n,BlockPos pos,int work) {
        var level=(ServerLevel)n.level();var boxPos=pos.offset(-1,0,0);var station=pos.offset(1,0,0);level.setBlockAndUpdate(boxPos,Blocks.BARREL.defaultBlockState());level.setBlockAndUpdate(station,Blocks.ANVIL.defaultBlockState());var box=(Container)level.getBlockEntity(boxPos);box.setItem(0,new ItemStack(Items.IRON_INGOT,3));box.setItem(1,new ItemStack(Items.COAL));var owner=SubjectRef.character(n.getCharacterId());var id=ProductionContainerIds.resolve(MinecraftApi.server(n),"minecraft:overworld",boxPos);RightsStateData.get(MinecraftApi.server(n)).ensureContext(id,"phase10:real-material",owner,owner,AccessPolicy.PRIVATE);
        var d=ProductionOrder.open(UUID.randomUUID(),owner,owner,"sagadyssey:test_iron_pickaxe",List.of(new ProductionMaterial(ItemFingerprint.of(new ItemStack(Items.IRON_INGOT)),3),new ProductionMaterial(ItemFingerprint.of(new ItemStack(Items.COAL)),1)),new ProductionMaterial(ItemFingerprint.of(new ItemStack(Items.IRON_PICKAXE)),1),work,UUID.randomUUID(),"minecraft:overworld",station,id,"minecraft:overworld",boxPos,level.getGameTime(),"stage10 real physical order");ProductionOrderData.get(MinecraftApi.server(n)).put(d);return d;
    }

    @BeforeBatch(batch = "npc_guild_training")
    public static void guildTrainingDay(ServerLevel level) { level.setDayTime(1_000); }

    @GameTest(template = "fieldwork_empty", batch = "npc_guild_training", timeoutTicks = 3_500)
    public static void guildTrainingRequiresPhysicalGuidanceAndASeparateFinishedPiece(GameTestHelper h) {
        trainAtPhysicalWorkshop(h, NpcProfession.BLACKSMITH);
    }

    @GameTest(template = "fieldwork_empty", batch = "npc_guild_training", timeoutTicks = 3_500)
    public static void carpentryApprenticeUsesOnlyTheDeclaredOwnedWorkshop(GameTestHelper h) {
        trainAtPhysicalWorkshop(h, NpcProfession.WORKER);
    }

    private static void trainAtPhysicalWorkshop(GameTestHelper h, NpcProfession profession) {
        var level = h.getLevel();
        var server = level.getServer();
        boolean smithing = profession == NpcProfession.BLACKSMITH;
        // The empty test marker is smaller than either workshop. Give each physical
        // workshop its own loaded area so concurrently started tests cannot share benches.
        var center = h.absolutePos(new BlockPos(smithing ? 256 : 512, 1, 256));
        force(level, center, true);
        floor(level, center, 7);
        var mentor = actor(level, center.offset(1, 0, 0), profession);
        var apprentice = actor(level, center.offset(-1, 0, 0), profession);
        var registrar = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "GuildRegistrar"));
        registrar.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        registrar.setPos(center.getX() + .5, center.getY(), center.getZ() + 1.5);
        var registered = com.jgeted.sagadyssey.social.character.CharacterRegistry.ensureCurrent(registrar);
        var original = smithing ? order(mentor, mentor.blockPosition(), 60) : null;
        var orders = ProductionOrderData.get(server);
        var enrollment = new java.util.concurrent.atomic.AtomicReference<com.jgeted.sagadyssey.social.guild.GuildTrainingData.Training>();
        h.succeedWhen(() -> {
            h.assertTrue(original == null || orders.byId(original.id()).orElseThrow().status() == ProductionOrderStatus.COMPLETED,
                    "The master's credential refers to an actual completed production order");
            if (enrollment.get() == null) {
                long now = level.getGameTime();
                var town = com.jgeted.sagadyssey.social.settlement.SettlementRegistryData.get(server).create(server,
                        "Training market", com.jgeted.sagadyssey.social.settlement.SettlementType.HAMLET,
                        level.dimension().identifier().toString(), center, 16, "sagadyssey:wilderness", registered.id(), now);
                var institutions = com.jgeted.sagadyssey.social.institution.InstitutionData.get(server);
                var certifier = SubjectRef.character(registered.id());
                var master = SubjectRef.character(mentor.getCharacterId());
                var student = SubjectRef.character(apprentice.getCharacterId());
                var treasury = center.offset(0, 0, 2);
                level.setBlockAndUpdate(treasury, Blocks.BARREL.defaultBlockState());
                com.jgeted.sagadyssey.social.politics.PoliticalStateData.get(server).grantTitle(server, town.id(),
                        town.name(), town.factionId(), registered.id(), "GuildRegistrar", now);
                var guild = com.jgeted.sagadyssey.social.guild.GuildTrainingService.found(registrar, town.id(),
                        treasury, smithing ? "Smiths" : "Carpenters");
                com.jgeted.sagadyssey.social.guild.GuildTrainingService.enrollApprentice(registrar, guild.id(), apprentice);
                if (original != null) {
                    com.jgeted.sagadyssey.social.guild.GuildTrainingService.recognizeMentor(registrar, guild.id(), mentor, original.id());
                } else {
                    institutions.addMembership(new com.jgeted.sagadyssey.social.institution.InstitutionMembership(UUID.randomUUID(),
                            guild.id(), master, com.jgeted.sagadyssey.social.institution.MembershipRank.MASTER, 60, now, true, ""));
                    com.jgeted.sagadyssey.social.guild.GuildService.certify(institutions,
                            com.jgeted.sagadyssey.social.guild.GuildData.get(server), guild.id(), certifier, master,
                            "sagadyssey:carpentry", com.jgeted.sagadyssey.social.guild.CraftRank.MASTER,
                            List.of(guild.id()), now, 0, "Existing carpenter qualification in the workshop fixture");
                }
                var guided = smithing ? declareOrder(apprentice, center.offset(-2, 0, 3), 80)
                        : declarePlanks(apprentice, center.offset(-2, 0, 3));
                var practice = smithing ? declareOrder(apprentice, center.offset(2, 0, 3), 80)
                        : declarePlanks(apprentice, center.offset(2, 0, 3));
                enrollment.set(com.jgeted.sagadyssey.social.guild.GuildTrainingService.propose(
                        registrar, guild.id(), mentor, apprentice, guided.id(), practice.id()));
            }
            var session = enrollment.get();
            var guided = orders.byId(session.guided()).orElseThrow();
            var practice = orders.byId(session.practice()).orElseThrow();
            var labor = ProductionLaborData.get(server);
            h.assertTrue(guided.status() == ProductionOrderStatus.COMPLETED
                    && practice.status() == ProductionOrderStatus.COMPLETED,
                    "Two physical pieces were made in sequence"
                            + " guided=" + guided.status() + " practice=" + practice.status()
                            + " coached=" + labor.coached(guided.id(), session.id(), 0)
                            + " awaitingMeeting=" + com.jgeted.sagadyssey.social.guild.GuildTrainingService.waitingForMeeting(
                                    server, apprentice.getCharacterId(), level.getGameTime())
                            + " dayTime=" + level.getDayTime()
                            + " schedule=" + NpcSchedulePlanner.current(apprentice).activity()
                            + " apprentice=" + apprentice.blockPosition() + " " + apprentice.getWorkActivityDetail()
                            + " mentor=" + mentor.blockPosition() + " " + mentor.getWorkActivityDetail());
            h.assertTrue(labor.coached(guided.id(), session.id(), 0) == guided.requiredWorkTicks()
                    && labor.coached(practice.id(), session.id(), 0) == 0, "Only the supervised batch records coaching");
            for (var piece : List.of(guided, practice)) {
                var stock = (Container) level.getBlockEntity(piece.targetContainerPosition());
                h.assertTrue(com.jgeted.sagadyssey.social.needs.SupplyFlowService.count(stock, piece.output().fingerprint())
                        == piece.output().quantity(), "The original stock holds the real output exactly once");
            }
            var credential = com.jgeted.sagadyssey.social.guild.GuildTrainingService.certify(registrar, session.id(), apprentice);
            var repeated = com.jgeted.sagadyssey.social.guild.GuildTrainingService.certify(registrar, session.id(), apprentice);
            var membership = com.jgeted.sagadyssey.social.institution.InstitutionData.get(server)
                    .membership(session.guild(), SubjectRef.character(apprentice.getCharacterId()));
            h.assertTrue(credential.equals(repeated) && credential.evidenceIds().containsAll(List.of(guided.id(), practice.id()))
                            && membership.rank() == com.jgeted.sagadyssey.social.institution.MembershipRank.JOURNEYMAN,
                    "Both original receipts grant the journeyman qualification once and advance guild membership");
        });
    }

    private static ProductionOrder declarePlanks(NpcBase npc, BlockPos site) {
        var level = (ServerLevel) npc.level();
        var server = level.getServer();
        String dimension = level.dimension().identifier().toString();
        var box = site.west();
        var bench = site.east();
        var owner = SubjectRef.character(npc.getCharacterId());
        level.setBlockAndUpdate(box, Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(bench, Blocks.CRAFTING_TABLE.defaultBlockState());
        var stockId = ProductionContainerIds.resolve(server, dimension, box);
        var benchId = ProductionContainerIds.resolve(server, dimension, bench);
        var rights = RightsStateData.get(server);
        rights.ensureContext(stockId, "training test stock", owner, owner, AccessPolicy.PRIVATE);
        rights.ensureContext(benchId, "training test bench", owner, owner, AccessPolicy.PRIVATE);
        ((Container) level.getBlockEntity(box)).setItem(0, new ItemStack(Items.OAK_LOG, 3));
        var stock = new com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkStorage(dimension, box, stockId, owner,
                AccessPolicy.PRIVATE, com.jgeted.sagadyssey.worldsim.transfer.TransferIntent.DELIVERY, "training:" + stockId);
        return com.jgeted.sagadyssey.social.industry.workshop.WorkshopTask.requestPlanks(npc,
                "training-test:" + stockId, stock, bench, level.getGameTime());
    }
    @GameTest(template="fieldwork_empty",batch="phase10_unload",timeoutTicks=20000)
    public static void realChunkUnloadKeepsOriginalBodyAndCannotEarnOfflineForgeWork(GameTestHelper h) {
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(30000,1,30000));force(level,pos,true);floor(level,pos,4);
        NpcBase[] body={null};ProductionOrder[] obligation={null};UUID[] planId={null};int[] phase={0},worked={0},hunger={0};long[] absent={0};
        h.succeedWhen(()->{
            var server=level.getServer();
            if(phase[0]==0) {h.assertTrue(level.isPositionEntityTicking(pos),"wait for genuine ticking original chunk");body[0]=actor(level,pos,NpcProfession.BLACKSMITH);obligation[0]=order(body[0],pos,400);phase[0]=1;}
            var n=body[0];var d=obligation[0];
            if(phase[0]==1) {
                h.assertTrue(ProductionLaborData.get(server).worked(d.id())>=30,"original body actually performs partial labor");
                n.setNoAi(true);worked[0]=ProductionLaborData.get(server).worked(d.id());hunger[0]=NpcLifeData.get(server).needs(n.getCharacterId()).hunger();planId[0]=NpcBrainRuntime.data(server).active(n.getUUID()).orElseThrow().id();force(level,pos,false);phase[0]=2;
            }
            if(phase[0]==2) {
                h.assertTrue(level.getEntity(n.getUUID())==null&&n.isRemoved(),"actual chunk unload, not discard or replacement fixture");
                var checkpoint=NpcLodData.get(server).find(n.getUUID());h.assertTrue(checkpoint!=null&&checkpoint.unloaded(),"L1 checkpoint retained original identity");absent[0]=level.getGameTime();phase[0]=3;
            }
            if(phase[0]==3) {
                h.assertTrue(level.getGameTime()-absent[0]>=410,"observe two genuine offline summary intervals");
                h.assertTrue(ProductionLaborData.get(server).worked(d.id())==worked[0],"offline time never counts as forge work");
                h.assertTrue(NpcBrainRuntime.data(server).active(n.getUUID()).orElseThrow().id().equals(planId[0]),"same pending plan, not replayed or fabricated");
                h.assertTrue(NpcLifeData.get(server).needs(n.getCharacterId()).hunger()>=hunger[0]+4,"L1 needs advance without creating food");force(level,pos,true);phase[0]=4;
            }
            if(phase[0]==4) {
                // GameTestServer runs unpaced. Yield only while the real asynchronous entity
                // region read is pending, rather than exhausting 1800 ticks in milliseconds.
                // Keep the original-body assertion: loaded empty/wrong chunks must not pass.
                boolean entitiesReady=level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(pos));
                if(!entitiesReady)java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                h.assertTrue(entitiesReady,"wait for actual entity-region read, not only block-chunk availability");
                h.assertTrue(level.getEntity(n.getUUID()) instanceof NpcBase,"original body reloaded from chunk NBT");var restored=(NpcBase)level.getEntity(n.getUUID());
                h.assertTrue(restored!=n&&restored.getCharacterId().equals(n.getCharacterId()),"same original UUID/person; distinct deserialized object, not cloned character");
                h.assertTrue(NpcLodRuntime.loaded(restored),"checkpoint reconciles actual original body");h.assertTrue(NpcBrainRuntime.data(server).active(n.getUUID()).orElseThrow().id().equals(planId[0]),"resume same plan id");restored.setNoAi(false);body[0]=restored;phase[0]=5;
            }
            h.assertTrue(phase[0]==5&&ProductionOrderData.get(server).byId(d.id()).orElseThrow().status()==ProductionOrderStatus.COMPLETED,"original obligation finishes after actual remaining work");
            var box=(Container)level.getBlockEntity(d.targetContainerPosition());int outputs=0;for(int i=0;i<box.getContainerSize();i++){var s=box.getItem(i);if(s.is(Items.IRON_PICKAXE))outputs+=s.getCount();h.assertTrue(!s.is(Items.IRON_INGOT)&&!s.is(Items.COAL),"real inputs consumed exactly once");}h.assertTrue(outputs==1,"one physical output across unload/reload");body[0].setNoAi(true);
        });
    }
    @GameTest(template="fieldwork_empty",batch="phase10_conflict",timeoutTicks=100)
    public static void emptyEquipmentDoesNotRegenerateConstructorGearOnLoad(GameTestHelper h) {
        var n=h.spawn(NpcEntityTypes.NPC_BASE.get(),new BlockPos(2,1,2));n.setNoAi(true);n.getPersonalInventory().clearContent();for(var slot:net.minecraft.world.entity.EquipmentSlot.values())n.setItemSlot(slot,ItemStack.EMPTY);
        var before=LodFingerprints.inventory(n);var saved=MinecraftApi.saveEntity(n);var decoded=new NpcBase(NpcEntityTypes.NPC_BASE.get(),h.getLevel());MinecraftApi.loadEntity(decoded, saved);
        h.assertTrue(before.equals(LodFingerprints.inventory(decoded)),"empty omitted vanilla equipment lists must load as empty, not default spawn swords");n.discard();h.succeed();
    }
    @GameTest(template="fieldwork_empty",batch="phase10_conflict",timeoutTicks=100)
    public static void inconsistentUnloadedInventoryIsQuarantinedWithoutRestoringAStack(GameTestHelper h) {
        var n=h.spawn(NpcEntityTypes.NPC_BASE.get(),new BlockPos(2,1,2));n.setNoAi(true);NpcBrainRuntime.setMode(n,NpcBehaviorMode.PLANNED);n.getPersonalInventory().clearContent();n.getPersonalInventory().setItem(0,new ItemStack(Items.COAL,2));h.assertTrue(NpcLodRuntime.loaded(n),"initial original checkpoint");NpcLodRuntime.unload(n,false);var digest=NpcLodData.get(MinecraftApi.server(n)).find(n.getUUID()).inventoryDigest();n.getPersonalInventory().setItem(0,new ItemStack(Items.COAL));
        h.assertTrue(!NpcLodRuntime.loaded(n),"conflict pauses execution");h.assertTrue(NpcLodRuntime.review(NpcLodData.get(MinecraftApi.server(n)).find(n.getUUID())),"backstage explicit review");h.assertTrue(n.getPersonalInventory().getItem(0).getCount()==1&&NpcLodData.get(MinecraftApi.server(n)).find(n.getUUID()).inventoryDigest().equals(digest),"no phantom stock restoration; old evidence retained");n.discard();h.succeed();
    }
    @GameTest(template="fieldwork_empty",batch="phase10_migration_save",timeoutTicks=2000)
    public static void dryRunActualLegacyMigrationAndSafeRollbackPreserveOriginals(GameTestHelper h) {
        if(Boolean.getBoolean("sagadyssey.phase4.requireRestart")){h.assertTrue(previous!=null,"must not overwrite original checkpoint on restart");h.succeed();return;}
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(34000,1,34000));force(level,pos,true);floor(level,pos,2);boolean[] done={false};
        h.succeedWhen(()->{h.assertTrue(level.isPositionEntityTicking(pos),"real original migration chunk ticking");if(done[0])return;
            var n=actor(level,pos,NpcProfession.BLACKSMITH);n.setNoAi(true);NpcBrainRuntime.setMode(n,NpcBehaviorMode.LEGACY);n.getPersonalInventory().setItem(0,new ItemStack(Items.BREAD,3));var stack=n.getPersonalInventory().getItem(0);stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Original legacy bread"));
            var targets=List.of(n);var inventory=LodFingerprints.inventory(n);var revision=LodMigration.dryRun(level.getServer(),targets);h.assertTrue(revision.equals(LodMigration.dryRun(level.getServer(),targets))&&NpcBrainRuntime.mode(n)==NpcBehaviorMode.LEGACY,"stable read-only dryrun, no mode change");
            var receipt=LodMigration.apply(level.getServer(),targets,revision);h.assertTrue(NpcBrainRuntime.isPlanned(n)&&LodFingerprints.inventory(n).equals(inventory)&&NpcBrainRuntime.data(MinecraftApi.server(n)).active(n.getUUID()).isEmpty(),"actual migration changes only compatibility mode/checkpoint, not items or plans");
            var report=LodMigrationData.get(MinecraftApi.server(n)).find(receipt);h.assertTrue(report.getCompoundOrEmpty("BeforeCounts").equals(report.getCompoundOrEmpty("AfterCounts"))&&report.getCompoundOrEmpty("AfterCounts").getIntOr("ItemUnits", 0)>=3,"durable before/after original people, items, orders and plans count report");
            LodMigration.rollback(level.getServer(),receipt);h.assertTrue(NpcBrainRuntime.mode(n)==NpcBehaviorMode.LEGACY&&LodFingerprints.inventory(n).equals(inventory),"safe inverse migration, no restoring copied assets");
            var applied=LodMigration.apply(level.getServer(),targets,LodMigration.dryRun(level.getServer(),targets));var tag=new CompoundTag();tag.store("Body", UUIDUtil.CODEC,n.getUUID());tag.store("Person", UUIDUtil.CODEC,n.getCharacterId());tag.store("Migration", UUIDUtil.CODEC,applied);tag.putString("Inventory",inventory);tag.putLong("Position",pos.asLong());
            try{NbtIo.writeCompressed(tag,level.getServer().getWorldPath(LevelResource.ROOT).resolve("phase10-originals.nbt"));level.getServer().saveEverything(true,true,true);}catch(Exception ex){throw new IllegalStateException(ex);}done[0]=true;
        });
    }
    @GameTest(template="fieldwork_empty",batch="phase10_migration_restart",timeoutTicks=2000)
    public static void independentJvmLoadsOriginalMigratedBodyAndJournalWithoutDuplicatingAssets(GameTestHelper h) {
        if(!Boolean.getBoolean("sagadyssey.phase4.requireRestart")){h.succeed();return;}var pos=BlockPos.of(previous.getLongOr("Position", 0L));force(h.getLevel(),pos,true);
        h.succeedWhen(()->{var n=(NpcBase)h.getLevel().getEntity(previous.read("Body", UUIDUtil.CODEC).orElseThrow());h.assertTrue(n!=null&&n.getCharacterId().equals(previous.read("Person", UUIDUtil.CODEC).orElseThrow()),"original migrated body/person from disk");h.assertTrue(NpcBrainRuntime.isPlanned(n)&&NpcLodRuntime.loaded(n),"persisted mode and original checkpoint reconcile in independent JVM");h.assertTrue(LodFingerprints.inventory(n).equals(previous.getStringOr("Inventory", "")),"same slots, counts, equipment and item components");h.assertTrue(LodMigrationData.get(MinecraftApi.server(n)).find(previous.read("Migration", UUIDUtil.CODEC).orElseThrow()).getStringOr("State", "").equals("APPLIED"),"same durable migration receipt");h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(n)).active(n.getUUID()).isEmpty(),"NoAI original not silently executed or replaced");});
    }
    @GameTest(template="fieldwork_empty",batch="phase10_conflict",timeoutTicks=100)
    public static void diskReloadDoesNotRerollSpawnMountOrCreateLead(GameTestHelper h) {
        var n=h.spawn(NpcEntityTypes.NPC_BASE.get(),new BlockPos(2,1,2));n.setNoAi(true);
        n.setProfession(NpcProfession.WARRIOR);n.setCommand(NpcCommand.WORK);n.unbindMount();n.getPersonalInventory().clearContent();
        var before=LodFingerprints.inventory(n);double old=com.jgeted.sagadyssey.core.config.SagadysseyConfig.MOUNT_SPAWN_CHANCE.get();
        try {
            com.jgeted.sagadyssey.core.config.SagadysseyConfig.MOUNT_SPAWN_CHANCE.set(1.0);
            new com.jgeted.sagadyssey.vehicle.VehicleEventHandler().onNpcSpawn(
                    new net.neoforged.neoforge.event.entity.EntityJoinLevelEvent(n,h.getLevel(),true));
            h.assertTrue(!n.hasMount()&&before.equals(LodFingerprints.inventory(n)),"disk join cannot generate a horse, saddle or lead even at 100% spawn chance");
        } finally {com.jgeted.sagadyssey.core.config.SagadysseyConfig.MOUNT_SPAWN_CHANCE.set(old);}
        n.discard();h.succeed();
    }
    @GameTest(template="fieldwork_empty",batch="phase10_conflict",timeoutTicks=100)
    public static void ordinarySourceCannotAccessLodTruthOrMigration(GameTestHelper h) {
        var server=h.getLevel().getServer();var dispatcher=server.getCommands().getDispatcher();
        for(var command:List.of("saga lod status","saga lod migration dryrun @e")) {
            h.assertTrue(dispatcher.parse(command,server.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.ALL)).getReader().canRead(),"ordinary player cannot access LOD checkpoints or migration");
            h.assertTrue(!dispatcher.parse(command,server.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER)).getReader().canRead(),"explicit tester access remains separate");
        }h.succeed();
    }
}
