package com.jgeted.sagadyssey.npc.brain.life;

import com.jgeted.sagadyssey.gametest.PortedGameTests.*;

import com.jgeted.sagadyssey.core.MinecraftApi;
import net.minecraft.core.UUIDUtil;

import com.jgeted.sagadyssey.npc.brain.execution.*;
import com.jgeted.sagadyssey.npc.brain.persistence.*;
import com.jgeted.sagadyssey.npc.brain.plan.*;
import com.jgeted.sagadyssey.npc.entity.*;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.life.*;
import com.jgeted.sagadyssey.social.household.*;
import com.jgeted.sagadyssey.worldsim.rights.*;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("sagadyssey")
@PrefixGameTestTemplate(false)
@net.neoforged.fml.common.EventBusSubscriber(modid="sagadyssey")
public final class LifeGameTests {
    private static CompoundTag previous;
    @net.neoforged.bus.api.SubscribeEvent public static void restoreCheckpoint(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        previous=null;
        if(!Boolean.getBoolean("sagadyssey.phase4.requireRestart"))return;
        var server=event.getServer();
        try {
            previous=NbtIo.readCompressed(server.getWorldPath(LevelResource.ROOT).resolve("phase5-restart-checkpoint.nbt"),NbtAccounter.unlimitedHeap());
            server.getWorldData().overworldData().setGameTime(Math.max(server.overworld().getGameTime(),previous.getLongOr("Time", 0L)+1));
            var pos=BlockPos.of(previous.getLongOr("Position", 0L));server.overworld().setChunkForced(pos.getX()>>4,pos.getZ()>>4,true);server.overworld().getChunkAt(pos);
        }catch(Exception e){throw new IllegalStateException("phase5 previous-process checkpoint required",e);}
    }
    @BeforeBatch(batch="phase5") public static void day(ServerLevel level) { level.setDayTime(1000); }
    @BeforeBatch(batch="phase5_sleep") public static void night(ServerLevel level) { level.setDayTime(13000); }

    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=500)
    public static void eatsActualBagFoodOnceAndProducesCheckpoint(GameTestHelper h) {
        floor(h);var npc=npc(h,new BlockPos(2,1,5),null,null);npc.getPersonalInventory().setItem(0,new ItemStack(Items.BREAD,2));
        var life=NpcLifeData.get(h.getLevel().getServer());life.setHunger(npc.getCharacterId(),700,h.getLevel().getGameTime());
        h.runAtTickTime(200,()->{
            h.assertTrue(npc.getPersonalInventory().getItem(0).getCount()==1,"one physical food consumed, no repeat");
            h.assertTrue(life.needs(npc.getCharacterId()).hunger()<350,"real food reduces hunger");
            var plan=NpcBrainRuntime.data(MinecraftApi.server(npc)).history(npc.getUUID()).stream().filter(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.kind()==NpcPlanKind.NEED&&p.status()==NpcPlanStatus.SUCCEEDED).findFirst().orElseThrow();
            h.assertTrue("DONE".equals(LifeActivityData.get(MinecraftApi.server(npc)).settlement(plan.id()+":2")),"one persistent food receipt");
            npc.setCommand(NpcCommand.STAY);NpcBrainRuntime.cancel(npc,PlanCancellationReason.MANUAL,"checkpoint parking after actual meal");
            var parked=h.absolutePos(new BlockPos(4096,1,4096));
            h.getLevel().setChunkForced(parked.getX()>>4,parked.getZ()>>4,true);h.getLevel().getChunkAt(parked);
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)h.getLevel().setBlock(parked.offset(x,-1,z),Blocks.STONE.defaultBlockState(),3);
            npc.teleportTo(parked.getX()+.5,parked.getY(),parked.getZ()+.5);npc.getNavigation().stop();
            var marker=new CompoundTag();marker.store("Npc", UUIDUtil.CODEC,npc.getUUID());marker.store("Character", UUIDUtil.CODEC,npc.getCharacterId());marker.putString("Receipt",plan.id()+":2");marker.putLong("Position",parked.asLong());marker.putLong("Time",h.getLevel().getGameTime());
            h.runAtTickTime(220,()->{
                marker.putLong("Time",h.getLevel().getGameTime());
                var needs=life.needs(npc.getCharacterId());marker.putInt("Hunger",needs.hunger());marker.putLong("LastAte",needs.lastAteAt());
                try{NbtIo.writeCompressed(marker,MinecraftApi.server(npc).getWorldPath(LevelResource.ROOT).resolve("phase5-restart-checkpoint.nbt"));MinecraftApi.server(npc).saveEverything(true,true,true);}
                catch(Exception e){throw new IllegalStateException(e);}h.succeed();
            });
        });
    }
    @GameTest(template="fieldwork_empty",batch="phase5_restart",timeoutTicks=300)
    public static void wholeProcessRestartRetainsActualMealAndReceipt(GameTestHelper h) {
        if(!Boolean.getBoolean("sagadyssey.phase4.requireRestart")){h.succeed();return;}
        var pos=BlockPos.of(previous.getLongOr("Position", 0L));h.getLevel().setChunkForced(pos.getX()>>4,pos.getZ()>>4,true);h.getLevel().getChunkAt(pos);
        h.succeedWhen(()->{
            h.assertTrue(previous!=null,"previous process mandatory");var saved=LifeTaskExecutor.peer(h.getLevel(),previous.read("Npc", UUIDUtil.CODEC).orElseThrow());
            h.assertTrue(saved!=null,"same entity restored from chunk save");
            h.assertTrue(saved.getPersonalInventory().getItem(0).is(Items.BREAD)&&saved.getPersonalInventory().getItem(0).getCount()==1,"no second meal or cloned food across restart");
            var needs=NpcLifeData.get(MinecraftApi.server(saved)).needs(saved.getCharacterId());
            long expectedGain=(h.getLevel().getGameTime()-previous.getLongOr("Time", 0L))/200*2;
            h.assertTrue(previous.contains("Hunger")&&needs.hunger()>=previous.getIntOr("Hunger", 0)
                    && needs.hunger()<=previous.getIntOr("Hunger", 0)+expectedGain+4&&needs.lastAteAt()==previous.getLongOr("LastAte", 0L),
                    "same meal retained; subsequent loaded/L1 resting hunger advances without a phantom second meal: "+needs);
            h.assertTrue("DONE".equals(LifeActivityData.get(MinecraftApi.server(saved)).settlement(previous.getStringOr("Receipt", ""))),"meal receipt retained across process restart");
            var rights=RightsStateData.get(MinecraftApi.server(saved));var bag=ContainerIds.npcPersonal(saved.getCharacterId());
            h.assertTrue(rights.context(bag)!=null&&rights.context(bag).revision()==1
                    && new RightsService(rights).can(SubjectRef.character(saved.getCharacterId()),AssetRight.CONSUME,bag,0,ItemFingerprint.of(saved.getPersonalInventory().getItem(0)),h.getLevel().getGameTime()).status()==RightsVerdict.Status.ALLOW,"meal ownership and single consumption revision survive restart");
        });
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=600)
    public static void walksToPrivateFoodAndConsumesWithRights(GameTestHelper h) {
        floor(h);h.setBlock(15,1,5,Blocks.BARREL);var npc=npc(h,new BlockPos(2,1,5),null,new BlockPos(15,1,5));
        var barrel=(Container)com.jgeted.sagadyssey.gametest.PortedGameTests.blockEntity(h, new BlockPos(15,1,5));barrel.setItem(0,new ItemStack(Items.BREAD,2));
        NpcLifeData.get(MinecraftApi.server(npc)).setHunger(npc.getCharacterId(),700,h.getLevel().getGameTime());
        h.succeedWhen(()->{h.assertTrue(barrel.getItem(0).getCount()==1,"one real private ration consumed");h.assertTrue(npc.getX()>h.absolutePos(new BlockPos(10,1,5)).getX(),"walked to storage instead of remote consumption");});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=400)
    public static void foreignOwnedFoodCannotBeEaten(GameTestHelper h) {
        floor(h);var npc=npc(h,new BlockPos(2,1,5),null,null);npc.getPersonalInventory().setItem(0,new ItemStack(Items.BREAD,2));
        var owner=SubjectRef.character(npc.getCharacterId());var rights=RightsStateData.get(MinecraftApi.server(npc));var id=ContainerIds.npcPersonal(npc.getCharacterId());
        rights.ensureContext(id,"test:foreignfood",owner,owner,AccessPolicy.PRIVATE);
        rights.putClaim(new AssetClaim(UUID.randomUUID(),id,0,ItemFingerprint.of(npc.getPersonalInventory().getItem(0)),2,SubjectRef.character(UUID.randomUUID()),owner,Set.of(),Set.of(),"borrowed, no consumption grant",0));
        NpcLifeData.get(MinecraftApi.server(npc)).setHunger(npc.getCharacterId(),700,h.getLevel().getGameTime());
        h.runAtTickTime(250,()->{h.assertTrue(npc.getPersonalInventory().getItem(0).getCount()==2,"borrowed food untouched");h.assertTrue(NpcLifeData.get(MinecraftApi.server(npc)).needs(npc.getCharacterId()).hunger()>=700,"no fake feeding");h.succeed();});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=500)
    public static void familyCareUsesOneRealRationAtRecipient(GameTestHelper h) {
        floor(h);var carer=npc(h,new BlockPos(2,1,5),null,null);var recipient=npc(h,new BlockPos(5,1,5),null,null);
        var home=HouseholdData.get(MinecraftApi.server(carer)).create("test household",h.getLevel().dimension().identifier().toString(),null,carer.getCharacterId(),carer.blockPosition(),h.getLevel().getGameTime());
        HouseholdData.get(MinecraftApi.server(carer)).addMember(home.id(),recipient.getCharacterId(),HouseholdRole.KIN,h.getLevel().getGameTime());
        carer.getPersonalInventory().setItem(0,new ItemStack(Items.BREAD,2));var life=NpcLifeData.get(MinecraftApi.server(carer));life.setHunger(recipient.getCharacterId(),700,h.getLevel().getGameTime());
        h.succeedWhen(()->{h.assertTrue(carer.getPersonalInventory().getItem(0).getCount()==1,"carer provides one owned ration");h.assertTrue(life.needs(recipient.getCharacterId()).hunger()<350,"actual recipient fed");h.assertTrue(life.record(recipient.getCharacterId()).memories().stream().anyMatch(m->m.type().equals("family_care")),"care remembered");});
    }
    @GameTest(template="fieldwork_empty",batch="phase5_sleep",timeoutTicks=700)
    public static void privateBedSleepWakesAndReleasesReservation(GameTestHelper h) {
        floor(h);bed(h,8,5);bedRoof(h);h.setBlock(8,1,4,Blocks.TORCH);
        var npc=npc(h,new BlockPos(2,1,5),new BlockPos(9,1,5),null);
        boolean[] slept={false};h.onEachTick(()->{if(npc.isSleeping())slept[0]=true;});
        h.runAtTickTime(450,()->{h.assertTrue(slept[0],"real bed sleep entered: "+diagnostic(npc));h.getLevel().setDayTime(1000);});
        h.runAtTickTime(550,()->{h.assertTrue(!npc.isSleeping(),"wakes when sleep window ends");h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(npc)).history(npc.getUUID()).stream().anyMatch(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.status()==NpcPlanStatus.SUCCEEDED),"sleep plan terminates");h.succeed();});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=800)
    public static void knownFriendsConverseTogetherAndSettleOnce(GameTestHelper h) {
        floor(h);var a=npc(h,new BlockPos(3,1,5),null,null);var b=npc(h,new BlockPos(6,1,5),null,null);
        var life=NpcLifeData.get(MinecraftApi.server(a));life.linkRelationship(a.getCharacterId(),b.getCharacterId(),NpcRelationKind.FRIEND,10,"known friend");
        h.succeedWhen(()->{
            var sessions=LifeActivityData.get(MinecraftApi.server(a)).sessions().stream().filter(s->s.first().equals(a.getUUID())||s.second().equals(a.getUUID())).toList();
            h.assertTrue(sessions.stream().anyMatch(s->s.status()==ConversationSession.Status.SUCCEEDED),"real synchronized conversation completed: "+sessions+"; first "+diagnostic(a)+"; second "+diagnostic(b));
            h.assertTrue(life.record(a.getCharacterId()).memories().stream().anyMatch(m->m.type().equals("conversation")),"first remembers conversation");
            h.assertTrue(life.record(b.getCharacterId()).memories().stream().anyMatch(m->m.type().equals("conversation")),"second remembers same encounter");
            h.assertTrue(life.record(a.getCharacterId()).relations().getFirst().strength()==12,"one relationship outcome only");
        });
    }

    @GameTest(template="fieldwork_empty", batch="phase5", timeoutTicks=1_600)
    public static void neighborsBorrowAndRepayFoodWithoutPlayerAction(GameTestHelper h) {
        floor(h);
        var borrower = npc(h, new BlockPos(3, 1, 5), null, null);
        var lender = npc(h, new BlockPos(6, 1, 5), null, null);
        var server = h.getLevel().getServer();
        long now = h.getLevel().getGameTime();
        String dimension = h.getLevel().dimension().identifier().toString();
        UUID settlement = UUID.randomUUID();
        var homes = HouseholdData.get(server);
        homes.create("Borrower's household", dimension, settlement, borrower.getCharacterId(), borrower.blockPosition(), now);
        homes.create("Lender's household", dimension, settlement, lender.getCharacterId(), lender.blockPosition(), now);
        var life = NpcLifeData.get(server);
        life.linkRelationship(borrower.getCharacterId(), lender.getCharacterId(), NpcRelationKind.FRIEND, 15, "neighbors");
        life.setHunger(borrower.getCharacterId(), 600, now);
        life.setHunger(lender.getCharacterId(), 0, now);
        lender.getPersonalInventory().setItem(0, new ItemStack(Items.BREAD, 4));
        var credit = com.jgeted.sagadyssey.social.credit.CreditLedgerData.get(server);
        var issued = new java.util.concurrent.atomic.AtomicReference<com.jgeted.sagadyssey.social.credit.InKindCredit>();
        h.onEachTick(() -> {
            if (issued.get() != null) return;
            var outstanding = credit.outstandingGoods(borrower.getCharacterId());
            if (outstanding.isEmpty()) return;
            var agreement = outstanding.getFirst();
            h.assertTrue(agreement.principal() == 2 && agreement.outstanding() == 2,
                    "only the two physically delivered portions were borrowed");
            h.assertTrue(lender.getPersonalInventory().getItem(0).getCount() == 2,
                    "lender retains two portions");
            var receipt = TransferLedgerData.get(server).receipt(agreement.id());
            h.assertTrue(receipt != null && receipt.successful(), "loan has a real transfer receipt");
            var activities = LifeActivityData.get(server);
            var meeting = activities.sessions().stream()
                    .filter(session -> ContainerIds.named("neighbor-aid:" + session.id()).equals(agreement.id()))
                    .findFirst().orElseThrow();
            var proposal = activities.foodProposal(meeting.id());
            h.assertTrue(proposal.requested() == 4 && proposal.offered() == 2 && proposal.revision() == 3,
                    "A smaller offer was accepted before delivery");
            h.assertTrue(com.jgeted.sagadyssey.social.household.NeighborAidService.recoverMeeting(h.getLevel(), meeting.id())
                    && credit.goodsCredit(agreement.id()).outstanding() == 2
                    && lender.getPersonalInventory().getItem(0).getCount() == 2,
                    "A durable receipt can be reconciled without transferring the food again");
            h.assertTrue(life.record(borrower.getCharacterId()).memories().stream()
                            .filter(memory -> memory.type().equals("neighbor_food_borrowed")).count() == 1
                    && life.record(lender.getCharacterId()).memories().stream()
                            .filter(memory -> memory.type().equals("neighbor_food_provided")).count() == 1,
                    "Both parties remember the actual delivery once after reconciliation");
            issued.set(agreement);
            // Represents a later stock replenishment in the fixture. Repayment still needs a real meeting.
            life.setHunger(borrower.getCharacterId(), 0, h.getLevel().getGameTime());
            borrower.getPersonalInventory().setItem(0, new ItemStack(Items.BREAD, 4));
        });
        h.succeedWhen(() -> {
            var agreement = issued.get();
            h.assertTrue(agreement != null, "neighbors met and borrowed actual food: "
                    + diagnostic(borrower) + "; " + diagnostic(lender));
            h.assertTrue(credit.goodsCredit(agreement.id()).outstanding() == 0, "physical repayment settled the debt");
            h.assertTrue(borrower.getPersonalInventory().getItem(0).getCount() == 2, "borrower paid two portions");
            h.assertTrue(lender.getPersonalInventory().getItem(0).getCount() == 4, "lender received two portions");
            h.assertTrue(life.record(borrower.getCharacterId()).memories().stream()
                            .anyMatch(memory -> memory.type().equals("neighbor_food_repaid"))
                    && life.record(lender.getCharacterId()).memories().stream()
                            .anyMatch(memory -> memory.type().equals("neighbor_food_returned")),
                    "Both parties remember the actual repayment");
            if ("write".equals(System.getProperty("sagadyssey.npc.social.checkpoint"))) {
                var payment = LifeActivityData.get(server).sessions().stream()
                        .map(session -> ContainerIds.named("neighbor-aid:" + session.id()))
                        .filter(operation -> agreement.id().equals(credit.goodsPayment(operation)))
                        .findFirst().orElseThrow();
                var checkpoint = new CompoundTag();
                checkpoint.store("Loan", UUIDUtil.CODEC, agreement.id());
                checkpoint.store("Payment", UUIDUtil.CODEC, payment);
                checkpoint.store("Debtor", UUIDUtil.CODEC, agreement.debtor());
                try {
                    NbtIo.writeCompressed(checkpoint, server.getWorldPath(LevelResource.ROOT).resolve("npc-food-credit-checkpoint.nbt"));
                } catch (java.io.IOException error) {
                    throw new IllegalStateException("Cannot save credit restart checkpoint", error);
                }
            }
        });
    }

    @GameTestGenerator
    public static Collection<TestFunction> foodCreditRestartTest() {
        if (!"read".equals(System.getProperty("sagadyssey.npc.social.checkpoint"))) return List.of();
        return List.of(new TestFunction("npc_food_credit_restart", "food_credit_survives_process_restart",
                "sagadyssey:fieldwork_empty", 80, 0, true, LifeGameTests::checkFoodCreditRestart));
    }

    @BeforeBatch(batch="npc_aid_cases")
    public static void aidCasesDay(ServerLevel level) { level.setDayTime(1_000); }

    @GameTest(template="fieldwork_empty", batch="npc_aid_cases", timeoutTicks=1_000)
    public static void emergencyGiftTransfersFoodWithoutDebt(GameTestHelper h) {
        checkNeighborOffer(h, true);
    }

    @GameTest(template="fieldwork_empty", batch="npc_aid_cases", timeoutTicks=1_000)
    public static void changedStockInvalidatesAnAcceptedFoodOffer(GameTestHelper h) {
        checkNeighborOffer(h, false);
    }

    private static void checkNeighborOffer(GameTestHelper h, boolean emergency) {
        floor(h);
        var borrower = npc(h, new BlockPos(3, 1, 5), null, null);
        var provider = npc(h, new BlockPos(6, 1, 5), null, null);
        var server = h.getLevel().getServer();
        long now = h.getLevel().getGameTime();
        String dimension = h.getLevel().dimension().identifier().toString();
        UUID settlement = UUID.randomUUID();
        var homes = HouseholdData.get(server);
        homes.create("Food seeker", dimension, settlement, borrower.getCharacterId(), borrower.blockPosition(), now);
        homes.create("Food provider", dimension, settlement, provider.getCharacterId(), provider.blockPosition(), now);
        var life = NpcLifeData.get(server);
        life.linkRelationship(borrower.getCharacterId(), provider.getCharacterId(), NpcRelationKind.FRIEND, 15, "neighbors");
        life.setHunger(borrower.getCharacterId(), emergency ? 850 : 600, now);
        life.setHunger(provider.getCharacterId(), 0, now);
        provider.getPersonalInventory().setItem(0, new ItemStack(Items.BREAD, 4));
        pair(h, borrower, provider, 200);
        var changed = new java.util.concurrent.atomic.AtomicBoolean();
        if (!emergency) {
            h.onEachTick(() -> {
                if (changed.get()) return;
                var activities = LifeActivityData.get(server);
                var accepted = activities.sessions().stream().map(session -> activities.foodProposal(session.id()))
                        .filter(Objects::nonNull).filter(proposal -> proposal.borrower().equals(borrower.getCharacterId()))
                        .filter(proposal -> proposal.stage() == com.jgeted.sagadyssey.social.household.NeighborFoodProposal.Stage.ACCEPTED)
                        .findFirst().orElse(null);
                if (accepted != null) {
                    provider.getPersonalInventory().setItem(0, new ItemStack(Items.BREAD, 2));
                    changed.set(true);
                }
            });
        }
        h.succeedWhen(() -> {
            var activities = LifeActivityData.get(server);
            var expected = emergency ? com.jgeted.sagadyssey.social.household.NeighborFoodProposal.Stage.FULFILLED
                    : com.jgeted.sagadyssey.social.household.NeighborFoodProposal.Stage.BLOCKED;
            h.assertTrue(activities.sessions().stream().map(session -> activities.foodProposal(session.id()))
                    .filter(Objects::nonNull).anyMatch(proposal -> proposal.borrower().equals(borrower.getCharacterId())
                            && proposal.stage() == expected), "The physical offer reached its expected final state: "
                    + diagnostic(borrower) + "; " + diagnostic(provider));
            h.assertTrue(com.jgeted.sagadyssey.social.credit.CreditLedgerData.get(server)
                    .outstandingGoods(borrower.getCharacterId()).isEmpty(), "There is no debt without a valid loan delivery");
            h.assertTrue(provider.getPersonalInventory().getItem(0).getCount() == 2, "Two reserved portions remain");
            if (emergency) {
                h.assertTrue(life.record(borrower.getCharacterId()).memories().stream()
                        .anyMatch(memory -> memory.type().equals("neighbor_food_gift")), "Real emergency gift remembered");
            } else {
                h.assertTrue(changed.get() && borrower.getPersonalInventory().isEmpty(),
                        "The old accepted proposal cannot consume a changed stock");
            }
        });
    }

    private static void checkFoodCreditRestart(GameTestHelper h) {
        var server = h.getLevel().getServer();
        try {
            var checkpoint = NbtIo.readCompressed(server.getWorldPath(LevelResource.ROOT).resolve("npc-food-credit-checkpoint.nbt"),
                    NbtAccounter.unlimitedHeap());
            UUID agreementId = checkpoint.read("Loan", UUIDUtil.CODEC).orElseThrow();
            UUID payment = checkpoint.read("Payment", UUIDUtil.CODEC).orElseThrow();
            var credits = com.jgeted.sagadyssey.social.credit.CreditLedgerData.get(server);
            var agreement = credits.goodsCredit(agreementId);
            h.assertTrue(agreement != null && agreement.principal() == 2 && agreement.outstanding() == 0,
                    "The settled physical loan survived process restart");
            h.assertTrue(agreementId.equals(credits.goodsPayment(payment)), "Payment remains bound to that loan");
            var transfers = TransferLedgerData.get(server);
            var receipt = transfers.receipt(payment);
            h.assertTrue(receipt != null && receipt.successful(), "The actual payment receipt is still available");
            var request = TransferRequest.fromIdentity(payment, transfers.requestIdentity(payment), receipt.completedAt());
            com.jgeted.sagadyssey.social.credit.InKindCreditService.confirmPayment(credits, transfers, request, agreementId);
            h.assertTrue(credits.goodsCredit(agreementId).outstanding() == 0, "Replaying the receipt has no second effect");
            h.succeed();
        } catch (java.io.IOException error) {
            throw new IllegalStateException("A stopped 1.21.11 credit test world is required", error);
        }
    }
    @GameTest(template="fieldwork_empty",batch="phase5_meal",timeoutTicks=1_200)
    public static void householdVisitConsumesOnlyTwoRealMealPortions(GameTestHelper h) {
        floor(h);
        h.getLevel().setDayTime(9_500);
        bed(h, 4, 3);
        var a = npc(h, new BlockPos(4, 1, 5), new BlockPos(5, 1, 3), null);
        var b = npc(h, new BlockPos(6, 1, 5), null, null);
        var server = h.getLevel().getServer();
        long now = h.getLevel().getGameTime();
        var home = HouseholdData.get(server);
        String dimension = h.getLevel().dimension().identifier().toString();
        var household = home.create("Shared hearth", dimension, UUID.randomUUID(),
                a.getCharacterId(), a.blockPosition(), now);
        home.addMember(household.id(), b.getCharacterId(), HouseholdRole.KIN, now);
        var storage = new BlockPos(5, 1, 7);
        h.setBlock(storage, Blocks.BARREL);
        var pantry = (Container) h.getLevel().getBlockEntity(h.absolutePos(storage));
        pantry.setItem(0, new ItemStack(Items.BREAD, 4));
        home.assignSharedStorage(household.id(), dimension, a.blockPosition(), h.absolutePos(storage));
        var life = NpcLifeData.get(server);
        life.setHunger(a.getCharacterId(), 200, now);
        life.setHunger(b.getCharacterId(), 200, now);
        h.succeedWhen(() -> {
            h.assertTrue(life.record(a.getCharacterId()).memories().stream()
                    .anyMatch(memory -> memory.type().equals("family_meal")), "Two residents met and ate together");
            h.assertTrue(life.record(b.getCharacterId()).memories().stream()
                    .anyMatch(memory -> memory.type().equals("family_meal")), "The second diner was also present");
            h.assertTrue(life.record(a.getCharacterId()).relations().stream().anyMatch(relation ->
                    relation.otherCharacterId().equals(b.getCharacterId()) && relation.kind() == NpcRelationKind.FAMILY),
                    "Their registered household was sufficient for a real family visit");
            h.assertTrue(pantry.getItem(0).getCount() == 2, "Exactly two pantry portions were consumed");
            h.assertTrue(!com.jgeted.sagadyssey.social.household.HouseholdMealService.afterVisit(h.getLevel(), a, b,
                    h.getLevel().getGameTime()), "The same meal cannot consume twice");
        });
    }

    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=500)
    public static void commandCancellationEndsBothConversationAndLeases(GameTestHelper h) {
        floor(h);var a=npc(h,new BlockPos(3,1,5),null,null);var b=npc(h,new BlockPos(6,1,5),null,null);pair(h,a,b,200);
        h.runAtTickTime(70,()->a.setCommand(NpcCommand.STAY));
        h.runAtTickTime(150,()->{h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(a)).active(a.getUUID()).isEmpty(),"explicit stay cancels life plan");
            h.assertTrue(LifeActivityData.get(MinecraftApi.server(a)).sessions().stream().anyMatch(s->s.first().equals(a.getUUID())&&s.status()==ConversationSession.Status.CANCELLED),"shared encounter cancelled");
            h.assertTrue(NpcBrainRuntime.reservations(MinecraftApi.server(a)).snapshot().stream().noneMatch(r->r.npcId().equals(a.getUUID())),"cancelled participant releases places");h.succeed();});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=700)
    public static void readRequiresKnownRealLecternAndBook(GameTestHelper h) {
        floor(h);h.setBlock(8,1,5,Blocks.LECTERN);((LecternBlockEntity)com.jgeted.sagadyssey.gametest.PortedGameTests.blockEntity(h, new BlockPos(8,1,5))).setBook(new ItemStack(Items.WRITABLE_BOOK));
        h.setBlock(8,1,5,h.getBlockState(new BlockPos(8,1,5)).setValue(LecternBlock.HAS_BOOK,true));
        var npc=npc(h,new BlockPos(2,1,5),null,null);LifeActivityData.get(MinecraftApi.server(npc)).reveal(npc.getUUID(),new LifeActivityData.Place(h.getLevel().dimension().identifier().toString(),h.absolutePos(new BlockPos(8,1,5)),"sagadyssey:read"));
        var newcomer = npc(h, new BlockPos(2, 1, 7), null, null);
        var target = h.absolutePos(new BlockPos(8, 1, 5));
        var server = h.getLevel().getServer();
        LifeActivityData.get(server).reveal(newcomer.getUUID(), new LifeActivityData.Place(
                h.getLevel().dimension().identifier().toString(), target, "sagadyssey:read"));
        com.jgeted.sagadyssey.social.language.SocialLanguageData.get(server).initializeLocalResident(newcomer.getCharacterId());
        h.succeedWhen(() -> {
            h.assertTrue(NpcBrainRuntime.data(server).history(npc.getUUID()).stream().anyMatch(p ->
                    p.providerId().equals(LifePlanFactory.PROVIDER) && p.currentStep().params().get("operation").equals("READ")
                            && p.status() == NpcPlanStatus.SUCCEEDED), "A legacy reader completes finite reading at an actual known book");
            h.assertTrue(!LifeTaskExecutor.canReadLectern(newcomer, target)
                    && NpcBrainRuntime.data(server).history(newcomer.getUUID()).stream().noneMatch(p ->
                            "READ".equals(p.currentStep().params().get("operation"))),
                    "A new reader with no instruction does not choose the same known book");
        });
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=400)
    public static void unknownFacilitiesDoNotBecomeGlobalKnowledge(GameTestHelper h) {
        floor(h);h.setBlock(8,1,5,Blocks.CAMPFIRE);var a=npc(h,new BlockPos(2,1,5),null,null);var b=npc(h,new BlockPos(4,1,5),null,null);
        LifeActivityData.get(MinecraftApi.server(a)).reveal(a.getUUID(),new LifeActivityData.Place(h.getLevel().dimension().identifier().toString(),h.absolutePos(new BlockPos(8,1,5)),"sagadyssey:tavern"));
        h.runAtTickTime(150,()->{h.assertTrue(LifeActivityData.get(MinecraftApi.server(a)).knownPlaces(b.getUUID()).isEmpty(),"knowledge not shared through global truth");h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(b)).history(b.getUUID()).stream().noneMatch(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.currentStep().params().getOrDefault("operation","").equals("TAVERN")),"unknown facility not chosen");h.succeed();});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=600)
    public static void runningWaitSurvivesActualDiskReloadWithFiniteEnd(GameTestHelper h) {
        floor(h);var npc=npc(h,new BlockPos(3,1,5),null,null);var plan=LifePlanFactory.create(npc.getUUID(),"WAIT",h.getLevel().dimension().identifier().toString(),npc.blockPosition(),100,h.getLevel().getGameTime(),Map.of());NpcBrainRuntime.installLifePlan(npc,plan);
        NpcBase[] current={npc};h.runAtTickTime(40,()->current[0]=reload(h,current[0]));
        h.succeedWhen(()->h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(current[0])).history(current[0].getUUID()).stream().anyMatch(p->p.id().equals(plan.id())&&p.status()==NpcPlanStatus.SUCCEEDED),"same persisted plan recovers and ends finitely"));
    }
    @GameTest(template = "fieldwork_empty", batch = "npc_aid_cases", timeoutTicks = 2_000)
    public static void neighborsReapEachOthersDeclaredPlotsAndDepositOnlyInTheOwningHousehold(GameTestHelper h) {
        floor(h);
        var level = h.getLevel();
        var server = level.getServer();
        long now = level.getGameTime();
        String dimension = level.dimension().identifier().toString();
        UUID settlement = UUID.randomUUID();
        var a = npc(h, new BlockPos(3, 1, 5), null, null);
        var b = npc(h, new BlockPos(6, 1, 5), null, null);
        var first = prepareHarvestHouse(h, a, settlement, new BlockPos(3, 1, 8), new BlockPos(4, 1, 8));
        var second = prepareHarvestHouse(h, b, settlement, new BlockPos(8, 1, 8), new BlockPos(9, 1, 8));
        NpcLifeData.get(server).linkRelationship(a.getCharacterId(), b.getCharacterId(), NpcRelationKind.FRIEND, 25, "neighbors");
        UUID meeting = pair(h, a, b, 200);
        h.succeedWhen(() -> {
            var pact = com.jgeted.sagadyssey.social.service.ServiceRelationshipData.get(server).neighborLabor(meeting);
            h.assertTrue(pact != null && pact.stage() == com.jgeted.sagadyssey.social.service.NeighborLabor.Stage.COMPLETED,
                    "Both neighbors performed the actual harvests: " + pact);
            h.assertTrue(first.countItem(Items.WHEAT) > 0 && second.countItem(Items.WHEAT) > 0,
                    "Each crop produced physical wheat in its owner's basket");
            h.assertTrue(a.getPersonalInventory().countItem(Items.WHEAT) == 0
                    && b.getPersonalInventory().countItem(Items.WHEAT) == 0, "Workers did not gain title to the neighbor's crop");
            for (var worker : List.of(a, b)) {
                UUID workId = ContainerIds.named("neighbor-harvest:" + meeting + ":" + worker.getCharacterId());
                h.assertTrue(com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkData.get(server).receipt(workId + ":0").isPresent(),
                        "A persistent physical action receipt exists for this worker");
            }
        });
    }

    private static Container prepareHarvestHouse(GameTestHelper h, NpcBase npc, UUID settlement,
                                                  BlockPos crop, BlockPos basket) {
        var level = h.getLevel();
        var server = level.getServer();
        long now = level.getGameTime();
        String dimension = level.dimension().identifier().toString();
        npc.setProfession(NpcProfession.FARMER);
        npc.setFarmMode(FarmMode.CROP);
        BlockPos field = h.absolutePos(crop);
        npc.setWorkZone(field, field);
        h.setBlock(crop.below(), Blocks.FARMLAND);
        h.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        h.setBlock(basket, Blocks.BARREL);
        BlockPos store = h.absolutePos(basket);
        var homes = HouseholdData.get(server);
        var home = homes.create("Harvest household", dimension, settlement, npc.getCharacterId(), npc.blockPosition(), now);
        h.assertTrue(homes.assignSharedStorage(home.id(), dimension, home.homeAnchor(), store), "This household has a physical basket");
        var principal = SubjectRef.household(home.id());
        RightsStateData.get(server).ensureContext(ContainerIds.block("household_storage", dimension, store),
                "household field basket", principal, principal, AccessPolicy.HOUSEHOLD);
        return (Container) level.getBlockEntity(store);
    }

    private static UUID pair(GameTestHelper h,NpcBase a,NpcBase b,int duration) {
        long now=h.getLevel().getGameTime();UUID id=UUID.randomUUID();String dimension=h.getLevel().dimension().identifier().toString();var place=a.blockPosition();
        LifeActivityData.get(MinecraftApi.server(a)).invite(ConversationSession.invite(id,a.getUUID(),b.getUUID(),dimension,place,duration,now,now+1200));
        for(var npc:List.of(a,b))NpcBrainRuntime.installLifePlan(npc,LifePlanFactory.create(npc.getUUID(),"TALK",dimension,place,duration,now,Map.of("session",id.toString(),"capacity","2","peer",(npc==a?b:a).getUUID().toString())));
        return id;
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=1100)
    public static void miningSettlesRealProductThenHandsOffToHome(GameTestHelper h) {
        floor(h);for(int x=20;x<40;x++)for(int z=0;z<12;z++)h.setBlock(x,0,z,Blocks.STONE);
        bed(h,1,5);h.setBlock(15,1,5,Blocks.BARREL);h.setBlock(30,1,5,Blocks.STONE);
        var npc=npc(h,new BlockPos(25,1,5),new BlockPos(2,1,5),new BlockPos(15,1,5));npc.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.IRON_PICKAXE));
        var barrel=(Container)com.jgeted.sagadyssey.gametest.PortedGameTests.blockEntity(h, new BlockPos(15,1,5));
        h.succeedWhen(()->{
            int product=0;for(int i=0;i<barrel.getContainerSize();i++)if(barrel.getItem(i).is(Items.COBBLESTONE))product+=barrel.getItem(i).getCount();
            h.assertTrue(product==1,"actual mining product settled to legal private container: "+diagnostic(npc)+"; carry="+com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkData.get(MinecraftApi.server(npc)).pendingCargo(npc.getUUID())+"; target="+h.getBlockState(new BlockPos(30,1,5))+"; wear="+npc.getMainHandItem().getDamageValue());
            h.assertTrue(npc.getMainHandItem().getDamageValue()==1,"one real work action before life handoff");
            h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(npc)).history(npc.getUUID()).stream().anyMatch(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.currentStep().params().getOrDefault("operation","").equals("HOME")&&p.status()==NpcPlanStatus.SUCCEEDED),"completed profession task hands off to finite real home plan");
        });
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=500)
    public static void oneSidedAcquaintanceCannotForceSocialConsent(GameTestHelper h) {
        floor(h);var a=npc(h,new BlockPos(3,1,5),null,null);var b=npc(h,new BlockPos(6,1,5),null,null);
        NpcLifeData.get(MinecraftApi.server(a)).adjustRelationship(a.getCharacterId(),b.getCharacterId(),NpcRelationKind.FRIEND,10,"one-sided recognition only");
        h.runAtTickTime(300,()->{h.assertTrue(LifeActivityData.get(MinecraftApi.server(a)).sessions().stream().noneMatch(s->s.first().equals(a.getUUID())||s.second().equals(a.getUUID())),"one-sided knowledge does not imply other person's consent");h.succeed();});
    }
    @GameTest(template="fieldwork_empty",batch="phase5_reload",timeoutTicks=700)
    public static void conversationDiskReloadReconfirmsBothAndRewardsOnce(GameTestHelper h) {
        floor(h);h.getLevel().setDayTime(1000);var first=npc(h,new BlockPos(3,1,5),null,null);var second=npc(h,new BlockPos(5,1,5),null,null);pair(h,first,second,200);
        NpcBase[] current={first};h.runAtTickTime(80,()->current[0]=reload(h,current[0]));
        h.succeedWhen(()->{
            var sessions=LifeActivityData.get(MinecraftApi.server(second)).sessions().stream().filter(s->s.first().equals(current[0].getUUID())).toList();
            h.assertTrue(sessions.stream().anyMatch(s->s.status()==ConversationSession.Status.SUCCEEDED&&"DONE".equals(LifeActivityData.get(MinecraftApi.server(second)).settlement("social:"+s.id()))),"same encounter survives disk reload and settles once");
            var life=NpcLifeData.get(MinecraftApi.server(second));h.assertTrue(life.record(current[0].getCharacterId()).relations().getFirst().strength()==2&&life.record(second.getCharacterId()).relations().getFirst().strength()==2,"one symmetric relationship effect after reload");
        });
    }
    @GameTest(template="fieldwork_empty",batch="phase5_reload",timeoutTicks=500)
    public static void completedMealDiskReloadDoesNotConsumeAgain(GameTestHelper h) {
        floor(h);var first=npc(h,new BlockPos(3,1,5),null,null);first.getPersonalInventory().setItem(0,new ItemStack(Items.BREAD,2));NpcLifeData.get(MinecraftApi.server(first)).setHunger(first.getCharacterId(),700,h.getLevel().getGameTime());
        NpcBase[] current={first};h.runAtTickTime(80,()->current[0]=reload(h,current[0]));
        h.runAtTickTime(250,()->{h.assertTrue(current[0].getPersonalInventory().getItem(0).getCount()==1,"completed meal not replayed after actual write/read");h.assertTrue(NpcLifeData.get(MinecraftApi.server(first)).needs(first.getCharacterId()).hunger()<350,"meal needs unchanged by reload");h.succeed();});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=500)
    public static void missingReadingFixtureFallsBackToFiniteWait(GameTestHelper h) {
        floor(h);var npc=npc(h,new BlockPos(3,1,5),null,null);var data=LifeActivityData.get(MinecraftApi.server(npc));
        data.reveal(npc.getUUID(),new LifeActivityData.Place(h.getLevel().dimension().identifier().toString(),h.absolutePos(new BlockPos(8,1,5)),"sagadyssey:read"));
        h.succeedWhen(()->h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(npc)).history(npc.getUUID()).stream().anyMatch(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.currentStep().params().getOrDefault("operation","").equals("WAIT")&&p.status()==NpcPlanStatus.SUCCEEDED),"broken known fixture does not cause endless pseudo-reading"));
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=700)
    public static void noFoodThenResupplyRecoversWithoutFakeMeal(GameTestHelper h) {
        floor(h);var npc=npc(h,new BlockPos(3,1,5),null,null);var life=NpcLifeData.get(MinecraftApi.server(npc));life.setHunger(npc.getCharacterId(),700,h.getLevel().getGameTime());
        h.runAtTickTime(100,()->{h.assertTrue(life.needs(npc.getCharacterId()).hunger()>=700,"no free hunger reset");npc.getPersonalInventory().setItem(0,new ItemStack(Items.BREAD,2));});
        h.succeedWhen(()->{h.assertTrue(npc.getPersonalInventory().getItem(0).is(Items.BREAD)&&npc.getPersonalInventory().getItem(0).getCount()==1,"one supplied ration consumed after bounded wait");h.assertTrue(life.needs(npc.getCharacterId()).hunger()<350,"resupply unblocks real meal");});
    }
    @GameTest(template="fieldwork_empty",batch="phase5_sleep",timeoutTicks=350)
    public static void twoResidentsCannotSleepInSameBed(GameTestHelper h) {
        floor(h);bed(h,8,5);bedRoof(h);h.setBlock(8,1,4,Blocks.TORCH);
        var a=npc(h,new BlockPos(3,1,5),new BlockPos(9,1,5),null);var b=npc(h,new BlockPos(5,1,5),new BlockPos(9,1,5),null);
        h.runAtTickTime(250,()->{h.assertTrue(a.isSleeping()!=b.isSleeping(),"exactly one resident occupies shared assigned bed");
            var place=h.getLevel().dimension().identifier()+":"+h.absolutePos(new BlockPos(9,1,5)).asLong();
            h.assertTrue(NpcBrainRuntime.reservations(MinecraftApi.server(a)).snapshot().stream().filter(r->r.key().id().startsWith(place+":slot:")).count()==1,"one bed reservation, no overbooking");h.succeed();});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=700)
    public static void visitsKnownHostAtRealResidence(GameTestHelper h) {
        floor(h);bed(h,8,5);var a=npc(h,new BlockPos(3,1,5),null,null);var b=npc(h,new BlockPos(8,1,5),new BlockPos(9,1,5),null);
        NpcLifeData.get(MinecraftApi.server(a)).linkRelationship(a.getCharacterId(),b.getCharacterId(),NpcRelationKind.FRIEND,10,"known host");
        h.succeedWhen(()->{h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(a)).history(a.getUUID()).stream().anyMatch(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.currentStep().params().getOrDefault("operation","").equals("VISIT")&&p.status()==NpcPlanStatus.SUCCEEDED),"mutual visit completed at host home");});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=700)
    public static void returnsHomeWhenWorkAreaIsEmpty(GameTestHelper h) {
        floor(h);bed(h,15,5);var npc=npc(h,new BlockPos(2,1,5),new BlockPos(16,1,5),null);
        h.succeedWhen(()->h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(npc)).history(npc.getUUID()).stream().anyMatch(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.currentStep().params().getOrDefault("operation","").equals("HOME")&&p.status()==NpcPlanStatus.SUCCEEDED),"empty work area hands off to real return-home plan"));
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=900)
    public static void registeredTavernActivityEndsAtExistingFixture(GameTestHelper h) {
        floor(h);h.getLevel().setDayTime(10000);h.setBlock(8,1,5,Blocks.CAMPFIRE);var npc=npc(h,new BlockPos(2,1,5),null,null);
        LifeActivityData.get(MinecraftApi.server(npc)).reveal(npc.getUUID(),new LifeActivityData.Place(h.getLevel().dimension().identifier().toString(),h.absolutePos(new BlockPos(8,1,5)),"sagadyssey:tavern"));
        h.succeedWhen(()->{h.assertTrue(NpcBrainRuntime.data(MinecraftApi.server(npc)).history(npc.getUUID()).stream().anyMatch(p->p.providerId().equals(LifePlanFactory.PROVIDER)&&p.currentStep().params().getOrDefault("operation","").equals("TAVERN")&&p.status()==NpcPlanStatus.SUCCEEDED),"finite activity at explicitly known tavern hearth, no invented food");h.assertTrue(npc.getPersonalInventory().isEmpty(),"leisure does not generate goods");});
    }
    @GameTest(template="fieldwork_empty",batch="phase5",timeoutTicks=200)
    public static void ordinaryProjectionDoesNotExposeLifeTruth(GameTestHelper h) {
        floor(h);var npc=npc(h,new BlockPos(3,1,5),null,null);String secret="LIFE_TESTER_SECRET";
        LifeActivityData.get(MinecraftApi.server(npc)).pending(secret);
        var viewer=new net.minecraft.server.level.ServerPlayer(h.getLevel().getServer(),h.getLevel(),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"phase5viewer"),net.minecraft.server.level.ClientInformation.createDefault());
        viewer.setPos(npc.getX()+1,npc.getY(),npc.getZ());
        String view=com.jgeted.sagadyssey.knowledge.projection.NpcProjectionService.forViewer(viewer,npc).toString();
        h.assertTrue(!view.contains(secret)&&!view.contains("Settlements")&&!view.contains("visit_place")&&!view.contains("sagadyssey_life_activities_v3"),"ordinary interface excludes life ledger, reservation and checkpoint truth");h.succeed();
    }
    private static NpcBase npc(GameTestHelper h,BlockPos start,BlockPos bed,BlockPos storage) {
        var npc=h.spawn(NpcEntityTypes.NPC_BASE.get(),start);npc.setProfession(NpcProfession.WORKER);npc.getPersonalInventory().clearContent();npc.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);npc.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);
        npc.setWorkZone(h.absolutePos(new BlockPos(30,1,5)),h.absolutePos(new BlockPos(30,1,5)));npc.setCommand(NpcCommand.WORK);npc.setPersistenceRequired();
        NpcLifeData.get(MinecraftApi.server(npc)).registerInstitutional(npc,h.getLevel().dimension().identifier().toString(),UUID.randomUUID(),null,"test residence",bed==null?null:h.absolutePos(bed),storage==null?null:h.absolutePos(storage),NpcWorkShift.DAY,h.getLevel().getGameTime(),false);
        NpcBrainRuntime.setMode(npc,NpcBehaviorMode.PLANNED);return npc;
    }
    private static void bed(GameTestHelper h,int x,int z) {
        var base=Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.EAST);
        h.setBlock(x,1,z,base.setValue(BedBlock.PART,BedPart.FOOT));h.setBlock(x+1,1,z,base.setValue(BedBlock.PART,BedPart.HEAD));
    }

    private static void bedRoof(GameTestHelper h) {
        h.setBlock(8, 3, 5, Blocks.STONE);
        h.setBlock(9, 3, 5, Blocks.STONE);
    }

    public static void safeSleep(GameTestHelper h, boolean planned) {
        h.getLevel().setDayTime(13000);
        floor(h);
        bed(h, 8, 5);
        h.setBlock(8, 1, 4, Blocks.TORCH);
        var resident = npc(h, new BlockPos(6, 1, 5), new BlockPos(9, 1, 5), null);
        if (!planned) NpcBrainRuntime.setMode(resident, NpcBehaviorMode.LEGACY);
        var head = h.absolutePos(new BlockPos(9, 1, 5));
        var level = h.getLevel();
        // The GameTest runner temporarily encloses every structure in barriers.
        // Clear just the columns above this bed for the actual open-sky case.
        for (var part : List.of(head, h.absolutePos(new BlockPos(8, 1, 5)))) {
            for (int height = 2; height <= 8; height++) {
                var at = part.above(height);
                if (level.getBlockState(at).is(Blocks.BARRIER)) {
                    level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
                }
            }
        }
        var threat = new net.minecraft.world.entity.monster.zombie.Zombie[1];
        long[] appeared = {-1};
        boolean[] cleared = {false};
        float[] healthBeforeThreat = {0};

        h.runAtTickTime(190, () -> {
            h.assertTrue(level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, head) > 0,
                    "outdoor bed really had block light");
            h.setBlock(8, 1, 4, Blocks.AIR);
            bedRoof(h);
        });
        h.runAtTickTime(380, () -> {
            h.assertTrue(level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, head) == 0,
                    "covered bed really was dark");
            h.setBlock(8, 1, 4, Blocks.TORCH);
        });
        h.onEachTick(() -> {
            if (h.getTick() < 380) {
                h.assertTrue(!resident.isSleeping(), "unsafe outdoor or dark bed cannot be used");
                return;
            }
            if (appeared[0] < 0 && resident.isSleeping()) {
                h.assertTrue(resident.getSleepingPos().filter(head::equals).isPresent(), "sleeps in the original bed after shelter and light");
                healthBeforeThreat[0] = resident.getHealth();
                threat[0] = h.spawn(net.minecraft.world.entity.EntityType.ZOMBIE, new BlockPos(12, 1, 5));
                threat[0].setNoAi(true);
                threat[0].setInvulnerable(true);
                appeared[0] = level.getGameTime();
                return;
            }
            if (!cleared[0] && appeared[0] >= 0 && level.getGameTime() - appeared[0] >= 20) {
                h.assertTrue(!resident.isSleeping() && !level.getBlockState(head).getValue(BedBlock.OCCUPIED),
                        "nearby hostile wakes the resident and releases the bed");
                h.assertTrue(resident.getHealth() == healthBeforeThreat[0], "wake-up occurs before any damage");
                if (level.getGameTime() - appeared[0] >= 70) {
                    threat[0].discard();
                    cleared[0] = true;
                }
                return;
            }
            if (cleared[0] && resident.isSleeping()) {
                com.jgeted.sagadyssey.Sagadyssey.LOGGER.info("SAFE_SLEEP mode={} resumedAt={}", planned ? "PLANNED" : "LEGACY", h.getTick());
                h.succeed();
            }
        });
    }
    private static void floor(GameTestHelper h){for(int x=0;x<20;x++)for(int z=0;z<12;z++)h.setBlock(x,0,z,Blocks.STONE);}
    private static String diagnostic(NpcBase npc) {
        var brains=NpcBrainRuntime.data(MinecraftApi.server(npc));
        return "pos="+npc.blockPosition()+" active="+brains.active(npc.getUUID()).map(p->p.kind()+"/"+p.currentStep().executorId()+"/"+p.currentStep().detail()).orElse("none")
                +" history="+brains.history(npc.getUUID()).stream().map(p->p.status()+":"+p.explanation()).toList();
    }
    private static NpcBase reload(GameTestHelper h,NpcBase npc) {
        var server=MinecraftApi.server(npc);var storage=server.overworld().getDataStorage();
        try{
            var file=server.getWorldPath(LevelResource.ROOT).resolve("phase5-entity-"+npc.getUUID()+".nbt");NbtIo.writeCompressed(MinecraftApi.saveEntity(npc),file);
            storage.saveAndJoin();int version=SharedConstants.getCurrentVersion().dataVersion().version();
            storage.set(NpcBrainData.FACTORY.type(NpcBrainData.DATA_NAME),NpcBrainData.FACTORY.deserializer().apply(storage.readTagFromDisk(NpcBrainData.DATA_NAME,null,version).getCompoundOrEmpty("data"),server.registryAccess()));
            storage.set(LifeActivityData.FACTORY.type(LifeActivityData.NAME),LifeActivityData.load(storage.readTagFromDisk(LifeActivityData.NAME,null,version).getCompoundOrEmpty("data"),server.registryAccess()));
            npc.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);var replacement=new NpcBase(NpcEntityTypes.NPC_BASE.get(),h.getLevel());MinecraftApi.loadEntity(replacement, NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap()));h.getLevel().addFreshEntity(replacement);NpcBrainRuntime.rebuildAfterDataReload(server);return replacement;
        }catch(Exception e){throw new IllegalStateException("real disk reload failed",e);}
    }
}
