package com.jgeted.sagadyssey.npc.command.flag;

import com.jgeted.sagadyssey.npc.command.CommandGroupAttachments;
import com.jgeted.sagadyssey.npc.ai.NpcCombatGoal;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.service.AuthorityScope;
import com.jgeted.sagadyssey.social.service.ServiceRelationship;
import com.jgeted.sagadyssey.social.service.ServiceRelationshipData;
import com.jgeted.sagadyssey.social.work.NpcWorkContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.jgeted.sagadyssey.npc.command.flag.SignalTactic.Action;
import static com.jgeted.sagadyssey.npc.command.flag.SignalTactic.Point;

/** Server-owned, local field signals. An unfinished transmission never resumes after logout or restart. */
public final class SquadSignals {
    private static final int SIGNAL_RANGE = 32;
    private static final int MAX_MARK_DISTANCE = 48;
    private static final int MAX_MEMBERS_PER_SQUAD = 16;
    private static final int MAX_PLAN_MEMBERS = 48;
    private static final int STAGE_TICKS = 600;
    private static final int HOLD_TICKS = 12000;
    private static final int STABLE_TICKS = 10;
    private static final int STEADY_HOLD_TICKS = 40;
    private static final int RELIEF_RADIUS = 4;
    private static final int RESERVE_PRESSURE_TICKS = 30;
    private static final int CAPTURE_RADIUS = 6;
    private static final int CAPTURE_FORMATION_RADIUS = 8;
    private static final int RETURN_FIRE_MEMORY = 100;

    private static final Map<MinecraftServer, SquadSignals> WORLDS = new WeakHashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Order> orders = new HashMap<>();

    static SquadSignals get(MinecraftServer server) {
        return WORLDS.computeIfAbsent(server, ignored -> new SquadSignals());
    }

    enum Mark { READY, GOAL, GATE, OBJECTIVE }

    static final class Assignment {
        Action action = Action.HOLD;
        BlockPos ready;
        BlockPos goal;
    }

    static final class Session {
        final ServerPlayer player;
        final UUID principal;
        final ServerLevel level;
        final MilitaryFlagControl war;
        final LinkedHashMap<String, Assignment> drafts = new LinkedHashMap<>();
        SignalTactic tactic = SignalTactic.CONVERGE;
        String single;
        Action action = Action.HOLD;
        String editing;
        String formTarget;
        String formSource;
        BlockPos gate;
        BlockPos objective;
        Mark marking;
        Run run;
        long lastWave = Long.MIN_VALUE;
        long touched;

        Session(ServerPlayer player, UUID principal, MilitaryFlagControl war) {
            this.player = player;
            this.principal = principal;
            this.level = player.level();
            this.war = war;
            this.single = war == null ? CommandGroupAttachments.get(player).activeSquadId() : war.units().getFirst().id();
            this.touched = level.getGameTime();
        }

        boolean valid() {
            return player.isAlive() && !player.isSpectator() && player.level() == level
                    && principal.equals(CharacterRegistry.currentId(player));
        }
    }

    private record Member(UUID character, UUID body, Map<AuthorityScope, Set<UUID>> proofs) {}

    public record Order(ServerPlayer player, UUID principal, String squad, UUID character, Action action,
                        BlockPos station, BlockPos anchor, BlockPos facing, long expires,
                        Map<AuthorityScope, Set<UUID>> evidence) {
        public Vec3 destination() {
            return action == Action.FOLLOW ? player.position() : Vec3.atBottomCenterOf(station);
        }

        public boolean arrived(NpcBase npc) {
            return npc.position().distanceToSqr(destination()) <= (action == Action.FOLLOW ? 9 : 1.21);
        }

        public boolean conceal() {
            return action == Action.HIDE;
        }

        public boolean returningFire() { return action == Action.RETURN_FIRE; }

        InteractionHand shieldHand(NpcBase npc) {
            if (action != Action.SHIELD) return null;
            if (npc.getOffhandItem().is(Items.SHIELD)) return InteractionHand.OFF_HAND;
            if (npc.getMainHandItem().is(Items.SHIELD)) return InteractionHand.MAIN_HAND;
            return null;
        }

        boolean nearShieldPost(NpcBase npc) {
            return action == Action.SHIELD && npc.position().distanceToSqr(destination()) <= 9;
        }

        public boolean scansForHostiles(NpcBase npc) {
            if (action != Action.ADVANCE) return false;
            var service = ServiceRelationshipData.get(player.level().getServer());
            long now = player.level().getGameTime();
            return evidence.getOrDefault(AuthorityScope.DEFEND_PRINCIPAL, Set.of()).stream()
                    .map(service::relationship).anyMatch(r -> r != null && r.activeAt(now)
                            && r.limits().dangerousOrdersAllowed() && fitsContract(npc, r));
        }

        public boolean permitsTarget(NpcBase npc, Vec3 target, boolean unsolicited, boolean selfDefense) {
            if (action == Action.SHIELD || returningFire() || action == Action.WITHDRAW && !arrived(npc)) return false;
            if (action == Action.COVER && (!near(npc.position(), anchor, 8) || !near(target, anchor, 8))) return false;
            if (unsolicited) return scansForHostiles(npc) && (arrived(npc)
                    || near(npc.position(), anchor, 8)) && near(target, anchor, 8);
            if (conceal() && !selfDefense) return false;
            return target.distanceToSqr(npc.position()) <= 64
                    && (action == Action.FOLLOW || !arrived(npc) || near(target, anchor, 8));
        }
    }

    record LegRun(String squad, Map<UUID, Order> orders) {}

    private enum Report { READY, OUT_OF_POSITION, UNDER_PRESSURE, UNAVAILABLE }

    static final class Run {
        final SignalTactic tactic;
        final List<String> squads;
        final Map<String, Assignment> assignments;
        final Map<String, List<Member>> members;
        final List<List<SignalTactic.Leg>> stages;
        final BlockPos gate;
        final BlockPos objective;
        final Set<String> detached = new HashSet<>();
        final Map<String, MilitaryFlagControl.Receipt> receipts = new HashMap<>();
        final Map<String, Long> startingSequences = new HashMap<>();
        int stage = -1;
        long deadline;
        long stableSince = -1;
        boolean reserveWatching;
        String pressuredPost;
        long pressureSince;
        BlockPos reserveDestination;
        UUID volleyShooter;
        long volleyShotAt;
        List<LegRun> active = List.of();
        boolean paused;
        boolean finished;
        String note = "等待发令";

