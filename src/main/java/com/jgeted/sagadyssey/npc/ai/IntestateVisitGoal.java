package com.jgeted.sagadyssey.npc.ai;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.life.IntestateEstateService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

public final class IntestateVisitGoal extends Goal {
    private final NpcBase npc;
    private IntestateEstateService.Visit visit;
    private int retry;

    public IntestateVisitGoal(NpcBase npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override public boolean canUse() {
        visit = IntestateEstateService.visit(npc);
        return visit != null;
    }

    @Override public boolean canContinueToUse() {
        return visit != null && visit.equals(IntestateEstateService.visit(npc));
    }

    @Override public void start() {
        retry = 0;
    }

    @Override public void tick() {
        if (npc.distanceToSqr(visit.destination().getCenter()) <= 6.25 && ReligionService.interacting(npc, visit.destination())) {
            npc.getNavigation().stop();
            return;
        }
        if (retry-- > 0) return;
        retry = adjustedTickDelay(20);
        BlockPos destination = visit.destination();
        if (visit.returningRelative() && npc.blockPosition().distSqr(destination) > 8 * 8) {
            var guide = npc.level().getPlayerByUUID(visit.player());
            if (guide != null && npc.distanceToSqr(guide) > 9
                    && guide.blockPosition().distSqr(destination) < npc.blockPosition().distSqr(destination)
                    && npc.level().hasChunkAt(guide.blockPosition()))
                npc.getNavigation().moveTo(guide.getX(), guide.getY(), guide.getZ(), 1);
            return;
        }
        if (!npc.level().hasChunkAt(destination)) return;
        BlockPos approach = InteractionApproach.find(npc, destination);
        if (approach != null) npc.getNavigation().moveTo(approach.getX() + .5, approach.getY(), approach.getZ() + .5, 1);
    }

    @Override public void stop() {
        npc.getNavigation().stop();
        visit = null;
    }
}
