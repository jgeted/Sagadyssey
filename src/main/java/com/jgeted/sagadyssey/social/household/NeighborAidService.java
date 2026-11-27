package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.npc.brain.life.ConversationSession;
import com.jgeted.sagadyssey.npc.brain.life.LifeActivityData;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.credit.CreditLedgerData;
import com.jgeted.sagadyssey.social.credit.InKindCredit;
import com.jgeted.sagadyssey.social.credit.InKindCreditService;
import com.jgeted.sagadyssey.social.life.NpcFoodItems;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcMemoryRecord;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.AssetRight;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsService;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.RightsVerdict;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.ExpectedRevision;
import com.jgeted.sagadyssey.worldsim.transfer.TransferEndpoint;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import com.jgeted.sagadyssey.worldsim.transfer.TransferService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Settles an offer at a completed, face-to-face visit between two neighboring households. */
public final class NeighborAidService {
    private static final int HUNGRY = 550;
    private static final int EMERGENCY = 800;
    private static final int RESERVE = 2;
    private static final int REQUESTED = 4;
    private static final int MAX_OFFER = 2;

    private NeighborAidService() {}

    public static boolean needsNeighborFood(NpcBase npc, int hunger) {
        if (hunger < HUNGRY || !(npc.level() instanceof ServerLevel level)) return false;
        long now = level.getGameTime();
        if (com.jgeted.sagadyssey.core.structure.NaturalFarmRules.foodSlot(
                npc, npc.getPersonalInventory(), "BAG", npc.blockPosition(), true, now) >= 0) return false;
        var server = level.getServer();
        var record = NpcLifeData.get(server).record(npc.getCharacterId());
        var household = HouseholdData.get(server).forMember(npc.getCharacterId());
        return (record == null || !hasFoodAt(npc, level, record.privateStoragePosition(), "PRIVATE", now))
                && (household == null || !household.dimension().equals(level.dimension().identifier().toString())
                        || !hasFoodAt(npc, level, household.sharedStorage(), "HOUSEHOLD", now));
    }

    private static boolean hasFoodAt(NpcBase npc, ServerLevel level, net.minecraft.core.BlockPos position,
                                     String kind, long now) {
        if (position == null || !level.hasChunkAt(position)) return false;
        var inventory = com.jgeted.sagadyssey.social.logistics.WarehouseContainers.asContainer(level.getBlockEntity(position));
        return com.jgeted.sagadyssey.core.structure.NaturalFarmRules.foodSlot(npc, inventory, kind, position, true, now) >= 0;
    }

    private static boolean eligiblePair(ServerLevel level, NpcBase first, NpcBase second) {
        if (first.level() != level || second.level() != level || !first.isAlive() || !second.isAlive()
                || first.isSleeping() || second.isSleeping() || first.getTarget() != null || second.getTarget() != null
                || first.distanceToSqr(second) > 16 || !first.hasLineOfSight(second) || !second.hasLineOfSight(first)) return false;
        var server = level.getServer();
        UUID firstId = first.getCharacterId();
        UUID secondId = second.getCharacterId();
        HouseholdData households = HouseholdData.get(server);
        HouseholdRecord a = households.forMember(firstId);
        HouseholdRecord b = households.forMember(secondId);
        if (a == null || b == null || a.id().equals(b.id()) || a.settlementId() == null
                || !a.settlementId().equals(b.settlementId())) return false;
        NpcLifeData life = NpcLifeData.get(server);
        var firstLife = life.record(firstId);
        var secondLife = life.record(secondId);
        return firstLife != null && secondLife != null
                && firstLife.relations().stream().anyMatch(r -> secondId.equals(r.otherCharacterId()) && r.strength() >= 0)
                && secondLife.relations().stream().anyMatch(r -> firstId.equals(r.otherCharacterId()) && r.strength() >= 0);
    }