        Run(Session session, List<String> squads, Map<String, List<Member>> members,
            List<List<SignalTactic.Leg>> stages) {
            this.tactic = session.tactic;
            this.squads = squads;
            this.assignments = Map.copyOf(session.drafts);
            this.members = members;
            this.stages = stages;
            this.gate = session.gate;
            this.objective = session.objective;
            if (session.war != null) for (String squad : squads) startingSequences.put(squad, session.war.sequence(squad));
        }

        boolean running() { return !finished; }

        BlockPos point(SignalTactic.Leg leg) {
            Assignment row = assignments.get(squads.get(leg.squad()));
            return switch (leg.point()) {
                case READY -> row.ready;
                case GOAL -> row.goal;
                case GATE -> gate;
                case RESPONSE -> reserveDestination;
            };
        }
    }

    Session access(ServerPlayer player) {
        UUID principal = CharacterRegistry.currentId(player);
        if (principal == null || player.isSpectator() || !player.isAlive()) {
            throw problem("当前人物不能发旗令");
        }
        Session session = sessions.get(player.getUUID());
        var war = MilitaryFlagControl.forPlayer(player).orElse(null);
        if (session == null || session.player != player || !session.valid() || (session.war == null) != (war == null)) {
            discard(player.getUUID());
            session = new Session(player, principal, war);
            sessions.put(player.getUUID(), session);
        }
        session.touched = session.level.getGameTime();
        return session;
    }

    static void fail(ServerPlayer player, IllegalArgumentException problem) {
        player.displayClientMessage(Component.literal(problem.getMessage()), true);
    }

    static IllegalArgumentException problem(String message) { return new IllegalArgumentException(message); }

