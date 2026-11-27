package com.jgeted.sagadyssey.social.war.adapter.minecraft;

import com.jgeted.sagadyssey.npc.command.flag.MilitaryFlagControl;
import com.jgeted.sagadyssey.npc.command.flag.SignalTactic;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.war.api.WarCommand;
import com.jgeted.sagadyssey.social.war.api.WarIntent;
import com.jgeted.sagadyssey.social.war.api.WarKey;
import com.jgeted.sagadyssey.social.war.api.WarMilitiaRequest;
import com.jgeted.sagadyssey.social.war.application.WarCommandService;
import com.jgeted.sagadyssey.social.war.application.WarDispatchService;
import com.jgeted.sagadyssey.social.war.domain.WarMobilization;
import com.jgeted.sagadyssey.social.war.domain.WarUnit;
import com.jgeted.sagadyssey.social.war.feature.command.InitialWarDefinitions;
import com.jgeted.sagadyssey.worldsim.transfer.ItemLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Local flag transport for the same units, orders and reports used by the war map. */
final class WarFlagOrders implements MilitaryFlagControl {

    static void bind(net.minecraft.server.MinecraftServer server) {
        MilitaryFlagControl.bind(server, new Provider() {
            @Override public Optional<MilitaryFlagControl> forPlayer(ServerPlayer player) { return WarFlagOrders.forPlayer(player).map(flags -> flags); }
            @Override public boolean mobilized(NpcBase npc) { return WarFlagOrders.mobilized(npc); }
            @Override public boolean shieldRaised(NpcBase npc) {
                var level = (ServerLevel) npc.level();
                return WarServerEvents.existing(level.getServer()).flatMap(WarServerRuntime::field)
                        .map(field -> field.flagShieldRaised(npc)).orElse(false);
            }
        });
    }

    private final ServerPlayer player;
    private final UUID actor;
    private final WarServerRuntime core;

    private WarFlagOrders(ServerPlayer player, UUID actor, WarServerRuntime core) {
        this.player = player;
        this.actor = actor;
        this.core = core;
    }

    static Optional<WarFlagOrders> forPlayer(ServerPlayer player) {
        UUID actor = CharacterRegistry.currentId(player);
        if (actor == null) return Optional.empty();
        return WarServerEvents.existing(player.level().getServer())
                .filter(core -> core.session().isPresent() && core.mobilization().isPresent() && core.field().isPresent())
                .map(core -> new WarFlagOrders(player, actor, core))
                .filter(flags -> !flags.units().isEmpty());
    }

    static boolean mobilized(NpcBase npc) {
        if (!(npc.level() instanceof ServerLevel level)) return false;
        return WarServerEvents.existing(level.getServer()).flatMap(WarServerRuntime::mobilization)
                .flatMap(militia -> militia.activePerson(npc.getCharacterId())).isPresent();
    }

    @Override public List<Unit> units() {
        return core.session().orElseThrow().units().stream()
                .filter(unit -> core.permission(actor, unit.armyId()) == WarCommandService.Permission.ALLOWED)
                .map(unit -> new Unit(unit.id().toString(), name(unit.id().toString()), roster(unit.id()).size()))
                .filter(unit -> unit.count() > 0)
                .sorted(Comparator.comparing(Unit::name).thenComparing(Unit::id)).toList();
    }

    @Override public String name(String id) {
        if (id == null) return "未选兵团";
        var unit = parse(id);
        return WarMusterRuntime.existing(player.level().getServer())
                .flatMap(muster -> unit.flatMap(muster.book()::unit)).map(entry -> entry.name())
                .orElseGet(() -> unit.map(value -> "兵团 " + value.toString().substring(0, 8)).orElse(id));
    }

