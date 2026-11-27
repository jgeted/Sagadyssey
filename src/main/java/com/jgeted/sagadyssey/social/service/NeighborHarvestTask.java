package com.jgeted.sagadyssey.social.service;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.core.config.SagadysseyConfig;
import com.jgeted.sagadyssey.npc.ai.MovementProgress;
import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.brain.execution.NpcEntityExecutionContext;
import com.jgeted.sagadyssey.npc.brain.execution.NpcExecutionContext;
import com.jgeted.sagadyssey.npc.brain.execution.NpcTaskExecutor;
import com.jgeted.sagadyssey.npc.brain.execution.PlanCancellationReason;
import com.jgeted.sagadyssey.npc.brain.execution.TaskTickResult;
import com.jgeted.sagadyssey.npc.brain.fieldwork.*;
import com.jgeted.sagadyssey.npc.brain.life.ConversationSession;
import com.jgeted.sagadyssey.npc.brain.life.LifeActivityData;
import com.jgeted.sagadyssey.npc.brain.plan.*;
import com.jgeted.sagadyssey.npc.entity.NpcAction;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.household.HouseholdRecord;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcMemoryRecord;
import com.jgeted.sagadyssey.social.life.NpcSchedulePlanner;
import com.jgeted.sagadyssey.social.life.NpcWorkAuthority;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CropBlock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** A conversation can arrange one real harvest on each household's declared plot. */
public final class NeighborHarvestTask implements NpcTaskExecutor {
    public static final Identifier ID = Identifier.parse("sagadyssey:neighbor_harvest");
    private final Map<UUID, Walking> walking = new HashMap<>();

    public static void converse(ServerLevel level, ConversationSession session, NpcBase first, NpcBase second, long now) {
        if (now - session.startedAt() < 20 || first.getProfession() != NpcProfession.FARMER
                || second.getProfession() != NpcProfession.FARMER || !SagadysseyConfig.ENABLE_NPC_SOCIAL_ACTIVITY.get()
                || LifeActivityData.get(level.getServer()).foodProposal(session.id()) != null) return;
        var data = ServiceRelationshipData.get(level.getServer());
        data.expireLabor(now);
        var offer = data.neighborLabor(session.id());
        if (offer == null) {
            if ((now - session.startedAt()) % 40 != 20) return;
            if (data.currentLabor(first.getCharacterId()) != null || data.currentLabor(second.getCharacterId()) != null
                    || !willing(first, second)) return;
            var households = HouseholdData.get(level.getServer());
            var own = households.forMember(first.getCharacterId());
            var other = households.forMember(second.getCharacterId());
            if (own == null || other == null || own.id().equals(other.id()) || own.settlementId() == null
                    || !own.settlementId().equals(other.settlementId())) return;
            var left = offerLeg(first, second, other);
            var right = offerLeg(second, first, own);
            if (left != null && right != null && !left.crop().equals(right.crop())) {
                data.offerLabor(new NeighborLabor(session.id(), session.dimension(), left, right,
                        now, session.expiresAt(), NeighborLabor.Stage.OFFERED));
            }
        } else if (offer.stage() == NeighborLabor.Stage.OFFERED && now - session.startedAt() >= 60
                && willing(second, first) && permitted(second, first, offer.second(), offer.dimension())
                && permitted(first, second, offer.first(), offer.dimension())) {
            data.acceptLabor(session.id());
        }
    }

    public static void meetingEnded(ServerLevel level, ConversationSession session, long now) {
        var data = ServiceRelationshipData.get(level.getServer());
        var pact = data.neighborLabor(session.id());
        if (pact == null || pact.stage() == NeighborLabor.Stage.ACTIVE || pact.stage().closed()) return;
        if (session.status() == ConversationSession.Status.SUCCEEDED && pact.stage() == NeighborLabor.Stage.ACCEPTED
                && now < pact.expiresAt()) data.beginLabor(session.id(), now);
        else data.withdrawLabor(session.id());
    }

