package com.jgeted.sagadyssey.social.credit;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.InstitutionRecord;
import com.jgeted.sagadyssey.social.institution.InstitutionTreasury;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;
import java.util.Map;
import java.util.UUID;

final class InstitutionCredit {
    private static final int DAY = 24_000;
    private static final String RECEIPTS = "SagadysseyInstitutionCredit";

    private InstitutionCredit() {}

    static InstitutionLoan offer(ServerPlayer officer, ServerPlayer borrower, UUID institutionId, BlockPos at,
                                 int principal, int days, CreditPurpose purpose) {
        var server = officer.level().getServer();
        var creditor = InstitutionData.get(server).institution(institutionId);
        var treasury = meetAtTreasury(server, creditor, officer, borrower, at);
        long now = server.overworld().getGameTime();
        var credits = CreditLedgerData.get(server);
        credits.expireLoanOffers(now);
        var loan = new InstitutionLoan(UUID.randomUUID(), institutionId, creditor.settlementId(), person(officer),
                person(borrower), treasury.context().containerId(), officer.level().dimension().identifier().toString(),
                at.immutable(), principal, days, purpose, now + DAY, null, null);
        credits.putInstitutionLoan(loan);
        return loan;
    }

    static InstitutionLoan inspect(ServerPlayer player, UUID id) {
        var loan = CreditLedgerData.get(player.level().getServer()).institutionLoan(id);
        UUID principal = person(player);
        if (loan == null || !loan.borrower().equals(principal) && !loan.officer().equals(principal))
            throw new IllegalStateException("找不到你参与的机构借款");
        return loan;
    }

    static void cancel(ServerPlayer officer, UUID id) {
        var loan = inspect(officer, id);
        var credits = CreditLedgerData.get(officer.level().getServer());
        if (!loan.officer().equals(person(officer)) || credits.agreement(id) != null || loan.pending() != null)
            throw new IllegalStateException("只能撤回本人尚未发放的报价");
        credits.removeUnfundedLoan(id);
    }

    static UUID accept(ServerPlayer borrower, UUID id) {
        var server = borrower.level().getServer();
        var credits = CreditLedgerData.get(server);
        var loan = ownLoan(borrower, id);
        if (loan.pending() != null && loan.issuing()) {
            finish(server, borrower, loan);
            loan = ownLoan(borrower, id);
        }
        if (credits.agreement(id) != null) return id;
        if (server.overworld().getGameTime() >= loan.offerUntil())
            throw new IllegalStateException("原报价已经过期");
        var officer = ReligionService.body(server, loan.officer());
        if (officer == null) throw new IllegalStateException("请与原报价执事一起到财库");
        var treasury = loanTreasury(server, loan, officer, borrower);
        transfer(server, borrower, loan, treasury, loan.principal(), true);
        return id;
    }

    static UUID repay(ServerPlayer borrower, UUID id, LivingEntity officer) {
        var server = borrower.level().getServer();
        var credits = CreditLedgerData.get(server);
        var loan = ownLoan(borrower, id);
        if (loan.pending() != null) {
            finish(server, borrower, loan);
            loan = ownLoan(borrower, id);
        }
        if (loan.repayment() != null) return loan.repayment();
        var agreement = credits.agreement(id);
        if (agreement == null || !agreement.status().payable() || agreement.outstandingEmeralds() == 0)
            throw new IllegalStateException("这笔借款没有可归还的余额");
        var treasury = loanTreasury(server, loan, officer, borrower);
        return transfer(server, borrower, loan, treasury, agreement.outstandingEmeralds(), false);
    }

    private static InstitutionLoan ownLoan(ServerPlayer borrower, UUID id) {
        var loan = CreditLedgerData.get(borrower.level().getServer()).institutionLoan(id);
        if (loan == null || !loan.borrower().equals(person(borrower)))
            throw new IllegalStateException("须由原借款人本人办理");
        return loan;
    }