    @Override public String status(String id) {
        return parse(id).flatMap(core.session().orElseThrow()::unit)
                .filter(unit -> core.permission(actor, unit.armyId()) == WarCommandService.Permission.ALLOWED)
                .map(unit -> "已收军令 · " + unit.currentOrder()
                        .map(order -> InitialWarDefinitions.orderLabel(order.intent().kind())).orElse("待命")
                        + (unit.pendingOrders().isEmpty() ? "" : " · 送达中 " + unit.pendingOrders().size()))
                .orElse("请选择有权指挥的兵团");
    }

    @Override public String unitOf(NpcBase npc) {
        var militia = core.mobilization().orElseThrow();
        return militia.activePerson(npc.getCharacterId())
                .filter(row -> row.request().role() == WarMilitiaRequest.Role.COMBATANT)
                .filter(row -> core.permission(actor, row.request().armyId()) == WarCommandService.Permission.ALLOWED)
                .filter(row -> body(row).filter(npc::equals).isPresent())
                .map(row -> militia.fieldUnit(row.request()).toString())
                .orElseThrow(() -> new IllegalArgumentException("这名NPC不属于你有权指挥的在役兵团"));
    }

    @Override public List<NpcBase> visibleRoster(String id) {
        var unit = requireUnit(id);
        var rows = roster(unit.id());
        var bodies = rows.stream().map(this::body).flatMap(Optional::stream).toList();
        long now = player.level().getGameTime();
        if (bodies.isEmpty() || bodies.size() != rows.size()
                || rows.stream().anyMatch(row -> !core.servicePermits(row.request(), now))
                || bodies.stream().noneMatch(npc -> npc.distanceToSqr(player) <= 32 * 32 && npc.hasLineOfSight(player))) {
            throw new IllegalArgumentException(name(id) + "需要在役成员、同维度的身体以及能看见旗的现场接令者");
        }
        return bodies;
    }

    @Override public boolean stillMember(String id, NpcBase npc) {
        return parse(id).flatMap(core.session().orElseThrow()::unit)
                .filter(unit -> core.permission(actor, unit.armyId()) == WarCommandService.Permission.ALLOWED)
                .map(unit -> roster(unit.id()).stream().anyMatch(row -> row.request().characterId().equals(npc.getCharacterId())
                        && core.servicePermits(row.request(), player.level().getGameTime()) && body(row).filter(npc::equals).isPresent()))
                .orElse(false);
    }

    @Override public PreparedOrder prepare(String id, SignalTactic.Action action, BlockPos point, boolean file, BlockPos bearingPoint) {
        var unit = requireUnit(id);
        visibleRoster(id);
        if (core.field().orElseThrow().localRoute(actor, unit.armyId(), unit.id()).isEmpty()) {
            throw new IllegalArgumentException(name(id) + "缺少 32 格内的新近报告");
        }
        var dimension = WarKey.parse(player.level().dimension().identifier().toString());
        var target = new WarIntent.Position(dimension, point.getX(), point.getY(), point.getZ());
        var command = new WarCommand.IssueOrder(UUID.randomUUID(), core.session().orElseThrow().generation(), actor,
                unit.armyId(), unit.id(), unit.revision(), new WarIntent(kind(action, file), 1, target));
        return () -> issue(command, action, bearingPoint);
    }

    private Receipt issue(WarCommand.IssueOrder command, SignalTactic.Action action, BlockPos bearingPoint) {
        var field = core.field().orElseThrow();
        var result = field.dispatchLocalSignal(command);
        if (result.outcome() != WarDispatchService.Outcome.ACCEPTED) {
            throw new IllegalArgumentException(name(command.unitId().toString()) + "未受理：" + result.reason());
        }
        var transmission = result.record().orElseThrow();
        if (bearingPoint != null) field.setShieldBearing(command.unitId(), command.operationId(), bearingPoint);
        return new Receipt(command.operationId(), transmission.sequence(), action);
    }