    private static boolean willing(NpcBase actor, NpcBase other) {
        var life = NpcLifeData.get(MinecraftApi.server(actor));
        var needs = life.needs(actor.getCharacterId());
        var record = life.record(actor.getCharacterId());
        return actor.getCommand() == NpcCommand.WORK && !actor.isSleeping() && actor.getTarget() == null
                && needs != null && needs.hunger() < 350 && record != null
                && record.relations().stream().anyMatch(relation -> relation.otherCharacterId().equals(other.getCharacterId())
                        && relation.strength() >= 15)
                && record.authority() != NpcWorkAuthority.CONTRACT && record.authority() != NpcWorkAuthority.SERVICE;
    }

    private static NeighborLabor.Leg offerLeg(NpcBase worker, NpcBase holder, HouseholdRecord household) {
        var basket = household.sharedStorage();
        if (basket == null || !household.headCharacterId().equals(holder.getCharacterId()) || !holder.hasWorkZone()
                || !household.dimension().equals(holder.level().dimension().identifier().toString())) return null;
        for (BlockPos pos : BlockPos.betweenClosed(basket.offset(-2, -1, -2), basket.offset(2, 1, 2))) {
            if (!holder.level().hasChunkAt(pos) || !FieldworkDiscovery.allowed(holder, pos)
                    || pos.distSqr(basket) > 9 || !inDeclaredPlot(holder, pos)) continue;
            var state = holder.level().getBlockState(pos);
            if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) {
                var leg = new NeighborLabor.Leg(worker.getCharacterId(), holder.getCharacterId(), household.id(),
                        pos, basket, NbtUtils.writeBlockState(state).toString(), false);
                var storage = storage(household.dimension(), leg);
                if (SupplyFlowService.validOwner(MinecraftApi.server(holder), storage)
                        && SupplyFlowService.container(MinecraftApi.server(holder), storage) != null) return leg;
            }
        }
        return null;
    }

    private static boolean inDeclaredPlot(NpcBase farmer, BlockPos pos) {
        if (!farmer.hasWorkZone()) return false;
        var min = farmer.getWorkZoneMin();
        var max = farmer.getWorkZoneMax();
        return pos.getX() >= min.getX() && pos.getX() <= max.getX()
                && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()
                && pos.getY() >= min.getY() - 1 && pos.getY() <= max.getY() + 4;
    }

    private static boolean permitted(NpcBase worker, NpcBase holder, NeighborLabor.Leg leg, String dimension) {
        if (!holder.isAlive() || !worker.isAlive() || holder.level() != worker.level()
                || holder.getProfession() != NpcProfession.FARMER || worker.getProfession() != NpcProfession.FARMER
                || !dimension.equals(worker.level().dimension().identifier().toString())
                || !holder.getCharacterId().equals(leg.beneficiary()) || !worker.getCharacterId().equals(leg.worker())
                || !FieldworkDiscovery.allowed(holder, leg.crop()) || !inDeclaredPlot(holder, leg.crop())) return false;
        var server = MinecraftApi.server(worker);
        var lives = NpcLifeData.get(server);
        var laborer = lives.record(worker.getCharacterId());
        var custodian = lives.record(holder.getCharacterId());
        if (laborer == null || custodian == null || constrained(laborer.authority()) || constrained(custodian.authority()))
            return false;
        var households = HouseholdData.get(server);
        var home = households.forMember(holder.getCharacterId());
        return home != null && home.id().equals(leg.household()) && home.headCharacterId().equals(leg.beneficiary())
                && dimension.equals(home.dimension()) && leg.basket().equals(home.sharedStorage());
    }

    private static boolean constrained(NpcWorkAuthority authority) {
        return authority == NpcWorkAuthority.CONTRACT || authority == NpcWorkAuthority.SERVICE;
    }

    private static FieldworkStorage storage(String dimension, NeighborLabor.Leg leg) {
        return new FieldworkStorage(dimension, leg.basket(), ContainerIds.block("household_storage", dimension, leg.basket()),
                SubjectRef.household(leg.household()), AccessPolicy.HOUSEHOLD, TransferIntent.DELIVERY, "neighbor_harvest");
    }

    public static boolean promisedToNeighbor(NpcBase holder, BlockPos crop, long now) {
        var pact = ServiceRelationshipData.get(MinecraftApi.server(holder)).currentLabor(holder.getCharacterId());
        if (pact == null || pact.stage() != NeighborLabor.Stage.ACTIVE || now >= pact.expiresAt()) return false;
        var leg = pact.first().beneficiary().equals(holder.getCharacterId()) ? pact.first() : pact.second();
        return !leg.done() && leg.crop().equals(crop) && pact.dimension().equals(holder.level().dimension().identifier().toString());
    }

    public static Optional<NpcPlan> choose(NpcBase npc, long now) {
        if (npc.getProfession() != NpcProfession.FARMER || npc.getCommand() != NpcCommand.WORK
                || npc.getTarget() != null || !npc.onGround() || !NpcSchedulePlanner.allowsWork(npc)) return Optional.empty();
        var server = MinecraftApi.server(npc);
        var data = ServiceRelationshipData.get(server);
        data.expireLabor(now);
        var pact = data.currentLabor(npc.getCharacterId());
        if (pact == null || pact.stage() != NeighborLabor.Stage.ACTIVE || now < pact.startsAt()
                || now < LifeActivityData.get(server).retryAt(npc.getUUID())) return Optional.empty();
        var leg = pact.forWorker(npc.getCharacterId());
        if (leg == null || leg.done()) return Optional.empty();
        var step = new NpcPlanStep(0, NpcPlanPhase.ACTING, ID, Map.of("meeting", pact.meeting().toString()),
                NpcPlanStepStatus.PENDING, now, "前往已约定的田地");
        return Optional.of(new NpcPlan(UUID.randomUUID(), npc.getUUID(), "neighbor-harvest:" + pact.meeting(), ID,
                NpcPlanKind.COMMITMENT, NpcPlanPriority.NORMAL, NpcPlanStatus.SELECTED, List.of(step), 0,
                now, now, now + 1, Math.min(pact.expiresAt(), now + 1_200), null, "在可用时段履行一格邻里收获"));
    }

    @Override public Identifier id() { return ID; }
    @Override public TaskTickResult start(NpcExecutionContext c, NpcPlan p, NpcPlanStep s) { return tick(c, p, s); }
    @Override public TaskTickResult recover(NpcExecutionContext c, NpcPlan p, NpcPlanStep s) {
        walking.remove(p.id());
        return tick(c, p, s);
    }
    @Override public void forget(UUID body, UUID plan) { walking.remove(plan); }
    @Override public void cancel(NpcExecutionContext c, NpcPlan p, NpcPlanStep s, PlanCancellationReason reason) {
        walking.remove(p.id());
        if (c instanceof NpcEntityExecutionContext e) e.npc().getNavigation().stop();
    }

    @Override
    public TaskTickResult tick(NpcExecutionContext context, NpcPlan plan, NpcPlanStep step) {
        if (!(context instanceof NpcEntityExecutionContext e)) return TaskTickResult.failed("换工需要原劳动者到场");
        var npc = e.npc();
        var server = e.level().getServer();
        var data = ServiceRelationshipData.get(server);
        var pact = data.neighborLabor(UUID.fromString(step.params().get("meeting")));
        var leg = pact == null ? null : pact.forWorker(npc.getCharacterId());
        if (leg == null) return TaskTickResult.failed("没有原换工约定");
        if (leg.done()) return TaskTickResult.stepSucceeded("已核对原收获凭据");
        long now = e.gameTime();
        if (pact.stage() != NeighborLabor.Stage.ACTIVE) return TaskTickResult.failed("原换工已经结束");
        var action = new FieldworkAction(ContainerIds.named("neighbor-harvest:" + pact.meeting() + ":" + leg.worker()),
                npc.getUUID(), 0, pact.dimension(), leg.crop(), FieldworkAction.Operation.HARVEST_TO_HOUSEHOLD,
                leg.expectedCrop());
        var work = FieldworkData.get(server);
        var previous = work.receipt(action.key()).orElse(null);
        if (previous != null) {
            if (!previous.action().equals(action)) return TaskTickResult.failed("换工凭据人物或地块不符");
            return finish(e, plan, data, pact, leg, previous.committedAt());
        }
        if (now >= pact.expiresAt() || now < pact.startsAt() || npc.getCommand() != NpcCommand.WORK
                || npc.getTarget() != null || !NpcSchedulePlanner.allowsWork(npc)
                || !(ReligionService.body(server, leg.beneficiary()) instanceof NpcBase holder)
                || !permitted(npc, holder, leg, pact.dimension())
                || !permitted(holder, npc, pact.forWorker(holder.getCharacterId()), pact.dimension()))
            return defer(e, plan, "等待双方合适的工时和地块权利");
        if (!e.level().hasChunkAt(leg.crop()) || !e.level().hasChunkAt(leg.basket()))
            return defer(e, plan, "田地或收获容器暂时不可达");
        if (!NbtUtils.writeBlockState(e.level().getBlockState(leg.crop())).toString().equals(leg.expectedCrop())) {
            data.withdrawLabor(pact.meeting());
            return defer(e, plan, "约定的作物已变化，须重新商量");
        }
        var reservations = NpcBrainRuntime.reservations(server);
        var key = FieldworkWorldMutation.key(action);
        if (!reservations.acquire(key, plan.id(), npc.getUUID(), now, Math.min(now + 80, pact.expiresAt())).acquired())
            return defer(e, plan, "地块正由其他劳动者使用");
        if (!FieldworkRoutes.closeEnough(npc, leg.crop()) || !FieldworkRoutes.closeEnough(npc, leg.basket())) {
            var motion = walking.get(plan.id());
            if (motion == null) {
                BlockPos target = FieldworkRoutes.closeEnough(npc, leg.crop()) ? leg.basket() : leg.crop();
                var route = FieldworkRoutes.plan(npc, target, false);
                if (route == null) return defer(e, plan, "找不到可用的田间路径");
                var progress = new MovementProgress();
                progress.reset(npc, route.stand());
                motion = new Walking(route.stand(), progress);
                walking.put(plan.id(), motion);
            }
            if (motion.progress().tick(npc, motion.stand())) return defer(e, plan, "田间道路暂时受阻");
            if (now % 20 == 0 || npc.getNavigation().isDone()) FieldworkRoutes.move(npc, motion.stand());
            return TaskTickResult.running("前往约定的地块");
        }
        var storage = storage(pact.dimension(), leg);
        var basket = SupplyFlowService.container(server, storage);
        if (basket == null || !SupplyFlowService.validOwner(server, storage))
            return defer(e, plan, "本户收获容器不可用");
        var mutation = new HouseholdHarvestMutation(e.level(), npc, action, basket, storage.containerId(), storage.owner(), now);
        var result = FieldworkCommitService.commit(work, action, now, (ignored, at) -> mutation);
        if (result.status() == FieldworkCommitService.Status.BLOCKED)
            return defer(e, plan, result.blocker().orElseThrow().detail());
        if (result.status() == FieldworkCommitService.Status.COMMITTED) {
            mutation.notifyCommitted();
            npc.playAction(NpcAction.HARVEST, 18);
        }
        return finish(e, plan, data, pact, leg, result.receipt().orElseThrow().committedAt());
    }

    private TaskTickResult finish(NpcEntityExecutionContext e, NpcPlan plan, ServiceRelationshipData data,
                                  NeighborLabor pact, NeighborLabor.Leg leg, long workTime) {
        data.finishLabor(pact.meeting(), leg.worker());
        var lives = NpcLifeData.get(e.level().getServer());
        String memory = "neighbor_harvest:" + pact.meeting();
        var record = lives.record(leg.worker());
        if (record != null && e.gameTime() < workTime + 72_000
                && record.memories().stream().noneMatch(value -> value.type().equals(memory))) {
            lives.remember(leg.worker(), new NpcMemoryRecord(memory, leg.beneficiary(),
                    "在邻人的地里收获，产出归入邻人的容器", 4, 20, workTime, workTime + 72_000), e.gameTime());
        }
        walking.remove(plan.id());
        e.npc().getNavigation().stop();
        return TaskTickResult.stepSucceeded("原地块已收获并交给所属家庭");
    }

    private TaskTickResult defer(NpcEntityExecutionContext e, NpcPlan plan, String why) {
        walking.remove(plan.id());
        e.npc().getNavigation().stop();
        LifeActivityData.get(e.level().getServer()).defer(e.npcId(), e.gameTime() + 400);
        return TaskTickResult.failed(why);
    }

    private record Walking(BlockPos stand, MovementProgress progress) {}
}
