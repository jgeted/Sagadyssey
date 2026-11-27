package com.jgeted.sagadyssey.social.justice;

import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTest;
import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTestHolder;
import com.jgeted.sagadyssey.gametest.PortedGameTests.PrefixGameTestTemplate;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.npc.trade.*;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.guild.CraftRank;
import com.jgeted.sagadyssey.social.guild.GuildData;
import com.jgeted.sagadyssey.social.guild.GuildService;
import com.jgeted.sagadyssey.social.institution.*;
import com.jgeted.sagadyssey.social.market.*;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.social.settlement.SettlementType;
import com.jgeted.sagadyssey.worldsim.rights.*;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferEndpoint;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

@GameTestHolder("sagadyssey")
@PrefixGameTestTemplate(false)
public final class MarketQualityComplaintGameTests {
    private MarketQualityComplaintGameTests() {}

    @GameTest(template = "fieldwork_empty", batch = "npc_market_quality", timeoutTicks = 80)
    public static void aPhysicalTradeAndCurrentInspectionCanOpenOneLocalDispute(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        long now = level.getGameTime();
        var buyer = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "QualityBuyer"));
        var point = h.absolutePos(new BlockPos(3, 1, 3));
        buyer.setPos(point.getX() + 0.5, point.getY(), point.getZ() + 0.5);
        buyer.setGameMode(GameType.SURVIVAL);
        CharacterRegistry.ensureCurrent(buyer);
        var seller = h.spawn(NpcEntityTypes.NPC_BASE.get(), new BlockPos(4, 1, 3));
        var buyerId = CharacterRegistry.currentId(buyer);
        var sellerId = seller.getCharacterId();
        var claimant = SubjectRef.character(buyerId);
        var merchant = SubjectRef.character(sellerId);
        var buyerBag = ContainerIds.playerPersonal(buyerId);
        var sellerBag = ContainerIds.npcPersonal(sellerId);
        var rights = RightsStateData.get(server);
        rights.ensureContext(buyerBag, "quality test buyer", claimant, claimant, AccessPolicy.PRIVATE);
        rights.ensureContext(sellerBag, "quality test seller", merchant, merchant, AccessPolicy.PRIVATE);
        var tool = new ItemStack(Items.IRON_PICKAXE);
        tool.setDamageValue(tool.getMaxDamage() - 2);
        var product = ItemFingerprint.of(tool);
        var payment = ItemFingerprint.of(new ItemStack(Items.EMERALD));
        buyer.getInventory().setItem(0, new ItemStack(Items.EMERALD));
        seller.getPersonalInventory().setItem(0, tool);
        var trade = TradeSession.open(buyerId, sellerId, buyerBag, sellerBag, now, now + 200);
        var terms = new TradeProposal(UUID.randomUUID(), trade.id(), 1, buyerId, TradeIntent.SPOT_PURCHASE,
                List.of(new TradeAsset(payment, 1, "Emerald")), List.of(new TradeAsset(product, 1, "Worn pickaxe")),
                now, now + 200);
        var receipt = TradeSettlementService.commit(trade.withProposal(terms, TradeSessionStatus.ACCEPTED, "Agreed"),
                Map.of(buyerBag, new TransferEndpoint(buyerBag, buyer.getInventory()),
                        sellerBag, new TransferEndpoint(sellerBag, seller.getPersonalInventory())),
                rights, TransferLedgerData.get(server), now);
        h.assertTrue(receipt.successful() && receipt.lawful(), "Actual exchange transfers the worn tool");
        int slot = IntStream.range(0, buyer.getInventory().getContainerSize())
                .filter(i -> product.matches(buyer.getInventory().getItem(i))).findFirst().orElseThrow();
        var settlement = SettlementRegistryData.get(server).create(server, "Local market", SettlementType.HAMLET,
                level.dimension().identifier().toString(), point, 16, "sagadyssey:wilderness", null, now);
        LocalMarketData.get(server).record(new MarketTradeRecord(terms.id(), settlement.id(), buyerId, sellerId,
                List.of(new MarketBasketEntry(payment, 1)), List.of(new MarketBasketEntry(product, 1)),
                receipt.completedAt(), true));
        var institutions = InstitutionData.get(server);
        var court = InstitutionService.establish(institutions, rights, UUID.randomUUID(), "Market court",
                InstitutionKind.COURT, settlement.id(), UUID.randomUUID(), merchant, Set.of(OfficeAuthority.ADJUDICATE),
                now, "Local adjudication");
        var guild = InstitutionService.establish(institutions, rights, UUID.randomUUID(), "Tool guild",
                InstitutionKind.CRAFT_GUILD, settlement.id(), UUID.randomUUID(), claimant,
                Set.of(OfficeAuthority.CERTIFY_CRAFT), now, "Tool standards");
        var guilds = GuildData.get(server);
        var appraisals = AppraisalData.get(server);
        String craft = "sagadyssey:blacksmithing";
        var appraisal = AppraisalService.appraise(appraisals, rights, claimant, claimant, buyerBag,
                buyer.getInventory(), slot, now, 200);
        GuildService.certify(institutions, guilds, guild.id(), claimant, claimant, craft, CraftRank.MASTER,
                List.of(appraisal.markId()), now, 0, "Test inspector");
        var standard = GuildService.adoptStandard(institutions, guilds, guild.id(), claimant, craft,
                ItemFingerprint.of(new ItemStack(Items.IRON_PICKAXE)), Set.of(QualityGrade.NEW_OR_FINE),
                now, "Fine pickaxes");
        var inspection = GuildService.inspect(guilds, appraisals, standard.id(), claimant, appraisal.markId(),
                buyerBag, buyer.getInventory(), slot, now);
        h.assertTrue(!inspection.passed(), "Real wear fails the relevant quality standard");
        var claim = MarketQualityComplaint.file(buyer, court.id(), terms.id(), inspection.id());
        var replay = MarketQualityComplaint.file(buyer, court.id(), terms.id(), inspection.id());
        h.assertTrue(claim.id().equals(replay.id()) && claim.evidence().size() == 2 && claim.status().open()
                && claim.respondent().equals(merchant) && claim.decidedBy() == null,
                "One scoped dispute carries the actual exchange and appraisal, with no automatic ruling");
        h.succeed();
    }
}
