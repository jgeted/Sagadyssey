package com.jgeted.sagadyssey.social.guild;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.npc.ai.MovementProgress;
import com.jgeted.sagadyssey.npc.brain.execution.*;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.npc.brain.life.LifeActivityData;
import com.jgeted.sagadyssey.npc.brain.plan.*;
import com.jgeted.sagadyssey.npc.entity.NpcAction;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.life.NpcSchedulePlanner;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The mentor occupies their own real schedule while the apprentice works at the bench. */
public final class GuildMentorTask implements NpcTaskExecutor {
    public static final Identifier ID = Identifier.parse("sagadyssey:guild_mentor");
    private final Map<UUID, Walk> paths = new HashMap<>();

    public static Optional<NpcPlan> choose(NpcBase npc, long now) {
        if (!available(npc)) return Optional.empty();
        var server = MinecraftApi.server(npc);
        var session = GuildTrainingData.get(server).forPerson(npc.getCharacterId(), now);
        if (session == null || !session.accepted() || !session.mentor().equals(npc.getCharacterId())
                || now < LifeActivityData.get(server).retryAt(npc.getUUID())) return Optional.empty();
        var order = GuildTrainingService.order(server, session.guided());
        if (order == null || order.terminal() || !npc.level().dimension().identifier().toString().equals(order.workstationDimension())
                || !npc.level().hasChunkAt(order.workstationPosition())) return Optional.empty();
        var step = new NpcPlanStep(0, NpcPlanPhase.ACTING, ID, Map.of("training", session.id().toString()),
                NpcPlanStepStatus.PENDING, now, "到学徒的工作台指导");
        return Optional.of(new NpcPlan(UUID.randomUUID(), npc.getUUID(), "guild-mentor:" + session.id(), ID,
                NpcPlanKind.COMMITMENT, NpcPlanPriority.NORMAL, NpcPlanStatus.SELECTED, List.of(step), 0,
                now, now, now + 1, Math.min(now + 6_000, session.expiresAt()), null, "与学徒同处工作台，观察实际制作"));
    }

    private static boolean available(NpcBase npc) {
        return (npc.getProfession() == NpcProfession.BLACKSMITH || npc.getProfession() == NpcProfession.WORKER)
                && npc.isAlive() && npc.onGround() && !npc.isSleeping() && npc.getTarget() == null
                && npc.getCommand() == NpcCommand.WORK && NpcSchedulePlanner.allowsWork(npc);
    }

    @Override public Identifier id() { return ID; }
    @Override public TaskTickResult start(NpcExecutionContext c, NpcPlan p, NpcPlanStep s) { return tick(c, p, s); }
    @Override public TaskTickResult recover(NpcExecutionContext c, NpcPlan p, NpcPlanStep s) {
        paths.remove(p.id());
        return tick(c, p, s);
    }
    @Override public void forget(UUID body, UUID plan) { paths.remove(plan); }
    @Override public void cancel(NpcExecutionContext c, NpcPlan p, NpcPlanStep s, PlanCancellationReason why) {
        paths.remove(p.id());
        if (c instanceof NpcEntityExecutionContext e) e.npc().getNavigation().stop();
    }

    @Override
    public TaskTickResult tick(NpcExecutionContext raw, NpcPlan plan, NpcPlanStep step) {
        if (!(raw instanceof NpcEntityExecutionContext e)) return TaskTickResult.failed("指导需要师傅到场");
        var npc = e.npc();
        var server = e.level().getServer();
        long now = e.gameTime();
        var session = GuildTrainingData.get(server).session(UUID.fromString(step.params().get("training")));
        if (session == null || !session.live(now) || !session.accepted() || !session.mentor().equals(npc.getCharacterId())
                || !available(npc)) return defer(e, plan, "原指导预约或师傅工时暂不可用");
        var order = GuildTrainingService.order(server, session.guided());
        if (order != null && order.terminal()) {
            paths.remove(plan.id());
            npc.getNavigation().stop();
            return TaskTickResult.stepSucceeded("本次指导工序已经结束");
        }
        if (order == null || !e.level().dimension().identifier().toString().equals(order.workstationDimension())
                || !e.level().hasChunkAt(order.workstationPosition()))
            return defer(e, plan, "原工作台未加载");
        if (!(ReligionService.body(server, session.student()) instanceof NpcBase student)
                || student.level() != npc.level() || !student.isAlive() || student.getTarget() != null)
            return defer(e, plan, "学徒尚未到场或需要先避险");
        BlockPos table = order.workstationPosition();
        boolean atTable = FieldworkRoutes.closeEnough(npc, table);
        boolean nearStudent = npc.distanceToSqr(student) <= 16
                && npc.hasLineOfSight(student) && student.hasLineOfSight(npc);
        if (!atTable || !nearStudent) {
            var walk = paths.get(plan.id());
            if (walk == null || !nearStudent(walk.stand(), student)) {
                var route = FieldworkRoutes.plan(npc, table, false, true, stand -> nearStudent(stand, student));
                if (route == null && !atTable) route = FieldworkRoutes.plan(npc, table, false);
                if (route == null) {
                    paths.remove(plan.id());
                    npc.getNavigation().stop();
                    return TaskTickResult.running("在工作台旁等待学徒走近");
                }
                var progress = new MovementProgress();
                progress.reset(npc, route.stand());
                walk = new Walk(route.stand(), progress);
                paths.put(plan.id(), walk);
            }
            if (walk.progress().tick(npc, walk.stand())) return defer(e, plan, "前往工作台的道路受阻");
            if (now % 20 == 0 || npc.getNavigation().isDone()) FieldworkRoutes.move(npc, walk.stand());
            return TaskTickResult.running("实际前往学徒工作台");
        }
        paths.remove(plan.id());
        npc.getNavigation().stop();
        npc.getLookControl().setLookAt(student, 30, 30);
        if (now % 40 == 0) npc.playAction(NpcAction.HEAD_NOD, 10);
        npc.reportWorkActivity("指导学徒", table, "到场等待或讲解原工序");
        return TaskTickResult.running("指导原工序，等待实际制作凭据");
    }

    private static boolean nearStudent(BlockPos stand, NpcBase student) {
        double distance = Vec3.atBottomCenterOf(stand).distanceToSqr(student.position());
        return distance >= 1 && distance <= 12.25;
    }

    private TaskTickResult defer(NpcEntityExecutionContext e, NpcPlan plan, String why) {
        paths.remove(plan.id());
        e.npc().getNavigation().stop();
        LifeActivityData.get(e.level().getServer()).defer(e.npcId(), e.gameTime());
        return TaskTickResult.failed(why);
    }

    private record Walk(BlockPos stand, MovementProgress progress) {}
}