    private static InstitutionTreasury loanTreasury(MinecraftServer server, InstitutionLoan loan, LivingEntity officer,
                                                     ServerPlayer borrower) {
        var institution = InstitutionData.get(server).institution(loan.institution());
        if (institution == null || !loan.settlement().equals(institution.settlementId())
                || !loan.dimension().equals(borrower.level().dimension().identifier().toString())
                || !loan.treasury().equals(institution.treasuryContainerId()))
            throw new IllegalStateException("机构或原财库登记有变化");
        return meetAtTreasury(server, institution, officer, borrower, loan.position());
    }

    private static InstitutionTreasury meetAtTreasury(MinecraftServer server, InstitutionRecord institution,
                                                       LivingEntity officer, ServerPlayer borrower, BlockPos at) {
        UUID lender = person(officer), recipient = person(borrower);
        long now = server.overworld().getGameTime();
        var settlement = institution == null || institution.settlementId() == null ? null
                : SettlementRegistryData.get(server).byId(institution.settlementId());
        String dimension = officer.level().dimension().identifier().toString();
        if (settlement == null || !institution.active() || !settlement.dimension().equals(dimension)
                || !InstitutionData.get(server).authority(SubjectRef.character(lender), institution.id(), OfficeAuthority.MANAGE_TREASURY, now).allowed())
            throw new IllegalStateException("须由本地机构有权管理财库的执事办理");
        if (lender.equals(recipient) || officer.level() != borrower.level() || officer.distanceToSqr(borrower) > 16
                || !officer.hasLineOfSight(borrower) || !borrower.hasLineOfSight(officer)
                || !ReligionService.interacting(officer, at) || !ReligionService.interacting(borrower, at)
                || !SocialLanguageData.get(server).canConverse(lender, recipient))
            throw new IllegalStateException("双方须到原财库当面确认，并能听懂彼此");
        return InstitutionTreasury.at(server, institution, dimension, at);
    }

    private static UUID transfer(MinecraftServer server, ServerPlayer borrower, InstitutionLoan loan,
                                 InstitutionTreasury treasury, int amount, boolean issue) {
        var borrowerRef = SubjectRef.character(loan.borrower());
        var owner = SubjectRef.institution(loan.institution());
        var rights = RightsStateData.get(server);
        var bag = rights.ensureContext(ContainerIds.playerPersonal(loan.borrower()), "character:personal",
                borrowerRef, borrowerRef, AccessPolicy.PRIVATE);
        if (!bag.custodian().equals(borrowerRef) || !bag.defaultBeneficialOwner().equals(borrowerRef))
            throw new IllegalStateException("借款人的原背包权属不符");
        var source = issue ? treasury.context() : bag;
        var destination = issue ? bag : treasury.context();
        var wallet = new TransferEndpoint(bag.containerId(), borrower.getInventory(),
                borrower.getInventory().getNonEquipmentItems().size());
        var store = new TransferEndpoint(treasury.context().containerId(), treasury.inventory());
        long now = server.overworld().getGameTime();
        var item = EstateCreditSettlement.EMERALD;
        for (var claim : rights.claims()) {
            if (!claim.containerId().equals(source.containerId()) || !claim.fingerprint().equals(item)) continue;
            if (!claim.beneficialOwner().equals(source.defaultBeneficialOwner()) || !claim.encumbrances().isEmpty())
                throw new IllegalStateException("出款库存含他人所有或受负担的绿宝石，须先核对");
        }
        var request = new TransferRequest(UUID.randomUUID(), borrowerRef, issue ? TransferIntent.DELIVERY : TransferIntent.PAYMENT,
                List.of(new TransferLeg(source.containerId(), destination.containerId(), item, amount)),
                List.of(new ExpectedRevision(source.containerId(), source.revision()),
                        new ExpectedRevision(destination.containerId(), destination.revision())),
                InstitutionLoan.authority(loan.id(), issue), now, issue ? Map.of(loan.treasury(), owner) : Map.of());
        var pending = loan.pending(request);
        CreditLedgerData.get(server).putInstitutionLoan(pending);
        var receipt = new TransferService(rights, TransferLedgerData.get(server)).submit(request, Map.of(
                wallet.id(), wallet, store.id(), store), now);
        if (receipt.successful()) {
            mark(borrower.getPersistentData(), request.transferId());
            mark(treasury.inventory().getPersistentData(), request.transferId());
            treasury.inventory().setChanged();
        }
        finish(server, borrower, pending);
        if (!receipt.successful()) throw new IllegalStateException(receipt.reason());
        return receipt.transferId();
    }