    public static void duringMeeting(ServerLevel level, ConversationSession meeting, NpcBase first,
                                     NpcBase second, long now) {
        long elapsed = now - meeting.startedAt();
        if (elapsed < 20 || !eligiblePair(level, first, second)) return;
        var server = level.getServer();
        var activities = LifeActivityData.get(server);
        var proposal = activities.foodProposal(meeting.id());
        var life = NpcLifeData.get(server);
        if (proposal == null) {
            if (!com.jgeted.sagadyssey.core.config.SagadysseyConfig.ENABLE_NPC_SOCIAL_ACTIVITY.get()) return;
            var firstNeed = life.needs(first.getCharacterId());
            var secondNeed = life.needs(second.getCharacterId());
            if (firstNeed == null || secondNeed == null) return;
            NpcBase borrower;
            NpcBase provider;
            int hunger;
            if (needsNeighborFood(first, firstNeed.hunger())) {
                borrower = first;
                provider = second;
                hunger = firstNeed.hunger();
            } else if (needsNeighborFood(second, secondNeed.hunger())) {
                borrower = second;
                provider = first;
                hunger = secondNeed.hunger();
            } else return;
            var credit = CreditLedgerData.get(server);
            if (credit.outstandingGoods(borrower.getCharacterId()).stream()
                    .anyMatch(debt -> debt.creditor().equals(provider.getCharacterId()))) return;
            boolean gift = hunger >= EMERGENCY;
            activities.updateFoodProposal(new NeighborFoodProposal(meeting.id(), borrower.getCharacterId(),
                    provider.getCharacterId(), gift ? NeighborFoodProposal.Mode.GIFT : NeighborFoodProposal.Mode.LOAN,
                    REQUESTED, null, 0, gift ? 0 : now + 2 * 24_000L, 0, NeighborFoodProposal.Stage.REQUESTED));
            return;
        }
        NpcBase borrower = first.getCharacterId().equals(proposal.borrower()) ? first : second;
        NpcBase provider = borrower == first ? second : first;
        if (!borrower.getCharacterId().equals(proposal.borrower()) || !provider.getCharacterId().equals(proposal.provider())) return;
        if (elapsed >= 60 && proposal.stage() == NeighborFoodProposal.Stage.REQUESTED) {
            var providerNeed = life.needs(provider.getCharacterId());
            Offer offer = providerNeed != null && providerNeed.hunger() < 350
                    ? spareFood(RightsStateData.get(server), provider, null, proposal.requested(), now) : null;
            activities.updateFoodProposal(offer == null ? proposal.advance(NeighborFoodProposal.Stage.REFUSED)
                    : proposal.offer(offer.item(), offer.quantity()));
        } else if (elapsed >= 100 && proposal.stage() == NeighborFoodProposal.Stage.OFFERED) {
            var need = life.needs(borrower.getCharacterId());
            activities.updateFoodProposal(proposal.advance(need != null && needsNeighborFood(borrower, need.hunger())
                    ? NeighborFoodProposal.Stage.ACCEPTED : NeighborFoodProposal.Stage.REFUSED));
        }
    }

    public static void afterMeeting(ServerLevel level, UUID meetingId, NpcBase first, NpcBase second, long now) {
        if (!eligiblePair(level, first, second)) return;
        var server = level.getServer();
        CreditLedgerData credit = CreditLedgerData.get(server);
        TransferLedgerData transfers = TransferLedgerData.get(server);
        var operation = ContainerIds.named("neighbor-aid:" + meetingId);
        if (transfers.receipt(operation) != null) {
            recoverMeeting(level, meetingId);
            return;
        }
        if (credit.goodsCredit(operation) != null || credit.goodsPayment(operation) != null) return;
        var activities = LifeActivityData.get(server);
        var proposal = activities.foodProposal(meetingId);
        if (proposal == null) {
            if (!repay(level, operation, first, second, now)) repay(level, operation, second, first, now);
            recoverMeeting(level, meetingId);
            return;
        }
        if (proposal.stage() != NeighborFoodProposal.Stage.ACCEPTED) return;
        NpcBase borrower = first.getCharacterId().equals(proposal.borrower()) ? first : second;
        NpcBase lender = borrower == first ? second : first;
        var life = NpcLifeData.get(server);
        var lenderNeed = life.needs(lender.getCharacterId());
        var borrowerNeed = life.needs(borrower.getCharacterId());
        Offer proposed = lenderNeed != null && lenderNeed.hunger() < 350
                ? spareFood(RightsStateData.get(server), lender, proposal.item(), proposal.offered(), now) : null;
        boolean loan = proposal.mode() == NeighborFoodProposal.Mode.LOAN;
        if (!borrower.getCharacterId().equals(proposal.borrower()) || !lender.getCharacterId().equals(proposal.provider())
                || borrowerNeed == null || !needsNeighborFood(borrower, borrowerNeed.hunger())
                || proposed == null || proposed.quantity() != proposal.offered() || loan && now >= proposal.dueAt()) {
            activities.updateFoodProposal(proposal.advance(NeighborFoodProposal.Stage.BLOCKED));
            return;
        }
        var request = move(level, operation, lender, borrower, proposed, loan ? TransferIntent.DELIVERY : TransferIntent.GIFT,
                loan ? "goods_credit:" + proposal.dueAt() : "neighbor_gift", now);
        if (request == null) {
            activities.updateFoodProposal(proposal.advance(NeighborFoodProposal.Stage.BLOCKED));
            return;
        }
        recoverMeeting(level, meetingId);
    }

