package com.jgeted.sagadyssey.social.life;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;

/** Shared admission and wake-up checks for both NPC sleep paths. */
public final class NpcSleepSafety {
    private static final int CHECK_INTERVAL = 10;
    private static final int RECENT_DAMAGE_TICKS = 200;
    private static final int THREAT_DISTANCE = 8;

    private NpcSleepSafety() { }

    public static boolean due(NpcBase npc) {
        return (npc.tickCount + npc.getId()) % CHECK_INTERVAL == 0;
    }

    public static boolean canSleep(NpcBase npc, ServerLevel level, BlockPos head) {
        if (!shelteredBed(level, head) || npc.getTarget() != null
                || npc.wasRecentlyDamaged(RECENT_DAMAGE_TICKS)) return false;
        return level.getEntitiesOfClass(Mob.class, new AABB(head).inflate(THREAT_DISTANCE, 4, THREAT_DISTANCE),
                mob -> isHostile(npc, mob)
                        && mob.distanceToSqr(head.getCenter()) <= THREAT_DISTANCE * THREAT_DISTANCE).isEmpty();
    }

    /** Structural and measured light check, also usable before a body is created. */
    public static boolean shelteredBed(ServerLevel level, BlockPos head) {
        if (head == null || !level.hasChunkAt(head)) return false;
        var headState = level.getBlockState(head);
        if (!(headState.getBlock() instanceof BedBlock) || headState.getValue(BedBlock.PART) != BedPart.HEAD)
            return false;
        var facing = headState.getValue(BedBlock.FACING);
        var foot = head.relative(facing.getOpposite());
        if (!level.hasChunkAt(foot)) return false;
        var footState = level.getBlockState(foot);
        if (!footState.is(headState.getBlock()) || footState.getValue(BedBlock.PART) != BedPart.FOOT
                || footState.getValue(BedBlock.FACING) != facing) return false;
        return shelteredBedPart(level, head) && shelteredBedPart(level, foot);
    }

    public static boolean isHostile(NpcBase npc, Mob mob) {
        return mob instanceof Enemy && mob.isAlive() && !npc.isCombatAlly(mob);
    }

    private static boolean shelteredBedPart(ServerLevel level, BlockPos part) {
        if (level.getBrightness(LightLayer.BLOCK, part) == 0) return false;
        // Check both halves so a bed extending outside the roof is still exposed.
        for (int height = 2; height <= 8; height++) {
            var roof = part.above(height);
            var state = level.getBlockState(roof);
            if (!state.is(BlockTags.LEAVES) && state.isCollisionShapeFullBlock(level, roof)) return true;
        }
        return false;
    }

    public static void wakeIfUnsafe(NpcBase npc) {
        if (!npc.isSleeping() || !due(npc) || !(npc.level() instanceof ServerLevel level)) return;
        var bed = npc.getSleepingPos().orElse(null);
        if (canSleep(npc, level, bed)) return;
        npc.stopSleeping();
        npc.reportWorkActivity("保持清醒", bed, "床位失去遮蔽或照明，或附近出现威胁");
    }
}
