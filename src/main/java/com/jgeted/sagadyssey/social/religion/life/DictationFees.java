package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.religion.ReligionData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.TempleRecord;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** A chapel's quoted charge is settled only against the finished commissioned manuscript. */
public final class DictationFees {
    private static final ItemFingerprint EMERALD = new ItemFingerprint("minecraft:emerald", 0);

    private DictationFees() {}

    record Quote(int emeralds, int attempt) {
        Quote {
            if (emeralds < 0 || emeralds > 64 || attempt < 0) throw new IllegalArgumentException("invalid dictation quote");
        }
    }

    public static void setRate(MinecraftServer server, TempleRecord temple, ServerPlayer manager, int emeralds) {
        UUID person = ReligionService.currentCharacter(manager);
        long now = manager.level().getGameTime();
        if (person == null || !ChurchLifeService.present(manager, temple, temple.counter())
                || !InstitutionData.get(server).authority(SubjectRef.character(person), temple.id(),
                        OfficeAuthority.MANAGE_TREASURY, now).allowed()) {
            throw new IllegalStateException("须由在场的财库负责人登记文书费用");
        }
        ChurchLifeData.get(server).dictationRate(temple.id(), emeralds);
    }

    public static int quoted(MinecraftServer server, UUID draft) {
        return ChurchLifeData.get(server).dictationQuote(draft).emeralds();
    }

    static UUID activity(UUID draft) {
        return ContainerIds.named("confirmed-dictation:" + draft);
    }

    private static UUID operation(UUID draft, Quote quote) {
        return ContainerIds.named("dictation-collection:" + draft + ":" + quote.attempt());
    }

    static boolean canReadCopy(MinecraftServer server, ChurchRecord record, UUID reader) {
        if (record.source() == null || !activity(record.source()).equals(record.id())) return true;
        var data = ChurchLifeData.get(server);
        var quote = data.dictationQuote(record.source());
        var draft = data.findRecord(record.source());
        return draft == null || !draft.author().equals(reader) || quote.emeralds() == 0
                || paidReceipt(server, draft, record, quote) != null;
    }

    private static TransferReceipt paidReceipt(MinecraftServer server, ChurchRecord draft, ChurchRecord copy, Quote quote) {
        var ledger = TransferLedgerData.get(server);
        var id = operation(draft.id(), quote);
        var receipt = ledger.receipt(id);
        if (receipt == null || !receipt.successful()) return null;
        UUID bag = ContainerIds.playerPersonal(draft.author());
        var expected = deliveryLegs(draft.custodian(), bag, copy, quote);
        var identity = ledger.requestIdentity(id);
        var request = identity == null ? null : TransferRequest.fromIdentity(id, identity, receipt.completedAt());
        if (!receipt.lawful() || request == null || request.intent() != intent(quote)
                || !request.initiatedBy().equals(SubjectRef.character(draft.author()))
                || !request.legs().equals(expected)
                || !request.sourceAuthorities().equals(Map.of(draft.custodian(), SubjectRef.institution(draft.temple())))
                || !request.authority().equals("dictation:" + draft.id())) {
            throw new IllegalStateException("原文书费用回执不一致，须核对财库记录");
        }
        return receipt;
    }

    private static List<TransferLeg> deliveryLegs(UUID archive, UUID purse, ChurchRecord copy, Quote quote) {
        var legs = new ArrayList<TransferLeg>(2);
        if (quote.emeralds() > 0) legs.add(new TransferLeg(purse, archive, EMERALD, quote.emeralds()));
        legs.add(new TransferLeg(archive, purse, copy.physical(), 1));
        return List.copyOf(legs);
    }

    private static TransferIntent intent(Quote quote) {
        return quote.emeralds() == 0 ? TransferIntent.DELIVERY : TransferIntent.PAYMENT;
    }

    public static TransferReceipt collect(MinecraftServer server, UUID draftId, ServerPlayer requester) {
        var data = ChurchLifeData.get(server);
        var draft = data.record(draftId);
        var temple = ReligionData.get(server).temple(draft.temple());
        UUID person = ReligionService.currentCharacter(requester);
        if (!"church.dictation_draft".equals(draft.predicate()) || !Objects.equals(person, draft.author())
                || !ChurchLifeService.present(requester, temple, temple.treasury().position())) {
            throw new IllegalStateException("只有原委托人能到场领取自己的文书");
        }
        var quote = data.dictationQuote(draftId);
        UUID activity = activity(draftId);
        var copy = data.findRecord(activity);
        if (copy == null || copy.physical() == null || !draftId.equals(copy.source())
                || data.activity(activity).stage() != ChurchActivity.Stage.COMPLETED) {
            throw new IllegalStateException("请等书记完成实际制作后再来");
        }
        var prior = paidReceipt(server, draft, copy, quote);
        if (prior != null) return prior;
        var treasury = temple.treasury();
        var box = SupplyFlowService.container(server, treasury);
        if (!treasury.containerId().equals(draft.custodian()) || box == null
                || !SupplyFlowService.validOwner(server, treasury) || !ChurchLifeService.physicalPresent(server, copy)) {
            throw new IllegalStateException("未找到有权交付的原文书");
        }
        var ledger = TransferLedgerData.get(server);
        if (ledger.receipt(operation(draftId, quote)) != null) quote = data.retryDictation(draftId, quote);
        var payer = SubjectRef.character(person);
        var payee = SubjectRef.institution(temple.id());
        UUID purse = ContainerIds.playerPersonal(person);
        UUID archive = treasury.containerId();
        var rights = RightsStateData.get(server);
        var personal = rights.ensureContext(purse, "player:" + person + ":personal", payer, payer, AccessPolicy.PRIVATE);
        if (!personal.defaultBeneficialOwner().equals(payer)) throw new IllegalStateException("个人库存归属待核对");
        long now = requester.level().getGameTime();
        var request = new TransferRequest(operation(draftId, quote), payer, intent(quote),
                deliveryLegs(archive, purse, copy, quote),
                List.of(new ExpectedRevision(purse, personal.revision()),
                        new ExpectedRevision(archive, rights.context(archive).revision())),
                "dictation:" + draftId, now, Map.of(archive, payee));
        var receipt = new TransferService(rights, ledger).submit(request, Map.of(
                purse, new TransferEndpoint(purse, requester.getInventory()), archive, new TransferEndpoint(archive, box)), now);
        if (!receipt.successful() || !receipt.lawful()) throw new IllegalStateException("未能同时交付费用与原文书，请核对绿宝石和库存空间");
        return receipt;
    }
}
