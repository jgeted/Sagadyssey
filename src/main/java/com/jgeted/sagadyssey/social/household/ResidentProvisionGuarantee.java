package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.core.structure.NaturalVillageBuilding;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLayout;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLifeData;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.needs.SupplyFlowData;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.ExpectedRevision;
import com.jgeted.sagadyssey.worldsim.transfer.TransferEndpoint;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferReceipt;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import com.jgeted.sagadyssey.worldsim.transfer.TransferService;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A voluntarily guaranteed portion of the receiving household's initial provisions. */
record ResidentProvisionGuarantee(UUID sponsor, int maximum, long signedAt, long fulfilledAt, int delivered,
                                  @Nullable UUID receipt) {
    static final String KEY = "ProvisionGuarantee";
    private static final ItemFingerprint FOOD = new ItemFingerprint("minecraft:carrot", 0);

    ResidentProvisionGuarantee {
        if (sponsor == null || maximum < 1 || maximum > 4 || signedAt < 0 || fulfilledAt < -1
                || delivered < 0 || delivered > maximum || fulfilledAt < 0 && delivered != 0
                || fulfilledAt >= 0 && fulfilledAt < signedAt || (receipt == null) != (delivered == 0)) {
            throw new IllegalArgumentException("invalid provision guarantee");
        }
    }

    @Nullable
    static ResidentProvisionGuarantee read(CompoundTag application) {
        if (!application.contains(KEY)) return null;
        var tag = application.getCompoundOrEmpty(KEY);
        return new ResidentProvisionGuarantee(tag.read("Sponsor", UUIDUtil.CODEC).orElseThrow(),
                tag.getIntOr("Maximum", -1), tag.getLongOr("SignedAt", -1), tag.getLongOr("FulfilledAt", -2),
                tag.getIntOr("Delivered", -1), tag.read("Receipt", UUIDUtil.CODEC).orElse(null));
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.store("Sponsor", UUIDUtil.CODEC, sponsor);
        tag.putInt("Maximum", maximum);
        tag.putLong("SignedAt", signedAt);
        tag.putLong("FulfilledAt", fulfilledAt);
        tag.putInt("Delivered", delivered);
        if (receipt != null) tag.store("Receipt", UUIDUtil.CODEC, receipt);
        return tag;
    }

    void validateApplication(CompoundTag application, @Nullable ResidentIntroduction introduction) {
        long deadline = application.getLongOr("Deadline", -1);
        if (introduction == null || introduction.releaseAt() < 0 || signedAt < introduction.releaseAt()
                || signedAt >= deadline || fulfilledAt >= deadline
                || introduction.admissionAt() >= 0 && (fulfilledAt < 0 || fulfilledAt > introduction.admissionAt())
                || sponsor.equals(introduction.sourceHead()) || sponsor.equals(introduction.host())
                || sponsor.equals(application.read("Person", UUIDUtil.CODEC).orElseThrow())) {
            throw new IllegalArgumentException("guarantee does not match original introduction");
        }
    }

    static void pledge(ServerPlayer player, UUID applicant, NpcBase host, int maximum) {
        var meeting = meeting(player, applicant, host);
        var current = meeting.guarantee();
        if (current != null) {
            if (current.sponsor().equals(meeting.actor()) && current.maximum() == maximum) return;
            throw new IllegalStateException("原申请已有一份有效口粮担保");
        }
        if (meeting.actor().equals(meeting.introduction().sourceHead()) || meeting.actor().equals(applicant))
            throw new IllegalStateException("须由本人自愿承担独立的担保");
        meeting.data().updateGuarantee(applicant, null, new ResidentProvisionGuarantee(meeting.actor(),
                maximum, meeting.now(), -1, 0, null));
    }

    static void withdraw(ServerPlayer player, UUID applicant, NpcBase host) {
        var meeting = meeting(player, applicant, host);
        var promise = meeting.ownGuarantee();
        if (promise.fulfilledAt() >= 0 || receipt(player, meeting, promise) != null)
            throw new IllegalStateException("这份口粮担保已结算");
        meeting.data().updateGuarantee(applicant, promise, null);
    }

    static int deliver(ServerPlayer player, UUID applicant, NpcBase host) {
        var meeting = meeting(player, applicant, host);
        var promise = meeting.ownGuarantee();
        if (promise.fulfilledAt() >= 0) return promise.delivered();
        var server = player.level().getServer();
        var prior = receipt(player, meeting, promise);
        if (prior != null) return settle(meeting, applicant, promise, prior);
        String blocker = meeting.data().guaranteeReadiness(server, applicant);
        if (blocker != null) throw new IllegalStateException(blocker);
        var pantry = SupplyFlowData.get(server).point(meeting.pantry());
        var owner = SubjectRef.household(NaturalVillageLifeData.home(meeting.destination()));
        var stock = SupplyFlowService.container(server, pantry);
        if (stock == null || !pantry.position().equals(NaturalVillageLayout.at(meeting.destination(), NaturalVillageLayout.PANTRY))
                || !pantry.dimension().equals(meeting.destination().dimension()) || !pantry.owner().equals(owner)
                || !ReligionService.interacting(player, pantry.position()) || !ReligionService.interacting(host, pantry.position())) {
            throw new IllegalStateException("担保人和接纳户主须到原家庭粮仓交付");
        }
        int missing = Math.max(0, 4 - SupplyFlowService.available(server, pantry, owner, FOOD, meeting.now()));
        if (missing > promise.maximum()) throw new IllegalStateException("缺粮数超过承诺上限，须先补齐其余份额");
        if (missing == 0) {
            meeting.data().updateGuarantee(applicant, promise,
                    new ResidentProvisionGuarantee(promise.sponsor(), promise.maximum(), promise.signedAt(), meeting.now(), 0, null));
            return 0;
        }
        UUID purse = ContainerIds.playerPersonal(promise.sponsor());
        var rights = RightsStateData.get(server);
        var donor = SubjectRef.character(promise.sponsor());
        var personal = rights.ensureContext(purse, "player:" + promise.sponsor() + ":personal", donor, donor, AccessPolicy.PRIVATE);
        if (!personal.defaultBeneficialOwner().equals(donor)) throw new IllegalStateException("须核对担保人的库存归属");
        var ledger = TransferLedgerData.get(server);
        // Each retry has a stable identity for the current inventories and shortage.
        long pantryRevision = rights.context(meeting.pantry()).revision();
        String authority = authority(meeting, promise);
        var request = new TransferRequest(ContainerIds.named(authority + ":" + personal.revision() + ":" + pantryRevision
                + ":" + missing + ":" + meeting.now()), donor, TransferIntent.GIFT,
                List.of(new TransferLeg(purse, meeting.pantry(), FOOD, missing)),
                List.of(new ExpectedRevision(purse, personal.revision()), new ExpectedRevision(meeting.pantry(), pantryRevision)),
                authority, meeting.now());
        var paid = new TransferService(rights, ledger).submit(request, Map.of(
                purse, new TransferEndpoint(purse, player.getInventory()),
                meeting.pantry(), new TransferEndpoint(meeting.pantry(), stock)), meeting.now());
        if (!paid.successful() || !paid.lawful()) throw new IllegalStateException("口粮交付失败。请核对本人库存、粮仓和物资权属");
        return settle(meeting, applicant, promise, new Delivery(paid.transferId(), missing, paid.completedAt()));
    }

    private static int settle(Meeting meeting, UUID applicant, ResidentProvisionGuarantee promise, Delivery delivery) {
        meeting.data().updateGuarantee(applicant, promise, new ResidentProvisionGuarantee(promise.sponsor(),
                promise.maximum(), promise.signedAt(), delivery.at(), delivery.quantity(), delivery.id()));
        return delivery.quantity();
    }

    @Nullable
    private static Delivery receipt(ServerPlayer player, Meeting meeting, ResidentProvisionGuarantee promise) {
        var ledger = TransferLedgerData.get(player.level().getServer());
        UUID purse = ContainerIds.playerPersonal(promise.sponsor());
        String authority = authority(meeting, promise);
        for (var audit : ledger.audits().reversed()) {
            if (!authority.equals(audit.authority()) || !audit.actor().equals(SubjectRef.character(promise.sponsor()))
                    || audit.completedAt() < promise.signedAt()) continue;
            var identity = ledger.requestIdentity(audit.transferId());
            var receipt = ledger.receipt(audit.transferId());
            if (audit.status() != TransferReceipt.Status.SUCCESS) continue;
            if (identity == null || receipt == null || !receipt.successful() || !authority.equals(identity.getStringOr("Authority", "")))
                throw new IllegalStateException("原担保回执待核对");
            var request = TransferRequest.fromIdentity(audit.transferId(), identity, receipt.completedAt());
            if (!receipt.lawful() || request.intent() != TransferIntent.GIFT || !request.sourceAuthorities().isEmpty()
                    || request.legs().size() != 1) throw new IllegalStateException("原担保回执待核对");
            var leg = request.legs().getFirst();
            if (!leg.equals(new TransferLeg(purse, meeting.pantry(), FOOD, leg.quantity())) || leg.quantity() > promise.maximum())
                throw new IllegalStateException("原担保回执待核对");
            return new Delivery(receipt.transferId(), leg.quantity(), receipt.completedAt());
        }
        return null;
    }

    private static String authority(Meeting meeting, ResidentProvisionGuarantee promise) {
        return "resident-provisions:" + meeting.applicationId() + ":" + promise.sponsor() + ":" + promise.signedAt();
    }

    private static Meeting meeting(ServerPlayer player, UUID applicant, NpcBase host) {
        UUID actor = ResidentIntroduction.requireMeeting(player, host);
        var server = player.level().getServer();
        var data = ResidentWorkMigrationData.existing(server);
        var application = data == null ? null : data.application(applicant);
        var introduction = application == null ? null : ResidentIntroduction.read(application);
        long now = player.level().getGameTime();
        if (introduction == null || introduction.releaseAt() < 0 || introduction.admissionAt() >= 0
                || !application.getStringOr("State", "").equals("WAITING") || now >= application.getLongOr("Deadline", -1)) {
            throw new IllegalStateException("须在原户已确认、接纳户尚未接纳时办理口粮担保");
        }
        var source = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Source"));
        var destination = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Destination"));
        var original = HouseholdData.get(server).byId(NaturalVillageLifeData.home(source));
        if (!host.getCharacterId().equals(introduction.host()) || !ResidentIntroduction.headAt(server, host, destination)
                || original == null || !original.headCharacterId().equals(introduction.sourceHead()))
            throw new IllegalStateException("请当面找这份申请的接纳户主");
        return new Meeting(data, application.read("Id", UUIDUtil.CODEC).orElseThrow(), introduction, destination,
                NaturalVillageEconomyData.storeId(destination, 1), actor, now, read(application));
    }

    private record Delivery(UUID id, int quantity, long at) {}

    private record Meeting(ResidentWorkMigrationData data, UUID applicationId, ResidentIntroduction introduction,
                           NaturalVillageBuilding destination,
                           UUID pantry, UUID actor, long now, @Nullable ResidentProvisionGuarantee guarantee) {
        ResidentProvisionGuarantee ownGuarantee() {
            if (guarantee == null || !actor.equals(guarantee.sponsor()))
                throw new IllegalStateException("只有原担保人可以履行或撤回这份担保");
            return guarantee;
        }
    }
}
