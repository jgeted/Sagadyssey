package com.jgeted.sagadyssey.social.justice;

import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.guild.GuildData;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.market.AppraisalData;
import com.jgeted.sagadyssey.social.market.LocalMarketData;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.UUID;

/** A local claim can cite a real trade and a still-verifiable inspection of the complainant's goods. */
@EventBusSubscriber(modid = "sagadyssey")
public final class MarketQualityComplaint {
    private MarketQualityComplaint() {}

    public static DisputeRecord file(ServerPlayer buyer, UUID forumId, UUID tradeId, UUID inspectionId) {
        UUID buyerId = CharacterRegistry.currentId(buyer);
        if (!buyer.isAlive() || buyerId == null) throw new IllegalStateException("需要有效的交易当事人");
        var server = buyer.level().getServer();
        long now = buyer.level().getGameTime();
        var receipt = TransferLedgerData.get(server).receipt(tradeId);
        var trade = LocalMarketData.get(server).trades().stream().filter(entry -> entry.tradeId().equals(tradeId))
                .findFirst().orElse(null);
        if (trade == null || receipt == null || !receipt.successful() || !receipt.lawful()
                || !buyerId.equals(trade.firstParty()) && !buyerId.equals(trade.secondParty())) {
            throw new IllegalStateException("找不到本人可提交的有效交易凭据");
        }
        var settlement = SettlementRegistryData.get(server).byId(trade.settlementId());
        var institutions = InstitutionData.get(server);
        var forum = institutions.institution(forumId);
        if (settlement == null || forum == null || !forum.active() || !settlement.id().equals(forum.settlementId())
                || forum.kind() != com.jgeted.sagadyssey.social.institution.InstitutionKind.COURT
                || !settlement.dimension().equals(buyer.level().dimension().identifier().toString())
                || buyer.blockPosition().distSqr(settlement.center()) > (double) settlement.radius() * settlement.radius()) {
            throw new IllegalStateException("请到有权受理的本地聚落提交");
        }
        var guilds = GuildData.get(server);
        var inspection = guilds.inspections().stream().filter(entry -> entry.id().equals(inspectionId)).findFirst().orElse(null);
        var appraisal = inspection == null ? null : AppraisalData.get(server).byId(inspection.appraisalId());
        var standards = inspection == null ? null : guilds.standard(inspection.standardId());
        SubjectRef claimant = SubjectRef.character(buyerId);
        boolean first = buyerId.equals(trade.firstParty());
        var received = first ? trade.secondToFirst() : trade.firstToSecond();
        if (inspection == null || inspection.passed() || appraisal == null || standards == null || !standards.active()
                || !claimant.equals(appraisal.owner()) || appraisal.issuedAt() < trade.completedAt()
                || !appraisal.fingerprint().itemId().equals(standards.product().itemId())
                || !appraisal.verifies(ContainerIds.playerPersonal(buyerId), appraisal.slot(), buyer.getInventory(), now)
                || received.stream().noneMatch(item -> item.fingerprint().equals(appraisal.fingerprint()))) {
            throw new IllegalStateException("现物或行会鉴定无法与该交易的货品相互核对");
        }
        UUID id = ContainerIds.named("quality-claim:" + buyerId + ":" + tradeId + ":" + inspectionId);
        var justice = JusticeData.get(server);
        var previous = justice.dispute(id);
        if (previous != null) return previous;
        UUID seller = first ? trade.secondParty() : trade.firstParty();
        AdjudicationService.file(justice, institutions, id, forumId, settlement.id(),
                claimant, SubjectRef.character(seller), DisputeType.QUALITY_FRAUD,
                "当事人对所收货物的规格提出异议", now);
        AdjudicationService.submitEvidence(justice, id, new EvidenceRef(ContainerIds.named(id + ":transfer"),
                EvidenceKind.TRANSFER_RECEIPT, tradeId, claimant, now, "当事人的实际交易凭据"));
        return AdjudicationService.submitEvidence(justice, id, new EvidenceRef(ContainerIds.named(id + ":inspection"),
                EvidenceKind.APPRAISAL, appraisal.markId(), claimant, now,
                "现存货品的有效行会鉴定，原批次关联仍待受理人核对"));
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var inspection = Commands.argument("inspection", StringArgumentType.word()).executes(context -> {
            var source = context.getSource();
            var player = source.getPlayerOrException();
            try {
                var dispute = file(player, UUID.fromString(StringArgumentType.getString(context, "forum")),
                        UUID.fromString(StringArgumentType.getString(context, "trade")),
                        UUID.fromString(StringArgumentType.getString(context, "inspection")));
                source.sendSuccess(() -> Component.literal("货品规格异议已受理 " + dispute.id()), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                source.sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var quality = Commands.literal("quality").then(Commands.argument("forum", StringArgumentType.word())
                .then(Commands.argument("trade", StringArgumentType.word()).then(inspection)));
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("dispute").then(quality)));
    }
}