    static void tell(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message));
        player.displayClientMessage(Component.literal(message), true);
    }

    static void requireEditable(Session session) {
        if (session.run != null && session.run.running()) {
            throw problem("本轮合令仍在进行，可用白旗接管或结束后再修改草稿");
        }
    }

    void select(Session session, String squad, boolean joint) {
        if (!selectable(session, squad)) {
            throw problem("请选择已有在编成员的小队");
        }
        if (!joint) {
            session.single = squad;
            tell(session.player, "白旗接令：" + name(session, squad));
            return;
        }
        requireEditable(session);
        if (session.drafts.remove(squad) != null) {
            if (squad.equals(session.editing)) session.editing = session.drafts.keySet().stream().findFirst().orElse(null);
            session.marking = null;
            tell(session.player, "移出合令：" + name(session, squad));
        } else {
            if (session.drafts.size() >= 8) throw problem("合令最多选 8 队");
            session.drafts.put(squad, new Assignment());
            session.editing = squad;
            session.marking = null;
            tell(session.player, "加入合令：" + name(session, squad));
        }
        if (session.run != null && session.run.finished) session.run = null;
    }

    void select(Session session, NpcBase npc, boolean joint) {
        if (session.war != null) {
            select(session, session.war.unitOf(npc), joint);
            return;
        }
        if (MilitaryFlagControl.mobilized(npc)) throw problem("这名NPC受原兵团军令管辖");
        var group = CommandGroupAttachments.get(session.player);
        if (!npc.isAlive() || !npc.isOwnedBy(session.player.getUUID()) || !group.hasMember(npc.getCharacterId())) {
            throw problem("这名 NPC 不在你的在编小队");
        }
        select(session, group.squadOf(npc.getCharacterId()), joint);
    }

    void mark(Session session, BlockPos pos) {
        requireEditable(session);
        if (session.marking == null) throw problem("先对空打开合令旗，选择要记录的点");
        if (!validPoint(session.level, pos)) throw problem("落脚点受阻或未加载");
        if (!near(session.player.position(), pos, MAX_MARK_DISTANCE)) throw problem("标记点太远");
        Assignment assignment = session.drafts.get(session.editing);
        switch (session.marking) {
            case GATE -> session.gate = pos.immutable();
            case OBJECTIVE -> session.objective = pos.immutable();
            case READY -> {
                if (assignment == null) throw problem("先选择要设置的小队");
                assignment.ready = pos.immutable();
            }
            case GOAL -> {
                if (assignment == null) throw problem("先选择要设置的小队");
                assignment.goal = pos.immutable();
            }
        }
        tell(session.player, "已记录" + markName(session.marking) + "：" + pos.toShortString());
        session.marking = null;
        sparkle(session.level, pos);
    }

    private static String markName(Mark mark) {
        return switch (mark) {
            case READY -> "准备点";
            case GOAL -> "目标";
            case GATE -> "共用门口";
            case OBJECTIVE -> "共用目标";
        };
    }

    void single(Session session, BlockPos pos) {
        if (!selectable(session, session.single)) {
            throw problem("先用白旗右键一名在编队员");
        }
        if (session.action != Action.FOLLOW && !validPoint(session.level, pos)) {
            throw problem("准星必须对准可达地面");
        }
        BlockPos target = session.action == Action.FOLLOW ? session.player.blockPosition() : pos;
        if (session.war == null) {
            List<Member> roster = roster(session, session.single, Set.of(session.action));
            LegRun leg = prepare(session, session.single, roster, target, session.action, 0, Set.of(), posToUse -> true, null);
            wave(session, target);
            orders.putAll(leg.orders());
        } else {
            var prepared = session.war.prepare(session.single, session.action, target, false, null);
            wave(session, target);
            prepared.issue();
        }
        if (session.run != null && session.run.running() && session.run.members.containsKey(session.single)) {
            detach(session, session.single, "白旗已接管");
        }
        tell(session.player, name(session, session.single) + " 白旗已发：" + session.action.label);
    }

    void publish(Session session) {
        requireEditable(session);
        List<String> squads = List.copyOf(session.drafts.keySet());
        List<List<SignalTactic.Leg>> stages = session.tactic.stages(session.drafts.values().stream().map(a -> a.action).toList());
        Map<String, Set<Action>> requested = new HashMap<>();
        for (var stage : stages) for (var leg : stage) {
            requested.computeIfAbsent(squads.get(leg.squad()), ignored -> new HashSet<>()).add(leg.action());
        }
        Map<String, List<Member>> rosters = new LinkedHashMap<>();
        int headcount = 0;
        for (String squad : squads) {
            var roster = roster(session, squad, requested.get(squad));
            headcount += roster.size();
            if (headcount > MAX_PLAN_MEMBERS) throw problem("一轮合令最多 48 名现场成员");
            rosters.put(squad, roster);
        }
        Run run = new Run(session, squads, rosters, stages);
        for (var stage : stages) for (var leg : stage) {
            if (leg.point() == Point.RESPONSE) continue;
            BlockPos point = run.point(leg);
            if (point == null || !validPoint(session.level, point)
                    || !near(session.player.position(), point, MAX_MARK_DISTANCE)) {
                throw problem(name(session, squads.get(leg.squad())) + " 的" + pointName(leg.point()) + "缺失或不可用");
            }
        }
        if (run.tactic == SignalTactic.CAPTURE) validateCapture(session, run);
        if (run.tactic == SignalTactic.VOLLEY) validateVolley(session, run);
        if (run.tactic == SignalTactic.RELIEF) {
            BlockPos post = run.assignments.get(squads.get(0)).ready;
            BlockPos relief = run.assignments.get(squads.get(1)).goal;
            if (post.distSqr(relief) > RELIEF_RADIUS * RELIEF_RADIUS || Math.abs(post.getY() - relief.getY()) > 1) {
                throw problem("第二队的交接点须在第一队原守点 " + RELIEF_RADIUS + " 格内，高差最多 1 格");
            }
        }
        if (run.tactic == SignalTactic.RESERVE) {
            BlockPos firstPost = run.assignments.get(squads.get(0)).goal;
            BlockPos secondPost = run.assignments.get(squads.get(1)).goal;
            BlockPos reservePost = run.assignments.get(squads.get(2)).ready;
            if (firstPost.distSqr(secondPost) < 25 || reservePost.distSqr(firstPost) < 9
                    || reservePost.distSqr(secondPost) < 9) {
                throw problem("两个守点须相距至少 5 格，第三队准备点须距两处守点各至少 3 格");
            }
        }
        List<LegRun> first = prepareStage(session, run, 0);
        wave(session, first.getFirst().orders().values().iterator().next().anchor());
        session.run = run;
        try {
            startStage(session, run, 0, first);
        } catch (IllegalArgumentException failure) {
            if (!run.finished) session.run = null;
            throw failure;
        }
        tell(session.player, "金旗已应答：" + run.tactic.label + " · " + squads.size() + " 队 / " + headcount + " 人");
    }

    private static void validateCapture(Session session, Run run) {
        BlockPos center = run.objective;
        if (!validPoint(session.level, center) || !near(session.player.position(), center, MAX_MARK_DISTANCE)) {
            throw problem("请在现场标记一个可用的共用目标");
        }
        var first = run.assignments.get(run.squads.getFirst());
        var second = run.assignments.get(run.squads.getLast());
        for (var assignment : List.of(first, second)) {
            if (center.distSqr(assignment.goal) > CAPTURE_RADIUS * CAPTURE_RADIUS
                    || Math.abs(center.getY() - assignment.goal.getY()) > 1
                    || sideDot(center, assignment.goal, assignment.goal) < 4) {
                throw problem("两队的守位应距共用目标 2～" + CAPTURE_RADIUS + " 格，高差最多 1 格");
            }
        }
        if (sideDot(center, first.goal, second.goal) >= 0) {
            throw problem("请把两队守位放在共用目标的两侧");
        }
        if (!onCaptureSide(center, first.ready, first.goal, second.goal)
                || !onCaptureSide(center, second.ready, second.goal, first.goal)) {
            throw problem("每队的准备点和守位应在共用目标的同侧");
        }
    }

    private static double sideDot(BlockPos center, BlockPos a, BlockPos b) {
        return (a.getX() - (double) center.getX()) * (b.getX() - (double) center.getX())
                + (a.getZ() - (double) center.getZ()) * (b.getZ() - (double) center.getZ());
    }

    private static boolean onCaptureSide(BlockPos center, BlockPos point, BlockPos ownGoal, BlockPos otherGoal) {
        return sideDot(center, point, ownGoal) > sideDot(center, point, otherGoal);
    }

    private static void validateVolley(Session session, Run run) {
        if (!validPoint(session.level, run.objective) || !near(session.player.position(), run.objective, MAX_MARK_DISTANCE)) {
            throw problem("请标记来箭方向");
        }
        String shield = run.squads.getFirst();
        String archers = run.squads.getLast();
        BlockPos shieldPost = run.assignments.get(shield).goal;
        if (shieldPost.distSqr(run.assignments.get(archers).goal) < 4 || shieldPost.equals(run.objective)) {
            throw problem("盾兵和弓手的阵位要分开，来箭方向也要另行标记");
        }
        for (Member member : run.members.get(shield)) {
            NpcBase npc = body(session, shield, member);
            if (npc == null || !(npc.getMainHandItem().is(Items.SHIELD) || npc.getOffhandItem().is(Items.SHIELD))) {
                throw problem(name(session, shield) + " 有队员未在手上装备盾");
            }
        }
        for (Member member : run.members.get(archers)) {
            NpcBase npc = body(session, archers, member);
            if (npc == null || session.war == null && npc.getProfession() != NpcProfession.ARCHER
                    || !hasRangedWeapon(npc) || !hasArrows(npc)) {
                throw problem(name(session, archers) + " 的成员须为弓箭手，手持弓或弩，背包里有箭");
            }
        }
    }

    private static boolean hasRangedWeapon(NpcBase npc) {
        var main = npc.getMainHandItem().getItem();
        var off = npc.getOffhandItem().getItem();
        return main instanceof BowItem || main instanceof CrossbowItem || off instanceof BowItem || off instanceof CrossbowItem;
    }

    private static boolean hasArrows(NpcBase npc) {
        return !npc.getPersonalInventory().first(stack -> stack.getItem() instanceof ArrowItem).isEmpty();
    }

    private List<LegRun> prepareStage(Session session, Run run, int index) {
        List<LegRun> result = new ArrayList<>();
        Set<BlockPos> occupied = new HashSet<>();
        boolean handoff = index == 1 && (run.tactic == SignalTactic.RELIEF || run.tactic == SignalTactic.RESERVE);
        boolean capture = run.tactic == SignalTactic.CAPTURE;
        if (handoff) {
            String moving = run.squads.get(run.stages.get(index).getFirst().squad());
            for (LegRun previous : run.active) {
                if (!previous.squad().equals(moving) && !run.detached.contains(previous.squad())) {
                    previous.orders().values().forEach(order -> occupied.add(order.station()));
                }
            }
        }
        for (var leg : run.stages.get(index)) {
            String squad = run.squads.get(leg.squad());
            if (run.detached.contains(squad)) continue;
            int formation = run.tactic == SignalTactic.GATE_QUEUE && leg.file()
                    ? fileAxis(run.gate, run.assignments.get(squad).goal) : 0;
            BlockPos anchor = run.point(leg);
            Predicate<BlockPos> allowed = pos -> true;
            if (capture && index == 1) {
                String other = run.squads.get(leg.squad() == 0 ? 1 : 0);
                BlockPos otherGoal = run.assignments.get(other).goal;
                allowed = pos -> onCaptureSide(run.objective, pos, anchor, otherGoal)
                        && pos.distSqr(run.objective) <= CAPTURE_FORMATION_RADIUS * CAPTURE_FORMATION_RADIUS
                        && Math.abs(pos.getY() - run.objective.getY()) <= 2;
            }
            LegRun prepared = prepare(session, squad, run.members.get(squad), anchor, leg.action(), formation,
                    occupied, allowed, run.tactic == SignalTactic.VOLLEY ? run.objective : null);
            result.add(prepared);
            if (handoff || capture || run.tactic == SignalTactic.VOLLEY || run.tactic == SignalTactic.RESERVE) {
                prepared.orders().values().forEach(order -> occupied.add(order.station()));
            }
        }
        return List.copyOf(result);
    }

    private void startStage(Session session, Run run, int index, List<LegRun> legs) {
        if (session.war == null) {
            for (var leg : legs) orders.putAll(leg.orders());
        } else {
            var commands = new LinkedHashMap<String, MilitaryFlagControl.PreparedOrder>();
            for (var step : run.stages.get(index)) {
                String squad = run.squads.get(step.squad());
                if (run.detached.contains(squad)) continue;
                var previous = run.receipts.get(squad);
                long expected = previous == null ? run.startingSequences.get(squad) : previous.sequence();
                if (session.war.sequence(squad) != expected) {
                    throw problem(name(session, squad) + "已收到其他军令，合令暂停。可解除该队的后续步骤。");
                }
                commands.put(squad, session.war.prepare(squad, step.action(), run.point(step), step.file(),
                        step.action() == Action.SHIELD ? run.objective : null));
            }
            for (var entry : commands.entrySet()) {
                String id = entry.getKey();
                try {
                    run.receipts.put(id, entry.getValue().issue());
                } catch (IllegalArgumentException failure) {
                    finish(session, run, failure.getMessage() + "；已受理的军令仍可在军令地图查看");
                    throw failure;
                }
            }
        }
        run.stage = index;
        run.active = legs;
        run.stableSince = -1;
        run.deadline = session.level.getGameTime() + STAGE_TICKS;
        run.note = "等待 " + names(session, legs.stream().map(LegRun::squad).toList()) + " 到位";
    }

    private static int fileAxis(BlockPos start, BlockPos end) {
        return Math.abs(start.getX() - end.getX()) > Math.abs(start.getZ() - end.getZ()) ? 1 : 2;
    }

    private static List<Member> roster(Session session, String squad, Set<Action> actions) {
        if (session.war != null) {
            var bodies = session.war.visibleRoster(squad);
            if (bodies.size() > MAX_MEMBERS_PER_SQUAD) throw problem("旗语每队最多指挥 16 名在场成员");
            return bodies.stream().map(npc -> new Member(npc.getCharacterId(), npc.getUUID(), Map.of())).toList();
        }
        var group = CommandGroupAttachments.get(session.player);
        var search = new AABB(session.player.blockPosition()).inflate(SIGNAL_RANGE);
        List<NpcBase> nearby = session.level.getEntitiesOfClass(NpcBase.class, search,
                npc -> npc.isAlive() && group.hasMember(npc.getCharacterId()) && !MilitaryFlagControl.mobilized(npc)
                        && group.squadOf(npc.getCharacterId()).equals(squad)
                        && npc.distanceToSqr(session.player) <= SIGNAL_RANGE * SIGNAL_RANGE
                        && npc.isOwnedBy(session.player.getUUID())).stream()
                .sorted(Comparator.comparing(NpcBase::getCharacterId)).toList();
        if (nearby.isEmpty() || nearby.size() > MAX_MEMBERS_PER_SQUAD) {
            throw problem(name(session, squad) + "需有 1–16 名同维度的现场成员");
        }
        if (nearby.stream().noneMatch(npc -> npc.hasLineOfSight(session.player))) {
            throw problem(name(session, squad) + "看不见旗，未接令");
        }
        var required = actions.stream().flatMap(a -> scopes(a).stream()).collect(Collectors.toSet());
        List<Member> result = new ArrayList<>();
        for (NpcBase npc : nearby) {
            Map<AuthorityScope, Set<UUID>> proof = new EnumMap<>(AuthorityScope.class);
            var service = ServiceRelationshipData.get(session.level.getServer());
            for (AuthorityScope scope : required) {
                var verdict = service.authorize(session.principal, npc.getCharacterId(), scope, false, session.level.getGameTime());
                var valid = service.relationships().stream().filter(r -> verdict.relationshipIds().contains(r.id())
                        && fitsContract(npc, r)).map(r -> r.id()).collect(Collectors.toUnmodifiableSet());
                if (!verdict.allowed() || valid.isEmpty()) {
                    throw problem(npc.getNpcName() + "没有有效的「" + scope.displayName() + "」授权");
                }
                proof.put(scope, valid);
            }
            result.add(new Member(npc.getCharacterId(), npc.getUUID(), Map.copyOf(proof)));
        }
        return List.copyOf(result);
    }

    private static List<AuthorityScope> scopes(Action action) {
        return switch (action) {
            case FOLLOW -> List.of(AuthorityScope.FOLLOW);
            case ADVANCE -> List.of(AuthorityScope.PATROL, AuthorityScope.DEFEND_PRINCIPAL);
            case HOLD, HIDE, COVER, SHIELD -> List.of(AuthorityScope.PATROL, AuthorityScope.HOLD_POSITION);
            case RETURN_FIRE -> List.of(AuthorityScope.PATROL, AuthorityScope.HOLD_POSITION, AuthorityScope.DEFEND_PRINCIPAL);
            default -> List.of(AuthorityScope.PATROL);
        };
    }

    private static boolean fitsContract(NpcBase npc, ServiceRelationship service) {
        var limits = service.limits();
        return (limits.dimension().isEmpty() || limits.dimension().equals(npc.level().dimension().identifier().toString()))
                && (limits.workplaceSettlementId() == null
                || limits.workplaceSettlementId().equals(NpcWorkContext.from(npc).workplaceSettlementId()));
    }

    private LegRun prepare(Session session, String squad, List<Member> roster, BlockPos anchor,
                           Action action, int fileAxis, Set<BlockPos> occupied, Predicate<BlockPos> allowed, BlockPos facing) {
        if (action != Action.FOLLOW && !validPoint(session.level, anchor)) {
            throw problem(name(session, squad) + "的落脚点受阻或未加载");
        }
        List<BlockPos> stations = action == Action.FOLLOW ? java.util.Collections.nCopies(roster.size(), anchor)
                : stations(session.level, anchor, roster.size(), action, fileAxis, occupied, allowed);
        Map<UUID, Order> result = new LinkedHashMap<>();
        for (int i = 0; i < roster.size(); i++) {
            Member member = roster.get(i);
            NpcBase npc = body(session, squad, member);
            if (npc == null || session.war == null && !proofStillValid(session, npc, member.proofs(), action)) {
                throw problem(name(session, squad) + "有成员离场、换队或失去授权");
            }
            BlockPos point = stations.get(i);
            result.put(member.body(), new Order(session.player, session.principal, squad, member.character(),
                    action, point, anchor, facing, session.level.getGameTime() + HOLD_TICKS, member.proofs()));
        }
        return new LegRun(squad, Map.copyOf(result));
    }

    private static boolean proofStillValid(Session session, NpcBase npc,
                                           Map<AuthorityScope, Set<UUID>> evidence, Action action) {
        var data = ServiceRelationshipData.get(session.level.getServer());
        long now = session.level.getGameTime();
        return scopes(action).stream().allMatch(scope -> evidence.getOrDefault(scope, Set.of()).stream()
                .map(data::relationship).anyMatch(r -> r != null && r.principalId().equals(session.principal)
                        && r.agentId().equals(npc.getCharacterId()) && r.activeAt(now)
                        && r.scopes().contains(scope) && fitsContract(npc, r)));
    }

    private static NpcBase body(Session session, String group, Member member) {
        var squads = CommandGroupAttachments.get(session.player);
        var entity = session.level.getEntity(member.body());
        if (!(entity instanceof NpcBase npc) || !npc.isAlive() || !npc.getCharacterId().equals(member.character())) return null;
        if (session.war != null) return session.war.stillMember(group, npc) ? npc : null;
        return squads.hasMember(member.character()) && squads.squadOf(member.character()).equals(group)
                && npc.isOwnedBy(session.player.getUUID()) && !MilitaryFlagControl.mobilized(npc) ? npc : null;
    }

    private static List<BlockPos> stations(ServerLevel level, BlockPos anchor, int count, Action action, int fileAxis,
                                           Set<BlockPos> occupied, Predicate<BlockPos> allowed) {
        if (count == 1 && !occupied.contains(anchor) && allowed.test(anchor)) return List.of(anchor);
        List<BlockPos> candidates = new ArrayList<>();
        int spacing = action == Action.RALLY || fileAxis != 0 ? 1 : 2;
        if (fileAxis != 0) {
            for (int offset = 0; offset < count; offset++) {
                int step = offset % 2 == 0 ? offset / 2 : -(offset + 1) / 2;
                candidates.add(anchor.offset(fileAxis == 1 ? step : 0, 0, fileAxis == 2 ? step : 0));
            }
        } else {
            for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) {
                candidates.add(anchor.offset(x * spacing, 0, z * spacing));
            }
            candidates.sort(Comparator.comparingDouble(p -> p.distSqr(anchor)));
        }
        List<BlockPos> selected = new ArrayList<>();
        for (var base : candidates) {
            for (int dy : new int[]{0, -1, 1}) {
                BlockPos p = base.above(dy);
                if (!occupied.contains(p) && allowed.test(p) && validPoint(level, p)) {
                    selected.add(p);
                    break;
                }
            }
            if (selected.size() == count) return List.copyOf(selected);
        }
        throw problem("目标周围没有足够的可站位置");
    }

    private static boolean validPoint(ServerLevel level, BlockPos pos) {
        return pos != null && level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos)
                && pos.getY() > level.getMinY() && pos.getY() + 1 < level.getMaxY()
                && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                && level.getFluidState(pos).isEmpty();
    }

    private static boolean near(Vec3 viewer, BlockPos pos, int range) {
        return viewer.distanceToSqr(Vec3.atBottomCenterOf(pos)) <= (double) range * range;
    }

    static String name(Session session, String squad) {
        return session.war == null ? CommandGroupAttachments.get(session.player).squadName(squad) : session.war.name(squad);
    }

    private static boolean selectable(Session session, String squad) {
        if (session.war != null) return session.war.units().stream().anyMatch(unit -> unit.id().equals(squad));
        var group = CommandGroupAttachments.get(session.player);
        return group.squadIds().contains(squad) && group.memberCount(squad) > 0;
    }

    private static String names(Session session, List<String> ids) {
        return ids.stream().map(id -> name(session, id)).collect(Collectors.joining("、"));
    }

    private static String pointName(Point point) {
        return markName(Mark.valueOf(point.name()));
    }

    private static void wave(Session session, BlockPos pos) {
        long now = session.level.getGameTime();
        if (session.lastWave != Long.MIN_VALUE && now - session.lastWave < 8) throw problem("旗令太快，稍后再挥旗");
        session.lastWave = now;
        session.player.swing(InteractionHand.MAIN_HAND, true);
        sparkle(session.level, pos);
    }

    private static void sparkle(ServerLevel level, BlockPos pos) {
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + .5, pos.getY() + .3, pos.getZ() + .5,
                8, .24, .17, .24, .01);
    }

    String status(Session session) {
        Run run = session.run;
        if (run == null) return "尚未发布合令";
        String phase = run.finished ? "已结束" : run.paused ? "暂停" : "第 " + (run.stage + 1)
                + "/" + run.stages.size() + " 段";
        if (run.tactic == SignalTactic.RESERVE && run.stage == 1) {
            phase += " · 补位 " + name(session, run.pressuredPost);
        }
        if (run.tactic == SignalTactic.CAPTURE) phase += " · 共用目标 " + run.objective.toShortString();
        return run.tactic.label + " · " + phase + "\n" + run.note;
    }

    void detach(Session session, String squad, String reason) {
        Run run = session.run;
        if (run == null || run.finished || !run.members.containsKey(squad) || !run.detached.add(squad)) return;
        run.stableSince = -1;
        if (run.tactic == SignalTactic.FALLBACK && run.stage < run.stages.size() - 1
                && squad.equals(run.squads.getFirst())) {
            tell(session.player, "殿后队：" + reason + "。已经安排的撤离批次继续。");
            return;
        }
        if (run.tactic == SignalTactic.CAPTURE || run.tactic == SignalTactic.VOLLEY && run.stage == 0
                || run.tactic == SignalTactic.LEAPFROG && run.stage < 2) {
            pause(session, run, name(session, squad) + "：" + reason + "。合令已暂停，另一队保留当前命令。");
            return;
        }
        if (run.stage + 1 == run.stages.size() && !run.paused) {
            run.note = name(session, squad) + "：" + reason + "。其他队继续当前阶段。";
            tell(session.player, run.note);
            return;
        }
        run.paused = true;
        List<String> other = run.squads.stream().filter(id -> !run.detached.contains(id)).toList();
        run.note = name(session, squad) + "：" + reason + "。"
                + (other.isEmpty() ? "没有其他队等待。" : "等待确认 " + names(session, other) + " 是否继续后续阶段，已发出的军令继续。");
        tell(session.player, run.note);
    }

    void resume(Session session) {
        Run run = session.run;
        if (run == null || !run.paused || run.finished) throw problem("没有待继续的合令");
        boolean guardDetached = run.detached.contains(run.squads.getFirst());
        boolean prerequisiteDetached = switch (run.tactic) {
            case CAPTURE -> !run.detached.isEmpty();
            case GUARD_ADVANCE -> run.stage == 0 && guardDetached;
            case VOLLEY -> run.stage == 0 && !run.detached.isEmpty();
            case LEAPFROG -> run.stage < 2 && !run.detached.isEmpty();
            case RELIEF -> run.stage < 2 && !run.detached.isEmpty();
            case RESERVE -> run.stage == 0 && !run.detached.isEmpty();
            default -> false;
        };
        if (prerequisiteDetached) {
            if (run.tactic == SignalTactic.VOLLEY) releaseVolleyRoles(session, run);
            finish(session, run, "关键队伍已解除后续，计划结束。其余队继续执行已下达的命令。");
            return;
        }
        run.paused = false;
        run.stableSince = -1;
        if (run.reserveWatching && run.stage == 0) run.pressuredPost = null;
        run.deadline = session.level.getGameTime() + STAGE_TICKS;
        run.note = "已确认继续，重新核对尚未脱离的队伍";
        tell(session.player, run.note);
    }

    void end(Session session) {
        Run run = session.run;
        if (run == null || run.finished) return;
        if (run.tactic == SignalTactic.VOLLEY) releaseVolleyRoles(session, run);
        finish(session, run, "已结束后续计划，已经下达的有限期命令仍然有效");
    }

    private static void finish(Session session, Run run, String message) {
        run.finished = true;
        run.note = message;
        tell(session.player, run.tactic.label + " · " + message);
    }

    private void progress(Session session) {
        Run run = session.run;
        if (run == null || run.paused || run.finished) return;
        long now = session.level.getGameTime();
        if (run.tactic == SignalTactic.RESERVE && run.stage == 0 && run.reserveWatching) {
            watchReservePosts(session, run, now);
            return;
        }
        if (run.tactic == SignalTactic.VOLLEY && run.stage == 0) {
            watchVolley(session, run, now);
            return;
        }
        List<String> waiting = new ArrayList<>();
        List<String> pressured = new ArrayList<>();
        List<String> required = new ArrayList<>();
        for (var leg : run.active) {
            if (run.tactic == SignalTactic.FALLBACK && run.stage == 0 && leg.squad().equals(run.squads.getFirst())) continue;
            if (!run.detached.contains(leg.squad())) required.add(leg.squad());
        }
        if (run.tactic == SignalTactic.RELIEF && run.stage == 1) {
            String guard = run.squads.getFirst();
            if (!run.detached.contains(guard) && !required.contains(guard)) required.add(guard);
        }
        boolean steadyHold = false;
        for (String squad : required) {
            boolean checkPressure = run.tactic.requiresSteadyHold(run.stage, run.squads.indexOf(squad));
            steadyHold |= checkPressure;
            switch (report(session, run, squad, checkPressure)) {
                case UNAVAILABLE -> {
                    pauseUnavailable(session, run, squad);
                    return;
                }
                case OUT_OF_POSITION -> waiting.add(squad);
                case UNDER_PRESSURE -> pressured.add(squad);
                case READY -> { }
            }
        }
        boolean capturing = run.tactic == SignalTactic.CAPTURE && run.stage == 1;
        String objectiveBlocker = capturing ? captureBlocker(session, run) : null;
        if (!waiting.isEmpty() || !pressured.isEmpty() || objectiveBlocker != null) {
            run.stableSince = -1;
            List<String> blockers = new ArrayList<>(3);
            if (!waiting.isEmpty()) blockers.add("等待到位：" + names(session, waiting));
            if (!pressured.isEmpty()) blockers.add("守点受压：" + names(session, pressured) + " 在岗受击或交战");
            if (objectiveBlocker != null) blockers.add(objectiveBlocker);
            run.note = String.join(" · ", blockers);
            if (now >= run.deadline) {
                if (capturing) regroupCapture(session, run, run.note);
                else pause(session, run, "等待超时 · " + run.note);
            }
            return;
        }
        if (run.stableSince < 0) {
            run.stableSince = now;
            run.note = capturing ? "两侧到位，正在确认共同目标已站稳"
                    : steadyHold ? "队员已到位，正在确认持续稳守" : "已收到本段到位回执";
            tell(session.player, run.note);
            return;
        }
        if (now - run.stableSince < (steadyHold ? STEADY_HOLD_TICKS : STABLE_TICKS)) return;
        if (run.tactic == SignalTactic.RESERVE && run.stage == 0) {
            run.reserveWatching = true;
            run.deadline = now + STAGE_TICKS;
            run.note = "两处守点已就位，第三队等待补位（观察 30 秒）";
            tell(session.player, run.note);
            return;
        }
        int next = run.stage + 1;
        while (next < run.stages.size() && fullyDetached(run, next)) next++;
        if (next >= run.stages.size()) {
            if (capturing) {
                sparkle(session.level, run.objective);
                finish(session, run, "夺点完成，两队继续守住共用目标");
            } else {
                finish(session, run, "本轮已完成。各队最后收到的命令继续生效");
            }
            return;
        }
        advance(session, run, next, run.tactic == SignalTactic.CAPTURE ? "两队准备就绪，同时前往共用目标的两侧"
                : run.tactic == SignalTactic.FALLBACK && next == run.stages.size() - 1 ? "撤离队已到达，殿后队现在撤回"
                : run.tactic == SignalTactic.VOLLEY && next == 2 ? "弓手已撤出，盾队撤回"
                : run.tactic == SignalTactic.LEAPFROG && next == 2 ? "第二队已站稳接过掩护，第一队前移"
                : "合令放行 · 第 " + (next + 1) + " 段");
    }

    private void watchVolley(Session session, Run run, long now) {
        String shields = run.squads.getFirst();
        String archers = run.squads.getLast();
        for (String squad : run.squads) {
            if (report(session, run, squad, false) == Report.UNAVAILABLE) {
                pauseUnavailable(session, run, squad);
                return;
            }
        }
        boolean anyShield = run.members.get(shields).stream().map(member -> body(session, shields, member))
                .filter(Objects::nonNull).anyMatch(npc -> npc.getOffhandItem().is(Items.SHIELD)
                        || npc.getMainHandItem().is(Items.SHIELD));
        boolean anyArmed = run.members.get(archers).stream().map(member -> body(session, archers, member))
                .anyMatch(npc -> hasRangedWeapon(npc) && hasArrows(npc));
        if (!anyShield || !anyArmed) {
            advance(session, run, 1, anyShield ? "弓队已无可用弹药或武器，弓队先撤，盾队继续掩护"
                    : "盾队已无可用盾牌，弓队优先撤回");
            return;
        }
        if (now >= run.deadline) {
            releaseVolleyRoles(session, run);
            finish(session, run, "对射时限已到，两队转为原地驻守");
            return;
        }
        run.note = !shieldUp(session, run) ? name(session, shields) + " 尚未举盾就位"
                : session.war != null ? "盾队已举盾，弓队在阵位对有权交战的目标还击"
                : volleyThreat(session, run) == null ? "盾队已举盾，弓队等待实际来箭"
                : "盾队保持举盾，弓队就位后对来箭怪物还击";
    }

    private boolean shieldUp(Session session, Run run) {
        String squad = run.squads.getFirst();
        for (Member member : run.members.get(squad)) {
            NpcBase npc = body(session, squad, member);
            Order order = orders.get(member.body());
            if (session.war != null && npc != null && npc.isBlocking() && npc.getUseItem().is(Items.SHIELD)) return true;
            if (npc != null && order != null && order.nearShieldPost(npc)
                    && npc.isBlocking() && npc.getUseItem().is(Items.SHIELD)) return true;
        }
        return false;
    }

    private static Mob volleyThreat(Session session, Run run) {
        if (run.volleyShooter == null || session.level.getGameTime() - run.volleyShotAt > RETURN_FIRE_MEMORY) return null;
        return session.level.getEntity(run.volleyShooter) instanceof Mob mob && mob.isAlive() ? mob : null;
    }

    private void releaseVolleyRoles(Session session, Run run) {
        for (String squad : run.squads) {
            if (run.detached.contains(squad)) continue;
            if (session.war != null) {
                var receipt = run.receipts.get(squad);
                if (receipt == null || !session.war.stillLatest(squad, receipt)
                        || receipt.action() != Action.SHIELD && receipt.action() != Action.RETURN_FIRE) continue;
                try {
                    session.war.prepare(squad, Action.HOLD, run.assignments.get(squad).goal, false, null).issue();
                } catch (IllegalArgumentException failure) {
                    tell(session.player, name(session, squad) + "未收到驻守替换令：" + failure.getMessage());
                }
                continue;
            }
            for (Member member : run.members.get(squad)) {
                orders.computeIfPresent(member.body(), (id, order) -> order.player() == session.player
                        && (order.action() == Action.SHIELD || order.returningFire())
                        ? new Order(order.player(), order.principal(), order.squad(), order.character(), Action.HOLD,
                        order.station(), order.anchor(), null, order.expires(), order.evidence()) : order);
            }
        }
    }

    public static void noteIncomingArrow(NpcBase victim, DamageSource source) {
        if (!(source.getDirectEntity() instanceof AbstractArrow) || !(source.getEntity() instanceof Mob attacker)
                || attacker.getType().getCategory() != MobCategory.MONSTER || victim.isCombatAlly(attacker)
                || !victim.isAlive() || !attacker.isAlive()) return;
        Order order = current(victim);
        if (order == null || order.action() != Action.SHIELD && !order.returningFire()) return;
        SquadSignals system = WORLDS.get(order.player().level().getServer());
        Session session = system.sessions.get(order.player().getUUID());
        Run run = session == null ? null : session.run;
        if (run != null && run.tactic == SignalTactic.VOLLEY && run.stage == 0 && !run.paused && !run.finished) {
            run.volleyShooter = attacker.getUUID();
            run.volleyShotAt = session.level.getGameTime();
        }
    }

    public static LivingEntity returnFireTarget(NpcBase npc) {
        Order order = current(npc);
        if (order == null || !order.returningFire() || !order.arrived(npc) || !hasRangedWeapon(npc) || !hasArrows(npc)) return null;
        SquadSignals system = WORLDS.get(order.player().level().getServer());
        Session session = system.sessions.get(order.player().getUUID());
        Run run = session == null ? null : session.run;
        if (run == null || run.tactic != SignalTactic.VOLLEY || run.stage != 0 || run.paused || run.finished
                || !system.shieldUp(session, run)) return null;
        Mob shooter = volleyThreat(session, run);
        return shooter != null && !npc.isCombatAlly(shooter) && npc.distanceToSqr(shooter) <= 16 * 16
                && NpcCombatGoal.allowedByEncounter(npc, shooter, true) ? shooter : null;
    }

    private static String captureBlocker(Session session, Run run) {
        BlockPos center = run.objective;
        if (!validPoint(session.level, center)) return "共用目标受阻或未加载";
        for (int dx : new int[]{-CAPTURE_RADIUS, CAPTURE_RADIUS}) {
            for (int dz : new int[]{-CAPTURE_RADIUS, CAPTURE_RADIUS}) {
                if (!session.level.hasChunkAt(center.offset(dx, 0, dz))) return "共用目标附近尚未加载";
            }
        }
        boolean hasMonster = !session.level.getEntitiesOfClass(Mob.class, new AABB(center).inflate(CAPTURE_RADIUS, 2, CAPTURE_RADIUS),
                mob -> mob.isAlive() && !mob.isRemoved()
                        && Math.abs(mob.getY() - center.getY()) <= 2
                        && near(mob.position(), center, CAPTURE_RADIUS)
                        && (mob.getType().getCategory() == MobCategory.MONSTER
                        || session.war != null && mob instanceof NpcBase foe && run.squads.stream().anyMatch(squad ->
                        run.members.get(squad).stream().map(member -> body(session, squad, member))
                                .filter(Objects::nonNull).anyMatch(ally -> session.war.hostile(ally, foe))))).isEmpty();
        return hasMonster ? (session.war == null ? "共用目标仍有怪物" : "共用目标仍有敌对单位") : null;
    }

    private void regroupCapture(Session session, Run run, String reason) {
        try {
            startStage(session, run, 0, prepareStage(session, run, 0));
            pause(session, run, "夺点超时 · " + reason + "。两队返回准备点，等你决定是否重试。");
        } catch (IllegalArgumentException failure) {
            pause(session, run, "夺点超时 · " + reason + "；无法重新集结：" + failure.getMessage());
        }
    }

    private Report report(Session session, Run run, String squad, boolean checkPressure) {
        if (session.war != null) return warReport(session, run, squad, checkPressure);
        Report result = Report.READY;
        for (Member member : run.members.get(squad)) {
            NpcBase npc = body(session, squad, member);
            Order order = orders.get(member.body());
            if (npc == null || order == null || !order.squad().equals(squad)
                    || !proofStillValid(session, npc, member.proofs(), order.action())) return Report.UNAVAILABLE;
            if (!order.arrived(npc) || run.tactic == SignalTactic.CAPTURE
                    && !validPoint(session.level, order.station())) {
                result = Report.OUT_OF_POSITION;
            } else if (checkPressure && result == Report.READY
                    && (npc.hurtTime > 0 || npc.getTarget() != null && npc.getTarget().isAlive())) {
                result = Report.UNDER_PRESSURE;
            }
        }
        return result;
    }

    private Report warReport(Session session, Run run, String squad, boolean checkPressure) {
        var receipt = run.receipts.get(squad);
        if (receipt == null || !session.war.stillLatest(squad, receipt)) return Report.UNAVAILABLE;
        var reports = session.war.reports(squad, receipt);
        boolean waiting = false;
        boolean pressured = false;
        for (Member member : run.members.get(squad)) {
            var npc = body(session, squad, member);
            if (npc == null) return Report.UNAVAILABLE;
            var report = reports.stream().filter(row -> row.body().equals(member.body())).findFirst().orElse(null);
            if (report != null && report.readiness() == MilitaryFlagControl.Readiness.REVIEW) {
                return Report.UNAVAILABLE;
            }
            boolean engaging = report != null && report.readiness() == MilitaryFlagControl.Readiness.FIGHTING;
            boolean holding = report != null && report.readiness() == MilitaryFlagControl.Readiness.AT_POST;
            if (!holding && !engaging) waiting = true;
            else if (checkPressure && (engaging || npc.hurtTime > 0)) pressured = true;
        }
        return waiting ? Report.OUT_OF_POSITION : pressured ? Report.UNDER_PRESSURE : Report.READY;
    }

    private static void pauseUnavailable(Session session, Run run, String squad) {
        pause(session, run, name(session, squad) + " 有成员离场或授权失效，尚未发出的阶段已暂停");
    }

    private void watchReservePosts(Session session, Run run, long now) {
        List<String> pressured = new ArrayList<>(2);
        for (int role = 0; role < run.squads.size(); role++) {
            String squad = run.squads.get(role);
            Report report = report(session, run, squad, true);
            if (report == Report.UNAVAILABLE) {
                pauseUnavailable(session, run, squad);
                return;
            }
            if (report == Report.READY) continue;
            if (role == 2) {
                run.pressuredPost = null;
                run.note = "第三队未就绪，暂不补位";
                if (now >= run.deadline) pause(session, run, "观察结束 · " + run.note);
                return;
            }
            pressured.add(squad);
        }
        if (pressured.size() != 1) {
            run.pressuredPost = null;
            run.note = pressured.isEmpty() ? "两处守点稳定，第三队原地待命"
                    : "两处守点同时告急，第三队原地待命，可用白旗接管";
            if (now >= run.deadline) {
                if (pressured.isEmpty()) finish(session, run, "观察结束，第三队未投入，各队继续坚守");
                else pause(session, run, "观察结束 · " + run.note);
            }
            return;
        }
        String squad = pressured.getFirst();
        if (!squad.equals(run.pressuredPost)) {
            run.pressuredPost = squad;
            run.pressureSince = now;
        }
        run.note = name(session, squad) + " 的守点告急，正在确认是否持续";
        if (now - run.pressureSince >= RESERVE_PRESSURE_TICKS) {
            run.reserveDestination = run.assignments.get(squad).goal;
            advance(session, run, 1, "第三队前往 " + name(session, squad) + " 的守点补位");
        } else if (now >= run.deadline) {
            pause(session, run, "观察结束 · " + run.note);
        }
    }

    private void advance(Session session, Run run, int next, String message) {
        try {
            startStage(session, run, next, prepareStage(session, run, next));
            if (run.tactic == SignalTactic.RESERVE) sparkle(session.level, run.reserveDestination);
            tell(session.player, message);
        } catch (IllegalArgumentException failure) {
            pause(session, run, failure.getMessage());
        }
    }

    private static boolean fullyDetached(Run run, int stage) {
        return run.stages.get(stage).stream().allMatch(leg -> run.detached.contains(run.squads.get(leg.squad())));
    }

    private static void pause(Session session, Run run, String reason) {
        run.paused = true;
        run.note = reason;
        tell(session.player, reason);
    }

    void tick() {
        for (Session session : List.copyOf(sessions.values())) {
            if (!session.valid() || session.level.getGameTime() - session.touched > 12000) {
                discard(session.player.getUUID());
                continue;
            }
            progress(session);
        }
        orders.entrySet().removeIf(entry -> {
            Order order = entry.getValue();
            Session session = sessions.get(order.player().getUUID());
            if (session == null || session.level.getGameTime() >= order.expires()) return true;
            var entity = session.level.getEntity(entry.getKey());
            if (!(entity instanceof NpcBase npc) || !npc.isAlive()
                    || !npc.getCharacterId().equals(order.character()) || !npc.isOwnedBy(order.player().getUUID())
                    || !CommandGroupAttachments.get(order.player()).hasMember(order.character())
                    || !CommandGroupAttachments.get(order.player()).squadOf(order.character()).equals(order.squad())) return true;
            return !proofStillValid(session, npc, order.evidence(), order.action());
        });
    }

    void discard(UUID player) {
        sessions.remove(player);
        orders.values().removeIf(order -> order.player().getUUID().equals(player));
    }

    static void stop(MinecraftServer server) {
        WORLDS.remove(server);
    }

    static void tick(MinecraftServer server) {
        SquadSignals signals = WORLDS.get(server);
        if (signals != null && server.overworld().getGameTime() % 5 == 0) signals.tick();
    }

    static void logout(ServerPlayer player) {
        SquadSignals signals = WORLDS.get(player.level().getServer());
        if (signals != null) signals.discard(player.getUUID());
    }

    public static Order current(NpcBase npc) {
        if (!(npc.level() instanceof ServerLevel level)) return null;
        SquadSignals system = WORLDS.get(level.getServer());
        if (system == null) return null;
        Order order = system.orders.get(npc.getUUID());
        return order != null && level.getGameTime() < order.expires() && order.player().isAlive()
                && order.player().level() == level && order.character().equals(npc.getCharacterId())
                && !MilitaryFlagControl.mobilized(npc) ? order : null;
    }

    public static void manual(ServerPlayer player, NpcBase npc) {
        SquadSignals system = WORLDS.get(player.level().getServer());
        if (system == null) return;
        var order = system.orders.get(npc.getUUID());
        if (order == null || order.player() != player) return;
        system.orders.remove(npc.getUUID());
        var session = system.sessions.get(player.getUUID());
        if (session != null) system.detach(session, order.squad(), "收到单独命令");
    }
}