    @Override public boolean stillLatest(String id, Receipt receipt) {
        return parse(id).flatMap(core.session().orElseThrow()::unit)
                .filter(unit -> core.permission(actor, unit.armyId()) == WarCommandService.Permission.ALLOWED)
                .filter(unit -> unit.lastIssuedSequence() == receipt.sequence())
                .filter(unit -> core.field().orElseThrow().problem(receipt.id()).isEmpty()).isPresent();
    }

    @Override public long sequence(String id) {
        return requireUnit(id).lastIssuedSequence();
    }

    @Override public List<Report> reports(String id, Receipt receipt) {
        var unit = requireUnit(id);
        long now = player.level().getGameTime();
        return core.field().orElseThrow().reports(actor, unit.armyId()).stream()
                .filter(row -> row.unit().equals(unit.id()) && row.order().filter(receipt.id()::equals).isPresent())
                .filter(row -> now >= row.observedAt() && now - row.observedAt() <= 40)
                .map(row -> new Report(row.body(), switch (row.state()) {
                    case HOLDING -> Readiness.AT_POST;
                    case ENGAGING -> Readiness.FIGHTING;
                    case REVIEW -> Readiness.REVIEW;
                    case REGROUPING -> receipt.action() == SignalTactic.Action.WITHDRAW
                            && row.reason().equals("PHYSICALLY_AT_RALLY_NO_PURSUIT") ? Readiness.AT_POST : Readiness.WAITING;
                    default -> Readiness.WAITING;
                })).toList();
    }

    @Override public boolean hostile(NpcBase ally, NpcBase other) {
        return core.field().orElseThrow().flagHostile(ally, other);
    }

    @Override public int merge(String receiving, String giving) {
        var target = requireUnit(receiving);
        var source = requireUnit(giving);
        visibleRoster(receiving);
        visibleRoster(giving);
        return core.mergeFieldUnits(actor, target.id(), source.id());
    }

    private WarUnit requireUnit(String id) {
        return parse(id).flatMap(core.session().orElseThrow()::unit)
                .filter(unit -> core.permission(actor, unit.armyId()) == WarCommandService.Permission.ALLOWED)
                .orElseThrow(() -> new IllegalArgumentException("请先选中有权指挥的在役兵团"));
    }

    private List<WarMobilization> roster(UUID id) {
        return core.mobilization().orElseThrow().activeUnit(id).stream()
                .filter(row -> row.request().role() == WarMilitiaRequest.Role.COMBATANT).toList();
    }

    private Optional<NpcBase> body(WarMobilization row) {
        var server = player.level().getServer();
        var characters = CharacterRegistryData.get(server);
        var binding = characters.bodyOf(row.request().characterId());
        if (binding == null) return Optional.empty();
        return ItemLocation.personal(row.request().characterId(), binding.entityId()).body(server, characters)
                .filter(npc -> npc.level() == player.level() && npc.isAlive());
    }

    private static Optional<UUID> parse(String id) {
        if (id == null) return Optional.empty();
        try { return Optional.of(UUID.fromString(id)); }
        catch (IllegalArgumentException invalid) { return Optional.empty(); }
    }

    private static WarKey kind(SignalTactic.Action action, boolean file) {
        return switch (action) {
            case MOVE -> file ? InitialWarDefinitions.FILE : InitialWarDefinitions.MOVE;
            case ADVANCE -> InitialWarDefinitions.ADVANCE;
            case HOLD -> InitialWarDefinitions.HOLD;
            case HIDE -> InitialWarDefinitions.HIDE;
            case RALLY -> InitialWarDefinitions.RALLY;
            case WITHDRAW -> InitialWarDefinitions.RETREAT;
            case FOLLOW -> InitialWarDefinitions.FOLLOW;
            case COVER -> InitialWarDefinitions.COVER;
            case SHIELD -> InitialWarDefinitions.SHIELD;
            case RETURN_FIRE -> InitialWarDefinitions.RETURN_FIRE;
        };
    }
}
