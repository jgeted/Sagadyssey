package com.jgeted.sagadyssey.social.growth;

import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.brain.execution.PlanCancellationReason;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.combat.InjuryData;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcSleepSafety;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;

/** Local emergency movement and melee share one Goal in both behavior modes. */
public final class SettlementSelfProtectionGoal extends Goal {
    private static final int CHECK_INTERVAL = 10;
    private static final int ATTACK_INTERVAL = 20;
    private static final int ROUTE_RANGE = SettlementSafetyPolicy.THREAT_RADIUS;
    private static final double REFUGE_CLEARANCE_SQUARED = 16.0D;
    private final NpcBase npc;
    private List<Mob> threats = List.of();
    private long nextCheck;
    private long nextResponse;
    private long nextAttack;
    private long lastThreat = Long.MIN_VALUE;
    private BlockPos reachedRefuge;

    public SettlementSelfProtectionGoal(NpcBase npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    static boolean protects(NpcBase npc) {
        return npc.getOwnerCharacterId() == null && npc.getHomeSettlementId() != null
                && !SettlementSafetyRuntime.isGuard(npc) && npc.getProfession() != NpcProfession.ARCHER;
    }

    @Override
    public boolean canUse() {
        if (!eligible()) return false;
        return refreshThreats();
    }

    @Override
    public boolean canContinueToUse() {
        if (!eligible()) return false;
        refreshThreats();
        return lastThreat != Long.MIN_VALUE
                && !SettlementSafetyPolicy.quiet(npc.level().getGameTime(), lastThreat);
    }

    private boolean eligible() {
        return npc.level() instanceof ServerLevel && npc.isAlive() && protects(npc)
                && !npc.isInWater() && !npc.isPassenger()
                && (npc.getTarget() == null || npc.getTarget() instanceof Mob mob
                    && NpcSleepSafety.isHostile(npc, mob));
    }

    private boolean refreshThreats() {
        long now = npc.level().getGameTime();
        if (now < nextCheck) return !threats.isEmpty();
        nextCheck = now + CHECK_INTERVAL;
        var lastAttacker = npc.wasRecentlyDamaged(100) ? npc.getLastHurtByMob() : null;
        threats = npc.level().getEntitiesOfClass(Mob.class, npc.getBoundingBox().inflate(ROUTE_RANGE, 4, ROUTE_RANGE),
                mob -> NpcSleepSafety.isHostile(npc, mob) && npc.distanceToSqr(mob) <= ROUTE_RANGE * ROUTE_RANGE
                        && (mob == lastAttacker || npc.getSensing().hasLineOfSight(mob)));
        if (threats.isEmpty()) return false;
        lastThreat = now;
        SettlementSafetyRuntime.observeLocalThreat(npc, now);
        return true;
    }

    @Override
    public void start() {
        if (npc.isSleeping()) npc.stopSleeping();
        if (npc.getTarget() instanceof Mob mob && NpcSleepSafety.isHostile(npc, mob)) npc.setTarget(null);
        npc.getNavigation().stop();
        if (NpcBrainRuntime.isPlanned(npc)) {
            NpcBrainRuntime.cancel(npc, PlanCancellationReason.THREAT, "居民避险，保留原工作义务");
        }
        respond();
    }

    @Override
    public void tick() {
        long now = npc.level().getGameTime();
        if (now >= nextResponse) respond();
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public void stop() {
        npc.getNavigation().stop();
        reachedRefuge = null;
        threats = List.of();
        nextCheck = 0;
        lastThreat = Long.MIN_VALUE;
    }

    private void respond() {
        nextResponse = npc.level().getGameTime() + CHECK_INTERVAL;
        refreshThreats();
        var threat = threats.stream().filter(Mob::isAlive)
                .min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
        if (threat == null) {
            var path = npc.getNavigation().getPath();
            if (path == null || path.isDone()) {
                if (!SettlementSafetyRuntime.sheltered(npc, npc.blockPosition())) {
                    for (var destination : refuges()) {
                        if (move(destination, true)) return;
                    }
                }
                npc.reportWorkActivity("避险观察", npc.blockPosition(), "等待威胁持续解除");
            }
            return;
        }
        if (reachedRefuge != null && npc.blockPosition().distSqr(reachedRefuge) <= 2
                && SettlementSafetyRuntime.sheltered(npc, reachedRefuge)
                && SettlementSafetyRuntime.sheltered(npc, npc.blockPosition())
                && distanceToThreats(reachedRefuge) >= REFUGE_CLEARANCE_SQUARED) {
            npc.getNavigation().stop();
            npc.reportWorkActivity("留在避险处", reachedRefuge, "保持与怪物的距离");
            return;
        }
        var origin = npc.blockPosition();
        for (var destination : refuges()) {
            if (distanceToThreats(destination) < REFUGE_CLEARANCE_SQUARED) continue;
            if (origin.distSqr(destination) <= 1 && SettlementSafetyRuntime.sheltered(npc, origin)) {
                reachedRefuge = destination;
                npc.getNavigation().stop();
                npc.reportWorkActivity("留在避险处", destination, "已有可用遮蔽");
                return;
            }
            if (move(destination, true)) return;
        }
        if (moveAway(origin)) return;
        npc.getNavigation().stop();
        if (!canRetaliate(threat)) {
            npc.reportWorkActivity("避险受阻", origin, "等待可行退路");
            return;
        }
        npc.getLookControl().setLookAt(threat);
        long now = npc.level().getGameTime();
        if (now < nextAttack) return;
        nextAttack = now + ATTACK_INTERVAL;
        npc.swing(InteractionHand.MAIN_HAND);
        if (npc.doHurtTarget((ServerLevel) npc.level(), threat)) {
            npc.reportWorkActivity("居民还击", origin, "退路受阻，近身自卫");
        }
    }

    private List<BlockPos> refuges() {
        var level = (ServerLevel) npc.level();
        var server = level.getServer();
        var dimension = level.dimension().identifier().toString();
        var result = new LinkedHashSet<BlockPos>();
        var household = HouseholdData.get(server).forMember(npc.getCharacterId());
        if (household != null && dimension.equals(household.dimension())) {
            addRefuge(result, household.homeAnchor());
        }
        var life = NpcLifeData.get(server).record(npc.getCharacterId());
        if (life != null && dimension.equals(life.dimension())) addRefuge(result, life.bedPosition());
        var communal = SettlementSafetyRuntime.refuge(npc);
        if (communal != null) result.add(communal);
        return result.stream().sorted(Comparator.comparingDouble(npc.blockPosition()::distSqr)).toList();
    }

    private void addRefuge(LinkedHashSet<BlockPos> result, BlockPos anchor) {
        if (anchor == null || npc.blockPosition().distSqr(anchor) > ROUTE_RANGE * ROUTE_RANGE) return;
        if (SettlementSafetyRuntime.sheltered(npc, anchor)) result.add(anchor);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            var stand = anchor.relative(direction);
            if (SettlementSafetyRuntime.sheltered(npc, stand)) result.add(stand);
        }
    }

    private boolean moveAway(BlockPos origin) {
        var candidates = new ArrayList<BlockPos>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int dy : new int[]{0, 1, -1}) {
                    var position = origin.offset(5 * dx, dy, 5 * dz);
                    if (FieldworkRoutes.walkable(npc, position)) candidates.add(position);
                }
            }
        }
        double required = Math.sqrt(distanceToThreats(origin)) + 2.0D;
        candidates.sort(Comparator.comparingDouble(this::distanceToThreats).reversed());
        for (var position : candidates) {
            if (distanceToThreats(position) < required * required) break;
            if (move(position, false)) return true;
        }
        return false;
    }

    private boolean move(BlockPos destination, boolean refuge) {
        if (!npc.level().hasChunkAt(destination)
                || npc.blockPosition().distSqr(destination) > ROUTE_RANGE * ROUTE_RANGE) return false;
        var navigation = npc.getNavigation();
        Path path = navigation.getPath();
        boolean following = path != null && !path.isDone() && destination.equals(path.getTarget());
        if (!following) {
            path = navigation.createPath(destination, 0);
        }
        if (path == null || !path.canReach()) return false;
        double clearance = Math.min(6.25D, distanceToThreats(npc.blockPosition()) * .75D);
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            var node = path.getNodePos(i);
            if (!npc.level().hasChunkAt(node) || distanceToThreats(node) < clearance) return false;
        }
        if (!following && !navigation.moveTo(path, 1.2D)) return false;
        reachedRefuge = refuge ? destination : null;
        npc.reportWorkActivity(refuge ? "撤向安全住所" : "远离怪物", destination,
                refuge ? "步行前往已知避险处" : "暂无可达避险处，先拉开距离");
        return true;
    }

    private double distanceToThreats(BlockPos position) {
        var center = position.getCenter();
        return threats.stream().filter(Mob::isAlive).mapToDouble(mob -> mob.distanceToSqr(center))
                .min().orElse(Double.POSITIVE_INFINITY);
    }

    private boolean canRetaliate(Mob threat) {
        if (threats.stream().filter(Mob::isAlive).limit(2).count() != 1 || !SettlementSafetyRuntime.armed(npc)
                || npc.getHealth() <= npc.getMaxHealth() * .5F || !npc.isWithinMeleeAttackRange(threat)
                || !npc.getSensing().hasLineOfSight(threat)) return false;
        var level = (ServerLevel) npc.level();
        var server = level.getServer();
        var life = NpcLifeData.get(server);
        var needs = life.needs(npc.getCharacterId());
        var record = life.record(npc.getCharacterId());
        return (needs == null || needs.hunger() < 800) && (record == null || record.fatigue() < 800)
                && !InjuryData.get(server).triage(npc.getCharacterId(), level.getGameTime()).incapacitated();
    }
}
