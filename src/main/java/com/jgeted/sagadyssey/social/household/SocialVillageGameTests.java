package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTest;
import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTestHolder;
import com.jgeted.sagadyssey.gametest.PortedGameTests.PrefixGameTestTemplate;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcRelationKind;
import com.jgeted.sagadyssey.social.life.NpcWorkShift;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.social.settlement.SettlementType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder("sagadyssey")
@PrefixGameTestTemplate(false)
public final class SocialVillageGameTests {
    private SocialVillageGameTests() {}

    @GameTest(template = "fieldwork_empty", batch = "npc_social_village", timeoutTicks = 100)
    public static void sixteenResidentsHaveDistinctHomesWorkplacesAndHouseholdStores(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        long now = level.getGameTime();
        String dimension = level.dimension().identifier().toString();
        for (int x = 1; x <= 81; x++) {
            for (int z = 1; z <= 12; z++) h.setBlock(x, 0, z, Blocks.STONE);
        }
        var village = SettlementRegistryData.get(server).create(server, "Mereford", SettlementType.VILLAGE,
                dimension, h.absolutePos(new BlockPos(40, 1, 7)), 48, "sagadyssey:wilderness", null, now);
        var customs = com.jgeted.sagadyssey.social.settlement.SettlementCustomsData.get(server);
        var early = new com.jgeted.sagadyssey.social.settlement.SettlementCustomsData.Customs(
                com.jgeted.sagadyssey.social.settlement.SettlementCustomsData.Era.ENGLAND_1300, 3, 2_000, 11_000);
        var later = new com.jgeted.sagadyssey.social.settlement.SettlementCustomsData.Customs(
                com.jgeted.sagadyssey.social.settlement.SettlementCustomsData.Era.ENGLAND_AFTER_1351, 3, 2_000, 11_000);
        h.assertTrue(customs.bind(village.id(), early) && !customs.bind(village.id(), later),
                "A new historical profile cannot silently replace the registered settlement's customs");
        h.assertTrue(early.marketOpen(72_000, 2_000) && !early.marketOpen(48_000, 74_000),
                "Changing daylight does not change the registered market day");
        h.assertTrue(!early.publicHiringRequired() && later.publicHiringRequired(),
                "Public hiring rules apply only to the later historical profile");
        var households = HouseholdData.get(server);
        var life = NpcLifeData.get(server);
        List<NpcBase> heads = new ArrayList<>();
        for (int family = 0; family < 4; family++) {
            int startX = 2 + family * 20;
            var residents = new ArrayList<NpcBase>();
            for (int person = 0; person < 4; person++) {
                int x = startX + person * 4;
                var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
                h.setBlock(x, 1, 3, bed.setValue(BedBlock.PART, BedPart.FOOT));
                h.setBlock(x + 1, 1, 3, bed.setValue(BedBlock.PART, BedPart.HEAD));
                BlockPos head = h.absolutePos(new BlockPos(x + 1, 1, 3));
                BlockPos work = h.absolutePos(new BlockPos(x, 1, 10));
                h.setBlock(x, 0, 10, Blocks.FARMLAND);
                h.setBlock(x, 1, 10, Blocks.WHEAT);
                var npc = h.spawn(NpcEntityTypes.NPC_BASE.get(), new BlockPos(x, 1, 6));
                npc.setNpcName("Mereford " + (family * 4 + person + 1));
                npc.setProfession(NpcProfession.FARMER);
                npc.setWorkZone(work, work);
                npc.setCommand(NpcCommand.WORK);
                npc.setPersistenceRequired();
                life.registerInstitutional(npc, dimension, village.id(), work, "Mereford home " + (family + 1),
                        head, null, person == 3 ? NpcWorkShift.NIGHT : NpcWorkShift.DAY, now, false);
                life.setHunger(npc.getCharacterId(), family == 0 ? 580 : 0, now);
                h.assertTrue(life.record(npc.getCharacterId()).bedPosition().equals(head), "Resident has the placed bed");
                h.assertTrue(life.record(npc.getCharacterId()).originSettlementId().equals(village.id()),
                        "Resident uses the actual village registration");
                residents.add(npc);
            }
            NpcBase head = residents.getFirst();
            heads.add(head);
            var home = households.create("Mereford home " + (family + 1), dimension, village.id(),
                    head.getCharacterId(), head.blockPosition(), now);
            for (NpcBase member : residents.subList(1, residents.size())) {
                h.assertTrue(households.addMember(home.id(), member.getCharacterId(), HouseholdRole.KIN, now),
                        "Each household has four registered residents");
            }
            for (int i = 0; i < residents.size(); i++) {
                for (int j = i + 1; j < residents.size(); j++) {
                    life.linkRelationship(residents.get(i).getCharacterId(), residents.get(j).getCharacterId(),
                            NpcRelationKind.FAMILY, 20, "Shared household");
                }
            }
            BlockPos storage = new BlockPos(startX, 1, 8);
            h.setBlock(storage, Blocks.BARREL);
            h.assertTrue(households.assignSharedStorage(home.id(), dimension, head.blockPosition(),
                    h.absolutePos(storage)), "Each household has its own physical pantry");
            var pantry = (Container) level.getBlockEntity(h.absolutePos(storage));
            if (family > 0) pantry.setItem(0, new ItemStack(Items.BREAD, 4 + family));
            h.assertTrue(households.forMember(head.getCharacterId()).members().size() == 4,
                    "All members remain in the correct household");
        }
        life.linkRelationship(heads.get(0).getCharacterId(), heads.get(1).getCharacterId(),
                NpcRelationKind.FRIEND, 15, "Known neighboring household");
        h.assertTrue(life.record(heads.getFirst().getCharacterId()).relations().size() == 4,
                "Known neighbor is recorded without making all sixteen residents familiar");
        h.succeed();
    }
}
