package com.jgeted.sagadyssey.social.credit;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import net.minecraft.core.UUIDUtil;

import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import com.jgeted.sagadyssey.worldsim.NbtSavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Durable obligations and idempotent physical-payment evidence. */
public final class CreditLedgerData extends NbtSavedData {
    private static final String DATA_NAME = "sagadyssey_credit_ledger";
    private static final Factory<CreditLedgerData> FACTORY =
            new Factory<>(CreditLedgerData::new, CreditLedgerData::load);
    private final Map<UUID, CreditAgreement> agreements = new HashMap<>();
    private final Map<UUID, CreditPaymentRecord> payments = new HashMap<>();
    private final Map<UUID, InKindCredit> goods = new HashMap<>();
    private final Map<UUID, UUID> goodsPayments = new HashMap<>();
    private final Map<UUID, InstitutionLoan> institutionLoans = new HashMap<>();

    public static CreditLedgerData get(MinecraftServer server) {
        return PersistentDataAccess.getOrCreate(server, FACTORY, DATA_NAME);
    }

    @Nullable public CreditAgreement agreement(UUID id) { return agreements.get(id); }
    @Nullable public CreditPaymentRecord payment(UUID id) { return payments.get(id); }
    public List<CreditAgreement> agreements() { return List.copyOf(agreements.values()); }

    @Nullable InstitutionLoan institutionLoan(UUID id) { return institutionLoans.get(id); }

    public List<UUID> institutionCreditIds(UUID person, long now) {
        return institutionLoans.values().stream()
                .filter(loan -> loan.borrower().equals(person) || loan.officer().equals(person))
                .filter(loan -> loan.pending() != null || agreements.containsKey(loan.id()) || now < loan.offerUntil())
                .map(InstitutionLoan::id).sorted().toList();
    }

    public boolean hasPendingInstitutionTransfer(UUID id) {
        var loan = institutionLoans.get(id);
        return loan != null && loan.pending() != null;
    }

    void putInstitutionLoan(InstitutionLoan loan) {
        institutionLoans.put(loan.id(), loan);
        setDirty();
    }

    void removeUnfundedLoan(UUID id) {
        var loan = institutionLoans.get(id);
        if (loan != null && loan.pending() == null && !agreements.containsKey(id)) {
            institutionLoans.remove(id);
            setDirty();
        }
    }

    void expireLoanOffers(long now) {
        if (institutionLoans.values().removeIf(loan -> loan.pending() == null && !agreements.containsKey(loan.id())
                && loan.offerUntil() <= now)) setDirty();
    }

    public boolean hasPendingInstitutionCredit(UUID borrower) {
        return institutionLoans.values().stream().anyMatch(loan -> loan.borrower().equals(borrower) && loan.pending() != null);
    }

    @Nullable public InKindCredit goodsCredit(UUID id) { return goods.get(id); }

    public List<InKindCredit> outstandingGoods(UUID debtor) {
        return goods.values().stream().filter(credit -> credit.outstanding() > 0 && credit.debtor().equals(debtor))
                .sorted(java.util.Comparator.comparingLong(InKindCredit::dueAt).thenComparing(InKindCredit::id))
                .toList();
    }

    void confirmGoods(InKindCredit credit) {
        if (goods.putIfAbsent(credit.id(), credit) == null) setDirty();
    }

    @Nullable public UUID goodsPayment(UUID id) { return goodsPayments.get(id); }

    void recordGoodsPayment(UUID operation, InKindCredit credit, int quantity) {
        if (goodsPayments.containsKey(operation)) return;
        goods.put(credit.id(), credit.paid(quantity));
        goodsPayments.put(operation, credit.id());
        setDirty();
    }

    boolean extendGoods(UUID id, UUID creditor, UUID debtor, long expectedDue, long newDue) {
        var current = goods.get(id);
        if (current == null || !current.creditor().equals(creditor) || !current.debtor().equals(debtor)
                || current.dueAt() != expectedDue || current.extended() || current.outstanding() == 0) return false;
        goods.put(id, current.extend(newDue));
        setDirty();
        return true;
    }

    boolean add(CreditAgreement agreement) {
        if (agreements.containsKey(agreement.id())) return false;
        agreements.put(agreement.id(), agreement);
        setDirty();
        return true;
    }

    public boolean recordPayment(UUID paymentId, UUID agreementId, int emeralds, long now) {
        if (payments.containsKey(paymentId)) return false;
        CreditAgreement agreement = agreements.get(agreementId);
        if (agreement == null) throw new IllegalStateException("债务不存在");
        CreditAgreement paid = agreement.paid(emeralds, now);
        agreements.put(agreementId, paid);
        payments.put(paymentId, new CreditPaymentRecord(paymentId, agreementId, emeralds, now));
        setDirty();
        return true;
    }

    public void reviewDue(long now) {
        boolean changed = false;
        for (CreditAgreement agreement : List.copyOf(agreements.values())) {
            CreditAgreement reviewed = agreement.review(now);
            if (!reviewed.equals(agreement)) {
                agreements.put(reviewed.id(), reviewed);
                changed = true;
            }
        }
        if (changed) setDirty();
    }

