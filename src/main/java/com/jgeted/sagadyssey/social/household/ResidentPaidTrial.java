package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.core.structure.NaturalVillageBuilding;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLayout;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLifeData;
import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.brain.execution.NpcEntityExecutionContext;
import com.jgeted.sagadyssey.npc.brain.fieldwork.*;
import com.jgeted.sagadyssey.npc.entity.NpcAction;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcSchedulePlanner;
import com.jgeted.sagadyssey.social.life.NpcWorkAuthority;
import com.jgeted.sagadyssey.social.needs.SupplyFlowData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData;
import com.jgeted.sagadyssey.worldsim.rights.*;
import com.jgeted.sagadyssey.worldsim.transfer.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** One authorized log, followed by one physical exchange before permanent admission. */
public final class ResidentPaidTrial {
    static final String KEY = "PaidTrial";
    private static final ItemFingerprint LOG = new ItemFingerprint("minecraft:oak_log", 0);
    private static final ItemFingerprint FOOD = new ItemFingerprint("minecraft:carrot", 0);
    private static final String LOG_KEY = "minecraft:oak_log#0";

    private ResidentPaidTrial() {}

    static CompoundTag book(ServerLevel level, BlockPos log, long now) {
        var trial = new CompoundTag();
        trial.putLong("Booked", now);
        trial.putLong("Target", log.asLong());
        trial.putString("Expected", NbtUtils.writeBlockState(level.getBlockState(log)).toString());
        return trial;
    }

    static void validate(CompoundTag application, NaturalVillageBuilding destination, ResidentIntroduction introduction) {
        var trial = application.getCompoundOrEmpty(KEY);
        long booked = trial.getLongOr("Booked", -1);
        long paid = trial.getLongOr("PaidAt", -1);
        var point = BlockPos.of(trial.getLongOr("Target", 0));
        if (introduction == null || introduction.admissionAt() != booked || booked < 0
                || application.contains(ResidentWorkTrial.KEY) || trial.getIntOr("Attempt", 0) < 0
                || trial.getStringOr("Expected", "").isBlank() || !trial.contains("Target")
                || !ResidentWorkMigrationData.inZone(point, destination)
                || trial.contains("PaidAt") && (paid < application.getLongOr("Departed", Long.MAX_VALUE)
                    || paid >= application.getLongOr("Deadline", -1) || trial.contains("Submitted")
                    || !trial.read("Payment", UUIDUtil.CODEC).orElseThrow().equals(paymentId(
                            application.read("Id", UUIDUtil.CODEC).orElseThrow(), trial.getIntOr("Attempt", 0))))
                || "DONE".equals(application.getStringOr("State", "")) && paid < 0) {
            throw new IllegalArgumentException("paid trial does not match resident application");
        }
    }

    static boolean targetMatches(ServerLevel level, CompoundTag trial) {
        var target = BlockPos.of(trial.getLongOr("Target", 0));
        if (!level.hasChunkAt(target)) return false;
        var state = level.getBlockState(target);
        return state.is(Blocks.OAK_LOG) && NbtUtils.writeBlockState(state).toString().equals(trial.getStringOr("Expected", ""));
    }

    static boolean ownsPendingLog(Map<String, Integer> cargo) {
        return cargo.equals(Map.of(LOG_KEY, 1));
    }

    static Optional<FieldworkActionReceipt> cutReceipt(FieldworkData fieldwork, CompoundTag application, UUID body,
                                                        NaturalVillageBuilding destination) {
        var operation = cut(application, body, destination);
        return fieldwork.receipt(operation.key()).filter(receipt -> receipt.action().equals(operation)
                && receipt.inventoryDeltas().stream().anyMatch(delta -> LOG_KEY.equals(delta.fingerprint()) && delta.quantity() == 1));
    }

