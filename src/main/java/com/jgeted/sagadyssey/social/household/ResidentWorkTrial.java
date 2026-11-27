package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.core.structure.NaturalVillageBuilding;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLayout;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLifeData;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkAction;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkData;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkDepositTaskExecutor;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/** The applicant demonstrates their craft at their already authorized workplace. */
record ResidentWorkTrial(long requestedAt, long observedAt, long verifiedAt, @Nullable UUID delivery) {
    static final String KEY = "WorkTrial";
    private static final ItemFingerprint LOG = new ItemFingerprint("minecraft:oak_log", 0);
    private static final String LOG_KEY = "minecraft:oak_log#0";

    ResidentWorkTrial {
        if (requestedAt < 0 || observedAt < -1 || verifiedAt < -1
                || (delivery == null) != (observedAt < 0)
                || observedAt >= 0 && observedAt <= requestedAt
                || verifiedAt >= 0 && (observedAt < 0 || verifiedAt < observedAt)) {
            throw new IllegalArgumentException("invalid resident work trial");
        }
    }

    @Nullable
    static ResidentWorkTrial read(CompoundTag application) {
        if (!application.contains(KEY)) return null;
        var tag = application.getCompoundOrEmpty(KEY);
        return new ResidentWorkTrial(tag.getLongOr("Requested", -1), tag.getLongOr("Observed", -2),
                tag.getLongOr("Verified", -2), tag.read("Delivery", UUIDUtil.CODEC).orElse(null));
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putLong("Requested", requestedAt);
        tag.putLong("Observed", observedAt);
        tag.putLong("Verified", verifiedAt);
        if (delivery != null) tag.store("Delivery", UUIDUtil.CODEC, delivery);
        return tag;
    }

    void validate(CompoundTag application, @Nullable ResidentIntroduction introduction) {
        long deadline = application.getLongOr("Deadline", -1);
        if (introduction == null || introduction.releaseAt() < 0 || requestedAt < introduction.releaseAt()
                || requestedAt >= deadline || observedAt >= deadline || verifiedAt >= deadline
                || introduction.admissionAt() >= 0 && (verifiedAt < 0 || verifiedAt > introduction.admissionAt())
                || application.contains("Departed") && verifiedAt < 0) {
            throw new IllegalArgumentException("trial does not match original introduction");
        }
    }

    static void invite(ServerPlayer guide, UUID person, NpcBase host) {
        var meeting = meeting(guide, person, host, true);
        if (meeting.trial() != null) return;
        var server = guide.level().getServer();
        var applicant = CharacterRegistryData.get(server).findLoadedNpc(server, person);
        var fieldwork = FieldworkData.get(server);
        if (applicant == null || !applicant.isAlive() || !applicant.hasWorkZone()
                || !applicant.level().dimension().identifier().toString().equals(meeting.source().dimension())
                || !applicant.getWorkZoneMin().equals(minimum(meeting.source()))
                || !applicant.getWorkZoneMax().equals(maximum(meeting.source()))
                || fieldwork.pendingDelivery(applicant.getUUID()).isPresent()
                || fieldwork.pendingCargo(applicant.getUUID()).getOrDefault(LOG_KEY, 0) > 0) {
            throw new IllegalStateException("原林工须在登记工区，先交清已有木材");
        }
        String blocker = meeting.data().guaranteeReadiness(server, person);
        if (blocker != null) throw new IllegalStateException(blocker);
        var storage = FieldworkDepositTaskExecutor.storageFor(applicant, fieldwork);
        if (storage == null || !storage.containerId().equals(NaturalVillageEconomyData.storeId(meeting.source(), 2))
                || !storage.owner().equals(SubjectRef.character(person)) || !SupplyFlowService.validOwner(server, storage)) {
            throw new IllegalStateException("试工需要原林工可用的登记木材仓");
        }
        meeting.data().updateTrial(person, null, new ResidentWorkTrial(meeting.now(), -1, -1, null));
    }