    public static boolean recoverMeeting(ServerLevel level, UUID meetingId) {
        var server = level.getServer();
        var transfers = TransferLedgerData.get(server);
        UUID operation = ContainerIds.named("neighbor-aid:" + meetingId);
        var receipt = transfers.receipt(operation);
        var proof = transfers.requestIdentity(operation);
        if (receipt == null || !receipt.successful() || !receipt.lawful() || proof == null) return false;
        TransferRequest request = TransferRequest.fromIdentity(operation, proof, receipt.completedAt());
        var credit = CreditLedgerData.get(server);
        var activities = LifeActivityData.get(server);
        var proposal = activities.foodProposal(meetingId);
        if (proposal != null && (proposal.stage() == NeighborFoodProposal.Stage.ACCEPTED
                || proposal.stage() == NeighborFoodProposal.Stage.FULFILLED)) {
            if (request.legs().size() != 1) return false;
            var leg = request.legs().getFirst();
            if (!leg.sourceContainerId().equals(ContainerIds.npcPersonal(proposal.provider()))
                    || !leg.destinationContainerId().equals(ContainerIds.npcPersonal(proposal.borrower()))
                    || !request.initiatedBy().equals(SubjectRef.character(proposal.provider()))
                    || !leg.fingerprint().equals(proposal.item()) || leg.quantity() != proposal.offered()) return false;
            if (proposal.mode() == NeighborFoodProposal.Mode.LOAN) {
                InKindCreditService.confirmDelivery(credit, transfers, request, proposal.provider(),
                        proposal.borrower(), proposal.dueAt());
            } else if (request.intent() != TransferIntent.GIFT || !request.authority().equals("neighbor_gift")) return false;
            if (proposal.stage() == NeighborFoodProposal.Stage.ACCEPTED) {
                activities.updateFoodProposal(proposal.advance(NeighborFoodProposal.Stage.FULFILLED));
            }
            boolean loan = proposal.mode() == NeighborFoodProposal.Mode.LOAN;
            rememberReceipt(level, proposal.borrower(), proposal.provider(), loan ? "neighbor_food_borrowed" : "neighbor_food_gift",
                    loan ? "邻人当面借出食物" : "邻人当面赠送食物", receipt.completedAt());
            rememberReceipt(level, proposal.provider(), proposal.borrower(), "neighbor_food_provided",
                    "当面匀出食物帮助邻人", receipt.completedAt());
            return true;
        }
        if (proposal == null && request.intent() == TransferIntent.PAYMENT
                && request.authority().startsWith("goods_payment:")) {
            UUID debt = UUID.fromString(request.authority().substring("goods_payment:".length()));
            InKindCreditService.confirmPayment(credit, transfers, request, debt);
            var agreement = credit.goodsCredit(debt);
            rememberReceipt(level, agreement.creditor(), agreement.debtor(), "neighbor_food_returned",
                    "邻人当面归还了约定的食物", receipt.completedAt());
            rememberReceipt(level, agreement.debtor(), agreement.creditor(), "neighbor_food_repaid",
                    "当面归还借来的食物", receipt.completedAt());
            return true;
        }
        return false;
    }

    private static boolean repay(ServerLevel level, UUID operation, NpcBase debtor, NpcBase creditor, long now) {
        var server = level.getServer();
        var ledger = CreditLedgerData.get(server);
        InKindCredit debt = ledger.outstandingGoods(debtor.getCharacterId()).stream()
                .filter(value -> value.creditor().equals(creditor.getCharacterId())).findFirst().orElse(null);
        if (debt == null) return false;
        var needs = NpcLifeData.get(server).needs(debtor.getCharacterId());
        Offer payment = needs != null && needs.hunger() < 350
                ? spareFood(RightsStateData.get(server), debtor, debt.item(), debt.outstanding(), now) : null;
        if (payment == null) {
            var life = NpcLifeData.get(server);
            var creditorLife = life.record(creditor.getCharacterId());
            var creditorNeed = life.needs(creditor.getCharacterId());
            boolean consent = creditorLife != null && creditorNeed != null && creditorNeed.hunger() < 350
                    && creditorLife.relations().stream().anyMatch(relation -> relation.otherCharacterId()
                            .equals(debtor.getCharacterId()) && relation.strength() >= 20);
            if (consent && InKindCreditService.deferAfterMeeting(ledger, debt, now)) {
                remember(level, debtor, creditor, "neighbor_food_extension", "邻人同意延后归还口粮", now);
                return true;
            }
            return false;
        }
        move(level, operation, debtor, creditor, payment, TransferIntent.PAYMENT,
                "goods_payment:" + debt.id(), now);
        return true;
    }

