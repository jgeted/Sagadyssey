package com.jgeted.sagadyssey.social.growth;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.core.structure.DartmoorLayout;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLayout;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLifeData;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkDepositTaskExecutor;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkStorage;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.needs.SupplyFlowData;
import com.jgeted.sagadyssey.social.politics.NaturalPolityData;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** One declared overflow position for the original A worker's private store. */
public final class DartmoorStorage {
    private DartmoorStorage() { }

    /** Existing player access protection also covers the completed private overflow container. */
    public static java.util.UUID managedStore(ServerLevel level, BlockPos position) {
        var data=SettlementCoordinatorData.existing(level.getServer());
        if (data==null || !level.getBlockState(position).is(Blocks.BARREL)) return null;
        String dimension=level.dimension().identifier().toString();
        for (var row:data.sites()) {
            var village=SettlementCoordinatorData.building(row);
            if(DartmoorLayout.matches(village) && village.dimension().equals(dimension)
                    && SettlementCoordinatorData.done(row,"OVERFLOW")
                    && NaturalVillageLayout.at(village,DartmoorLayout.OVERFLOW).equals(position))
                return ContainerIds.block("private_storage",dimension,position);
        }
        return null;
    }

    private static boolean founderWorker(NpcBase worker) {
        return worker.getProfession()==NpcProfession.WORKER;
    }

    public static boolean observeFull(NpcBase worker, FieldworkStorage original, ItemStack sample, long now) {
        if (!founderWorker(worker) || sample.isEmpty()) return false;
        var server=MinecraftApi.server(worker);
        var coordinator=SettlementCoordinatorData.existing(server);
        var row=coordinator==null?null:coordinator.resident(worker.getCharacterId());
        if (row==null) return false;
        var village=SettlementCoordinatorData.building(row);
        if (!DartmoorLayout.matches(village) || !NaturalVillageLifeData.person(village,2).equals(worker.getCharacterId())
                || !NaturalVillageLifeData.body(village,2).equals(worker.getUUID())) return false;
        var source=NaturalVillageLayout.at(village,DartmoorLayout.WOOD);
        var owner=SubjectRef.character(worker.getCharacterId());
        if (!source.equals(original.position()) || !original.owner().equals(owner)
                || !com.jgeted.sagadyssey.social.needs.SupplyFlowService.validOwner(server,original)) return false;
        var task=SettlementCoordinatorData.job(row,"OVERFLOW");
        if (SettlementCoordinatorData.done(row,"OVERFLOW") || task.getBooleanOr("Review",false)) return false;
        if(!task.contains("FullSince")) {
            task.putLong("FullSince",now);
            task.putString("Reason","原仓实际拒收，等待同一位置再次核查");
        } else if(now-task.getLongOr("FullSince",now)>=SettlementCapacity.RECHECK) {
            task.putBoolean("Requested",true);
            task.putString("Reason","原合法仓已满；生产并放置一个有权属的木桶");
        }
        coordinator.setDirty();
        return true;
    }

    public static void observeSpace(NpcBase worker, FieldworkStorage original) {
        if (!founderWorker(worker)) return;
        var data=SettlementCoordinatorData.existing(MinecraftApi.server(worker));
        var row=data==null?null:data.resident(worker.getCharacterId());
        if(row==null)return;
        var village=SettlementCoordinatorData.building(row);
        if(!DartmoorLayout.matches(village)||!NaturalVillageLifeData.body(village,2).equals(worker.getUUID())
                ||!NaturalVillageLayout.at(village,DartmoorLayout.WOOD).equals(original.position()))return;
        var task=SettlementCoordinatorData.job(row,"OVERFLOW");
        if(task.contains("FullSince")&&!task.getBooleanOr("Requested",false)) {
            task.remove("FullSince");data.setDirty();
        }
    }

    public static FieldworkStorage alternate(NpcBase worker, FieldworkStorage original, ItemStack sample) {
        if (!founderWorker(worker) || original==null || sample.isEmpty()) return null;
        var server=MinecraftApi.server(worker);
        var coordinator=SettlementCoordinatorData.existing(server);
        var row=coordinator==null?null:coordinator.resident(worker.getCharacterId());
        if (row==null || !SettlementCoordinatorData.done(row,"OVERFLOW")) return null;
        var village=SettlementCoordinatorData.building(row);
        var owner=SubjectRef.character(worker.getCharacterId());
        if(!DartmoorLayout.matches(village) || !NaturalVillageLifeData.person(village,2).equals(worker.getCharacterId())
                || !original.owner().equals(owner) || !original.position().equals(NaturalVillageLayout.at(village,DartmoorLayout.WOOD)))return null;
        var at=NaturalVillageLayout.at(village,DartmoorLayout.OVERFLOW);
        var id=ContainerIds.block("private_storage",village.dimension(),at);
        var registered=SupplyFlowData.get(server).pointOrNull(id);
        if(registered==null || !worker.level().hasChunkAt(at) || !worker.level().getBlockState(at).is(Blocks.BARREL)
                || !(worker.level().getBlockEntity(at) instanceof Container box)
                || FieldworkDepositTaskExecutor.capacity(box,sample)==0
                || !com.jgeted.sagadyssey.social.needs.SupplyFlowService.validOwner(server,registered))return null;
        return registered;
    }