    private static void finish(MinecraftServer server, ServerPlayer borrower, InstitutionLoan loan) {
        var request = loan.pending();
        var ledger = TransferLedgerData.get(server);
        var receipt = ledger.receipt(request.transferId());
        if (receipt == null || !receipt.lawful() || !request.identity().equals(ledger.requestIdentity(request.transferId())))
            throw new IllegalStateException("上次借款交接缺少原回执，等待核对，暂不重放");
        var credits = CreditLedgerData.get(server);
        if (!receipt.successful()) {
            credits.putInstitutionLoan(loan.pending(null));
            return;
        }
        var treasury = InstitutionTreasury.at(server, InstitutionData.get(server).institution(loan.institution()), loan.dimension(), loan.position());
        if (!treasury.context().containerId().equals(loan.treasury())
                || !marked(borrower.getPersistentData(), request.transferId())
                || !marked(treasury.inventory().getPersistentData(), request.transferId()))
            throw new IllegalStateException("财库或借款人存档缺少实物交接凭据，账目等待核对");
        var rights = RightsStateData.get(server);
        for (var revision : request.expectedRevisions()) {
            var context = rights.context(revision.containerId());
            if (context == null || context.revision() < revision.revision() + 1
                    || !Long.valueOf(revision.revision() + 1).equals(receipt.finalRevisions().get(revision.containerId())))
                throw new IllegalStateException("物权修订与原交接回执不符");
        }
        if (loan.issuing()) {
            long at = receipt.completedAt();
            if (credits.agreement(loan.id()) == null) {
                CreditService.issue(credits, rights, loan.id(), loan.settlement(), SubjectRef.institution(loan.institution()),
                        SubjectRef.character(loan.borrower()), loan.purpose(), loan.principal(), at, at + loan.days() * DAY,
                        List.of(), List.of(), Map.of(), "凭原财库实物放款回执 " + receipt.transferId());
            }
            credits.putInstitutionLoan(loan.pending(null));
        } else {
            var payment = credits.payment(receipt.transferId());
            int amount = request.legs().getFirst().quantity();
            if (payment != null && (!payment.agreementId().equals(loan.id()) || payment.emeralds() != amount))
                throw new IllegalStateException("原交接回执与偿还账目不符");
            if (payment == null) {
                credits.reviewDue(receipt.completedAt());
                credits.recordPayment(receipt.transferId(), loan.id(), amount, receipt.completedAt());
            }
            credits.putInstitutionLoan(loan.repaid(receipt.transferId()));
        }
    }

    private static UUID person(LivingEntity entity) {
        var server = entity.level().getServer();
        var id = ReligionService.currentCharacter(entity);
        var record = id == null ? null : CharacterRegistryData.get(server).byId(id);
        if (record == null || !record.alive() || !server.isSameThread() || entity.isSleeping() || entity.isSpectator()
                || entity.isBaby() || entity instanceof NpcBase npc && npc.getTarget() != null)
            throw new IllegalStateException("须由清醒在场的原人物办理");
        return id;
    }

    private static void mark(CompoundTag data, UUID receipt) {
        var receipts = data.getCompoundOrEmpty(RECEIPTS);
        receipts.putBoolean(receipt.toString(), true);
        data.put(RECEIPTS, receipts);
    }

    private static boolean marked(CompoundTag data, UUID receipt) {
        return data.getCompoundOrEmpty(RECEIPTS).getBooleanOr(receipt.toString(), false);
    }
}