    private static Offer spareFood(RightsStateData rights, NpcBase giver, ItemFingerprint requested,
                                   int quantity, long now) {
        UUID id = registerBag(rights, giver);
        Container bag = giver.getPersonalInventory();
        RightsService permissions = new RightsService(rights);
        SubjectRef owner = SubjectRef.character(giver.getCharacterId());
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            var stack = bag.getItem(slot);
            int reserve = stack.is(net.minecraft.world.item.Items.CARROT)
                    && com.jgeted.sagadyssey.core.structure.NaturalFarmRules.isFarmer(giver)
                    ? Math.max(RESERVE, com.jgeted.sagadyssey.core.structure.NaturalFarmRules.SEEDS) : RESERVE;
            if (stack.getCount() <= reserve || !NpcFoodItems.canConsumePlanned(stack, false)) continue;
            var fingerprint = ItemFingerprint.of(stack);
            if ((requested == null || requested.equals(fingerprint))
                    && permissions.can(owner, AssetRight.TRANSFER, id, slot, fingerprint, now).status() == RightsVerdict.Status.ALLOW) {
                return new Offer(fingerprint, Math.min(MAX_OFFER, Math.min(quantity, stack.getCount() - reserve)));
            }
        }
        return null;
    }

    private static TransferRequest move(ServerLevel level, UUID operation, NpcBase giver, NpcBase receiver,
                                        Offer terms, TransferIntent intent, String authority, long now) {
        var server = level.getServer();
        var rights = RightsStateData.get(server);
        UUID source = registerBag(rights, giver);
        UUID destination = registerBag(rights, receiver);
        if (!rights.context(destination).defaultBeneficialOwner().equals(SubjectRef.character(receiver.getCharacterId()))) {
            return null;
        }
        var request = new TransferRequest(operation, SubjectRef.character(giver.getCharacterId()), intent,
                List.of(new TransferLeg(source, destination, terms.item(), terms.quantity())),
                List.of(new ExpectedRevision(source, rights.context(source).revision()),
                        new ExpectedRevision(destination, rights.context(destination).revision())), authority, now);
        var endpoints = Map.of(source, new TransferEndpoint(source, giver.getPersonalInventory()),
                destination, new TransferEndpoint(destination, receiver.getPersonalInventory()));
        var receipt = new TransferService(rights, TransferLedgerData.get(server)).submit(request, endpoints, now);
        return receipt.successful() ? request : null;
    }

    private static UUID registerBag(RightsStateData rights, NpcBase npc) {
        UUID id = ContainerIds.npcPersonal(npc.getCharacterId());
        SubjectRef owner = SubjectRef.character(npc.getCharacterId());
        rights.ensureContext(id, "npc:" + npc.getCharacterId() + ":personal", owner, owner, AccessPolicy.PRIVATE);
        return id;
    }

    private static void remember(ServerLevel level, NpcBase receiver, NpcBase other, String kind,
                                 String summary, long now) {
        NpcLifeData.get(level.getServer()).remember(receiver.getCharacterId(),
                new NpcMemoryRecord(kind, other.getCharacterId(), summary, 8, 40, now, now + 72_000L), now);
    }

    private static void rememberReceipt(ServerLevel level, UUID receiver, UUID other, String kind,
                                        String summary, long completedAt) {
        long now = level.getGameTime();
        long expires = completedAt + 72_000L;
        var lives = NpcLifeData.get(level.getServer());
        var record = lives.record(receiver);
        if (record == null || now >= expires || record.memories().stream().anyMatch(memory ->
                memory.type().equals(kind) && other.equals(memory.subjectCharacterId())
                        && memory.happenedAt() >= completedAt)) return;
        lives.remember(receiver, new NpcMemoryRecord(kind, other, summary, 8, 40, completedAt, expires), now);
    }

    private record Offer(ItemFingerprint item, int quantity) {}
}