    static boolean tick(NpcBase worker, CompoundTag application, NaturalVillageBuilding destination,
                        ResidentWorkMigrationData migrations, Runnable dirty) {
        var trial = application.getCompoundOrEmpty(KEY);
        if (trial.contains("PaidAt")) return false;
        if (!(worker.level() instanceof ServerLevel level) || !worker.isAlive() || worker.getTarget() != null
                || worker.getCommand() != NpcCommand.WORK || worker.isSleeping() || !NpcSchedulePlanner.allowsWork(worker)) {
            worker.getNavigation().stop();
            return true;
        }
        var server = level.getServer();
        long now = level.getGameTime();
        boolean walking = application.getStringOr("State", "").equals("WALKING");
        if (now >= application.getLongOr("Deadline", -1)
                || !destination.dimension().equals(level.dimension().identifier().toString())) {
            worker.getNavigation().stop();
            return true;
        }
        var introduction = ResidentIntroduction.read(application);
        var source = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Source"));
        var work = NpcLifeData.get(server).record(worker.getCharacterId());
        var household = HouseholdData.get(server).forMember(worker.getCharacterId());
        var region = NaturalVillageEconomyData.existing(server);
        var destinationRegion = region == null ? null : region.row(destination.buildingKey());
        if (introduction == null || introduction.blocker(server, source, destination) != null
                || work == null || work.authority() != NpcWorkAuthority.NONE || household == null
                || !household.id().equals(NaturalVillageLifeData.home(source))
                || destinationRegion != null && !destinationRegion.getStringOr("Phase", "").equals("NEAR")) {
            worker.getNavigation().stop();
            return true;
        }
        var target = BlockPos.of(trial.getLongOr("Target", 0));
        var fieldwork = FieldworkData.get(server);
        if (cutReceipt(fieldwork, application, worker.getUUID(), destination).isEmpty()) {
            if (!walking || !targetMatches(level, trial)) {
                worker.getNavigation().stop();
                return true;
            }
            if (!FieldworkRoutes.closeEnough(worker, target)) {
                walk(worker, target);
                return true;
            }
            worker.getNavigation().stop();
            if (worker.tickCount % 20 != 0 || !migrations.canPerformPaidTrial(server, application)) return true;
            var operation = cut(application, worker.getUUID(), destination);
            var targetIntent = new FieldworkTarget(target, FieldworkAction.Operation.CHOP,
                    level.getBlockState(target), Blocks.AIR.defaultBlockState(), null, null);
            var reservations = NpcBrainRuntime.reservations(server);
            if (!reservations.acquire(FieldworkWorldMutation.key(operation), operation.planId(), worker.getUUID(), now, now + 20).acquired())
                return true;
            try {
                var mutation = new FieldworkWorldMutation(new NpcEntityExecutionContext(worker, level), operation,
                        targetIntent.params(destination.dimension()), now);
                if (mutation.preview().inventoryDeltas().stream().noneMatch(delta -> LOG_KEY.equals(delta.fingerprint()) && delta.quantity() == 1))
                    return true;
                var result = FieldworkCommitService.commit(fieldwork, operation, now, (ignored, time) -> mutation);
                if (result.status() == FieldworkCommitService.Status.COMMITTED) {
                    mutation.notifyCommitted();
                    worker.playAction(NpcAction.CHOP, 20);
                }
            } finally {
                reservations.releasePlan(operation.planId());
            }
            return true;
        }
        BlockPos pantry = NaturalVillageLayout.at(destination, NaturalVillageLayout.PANTRY);
        if (!FieldworkRoutes.closeEnough(worker, pantry)) {
            walk(worker, pantry);
            return true;
        }
        worker.getNavigation().stop();
        if (worker.tickCount % 20 == 0)
            settle(level, worker, application, destination, fieldwork, now, dirty);
        return true;
    }

    public static boolean authorizedCut(NpcBase worker, FieldworkAction action, long now) {
        var data = ResidentWorkMigrationData.existing(MinecraftApi.server(worker));
        var application = data == null ? null : data.application(worker.getCharacterId());
        if (application == null || !application.contains(KEY) || !application.contains("Departed")
                || !"WALKING".equals(application.getStringOr("State", "")) || now >= application.getLongOr("Deadline", -1))
            return false;
        var trial = application.getCompoundOrEmpty(KEY);
        var destination = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Destination"));
        return !trial.contains("PaidAt") && action.equals(cut(application, worker.getUUID(), destination));
    }

    private static FieldworkAction cut(CompoundTag application, UUID body, NaturalVillageBuilding destination) {
        var trial = application.getCompoundOrEmpty(KEY);
        UUID id = application.read("Id", UUIDUtil.CODEC).orElseThrow();
        return new FieldworkAction(ContainerIds.named("resident-paid-trial-cut:" + id), body, 0,
                destination.dimension(), BlockPos.of(trial.getLongOr("Target", 0)), FieldworkAction.Operation.CHOP,
                trial.getStringOr("Expected", ""));
    }

    private static void walk(NpcBase npc, BlockPos target) {
        if (npc.tickCount % 20 != 0) return;
        if (npc.blockPosition().distSqr(target) > 144) {
            FieldworkRoutes.move(npc, target);
        } else {
            var route = FieldworkRoutes.plan(npc, target, false, true);
            if (route != null) FieldworkRoutes.move(npc, route.stand());
        }
    }

