package com.jgeted.sagadyssey.social.governance;

import com.jgeted.sagadyssey.core.MinecraftApi;

import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import com.jgeted.sagadyssey.worldsim.NbtSavedData;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Auditable assessments and physical payment evidence for taxes, rent, dues, tithes, and fines. */
public final class GovernanceLedgerData extends NbtSavedData {
    private static final String DATA_NAME = "sagadyssey_governance_ledger";
    private static final Factory<GovernanceLedgerData> FACTORY =
            new Factory<>(GovernanceLedgerData::new, GovernanceLedgerData::load);
    private final Map<UUID, LevyAssessment> assessments = new HashMap<>();
    private final Map<UUID, LevyPaymentRecord> payments = new HashMap<>();
    private final Map<UUID, LevyDeferral> deferrals = new HashMap<>();

    public static GovernanceLedgerData get(MinecraftServer server) {
        return com.jgeted.sagadyssey.worldsim.PersistentDataAccess.getOrCreate(server, FACTORY, DATA_NAME);
    }

    boolean add(LevyAssessment assessment) {
        if (assessments.putIfAbsent(assessment.id(), assessment) != null) return false;
        setDirty();
        return true;
    }

    @Nullable public LevyAssessment assessment(UUID id) { return assessments.get(id); }
    @Nullable public LevyPaymentRecord payment(UUID id) { return payments.get(id); }

    @Nullable public LevyDeferral deferral(UUID assessment) { return deferrals.get(assessment); }

    LevyDeferral requestDeferral(LevyAssessment assessment, long proposedDue, long now) {
        if (assessment.type() != LevyType.GUILD_DUES || !assessment.status().payable()
                || !assessment.equals(assessments.get(assessment.id()))) throw new IllegalStateException("当前会费无法申请缓缴");
        var prior = deferrals.get(assessment.id());
        if (prior != null) return prior;
        var request = new LevyDeferral(assessment.id(), assessment.dueAt(), proposedDue, now,
                null, -1, LevyDeferral.Status.REQUESTED);
        deferrals.put(assessment.id(), request);
        setDirty();
        return request;
    }

    LevyDeferral decideDeferral(LevyAssessment assessment, UUID actor, boolean approve, long now) {
        var request = deferrals.get(assessment.id());
        if (request == null || !assessment.equals(assessments.get(assessment.id())))
            throw new IllegalStateException("缺少当前会费申请");
        if (request.status() != LevyDeferral.Status.REQUESTED) return request;
        if (request.originalDue() != assessment.dueAt() || approve && now >= request.proposedDue())
            throw new IllegalStateException("原期限已变化或拟议期限已过");
        var decision = request.decide(actor, approve, now);
        if (approve) assessments.put(assessment.id(), assessment.deferred(request.proposedDue(), now));
        deferrals.put(assessment.id(), decision);
        setDirty();
        return decision;
    }

    public List<LevyAssessment> obligationsOf(SubjectRef debtor, long now) {
        reviewDue(now);
        return assessments.values().stream().filter(value -> value.debtor().equals(debtor)).toList();
    }

    public void reviewDue(long now) {
        boolean changed = false;
        for (LevyAssessment assessment : List.copyOf(assessments.values())) {
            LevyAssessment reviewed = assessment.review(now);
            if (!reviewed.equals(assessment)) {
                assessments.put(reviewed.id(), reviewed);
                changed = true;
            }
        }
        if (changed) setDirty();
    }

    boolean recordPayment(UUID paymentId, UUID assessmentId, int quantity, long now) {
        if (payments.containsKey(paymentId)) return false;
        LevyAssessment assessment = assessments.get(assessmentId);
        if (assessment == null) throw new IllegalStateException("征收项目不存在");
        assessments.put(assessmentId, assessment.paid(quantity, now));
        payments.put(paymentId, new LevyPaymentRecord(paymentId, assessmentId,
                quantity, now, paymentId));
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag assessmentTags = new ListTag();
        assessments.values().forEach(value -> assessmentTags.add(value.save()));
        tag.put("Assessments", assessmentTags);
        ListTag paymentTags = new ListTag();
        payments.values().forEach(value -> paymentTags.add(value.save()));
        tag.put("Payments", paymentTags);
        var requests = new ListTag();
        deferrals.values().forEach(request -> requests.add(request.save()));
        tag.put("Deferrals", requests);
        return tag;
    }

    private static GovernanceLedgerData load(CompoundTag tag, HolderLookup.Provider registries) {
        GovernanceLedgerData data = new GovernanceLedgerData();
        ListTag assessments = MinecraftApi.listOfType(tag, "Assessments", Tag.TAG_COMPOUND);
        for (int index = 0; index < assessments.size(); index++) {
            LevyAssessment value = LevyAssessment.load(assessments.getCompoundOrEmpty(index));
            data.assessments.put(value.id(), value);
        }
        ListTag payments = MinecraftApi.listOfType(tag, "Payments", Tag.TAG_COMPOUND);
        for (int index = 0; index < payments.size(); index++) {
            LevyPaymentRecord value = LevyPaymentRecord.load(payments.getCompoundOrEmpty(index));
            data.payments.put(value.paymentId(), value);
        }
        if (tag.contains("Deferrals")) {
            var requests = com.jgeted.sagadyssey.worldsim.PersistentDataAccess.compounds(tag, "Deferrals");
            for (int i = 0; i < requests.size(); i++) {
                var request = LevyDeferral.load(requests.getCompoundOrEmpty(i));
                var assessment = data.assessments.get(request.assessment());
                long expected = request.status() == LevyDeferral.Status.APPROVED ? request.proposedDue() : request.originalDue();
                if (assessment == null || assessment.type() != LevyType.GUILD_DUES || assessment.dueAt() != expected
                        || data.deferrals.putIfAbsent(request.assessment(), request) != null)
                    throw new IllegalArgumentException("invalid deferral assessment reference");
            }
        }
        return data;
    }
}