    static void inspect(ServerPlayer guide, UUID person, NpcBase applicant) {
        var meeting = meeting(guide, person, applicant, false);
        var trial = meeting.trial();
        if (trial == null) throw new IllegalStateException("请先向接纳户主约定试工");
        if (trial.observedAt() >= 0) return;
        var server = guide.level().getServer();
        var storagePosition = NaturalVillageLayout.at(meeting.source(), NaturalVillageLayout.WOOD);
        var stock = SupplyFlowData.get(server).point(NaturalVillageEconomyData.storeId(meeting.source(), 2));
        if (!ReligionService.interacting(guide, storagePosition) || !ReligionService.interacting(applicant, storagePosition)
                || !stock.position().equals(storagePosition) || !stock.dimension().equals(meeting.source().dimension())
                || !stock.owner().equals(SubjectRef.character(person)) || !SupplyFlowService.validOwner(server, stock)
                || SupplyFlowService.available(server, stock, stock.owner(), LOG, meeting.now()) < 1) {
            throw new IllegalStateException("请与原林工在他有权使用的原木仓核对实际成品");
        }
        var fieldwork = FieldworkData.get(server);
        var firstCut = fieldwork.receiptsFor(applicant.getUUID()).stream()
                .filter(receipt -> receipt.committedAt() > trial.requestedAt()
                        && receipt.action().operation() == FieldworkAction.Operation.CHOP && receipt.toolDamage() > 0
                        && receipt.action().dimension().equals(meeting.source().dimension())
                        && inZone(receipt.action().target(), meeting.source())
                        && receipt.inventoryDeltas().stream().anyMatch(delta -> delta.quantity() > 0 && LOG_KEY.equals(delta.fingerprint())))
                .mapToLong(receipt -> receipt.committedAt()).min().orElse(Long.MAX_VALUE);
        var ledger = TransferLedgerData.get(server);
        var deliveries = fieldwork.deliveriesFor(applicant.getUUID());
        var delivery = deliveries.stream().filter(fact -> fact.committedAt() >= firstCut && LOG_KEY.equals(fact.fingerprint()))
                .filter(fact -> actualDelivery(ledger, fact.transferId(), person, stock.containerId(), fact.quantity()))
                .findFirst().orElseThrow(() -> new IllegalStateException("还没有试工约定后的实际砍伐及原仓交付"));
        meeting.data().updateTrial(person, trial, new ResidentWorkTrial(trial.requestedAt(), meeting.now(), -1, delivery.transferId()));
    }

    static void verify(ServerPlayer guide, UUID person, NpcBase host) {
        var meeting = meeting(guide, person, host, true);
        var trial = meeting.trial();
        if (trial == null || trial.delivery() == null)
            throw new IllegalStateException("请先与原林工当面核对新交付的木材");
        if (trial.verifiedAt() >= 0) return;
        meeting.data().updateTrial(person, trial,
                new ResidentWorkTrial(trial.requestedAt(), trial.observedAt(), meeting.now(), trial.delivery()));
    }

    private static boolean actualDelivery(TransferLedgerData ledger, UUID id, UUID person, UUID destination, int quantity) {
        var receipt = ledger.receipt(id);
        var intent = ledger.requestIdentity(id);
        if (receipt == null || !receipt.successful() || !receipt.lawful() || intent == null) return false;
        var request = TransferRequest.fromIdentity(id, intent, receipt.completedAt());
        return request.initiatedBy().equals(SubjectRef.character(person)) && request.intent() == TransferIntent.DELIVERY
                && request.sourceAuthorities().isEmpty()
                && request.legs().equals(List.of(new TransferLeg(ContainerIds.npcPersonal(person), destination, LOG, quantity)));
    }

    private static BlockPos minimum(NaturalVillageBuilding site) {
        var a = ResidentWorkMigrationData.workMin(site);
        var b = ResidentWorkMigrationData.workMax(site);
        return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
    }

    private static BlockPos maximum(NaturalVillageBuilding site) {
        var a = ResidentWorkMigrationData.workMin(site);
        var b = ResidentWorkMigrationData.workMax(site);
        return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    private static boolean inZone(BlockPos pos, NaturalVillageBuilding site) {
        var min = minimum(site);
        var max = maximum(site);
        return pos.getX() >= min.getX() && pos.getX() <= max.getX() && pos.getY() >= min.getY()
                && pos.getY() <= max.getY() && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
    }

    private static Meeting meeting(ServerPlayer player, UUID person, NpcBase npc, boolean atHost) {
        UUID actor = ResidentIntroduction.requireMeeting(player, npc);
        var server = player.level().getServer();
        var data = ResidentWorkMigrationData.existing(server);
        var application = data == null ? null : data.application(person);
        var introduction = application == null ? null : ResidentIntroduction.read(application);
        long now = player.level().getGameTime();
        if (introduction == null || !actor.equals(introduction.messenger()) || introduction.releaseAt() < 0
                || introduction.admissionAt() >= 0 || !"WAITING".equals(application.getStringOr("State", ""))
                || now >= application.getLongOr("Deadline", -1)) {
            throw new IllegalStateException("须由原介绍人为已获原户同意、尚未接纳的林工办理试工");
        }
        var source = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Source"));
        var destination = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Destination"));
        var household = HouseholdData.get(server).byId(NaturalVillageLifeData.home(source));
        boolean participant = atHost
                ? introduction.host().equals(npc.getCharacterId()) && ResidentIntroduction.headAt(server, npc, destination)
                : person.equals(npc.getCharacterId()) && application.read("Body", UUIDUtil.CODEC).orElseThrow().equals(npc.getUUID())
                    && household != null && household.contains(person);
        if (!participant || household == null || !introduction.sourceHead().equals(household.headCharacterId()))
            throw new IllegalStateException("请当面找原申请的对应林工或接纳户主");
        return new Meeting(data, source, now, read(application));
    }

    private record Meeting(ResidentWorkMigrationData data, NaturalVillageBuilding source, long now,
                           @Nullable ResidentWorkTrial trial) {}
}
