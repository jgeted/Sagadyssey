package com.jgeted.sagadyssey.npc.identity;

import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTest;
import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTestHolder;
import com.jgeted.sagadyssey.gametest.PortedGameTests.PrefixGameTestTemplate;
import com.jgeted.sagadyssey.knowledge.DisclosurePolicy;
import com.jgeted.sagadyssey.knowledge.FactKey;
import com.jgeted.sagadyssey.knowledge.KnowledgeStateData;
import com.jgeted.sagadyssey.knowledge.PrecisionBand;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.household.HouseholdRole;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcWorkShift;
import com.jgeted.sagadyssey.social.production.ProductionMaterial;
import com.jgeted.sagadyssey.social.production.ProductionOrder;
import com.jgeted.sagadyssey.social.production.ProductionOrderBlocker;
import com.jgeted.sagadyssey.social.production.ProductionOrderData;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.social.settlement.SettlementType;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import java.util.List;
import java.util.UUID;

import static com.jgeted.sagadyssey.npc.identity.NpcConversationAction.*;

@GameTestHolder("sagadyssey")
@PrefixGameTestTemplate(false)
public final class NpcConversationGameTests {
    private NpcConversationGameTests() {}

    @GameTest(template = "fieldwork_empty", batch = "npc_conversation", timeoutTicks = 80)
    public static void conversationIsBoundToTheListenerAndCurrentTurn(GameTestHelper h) {
        NpcBase npc = farmer(h, new BlockPos(4, 1, 4));
        ServerPlayer first = listener(h, new BlockPos(3, 1, 4));
        ServerPlayer second = listener(h, new BlockPos(4, 1, 3));
        UUID id = UUID.randomUUID();
        expect(h, NpcConversationService.respond(first, npc, id, 0, OPEN), "welcome");
        expect(h, NpcConversationService.respond(first, npc, id, 1, SOURCE), "expired");
        expect(h, NpcConversationService.respond(second, npc, id, 1, WORK), "expired");
        UUID secondId = UUID.randomUUID();
        expect(h, NpcConversationService.respond(second, npc, secondId, 0, OPEN), "occupied");
        var work = NpcConversationService.respond(first, npc, id, 1, WORK);
        expect(h, work, "work.farmer");
        h.assertTrue(work.choices().contains(SOURCE), "A supported work answer offers a source question");
        expect(h, NpcConversationService.respond(first, npc, id, 1, WORK), "expired");
        expect(h, NpcConversationService.respond(first, npc, id, 2, SOURCE), "source.self_report");
        place(first, h.absolutePos(new BlockPos(20, 1, 4)));
        expect(h, NpcConversationService.respond(first, npc, id, 3, WORK), "unavailable");
        expect(h, NpcConversationService.respond(second, npc, secondId, 0, OPEN), "welcome");
        NpcConversationService.close(second, secondId);
        h.succeed();
    }

    @GameTest(template = "fieldwork_empty", batch = "npc_conversation", timeoutTicks = 80)
    public static void conversationNewsRequiresSpeakerKnowledgeAndRespectsPrivacyAndAge(GameTestHelper h) {
        NpcBase npc = farmer(h, new BlockPos(4, 1, 4));
        ServerPlayer viewer = listener(h, new BlockPos(3, 1, 4));
        var knowledge = KnowledgeStateData.get(h.getLevel().getServer());
        long now = h.getLevel().getGameTime();
        var privateFact = new FactKey(UUID.randomUUID(), "religion.alms_event", "private");
        var housing = new FactKey(UUID.randomUUID(), "housing_work_opportunity", "v7");
        knowledge.observe(npc.getCharacterId(), privateFact, "private ration count", PrecisionBand.EXACT,
                1, "private donor name", now, 0, DisclosurePolicy.PRIVATE);
        knowledge.observe(UUID.randomUUID(), housing, "another observer", PrecisionBand.EXACT,
                1, "public", now, 0, DisclosurePolicy.PUBLIC);
        UUID id = UUID.randomUUID();
        NpcConversationService.respond(viewer, npc, id, 0, OPEN);
        var unknown = NpcConversationService.respond(viewer, npc, id, 1, NEWS);
        expect(h, unknown, "news.unknown");
        h.assertTrue(!unknown.choices().contains(SOURCE), "A refusal must not reveal the private source");
        knowledge.observe(npc.getCharacterId(), housing, "old opportunity", PrecisionBand.CATEGORY,
                1, "old sign", now - 20, 2, DisclosurePolicy.SHAREABLE);
        NpcConversationService.respond(viewer, npc, id, 2, TOPICS);
        expect(h, NpcConversationService.respond(viewer, npc, id, 3, NEWS), "news.stale");
        NpcConversationService.respond(viewer, npc, id, 4, TOPICS);
        knowledge.testimony(npc.getCharacterId(), UUID.randomUUID(), housing, "reported opportunity",
                PrecisionBand.CATEGORY, 0.6, now, 200, DisclosurePolicy.SHAREABLE);
        expect(h, NpcConversationService.respond(viewer, npc, id, 5, NEWS), "news.housing.reported");
        expect(h, NpcConversationService.respond(viewer, npc, id, 6, SOURCE), "source.testimony");
        NpcConversationService.close(viewer, id);
        h.succeed();
    }

