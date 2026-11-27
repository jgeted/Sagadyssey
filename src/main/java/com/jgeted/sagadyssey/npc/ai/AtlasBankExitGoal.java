package com.jgeted.sagadyssey.npc.ai;

import com.jgeted.sagadyssey.core.structure.AtlasSettlementLayout;
import com.jgeted.sagadyssey.core.structure.NaturalFarmRules;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/** Climb onto a real adjacent bank before ground-only schedules may continue. */
public final class AtlasBankExitGoal extends Goal {
    private final NpcBase npc;
    private BlockPos bank;
    private long nextSearch;
    private long deadline;

    public AtlasBankExitGoal(NpcBase npc) {
        this.npc=npc;
        setFlags(EnumSet.of(Flag.MOVE,Flag.JUMP));
    }

    @Override public boolean canUse() {
        if(!(npc.level() instanceof ServerLevel level) || !npc.isAlive() || !npc.isInWater()
                || npc.isPassenger() || level.getGameTime()<nextSearch)return false;
        nextSearch=level.getGameTime()+20;
        var site=NaturalFarmRules.forResident(npc);
        if(site==null || AtlasSettlementLayout.forBuilding(site)==null)return false;
        var water=npc.blockPosition();
        if(!level.getFluidState(water).is(FluidTags.WATER))water=water.below();
        if(!level.getFluidState(water).is(FluidTags.WATER))return false;
        double nearest=Double.POSITIVE_INFINITY;
        bank=null;
        for(var direction:Direction.Plane.HORIZONTAL){
            var adjacent=water.relative(direction);
            for(var foot:new BlockPos[]{adjacent,adjacent.above()}){
                if(!FieldworkRoutes.walkable(npc,foot))continue;
                double distance=npc.distanceToSqr(foot.getX()+.5,foot.getY(),foot.getZ()+.5);
                if(distance<nearest){nearest=distance;bank=foot;}
            }
        }
        return bank!=null;
    }

    @Override public boolean canContinueToUse() {
        return bank!=null && npc.isAlive() && !npc.isPassenger()
                && (npc.isInWater() || !npc.onGround()) && npc.level().getGameTime()<deadline
                && FieldworkRoutes.walkable(npc,bank);
    }

    @Override public void start() {
        deadline=npc.level().getGameTime()+80;
        npc.getNavigation().stop();
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void tick() {
        npc.getJumpControl().jump();
        npc.getMoveControl().setWantedPosition(bank.getX()+.5,bank.getY(),bank.getZ()+.5,1D);
    }

    @Override public void stop() {
        bank=null;
        nextSearch=npc.level().getGameTime()+20;
    }
}