    public CreditProfile profile(SubjectRef creditor, SubjectRef debtor,
                                 CreditPurpose purpose, long now) {
        reviewDue(now);
        List<CreditAgreement> matching = agreements.values().stream()
                .filter(value -> value.creditor().equals(creditor)
                        && value.debtor().equals(debtor) && value.purpose() == purpose).toList();
        int principal = matching.stream().mapToInt(CreditAgreement::principalEmeralds).sum();
        int outstanding = matching.stream().filter(value -> value.status().payable())
                .mapToInt(CreditAgreement::outstandingEmeralds).sum();
        int overdue = (int) matching.stream().filter(value ->
                value.status() == CreditStatus.OVERDUE
                        || value.status() == CreditStatus.SETTLED_LATE).count();
        int defaults = (int) matching.stream().filter(value ->
                value.status() == CreditStatus.DEFAULTED
                        || value.status() == CreditStatus.SETTLED_LATE).count();
        return new CreditProfile(creditor, debtor, purpose, matching.size(), principal,
                principal - matching.stream().mapToInt(CreditAgreement::outstandingEmeralds).sum(),
                outstanding, overdue, defaults);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag agreementTags = new ListTag();
        agreements.values().forEach(value -> agreementTags.add(value.save()));
        tag.put("Agreements", agreementTags);
        ListTag paymentTags = new ListTag();
        payments.values().forEach(value -> paymentTags.add(value.save()));
        tag.put("Payments", paymentTags);
        ListTag goodsTags = new ListTag();
        goods.values().forEach(value -> goodsTags.add(value.save()));
        tag.put("GoodsCredit", goodsTags);
        ListTag goodsPaymentTags = new ListTag();
        goodsPayments.forEach((operation, credit) -> {
            CompoundTag entry = new CompoundTag();
            entry.store("Operation", UUIDUtil.CODEC, operation);
            entry.store("Credit", UUIDUtil.CODEC, credit);
            goodsPaymentTags.add(entry);
        });
        tag.put("GoodsPayments", goodsPaymentTags);
        ListTag loans = new ListTag();
        institutionLoans.values().forEach(loan -> loans.add(loan.save()));
        tag.put("InstitutionLoans", loans);
        return tag;
    }

    static CreditLedgerData load(CompoundTag tag, HolderLookup.Provider registries) {
        CreditLedgerData data = new CreditLedgerData();
        ListTag agreementTags = MinecraftApi.listOfType(tag, "Agreements", Tag.TAG_COMPOUND);
        for (int index = 0; index < agreementTags.size(); index++) {
            CreditAgreement value = CreditAgreement.load(agreementTags.getCompoundOrEmpty(index));
            data.agreements.put(value.id(), value);
        }
        ListTag paymentTags = MinecraftApi.listOfType(tag, "Payments", Tag.TAG_COMPOUND);
        for (int index = 0; index < paymentTags.size(); index++) {
            CreditPaymentRecord value = CreditPaymentRecord.load(paymentTags.getCompoundOrEmpty(index));
            data.payments.put(value.paymentId(), value);
        }
        for (Tag entry : MinecraftApi.listOfType(tag, "GoodsCredit", Tag.TAG_COMPOUND)) {
            InKindCredit credit = InKindCredit.load((CompoundTag) entry);
            data.goods.put(credit.id(), credit);
        }
        for (Tag entry : MinecraftApi.listOfType(tag, "GoodsPayments", Tag.TAG_COMPOUND)) {
            CompoundTag payment = (CompoundTag) entry;
            data.goodsPayments.put(payment.read("Operation", UUIDUtil.CODEC).orElseThrow(),
                    payment.read("Credit", UUIDUtil.CODEC).orElseThrow());
        }
        ListTag loans = tag.contains("InstitutionLoans") ? PersistentDataAccess.compounds(tag, "InstitutionLoans") : new ListTag();
        for (Tag entry : loans) {
            var loan = InstitutionLoan.load((CompoundTag) entry);
            var agreement = data.agreement(loan.id());
            if (agreement != null && (!agreement.creditor().equals(SubjectRef.institution(loan.institution()))
                    || !agreement.debtor().equals(SubjectRef.character(loan.borrower()))
                    || !agreement.settlementId().equals(loan.settlement()) || agreement.purpose() != loan.purpose()
                    || agreement.principalEmeralds() != loan.principal()))
                throw new IllegalArgumentException("institution loan and agreement differ");
            if (loan.pending() != null && !loan.issuing() && agreement == null)
                throw new IllegalArgumentException("institution repayment without an agreement");
            if (loan.repayment() != null) {
                var payment = data.payment(loan.repayment());
                if (agreement == null || agreement.outstandingEmeralds() != 0
                        || payment == null || !payment.agreementId().equals(loan.id()))
                    throw new IllegalArgumentException("institution repayment without matching accounting");
            }
            if (data.institutionLoans.putIfAbsent(loan.id(), loan) != null)
                throw new IllegalArgumentException("duplicate institution loan");
        }
        return data;
    }
}