    @GameTest(template = "fieldwork_empty", batch = "npc_conversation", timeoutTicks = 80)
    public static void conversationBackgroundUsesRegisteredOriginsAndActualHouseholdMembership(GameTestHelper h) {
        NpcBase npc = farmer(h, new BlockPos(4, 1, 4));
        NpcBase neighbor = farmer(h, new BlockPos(5, 1, 4));
        ServerPlayer member = listener(h, new BlockPos(4, 1, 3));
        ServerPlayer stranger = listener(h, new BlockPos(3, 1, 4));
        var server = h.getLevel().getServer();
        long now = h.getLevel().getGameTime();
        String dimension = h.getLevel().dimension().identifier().toString();
        var settlements = SettlementRegistryData.get(server);
        var origin = settlements.create(server, "Brierford", SettlementType.HAMLET,
                dimension, npc.blockPosition(), 32, "sagadyssey:wilderness", null, now);
        var otherOrigin = settlements.create(server, "Elmford", SettlementType.HAMLET,
                dimension, neighbor.blockPosition(), 32, "sagadyssey:wilderness", null, now);
        var life = NpcLifeData.get(server);
        life.registerInstitutional(npc, dimension, origin.id(), null, "Brierford home",
                null, null, NpcWorkShift.DAY, now, false);
        life.registerInstitutional(neighbor, dimension, otherOrigin.id(), null, "Elmford home",
                null, null, NpcWorkShift.DAY, now, false);
        var households = HouseholdData.get(server);
        var household = households.create("Hearth", dimension, origin.id(), npc.getCharacterId(), null, now);
        h.assertTrue(household != null && households.addMember(household.id(), CharacterRegistry.currentId(member),
                HouseholdRole.KIN, now), "Test household membership is registered");

        UUID id = UUID.randomUUID();
        NpcConversationService.respond(stranger, npc, id, 0, OPEN);
        expect(h, NpcConversationService.respond(stranger, npc, id, 1, BACKGROUND), "background.origin", "Brierford");
        NpcConversationService.close(stranger, id);
        UUID neighborId = UUID.randomUUID();
        NpcConversationService.respond(stranger, neighbor, neighborId, 0, OPEN);
        expect(h, NpcConversationService.respond(stranger, neighbor, neighborId, 1, BACKGROUND),
                "background.origin", "Elmford");
        NpcConversationService.close(stranger, neighborId);
        UUID memberId = UUID.randomUUID();
        NpcConversationService.respond(member, npc, memberId, 0, OPEN);
        expect(h, NpcConversationService.respond(member, npc, memberId, 1, BACKGROUND),
                "background.household", "Hearth");
        NpcConversationService.close(member, memberId);
        UUID returnId = UUID.randomUUID();
        expect(h, NpcConversationService.respond(stranger, npc, returnId, 0, OPEN), "welcome_back");
        NpcConversationService.close(stranger, returnId);
        h.succeed();
    }

    @GameTest(template = "fieldwork_empty", batch = "npc_conversation", timeoutTicks = 80)
    public static void conversationReflectsOnlyTheWorkersOwnBlockedOrder(GameTestHelper h) {
        var smith = farmer(h, new BlockPos(4, 1, 4));
        smith.setProfession(NpcProfession.BLACKSMITH);
        var viewer = listener(h, new BlockPos(3, 1, 4));
        var server = h.getLevel().getServer();
        var orders = ProductionOrderData.get(server);
        var owner = SubjectRef.character(smith.getCharacterId());
        var dimension = h.getLevel().dimension().identifier().toString();
        long now = h.getLevel().getGameTime();
        var order = ProductionOrder.open(UUID.randomUUID(), owner, owner, "sagadyssey:test_iron_pickaxe",
                List.of(new ProductionMaterial(ItemFingerprint.of(new ItemStack(Items.IRON_INGOT)), 3)),
                new ProductionMaterial(ItemFingerprint.of(new ItemStack(Items.IRON_PICKAXE)), 1),
                80, UUID.randomUUID(), dimension, smith.blockPosition(), UUID.randomUUID(),
                dimension, smith.blockPosition(), now, "Private order note");
        orders.put(order);
        UUID id = UUID.randomUUID();
        NpcConversationService.respond(viewer, smith, id, 0, OPEN);
        expect(h, NpcConversationService.respond(viewer, smith, id, 1, WORK), "work.blacksmith");
        order = order.claim(smith.getCharacterId(), now, "Private order assignment");
        orders.put(order);
        NpcConversationService.respond(viewer, smith, id, 2, TOPICS);
        expect(h, NpcConversationService.respond(viewer, smith, id, 3, WORK), "work.order");
        order = order.block(new ProductionOrderBlocker("MISSING_INPUT", "Private inventory detail", now + 100),
                now, "Private inventory detail");
        orders.put(order);
        NpcConversationService.respond(viewer, smith, id, 4, TOPICS);
        expect(h, NpcConversationService.respond(viewer, smith, id, 5, WORK), "work.missing_material");
        NpcConversationService.close(viewer, id);
        h.succeed();
    }

    private static void expect(GameTestHelper h, NpcConversationService.Response response,
                               String key, Object... arguments) {
        Component expected = Component.translatable("dialogue.sagadyssey.social." + key, arguments);
        h.assertTrue(expected.equals(response.line()), "Expected " + expected + " but got " + response.line());
    }

    private static NpcBase farmer(GameTestHelper h, BlockPos relative) {
        NpcBase npc = new NpcBase(NpcEntityTypes.NPC_BASE.get(), h.getLevel());
        npc.setProfession(NpcProfession.FARMER);
        npc.setNoAi(true);
        place(npc, h.absolutePos(relative));
        h.getLevel().addFreshEntity(npc);
        return npc;
    }

    private static ServerPlayer listener(GameTestHelper h, BlockPos relative) {
        ServerPlayer player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "DialogueTest"));
        player.setGameMode(GameType.SURVIVAL);
        place(player, h.absolutePos(relative));
        CharacterRegistry.ensureCurrent(player);
        return player;
    }

    private static void place(net.minecraft.world.entity.Entity entity, BlockPos pos) {
        entity.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }
}
