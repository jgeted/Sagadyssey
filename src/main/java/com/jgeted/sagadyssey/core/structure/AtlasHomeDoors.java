package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.growth.SettlementSurveyNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Normal movement through the physical doors declared for a founding household. */
public final class AtlasHomeDoors {
    private AtlasHomeDoors() {}
    private record Passage(BlockPos door, BlockPos waypoint, boolean entering) {}
    private static final Map<ServerLevel, Map<BlockPos, Long>> OPEN = new WeakHashMap<>();

    private static Passage passage(NpcBase npc, BlockPos target) {
        if(!(npc.level() instanceof ServerLevel level))return null;
        var village=NaturalFarmRules.forResident(npc);
        var layout=village==null?null:AtlasSettlementLayout.forBuilding(village);
        if(layout==null)return null;
        Passage selected=null;
        for(var row:layout.doors()) {
            var min=AtlasSettlementLayout.at(village,row.min());var max=AtlasSettlementLayout.at(village,row.max());
            var door=AtlasSettlementLayout.at(village,row.door());
            if(!level.hasChunkAt(door)||!(level.getBlockState(door).getBlock() instanceof DoorBlock))continue;
            var inside=AtlasSettlementLayout.at(village,row.inside());var outside=AtlasSettlementLayout.at(village,row.outside());
            boolean here=inside(npc.blockPosition(),min,max), there=inside(target,min,max);
            if(npc.blockPosition().equals(outside))here=false;
            if(target.equals(outside))there=false;
            // Being next to a door is not a crossing. A footpath below or
            // beside one must stay on the outdoor navigator.
            if(here==there)continue;
            var first=there?outside:inside;
            var second=there?inside:outside;
            var origin=Vec3.atBottomCenterOf(first);
            var forward=Vec3.atBottomCenterOf(second).subtract(origin).normalize();
            var offset=npc.position().subtract(origin);
            boolean aligned=offset.dot(forward)>=-.15&&Math.abs(offset.x*forward.z-offset.z*forward.x)<.22;
            var stand=aligned?second:first;
            if(!FieldworkRoutes.walkable(npc,stand)&&FieldworkRoutes.walkable(npc,stand.below()))stand=stand.below();
            if(!FieldworkRoutes.walkable(npc,stand)&&FieldworkRoutes.walkable(npc,stand.above()))stand=stand.above();
            var option=new Passage(door,stand,there);
            if(here&&!there)return option;
            if(there||selected==null)selected=option;
        }
        return selected;
    }

    private static boolean inside(BlockPos point,BlockPos one,BlockPos other) {
        return point.getX()>=Math.min(one.getX(),other.getX())&&point.getX()<=Math.max(one.getX(),other.getX())
                &&point.getZ()>=Math.min(one.getZ(),other.getZ())&&point.getZ()<=Math.max(one.getZ(),other.getZ())
                &&point.getY()>=one.getY()&&point.getY()<=other.getY();
    }

    public static BlockPos waypoint(NpcBase npc,BlockPos target) {
        var path=passage(npc,target);return path==null?null:path.waypoint();
    }

    public static boolean move(NpcBase npc,BlockPos target) {
        var path=passage(npc,target);
        if(path==null)return false;
        var level=(ServerLevel)npc.level();
        var state=level.getBlockState(path.door());
        if(npc.distanceToSqr(path.door().getCenter())<16&&state.getBlock() instanceof DoorBlock door
                &&(path.entering()||npc.getTarget()==null&&!npc.wasRecentlyDamaged(100))) {
            var tracked=OPEN.computeIfAbsent(level,key->new HashMap<>());
            if(!state.getValue(DoorBlock.OPEN)) {
                door.setOpen(npc,level,state,path.door(),true);
                tracked.put(path.door(),level.getGameTime());
            } else if(tracked.containsKey(path.door())) tracked.put(path.door(),level.getGameTime());
        }
        return SettlementSurveyNavigation.move(npc,path.waypoint());
    }

    static void closeUnused(ServerLevel level) {
        var doors=OPEN.get(level);
        if(doors==null)return;
        long now=level.getGameTime();
        doors.entrySet().removeIf(entry->{
            var at=entry.getKey();
            if(!level.hasChunkAt(at))return true;
            if(now-entry.getValue()<40)return false;
            var state=level.getBlockState(at);
            if(!(state.getBlock() instanceof DoorBlock door)||!state.getValue(DoorBlock.OPEN))return true;
            if(!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new AABB(at).expandTowards(0,1,0)).isEmpty())return false;
            door.setOpen(null,level,state,at,false);return true;
        });
    }
}
