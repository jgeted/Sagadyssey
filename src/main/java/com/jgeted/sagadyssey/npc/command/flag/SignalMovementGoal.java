package com.jgeted.sagadyssey.npc.command.flag;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/** Movement belongs to the normal AI selector, so survival and actual combat can interrupt it. */
public final class SignalMovementGoal extends Goal {
    private final NpcBase npc;
    private SquadSignals.Order running;
    private int repath;
    private boolean lowered;
    private boolean usingShield;

    public SignalMovementGoal(NpcBase npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP));
    }

    @Override
    public boolean canUse() {
        var order = SquadSignals.current(npc);
        return order != null && able();
    }

    @Override
    public boolean canContinueToUse() {
        return running != null && SquadSignals.current(npc) == running && able();
    }

    private boolean able() {
        return npc.isAlive() && !npc.isPassenger() && !npc.isSleeping() && !npc.isInWater()
                && npc.getHealth() > npc.getMaxHealth() * .25F && npc.getTarget() == null;
    }

    @Override
    public void start() {
        running = SquadSignals.current(npc);
        repath = 0;
        npc.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (running == null) return;
        var shield = running.shieldHand(npc);
        if (shield != null && running.nearShieldPost(npc)) {
            Vec3 facing = Vec3.atCenterOf(running.facing());
            npc.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(facing.x, npc.getEyeY(), facing.z));
            npc.setYBodyRot(npc.getYRot());
            if (!npc.isUsingItem()) {
                npc.startUsingItem(shield);
                usingShield = true;
            }
        } else {
            lowerShield();
        }
        if (running.arrived(npc)) {
            if (npc.getNavigation().isInProgress()) npc.getNavigation().stop();
            if (running.returningFire()) npc.shootFromSignalPost(SquadSignals.returnFireTarget(npc));
            if (running.conceal() && !lowered && npc.getPose() == Pose.STANDING) {
                npc.setPose(Pose.CROUCHING);
                npc.setShiftKeyDown(true);
                lowered = true;
            }
            return;
        }
        if (running.returningFire()) npc.shootFromSignalPost(null);
        standUp();
        if (--repath > 0) return;
        repath = 12;
        BlockPos target = BlockPos.containing(running.destination());
        if (!npc.level().hasChunkAt(target)) return;
        // The default moveTo's one-block tolerance can stop beside the required station.
        var path = npc.getNavigation().createPath(target, 0);
        if (path != null && path.canReach()) npc.getNavigation().moveTo(path, 1.12);
    }

    @Override
    public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public void stop() {
        npc.getNavigation().stop();
        if (running != null && running.returningFire()) npc.shootFromSignalPost(null);
        lowerShield();
        standUp();
        running = null;
    }

    private void lowerShield() {
        if (usingShield && npc.getUseItem().is(Items.SHIELD)) npc.stopUsingItem();
        usingShield = false;
    }

    private void standUp() {
        if (lowered) {
            if (npc.getPose() == Pose.CROUCHING) npc.setPose(Pose.STANDING);
            npc.setShiftKeyDown(false);
        }
        lowered = false;
    }
}
