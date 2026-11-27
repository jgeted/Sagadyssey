package com.jgeted.sagadyssey.social.credit;

import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;

import java.util.Map;
import java.util.UUID;

/** Reconciles an executor's physical payment with the deceased's original credit agreement. */
public final class EstateCreditSettlement {
    public static final ItemFingerprint EMERALD = new ItemFingerprint("minecraft:emerald", 0);

    public enum Kind { EMERALD, GOODS }

    public record Debt(Kind kind, UUID id, SubjectRef creditor, ItemFingerprint item, int outstanding) {}

    private EstateCreditSettlement() {}

    public static Debt debt(CreditLedgerData credits, Kind kind, UUID agreement, UUID author) {
        if (kind == Kind.EMERALD) {
            var debt = credits.agreement(agreement);
            if (debt == null || !debt.debtor().equals(SubjectRef.character(author))
                    || debt.status() == CreditStatus.CANCELLED)
                throw new IllegalArgumentException("没有对应的绿宝石债务");
            return new Debt(kind, agreement, debt.creditor(), EMERALD, debt.outstandingEmeralds());
        }
        var debt = credits.goodsCredit(agreement);
        if (debt == null || !debt.debtor().equals(author))
            throw new IllegalArgumentException("没有对应的私人实物债务");
        return new Debt(kind, agreement, SubjectRef.character(debt.creditor()), debt.item(), debt.outstanding());
    }

    public static void confirm(CreditLedgerData credits, RightsStateData rights, TransferLedgerData transfers,
                               TransferRequest request, UUID deed, Kind kind, UUID agreement, UUID author, UUID executor,
                               SubjectRef recordedCreditor, UUID treasury) {
        var debt = debt(credits, kind, agreement, author);
        var receipt = transfers.receipt(request.transferId());
        UUID custody = ContainerIds.named("testament-custody:" + deed);
        var owner = SubjectRef.character(author);
        if (receipt == null || !receipt.successful() || !receipt.lawful() || request.intent() != TransferIntent.PAYMENT
                || !request.identity().equals(transfers.requestIdentity(request.transferId()))
                || !request.authority().equals(authority(deed, kind, agreement))
                || !request.initiatedBy().equals(SubjectRef.character(executor))
                || !request.sourceAuthorities().equals(Map.of(custody, owner)) || request.legs().size() != 1)
            throw new IllegalStateException("遗产还款缺少相符的实物凭据");
        var leg = request.legs().getFirst();
        if (!recordedCreditor.equals(debt.creditor()) || !leg.sourceContainerId().equals(custody)
                || !leg.fingerprint().equals(debt.item())
                || !destinationMatches(rights, recordedCreditor, treasury, leg.destinationContainerId()))
            throw new IllegalStateException("还款的原物、债权人或物品类型不匹配");

        UUID operation = request.transferId();
        if (kind == Kind.GOODS) {
            var recorded = credits.goodsPayment(operation);
            if (recorded != null && !recorded.equals(agreement)) throw new IllegalStateException("还款凭据已用于其他债务");
            if (recorded == null) credits.recordGoodsPayment(operation, credits.goodsCredit(agreement), leg.quantity());
            return;
        }
        var recorded = credits.payment(operation);
        if (recorded != null && (!recorded.agreementId().equals(agreement) || recorded.emeralds() != leg.quantity()))
            throw new IllegalStateException("还款凭据已用于其他债务");
        if (recorded == null) {
            credits.reviewDue(receipt.completedAt());
            credits.recordPayment(operation, agreement, leg.quantity(), receipt.completedAt());
        }
        var current = credits.agreement(agreement);
        if (current.status().terminal()) rights.releaseReservations(current.reservationToken());
    }

    private static boolean destinationMatches(RightsStateData rights, SubjectRef creditor, UUID treasury, UUID destination) {
        if (creditor.type() == SubjectRef.SubjectType.CHARACTER)
            return treasury == null && (destination.equals(ContainerIds.npcPersonal(creditor.id()))
                    || destination.equals(ContainerIds.playerPersonal(creditor.id())));
        if (creditor.type() != SubjectRef.SubjectType.INSTITUTION || !destination.equals(treasury)) return false;
        var context = rights.context(treasury);
        return context != null && context.accessPolicy() == AccessPolicy.INSTITUTION
                && context.custodian().equals(creditor) && context.defaultBeneficialOwner().equals(creditor);
    }

    public static String authority(UUID deed, Kind kind, UUID agreement) {
        return "testament:" + deed + ":payment:" + kind + ":" + agreement;
    }
}