    private static void settle(ServerLevel level, NpcBase worker, CompoundTag application, NaturalVillageBuilding destination,
                               FieldworkData fieldwork, long now, Runnable dirty) {
        var server = level.getServer();
        var trial = application.getCompoundOrEmpty(KEY);
        UUID id = application.read("Id", UUIDUtil.CODEC).orElseThrow();
        UUID pantry = NaturalVillageEconomyData.storeId(destination, 1);
        UUID bag = ContainerIds.npcPersonal(worker.getCharacterId());
        var actor = SubjectRef.character(worker.getCharacterId());
        var owner = SubjectRef.household(NaturalVillageLifeData.home(destination));
        var rights = RightsStateData.get(server);
        var ledger = TransferLedgerData.get(server);
        var legs = List.of(new TransferLeg(bag, pantry, LOG, 1), new TransferLeg(pantry, bag, FOOD, 2));
        int attempt = trial.getIntOr("Attempt", 0);
        UUID payment = paymentId(id, attempt);
        var receipt = ledger.receipt(payment);
        if (receipt == null) {
            // A missing result for a previously submitted transaction is ambiguous.
            if (trial.contains("Submitted") || now < trial.getLongOr("RetryAt", 0)) return;
            var store = SupplyFlowData.get(server).pointOrNull(pantry);
            if (store == null || !store.owner().equals(owner) || !store.dimension().equals(destination.dimension())
                    || !store.position().equals(NaturalVillageLayout.at(destination, NaturalVillageLayout.PANTRY))) return;
            var container = SupplyFlowService.container(server, store);
            if (container == null || rights.context(bag) == null || rights.context(pantry) == null
                    || !rights.context(bag).defaultBeneficialOwner().equals(actor)
                    || SupplyFlowService.available(server, store, owner, FOOD, now) < 6
                    || !ownsPendingLog(fieldwork.pendingCargo(worker.getUUID()))) return;
            var request = new TransferRequest(payment, actor, TransferIntent.PAYMENT, legs,
                    List.of(new ExpectedRevision(bag, rights.context(bag).revision()),
                            new ExpectedRevision(pantry, rights.context(pantry).revision())),
                    "resident-paid-trial:" + id, now, Map.of(pantry, owner));
            trial.putBoolean("Submitted", true);
            dirty.run();
            receipt = new TransferService(rights, ledger).submit(request, Map.of(
                    bag, new TransferEndpoint(bag, worker.getPersonalInventory()),
                    pantry, new TransferEndpoint(pantry, container)), now);
        }
        if (!receipt.successful()) {
            trial.remove("Submitted");
            trial.putInt("Attempt", Math.incrementExact(attempt));
            trial.putLong("RetryAt", now + 100);
            dirty.run();
            return;
        }
        var identity = ledger.requestIdentity(payment);
        if (identity == null || !receipt.lawful()) return;
        var request = TransferRequest.fromIdentity(payment, identity, receipt.completedAt());
        if (request.intent() != TransferIntent.PAYMENT || !request.initiatedBy().equals(actor) || !request.legs().equals(legs)
                || !request.sourceAuthorities().equals(Map.of(pantry, owner)) || !request.authority().equals("resident-paid-trial:" + id))
            return;
        fieldwork.delivered(new FieldworkCargo.Delivery(payment, worker.getUUID(), LOG_KEY, 1, receipt.completedAt()));
        trial.remove("Submitted");
        trial.remove("RetryAt");
        trial.putLong("PaidAt", receipt.completedAt());
        trial.store("Payment", UUIDUtil.CODEC, payment);
        dirty.run();
    }

    static boolean readyForAdmission(FieldworkData fieldwork, CompoundTag application, NaturalVillageBuilding destination,
                                     UUID body, long now) {
        var trial = application.getCompoundOrEmpty(KEY);
        long paidAt = trial.getLongOr("PaidAt", -1);
        var payment = trial.read("Payment", UUIDUtil.CODEC).orElse(null);
        return payment != null && paidAt >= 0 && paidAt < now && cutReceipt(fieldwork, application, body, destination).isPresent()
                && fieldwork.hasDelivery(new FieldworkCargo.Delivery(payment, body, LOG_KEY, 1, paidAt));
    }

    private static UUID paymentId(UUID application, int attempt) {
        return ContainerIds.named("resident-paid-trial:" + application + ":" + attempt);
    }
}
