package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkStorage;
import com.jgeted.sagadyssey.npc.brain.persistence.NpcBehaviorMode;
import com.jgeted.sagadyssey.npc.entity.FarmMode;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.household.HouseholdProvisionPlan;
import com.jgeted.sagadyssey.social.household.HouseholdRole;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcSleepSafety;
import com.jgeted.sagadyssey.social.life.NpcWorkShift;
import com.jgeted.sagadyssey.social.needs.SupplyFlowData;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.AssetRight;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightGrant;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Set;

/** Performs admission after the real chunk placement. All identities use the existing village journal. */
final class AtlasSettlementLife {
    private AtlasSettlementLife() {}

    static boolean lightVegetation(BlockState state) {
        return state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN) || state.is(BlockTags.SMALL_FLOWERS)
                || state.is(Blocks.SHORT_DRY_GRASS) || state.is(Blocks.TALL_DRY_GRASS);
    }

    static void registerPlots(ServerLevel level, NaturalVillageBuilding building, AtlasSettlementLayout layout,
                              CompoundTag journal, Runnable markDirty) {
        if(journal.getBooleanOr("PlotsRegistered",false))return;
        var registry=SettlementRegistryData.get(level.getServer());
        if(registry.building(building.buildingKey())==null)return;
        boolean complete=true;
        for(var plot:layout.plots()){
            var point=AtlasSettlementLayout.at(building,plot.witness());
            if(!level.hasChunkAt(point)||!BuiltInRegistries.BLOCK.getKey(level.getBlockState(point).getBlock())
                    .equals(Identifier.parse(plot.witnessBlock()))){complete=false;continue;}
            registry.registerConstructedBuilding(level.getServer(),building.dimension(),point,
                    layout.id()+"_"+plot.id(),plot.category(),"small",building.settlementId(),level.getGameTime());
        }
        if(complete){journal.putBoolean("PlotsRegistered",true);markDirty.run();}
    }

    static String initialize(ServerLevel level, NaturalVillageBuilding b, AtlasSettlementLayout layout,
                             CompoundTag journal, Runnable markDirty) {
        var server = level.getServer();
        long now = level.getGameTime();
        var settlements = SettlementRegistryData.get(server);
        if (settlements.building(b.buildingKey()) == null) return "等待实际结构登记";
        registerPlots(level,b,layout,journal,markDirty);
        if (!layout.residential()) return null;
        var lives = NpcLifeData.get(server);
        for (int index=0; index<layout.beds().size(); index++) {
            var bed = AtlasSettlementLayout.at(b, layout.beds().get(index));
            var spawn = AtlasSettlementLayout.at(b, layout.spawns().get(index));
            if (!level.hasChunkAt(bed) || !level.hasChunkAt(spawn)) return "床位所在区块尚未加载";
            if (!NpcSleepSafety.shelteredBed(level,bed)) return "床位缺失或实际遮蔽与光照不足";
            if (!level.getBlockState(spawn).getCollisionShape(level,spawn).isEmpty()
                    || !level.getBlockState(spawn.above()).getCollisionShape(level,spawn.above()).isEmpty()
                    || !level.getFluidState(spawn).isEmpty()) return "床边安全站位失效";
            boolean existed = journal.getBooleanOr("Spawned"+index,false);
            if (!existed && (lives.bedAssigned(bed,b.dimension()) || level.getBlockState(bed).getValue(BedBlock.OCCUPIED)))
                return "初始床位已有居民或玩家占用";
        }
        for (var coordinate : layout.stores()) {
            var point=AtlasSettlementLayout.at(b,coordinate);
            if (!level.hasChunkAt(point) || !(level.getBlockEntity(point) instanceof Container)) return "实际仓储尚未就绪";
        }
        for (var coordinate : layout.lamps()) {
            var point=AtlasSettlementLayout.at(b,coordinate);
            if (!level.hasChunkAt(point) || level.getBrightness(LightLayer.BLOCK, point)==0) return "生活入口照明尚未就绪";
        }
        int usablePlots=0;
        BlockPos firstObstruction=null;
        for (var coordinate : layout.crops()) {
            var point=AtlasSettlementLayout.at(b,coordinate);
            if(!level.hasChunkAt(point))return "起步田地区块尚未加载";
            var soil=level.getBlockState(point.below());
            var crop=level.getBlockState(point);
            boolean clearable=crop.isAir() || lightVegetation(crop);
            if(soil.is(Blocks.FARMLAND)&&(crop.is(Blocks.CARROTS)||clearable)
                    || (soil.is(Blocks.DIRT)||soil.is(Blocks.GRASS_BLOCK))&&clearable)usablePlots++;
            else if(firstObstruction==null)firstObstruction=point;
        }
        // A naturally grown trunk disables its occupied cells. It is never a
        // cultivation target, and one obstructed corner need not strand a household.
        int minimumPlots=4+2*layout.beds().size();
        if(layout.farming() && usablePlots<minimumPlots)
            return "可用起步田不足 "+usablePlots+"/"+minimumPlots+"，首个阻塞 "+firstObstruction;
        if (layout.fishing() && !com.jgeted.sagadyssey.core.config.SagadysseyConfig.ENABLE_ATLAS_FISHING.get()) return "渔站钓鱼已在配置中关闭";
        if (layout.fishing() && AtlasSettlementLayout.fishingShore(level,b,layout)==null) return "尚未找到有合法钓点的河海岸";
        var home=NaturalVillageLifeData.home(b);
        var pantry=AtlasSettlementLayout.at(b,layout.stores().get(1));
        var householdOwner=SubjectRef.household(home);
        var rights=RightsStateData.get(server);
        var flows=SupplyFlowData.get(server);
        var houses=HouseholdData.get(server);
        var pantryId=ContainerIds.block("household_storage",b.dimension(),pantry);
        if (houses.byId(home)==null) {
            var inventory=(Container)level.getBlockEntity(pantry);
            if (com.jgeted.sagadyssey.social.needs.SupplyFlowService.count(inventory,new ItemFingerprint("minecraft:carrot",0))<12*layout.beds().size())
                return "过渡口粮不足，等待实际供给";
        }
        if(houses.createWithId(home,layout.name()+"首户",b.dimension(),b.settlementId(),NaturalVillageLifeData.person(b,1),pantry,now)==null
                || !houses.assignSharedStorage(home,b.dimension(),pantry,pantry)) return "生活户或原粮仓权属冲突";
        rights.ensureContext(pantryId,b.dimension()+":"+pantry.asLong(),householdOwner,householdOwner,AccessPolicy.HOUSEHOLD);
        flows.register(new FieldworkStorage(b.dimension(),pantry,pantryId,householdOwner,AccessPolicy.HOUSEHOLD,TransferIntent.DELIVERY,"natural-pantry"));
        flows.reveal(householdOwner,pantryId);
        var staple=new ItemFingerprint(layout.fishing()?"minecraft:cod":"minecraft:carrot",0);
        int target=layout.pantryTarget(layout.beds().size());
        flows.policy(new SupplyFlowData.Policy("natural-diet:"+home,householdOwner,pantryId,staple,target,"household"));
        var publicPoint=AtlasSettlementLayout.at(b, layout.stores().get(3));
        var publicOwner=SubjectRef.institution(b.settlementId());
        rights.ensureContext(ContainerIds.block("natural_public",b.dimension(),publicPoint),b.dimension()+":"+publicPoint.asLong(),publicOwner,publicOwner,AccessPolicy.PRIVATE);
        var people=new ArrayList<NpcBase>();
        for (int index=0; index<layout.beds().size(); index++) {
            var person=NaturalVillageLifeData.person(b,index);
            var body=NaturalVillageLifeData.body(b,index);
            var stand=AtlasSettlementLayout.at(b,layout.spawns().get(index));
            NpcBase npc;
            if (level.getEntity(body) instanceof NpcBase existing && person.equals(existing.getCharacterId())) npc=existing;
            else {
                if (journal.getBooleanOr("Spawned"+index,false) || CharacterRegistryData.get(server).byId(person)!=null)
                    return "原居民死亡、身份冲突或未加载，保留原名额";
                npc=new NpcBase(NpcEntityTypes.NPC_BASE.get(),level);
                npc.setUUID(body);
                npc.setCharacterId(person);
                npc.setNpcName(index==1?"补给员":index==0&&layout.farming()?"农人":layout.fishing()?"渔人":"工人");
                npc.setProfession(index==1?NpcProfession.COURIER:index==0&&layout.farming()?NpcProfession.FARMER:NpcProfession.WORKER);
                npc.snapTo(stand.getX()+.5, stand.getY(), stand.getZ()+.5,0,0);
                npc.setPersistenceRequired();
                npc.setHomeSettlementId(b.settlementId());
                npc.setCommand(NpcCommand.STAY);
                npc.getPersonalInventory().clearContent();
                npc.getTransportInventory().clearContent();
                npc.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
                npc.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);
                if (index==0 && layout.farming()) {
                    npc.setFarmMode(FarmMode.CROP);
                    npc.getPersonalInventory().setItem(0,new ItemStack(Items.CARROT,12));
                    npc.getPersonalInventory().setItem(1,new ItemStack(Items.IRON_HOE));
                }
                if (index==0 && layout.fishing()) npc.getPersonalInventory().setItem(0,new ItemStack(Items.FISHING_ROD));
                if (!level.addFreshEntity(npc)) return "实体登记冲突";
                journal.putBoolean("Spawned"+index,true);
                markDirty.run();
                com.jgeted.sagadyssey.social.language.SocialLanguageData.get(server).initializeLocalResident(person);
            }
            if (index!=1 && !houses.addMember(home,person,HouseholdRole.KIN,now)) return "居民已有其他家庭";
            lives.registerInstitutional(npc,b.dimension(),b.settlementId(),stand,"生活住处",
                    AtlasSettlementLayout.at(b,layout.beds().get(index)),null,NpcWorkShift.DAY,now,true);
            var storage=AtlasSettlementLayout.at(b,layout.stores().get(index==1?4:index));
            if (!lives.assignPrivateStorage(server,person,b.dimension(),storage,now)) return "私人仓位权属冲突";
            var actor=SubjectRef.character(person);
            var storageId=ContainerIds.block("private_storage",b.dimension(),storage);
            rights.ensureContext(storageId,b.dimension()+":"+storage.asLong(),actor,actor,AccessPolicy.PRIVATE);
            flows.register(new FieldworkStorage(b.dimension(),storage,storageId,actor,AccessPolicy.PRIVATE,TransferIntent.DELIVERY,"natural-household-source"));
            flows.reveal(actor,storageId);
            flows.reveal(householdOwner,storageId);
            if (index==0) rights.grant(new RightGrant(ContainerIds.named("natural-source:"+home+":"+storageId),storageId,
                    householdOwner, Set.of(AssetRight.TRANSFER),"首户生产者向本户的正式供给",now,null,true));
            if (index==0 && layout.workshopBench()!=null)
                NaturalVillageLifeData.registerFoundingStationAt(level,b.dimension(),
                        AtlasSettlementLayout.at(b,layout.workshopBench()),Blocks.CRAFTING_TABLE,actor,rights,flows);
            if (index==0 && layout.farming()) NaturalVillageLifeData.workZone(npc,b,
                    AtlasSettlementLayout.pos(layout.crops().getFirst()).below(),AtlasSettlementLayout.pos(layout.crops().getLast()));
            people.add(npc);
        }
        // Member assignment resets the generic provision targets. This household uses the
        // exact food policy above and does not have generic fuel, bread, or mining needs.
        houses.setProvisionPlan(new HouseholdProvisionPlan(home,0,0,0));
        for (var npc : people) {
            npc.setCommand(NpcCommand.WORK);
            NpcBrainRuntime.setMode(npc,NpcBehaviorMode.PLANNED);
        }
        return null;
    }
}
