package com.jgeted.sagadyssey.social.credit;

import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferReceipt;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;

import java.util.List;
import java.util.UUID;

/** Confirms credit changes from the exact physical transfer recorded by the transfer service. */
public final class InKindCreditService {
    private InKindCreditService() {}

    public static InKindCredit confirmDelivery(CreditLedgerData credit, TransferLedgerData transfers,
                                               TransferRequest request, UUID creditor, UUID debtor, long dueAt) {
        TransferLeg leg = verifiedLeg(transfers, request, creditor, debtor, TransferIntent.DELIVERY);
        if (!request.authority().equals("goods_credit:" + dueAt)) {
            throw new IllegalArgumentException("Credit terms do not match the delivery");
        }
        InKindCredit existing = credit.goodsCredit(request.transferId());
        if (existing != null) {
            if (!existing.creditor().equals(creditor) || !existing.debtor().equals(debtor)
                    || !existing.item().equals(leg.fingerprint()) || existing.principal() != leg.quantity()
                    || existing.originalDueAt() != dueAt) throw new IllegalStateException("Conflicting credit delivery");
            return existing;
        }
        long deliveredAt = transfers.receipt(request.transferId()).completedAt();
        var issued = new InKindCredit(request.transferId(), creditor, debtor, leg.fingerprint(),
                leg.quantity(), leg.quantity(), deliveredAt, dueAt);
        credit.confirmGoods(issued);
        return issued;
    }

    public static void confirmPayment(CreditLedgerData credit, TransferLedgerData transfers,
                                      TransferRequest request, UUID agreementId) {
        InKindCredit agreement = credit.goodsCredit(agreementId);
        if (agreement == null) throw new IllegalArgumentException("Unknown in-kind agreement");
        TransferLeg leg = verifiedLeg(transfers, request, agreement.debtor(), agreement.creditor(),
                TransferIntent.PAYMENT);
        if (!request.authority().equals("goods_payment:" + agreementId)
                || !leg.fingerprint().equals(agreement.item())) {
            throw new IllegalArgumentException("Payment does not match the agreement");
        }
        UUID recorded = credit.goodsPayment(request.transferId());
        if (recorded != null && !recorded.equals(agreementId)) {
            throw new IllegalStateException("Payment belongs to a different agreement");
        }
        credit.recordGoodsPayment(request.transferId(), agreement, leg.quantity());
    }

    /** Called after both parties consent at an actual meeting. The old due date guards stale consent. */
    public static boolean deferAfterMeeting(CreditLedgerData credits, InKindCredit agreement, long now) {
        return now >= agreement.dueAt() && credits.extendGoods(agreement.id(), agreement.creditor(),
                agreement.debtor(), agreement.dueAt(), now + 24_000);
    }

    private static TransferLeg verifiedLeg(TransferLedgerData transfers, TransferRequest request,
                                           UUID source, UUID target, TransferIntent intent) {
        TransferReceipt receipt = transfers.receipt(request.transferId());
        List<TransferLeg> legs = request.legs();
        if (receipt == null || !receipt.successful() || !receipt.lawful()
                || !request.identity().equals(transfers.requestIdentity(request.transferId()))
                || request.intent() != intent || !request.initiatedBy().equals(SubjectRef.character(source))
                || legs.size() != 1 || !legs.getFirst().sourceContainerId().equals(ContainerIds.npcPersonal(source))
                || !legs.getFirst().destinationContainerId().equals(ContainerIds.npcPersonal(target))) {
            throw new IllegalArgumentException("No matching lawful physical delivery");
        }
        return legs.getFirst();
    }
}