    static boolean feasible(NpcBase worker, CompoundTag row, CompoundTag task) {
        if (!task.getBooleanOr("Requested",false) || worker.getProfession()==NpcProfession.FARMER) return false;
        var village=SettlementCoordinatorData.building(row);
        var at=NaturalVillageLayout.at(village,DartmoorLayout.OVERFLOW);
        var level=worker.level();
        return level.hasChunkAt(at) && level.getBlockState(at.below()).isFaceSturdy(level,at.below(),net.minecraft.core.Direction.UP)
                && (task.getIntOr("Placed",0)==1 ? level.getBlockState(at).is(Blocks.BARREL) : level.getBlockState(at).isAir())
                && !row.getCompoundOrEmpty("ProtectedEdits").contains(Long.toString(at.asLong()));
    }

    static String work(NpcBase worker, CompoundTag row, CompoundTag task, long now) {
        if(!feasible(worker,row,task))return "候选仓位被占用或变更，保留原产出及已投入材料";
        var server=MinecraftApi.server(worker);
        var village=SettlementCoordinatorData.building(row);
        var position=NaturalVillageLayout.at(village,DartmoorLayout.OVERFLOW);
        var growth=SettlementGrowthData.get(server);
        if(task.getIntOr("Placed",0)==0 && !task.getBooleanOr("MaterialCarried",false)
                && SettlementCoordinatorData.available(server,village,3,Items.BARREL)==0) {
            String recipe=task.getStringOr("ActiveRecipe","");
            if(recipe.isEmpty()) {
                int planks=SettlementCoordinatorData.available(server,village,3,Items.OAK_PLANKS);
                int slabs=SettlementCoordinatorData.available(server,village,3,Items.OAK_SLAB);
                if(slabs>=2&&planks>=6) recipe="BARREL";
                else if(slabs<2&&planks>=3) recipe="SLABS";
                else if(SettlementCoordinatorData.available(server,village,3,Items.OAK_LOG)>=3) recipe="PLANKS";
                else return "木桶缺真实木材，等待原合法来源补充";
                task.putString("ActiveRecipe",recipe);
            }
            int sequence=task.getIntOr("RecipeSequence",0);
            // Separate crafting batch from placement state, retaining each original receipt.
            var craft=task.getCompoundOrEmpty("Craft");
            if(craft.isEmpty()) {
                craft=new CompoundTag();
                craft.put("Village",task.getCompoundOrEmpty("Village").copy());
                craft.putString("Id",task.getStringOr("Id","")+":craft:"+sequence);
                task.put("Craft",craft);
            }
            var result=SettlementDevelopmentData.get(server).craft(worker,row,craft,recipe,now);
            if(craft.read("CraftWorker",net.minecraft.core.UUIDUtil.CODEC).isEmpty()
                    && craft.getIntOr("Work",0)==0 && result.equals("YIELD") && !craft.getBooleanOr("Review",false)) {
                task.remove("ActiveRecipe");
                task.remove("Craft");
            }
            if(craft.getIntOr("Cycle",0)>0) {
                task.remove("ActiveRecipe");
                task.remove("Craft");
                task.putInt("RecipeSequence",sequence+1);
            }
            if(craft.getBooleanOr("Review",false)) task.putBoolean("Review",true);
            return result;
        }
        if(task.getIntOr("Placed",0)==0) {
            var placement=new GrowthLayout.Placement(Items.BARREL,java.util.List.of(position),
                    java.util.List.of(Blocks.BARREL.defaultBlockState()));
            return growth.place(worker,task,placement,0);
        }
        var owner=SubjectRef.character(NaturalVillageLifeData.person(village,2));
        var id=ContainerIds.block("private_storage",village.dimension(),position);
        var rights=RightsStateData.get(server);
        var prior=rights.context(id);
        if(prior!=null && !prior.defaultBeneficialOwner().equals(owner)) {
            task.putBoolean("Review",true);return "仓位已有不同物权，保留原施工凭证";
        }
        rights.ensureContext(id,village.dimension()+":"+position.asLong(),owner,owner,AccessPolicy.PRIVATE);
        var flow=SupplyFlowData.get(server);
        flow.register(new FieldworkStorage(village.dimension(),position,id,owner,AccessPolicy.PRIVATE,
                TransferIntent.DELIVERY,"dartmoor-private-overflow"));
        flow.reveal(owner,id);
        SettlementCoordinatorData.complete(task,now);
        com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("DARTMOOR_OVERFLOW tick={} site={} owner={} container={}",
                now,village.settlementId(),owner,id);
        return "木桶已由真实材料施工并登记为原仓所有人，原产出可重新入库";
    }
}
