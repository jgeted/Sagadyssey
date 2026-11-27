package com.jgeted.sagadyssey.npc.command.flag;

import com.mojang.authlib.GameProfile;
import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTest;
import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTestHolder;
import com.jgeted.sagadyssey.gametest.PortedGameTests.PrefixGameTestTemplate;
import com.jgeted.sagadyssey.npc.command.CommandGroupAttachments;
import com.jgeted.sagadyssey.npc.command.PlayerCommandData;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.registry.ModItems;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.service.ServiceRelationshipData;
import com.jgeted.sagadyssey.social.service.ServiceStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.jgeted.sagadyssey.npc.command.flag.SignalTactic.Action;
import static com.jgeted.sagadyssey.npc.command.flag.SignalTactic.Point;

@GameTestHolder("sagadyssey")
@PrefixGameTestTemplate(false)
public final class SignalFlagGameTests {
    @GameTest(template = "fieldwork_empty", batch = "frontline_sandbox", timeoutTicks = 300)
    public static void flagTrainingWorldRestoresBothSidesAndEquipsEverySquad(GameTestHelper helper) {
        var f = fixture(helper);
        f.first.discard();
        f.second.discard();
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(6, 1, 7)).south(80);
        f.player.snapTo(origin.getX() + .5, origin.getY(), origin.getZ() - 5.5, 0, 0);
        var activeChunks = new java.util.ArrayList<ChunkPos>();
        for (int x = (origin.getX() - 12) >> 4; x <= (origin.getX() + 12) >> 4; x++) {
            for (int z = (origin.getZ() - 8) >> 4; z <= (origin.getZ() + 29) >> 4; z++) {
                if (level.setChunkForced(x, z, true)) activeChunks.add(new ChunkPos(x, z));
                level.getChunk(x, z);
            }
        }
        for (int x = -12; x <= 12; x++) for (int z = -8; z <= 29; z++) {
            level.setBlockAndUpdate(origin.offset(x, -1, z), Blocks.STONE.defaultBlockState());
        }
        var area = FrontlineTestWorld.bounds(origin);
        var groups = CommandGroupAttachments.get(f.player);
        var reset = origin.offset(FrontlineTestWorld.RESET_OFFSET);
        var start = origin.offset(FrontlineTestWorld.START_OFFSET);
        helper.runAtTickTime(48, () -> FrontlineTestWorld.reset(level, f.player, origin));
        helper.runAtTickTime(60, () -> {
            helper.assertTrue(level.getBlockEntity(reset) instanceof CommandBlockEntity red
                            && red.getCommandBlock().getCommand().equals("saga frontline reset")
                            && level.getBlockState(reset.above()).is(Blocks.STONE_BUTTON),
                    "a physical red command block and button provide reset");
            helper.assertTrue(level.getBlockEntity(start) instanceof CommandBlockEntity green
                            && green.getCommandBlock().getCommand().equals("saga frontline start"),
                    "a separate command block releases the enemies");
            helper.assertTrue(groups.squadIds().stream().map(groups::memberCount).sorted().toList().equals(List.of(2L, 3L, 3L)),
                    "all three friendly rosters are controllable");
            var enemies = level.getEntitiesOfClass(Mob.class, area, mob -> mob.getTags().contains(FrontlineTestWorld.ENEMY));
            helper.assertTrue(enemies.size() == 6 && enemies.stream().allMatch(Mob::isNoAi),
                    "two groups of three wait for the start button: " + enemies.size());
            f.system.publish(f.system.access(f.player));
            FrontlineTestWorld.start(level, origin);
        });
        AtomicBoolean arrowLaunched = new AtomicBoolean();
        for (int tick = 70; tick < 225; tick += 5) {
            helper.runAtTickTime(tick, () -> {
                FrontlineTestWorld.retarget(level, origin);
                if (!level.getEntitiesOfClass(AbstractArrow.class, area, arrow ->
                        arrow.getOwner() instanceof Mob mob && mob.getTags().contains(FrontlineTestWorld.ENEMY)).isEmpty()) {
                    arrowLaunched.set(true);
                }
            });
        }
        helper.runAtTickTime(235, () -> {
            var nearbyAllies = level.getEntitiesOfClass(NpcBase.class, area,
                    npc -> npc.isAlive() && npc.getTags().contains(FrontlineTestWorld.ALLY));
            helper.assertTrue(arrowLaunched.get(), "the enemy archer squad actually shoots at friendly NPCs: "
                    + level.getEntitiesOfClass(Mob.class, area, mob -> mob.getTags().contains(FrontlineTestWorld.ENEMY))
                    .stream().map(mob -> mob.getType() + " tick=" + mob.tickCount + " bow=" + mob.getMainHandItem()
                    + " tags=" + mob.getTags() + " use=" + mob.isUsingItem() + " sights="
                    + nearbyAllies.stream().filter(mob::hasLineOfSight).count()).toList());
            FrontlineTestWorld.reset(level, f.player, origin);
            FrontlineTestWorld.reset(level, f.player, origin);
            var allies = level.getEntitiesOfClass(NpcBase.class, area, npc -> npc.getTags().contains(FrontlineTestWorld.ALLY));
            helper.assertTrue(allies.size() == 8 && groups.squadIds().stream().mapToLong(groups::memberCount).sum() == 8,
                    "repeated reset replaces the allies and their roster entries without duplicates");
            helper.assertTrue(allies.stream().filter(npc -> npc.getProfession() == NpcProfession.ARCHER)
                    .allMatch(npc -> npc.getPersonalInventory().getItem(0).getCount() == 24), "arrows are restored");
            helper.assertTrue(level.getEntitiesOfClass(Mob.class, area,
                    mob -> mob.getTags().contains(FrontlineTestWorld.ENEMY) && mob.isNoAi()).size() == 6,
                    "repeated reset restores exactly six idle enemies");
            f.player.discard();
            activeChunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            helper.succeed();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 260)
    public static void flagSyncWaitsForPhysicalArrival(GameTestHelper helper) {
        var f = fixture(helper);
        f.second.setNoAi(true);
        f.system.publish(f.session);
        helper.runAtTickTime(45, () -> {
            helper.assertTrue(f.session.run.stage == 0, "one squad without a physical arrival keeps both final actions pending");
            helper.assertTrue(SquadSignals.current(f.first).anchor().equals(f.firstReady), "first squad still has only its preparation order");
            f.second.setNoAi(false);
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished, "joint signal should finish after both groups physically arrive");
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 260)
    public static void flagWhiteOverridePausesOnlyUnreleasedWork(GameTestHelper helper) {
        var f = fixture(helper);
        f.system.publish(f.session);
        var whitePoint = helper.absolutePos(new BlockPos(1, 1, 5));
        helper.runAtTickTime(18, () -> {
            f.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.FIELD_SIGNAL_FLAG.get()));
            f.session.action = Action.HOLD;
            f.system.single(f.session, whitePoint);
            helper.assertTrue(f.session.run.paused && f.session.run.detached.contains(PlayerCommandData.MAIN_SQUAD),
                    "white signal should mark first squad as taken over before releasing the joint destination");
        });
        helper.runAtTickTime(65, () -> {
            helper.assertTrue(f.session.run.paused && f.session.run.stage == 0, "remaining squad waits for confirmation");
            helper.assertTrue(SquadSignals.current(f.second).anchor().equals(f.secondReady), "already issued preparation remains intact");
            f.system.resume(f.session);
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished, "remaining squad should finish after explicit resume");
            assertNear(helper, f.first, whitePoint);
            assertNear(helper, f.second, f.secondGoal);
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 170)
    public static void flagRevokedProofCannotBeReplacedByNewContract(GameTestHelper helper) {
        var f = fixture(helper);
        f.system.publish(f.session);
        helper.runAtTickTime(18, () -> {
            long now = helper.getLevel().getGameTime();
            var ledger = ServiceRelationshipData.get(helper.getLevel().getServer());
            ledger.endActive(f.session.principal, f.second.getCharacterId(), ServiceStatus.CANCELLED, "test revoke", now);
            ledger.beginVoluntaryEmployment(f.session.principal, f.second.getCharacterId(), now + 1);
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.paused, "revoked proof must pause future releases despite a new contract");
            helper.assertTrue(SquadSignals.current(f.second) == null, "the original second-squad movement order is revoked");
            helper.assertTrue(SquadSignals.current(f.first) != null, "the unrelated first-squad order still exists");
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 330)
    public static void flagGateWaitsForPrecedingSquadToClearIt(GameTestHelper helper) {
        var f = fixture(helper);
        f.session.tactic = SignalTactic.GATE_QUEUE;
        f.session.gate = helper.absolutePos(new BlockPos(5, 1, 8));
        f.system.publish(f.session);
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.stage == 3, "the second squad's passage follows the first squad's exit");
            assertNear(helper, f.first, f.firstGoal);
            helper.assertTrue(SquadSignals.current(f.second).anchor().equals(f.session.gate),
                    "only now should the second squad receive its gate order");
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 330)
    public static void flagCaptureNeedsBothSidesAndAContinuousClearObjective(GameTestHelper helper) {
        var f = fixture(helper);
        BlockPos center = captureObjective(f, helper);
        String secondId = CommandGroupAttachments.get(f.player).squadOf(f.second.getCharacterId());
        var second = f.session.drafts.get(secondId);
        second.goal = f.firstGoal;
        try {
            f.system.publish(f.session);
            helper.fail("both squads on one side of the objective should be rejected");
        } catch (IllegalArgumentException invalid) {
            helper.assertTrue(f.session.run == null && invalid.getMessage().contains("两侧"),
                    "same-side goals must be specifically rejected before commands are issued");
        }
        second.goal = f.secondGoal;
        second.ready = f.firstReady;
        try {
            f.system.publish(f.session);
            helper.fail("one squad should not stage on the other squad's side");
        } catch (IllegalArgumentException invalid) {
            helper.assertTrue(f.session.run == null && invalid.getMessage().contains("同侧"),
                    "the approach direction for each squad must agree with its assigned side");
        }
        second.ready = f.secondReady;
        f.second.setNoAi(true);
        f.system.publish(f.session);
        var monster = helper.spawn(EntityType.CREEPER, new BlockPos(5, 1, 9));
        monster.setNoAi(true);
        monster.setNoGravity(true);
        helper.runAtTickTime(80, () -> {
            helper.assertTrue(f.session.run.stage == 0 && SquadSignals.current(f.first).anchor().equals(f.firstReady),
                    "the first squad should wait at its own preparation point if the second one has not arrived");
            assertNear(helper, f.first, f.firstReady);
            f.second.setNoAi(false);
        });
        helper.runAtTickTime(185, () -> {
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            helper.assertTrue(f.session.run.stage == 1 && !f.session.run.finished
                            && f.session.run.note.contains("共用目标仍有怪物"),
                    "both sides physically in place do not capture the common objective while a living monster is there");
            moveTo(monster, center.below(4));
        });
        helper.runAtTickTime(205, () -> moveTo(monster, center));
        helper.runAtTickTime(225, monster::discard);
        helper.runAtTickTime(250, () -> helper.assertFalse(f.session.run.finished,
                "the returning monster should have reset the continuous control period"));
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished && f.session.run.note.contains("夺点完成"),
                    "both sides together can finish once the common objective stays clear");
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 1050)
    public static void flagCaptureRegroupsBothSidesWhenOneSideCannotReachItsPost(GameTestHelper helper) {
        var f = fixture(helper);
        captureObjective(f, helper);
        f.system.publish(f.session);
        var monster = helper.spawn(EntityType.CREEPER, new BlockPos(5, 1, 9));
        monster.setNoAi(true);
        helper.runAtTickTime(115, () -> {
            helper.assertTrue(f.session.run.stage == 1, "both squads should have received their shared objective");
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            moveTo(f.second, f.secondReady);
            helper.setBlock(8, 1, 9, Blocks.STONE);
            monster.discard();
        });
        helper.runAtTickTime(415, () -> {
            helper.assertTrue(!f.session.run.finished && !f.session.run.paused && f.session.run.stage == 1,
                    "blocking one side must prevent the objective being marked captured");
            helper.assertTrue(f.session.run.note.contains("等待到位") && f.session.run.stableSince < 0,
                    "the game reports the blocked squad, rather than silently treating the clear area as captured");
            assertNear(helper, f.first, f.firstGoal);
        });
        helper.runAtTickTime(825, () -> {
            helper.assertTrue(f.session.run.paused && f.session.run.stage == 0 && f.session.run.note.contains("返回准备点"),
                    "on timeout the paired objective rolls back to both preparation orders, with retry paused");
            assertNear(helper, f.first, f.firstReady);
            assertNear(helper, f.second, f.secondReady);
            helper.setBlock(8, 1, 9, Blocks.AIR);
            f.system.resume(f.session);
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished && f.session.run.note.contains("夺点完成"),
                    "after the obstacle clears, an explicit retry must check both fresh arrivals and finish again");
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 250)
    public static void flagCaptureWhiteOverrideKeepsOtherSquadOrderButStopsTheSharedObjective(GameTestHelper helper) {
        var f = fixture(helper);
        captureObjective(f, helper);
        f.system.publish(f.session);
        var monster = helper.spawn(EntityType.CREEPER, new BlockPos(5, 1, 9));
        monster.setNoAi(true);
        BlockPos manualPoint = helper.absolutePos(new BlockPos(2, 1, 5));
        helper.runAtTickTime(115, () -> {
            helper.assertTrue(f.session.run.stage == 1, "the two sides are already holding the contested objective");
            f.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.FIELD_SIGNAL_FLAG.get()));
            f.session.action = Action.HOLD;
            f.system.single(f.session, manualPoint);
            monster.discard();
        });
        helper.runAtTickTime(180, () -> {
            helper.assertTrue(f.session.run.paused && !f.session.run.finished,
                    "taking over one side pauses capture even after the enemy clears");
            assertNear(helper, f.first, manualPoint);
            assertNear(helper, f.second, f.secondGoal);
            f.system.resume(f.session);
            helper.assertTrue(f.session.run.finished && !f.session.run.note.contains("夺点完成"),
                    "the remaining squad alone cannot claim the objective by continuing");
            helper.assertTrue(SquadSignals.current(f.second).anchor().equals(f.secondGoal),
                    "finishing the interrupted plan must preserve the other squad's issued order");
            f.player.discard();
            helper.succeed();
        });
    }

    private static BlockPos captureObjective(Fixture f, GameTestHelper helper) {
        f.session.tactic = SignalTactic.CAPTURE;
        f.session.marking = SquadSignals.Mark.OBJECTIVE;
        BlockPos center = helper.absolutePos(new BlockPos(5, 1, 9));
        f.system.mark(f.session, center);
        return center;
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 260)
    public static void flagGuardMustSteadyBeforeReleasingOtherSquad(GameTestHelper helper) {
        var f = fixture(helper);
        f.session.tactic = SignalTactic.GUARD_ADVANCE;
        f.system.publish(f.session);
        for (int tick = 20; tick <= 95; tick += 5) {
            helper.runAtTickTime(tick, () -> f.first.hurtTime = 10);
        }
        helper.runAtTickTime(95, () -> {
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondReady);
            helper.assertTrue(f.session.run.stage == 0 && f.session.run.note.contains("守点受压"),
                    "the guard standing at its destination under in-game pressure must not release the second squad");
            helper.assertTrue(SquadSignals.current(f.second).anchor().equals(f.secondReady), "only the preparation order was issued");
        });
        helper.runAtTickTime(120, () -> helper.assertTrue(f.session.run.stage == 0,
                "a momentary end to the pressure does not satisfy the steady hold"));
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished, "the second squad is eventually released after clear hold");
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 350)
    public static void flagRearGuardStaysUntilBothWithdrawalWavesReachSafety(GameTestHelper helper) {
        var f = fixture(helper);
        f.session.tactic = SignalTactic.FALLBACK;
        NpcBase third = recruit(helper, f.player, 6, 4);
        var groups = CommandGroupAttachments.get(f.player);
        groups.select(third.getCharacterId());
        String thirdId = groups.createSquadFromSelection();
        groups.clearSelection();
        f.system.select(f.session, thirdId, true);
        BlockPos lastWaveGoal = helper.absolutePos(new BlockPos(6, 1, 10));
        f.session.drafts.get(thirdId).goal = lastWaveGoal;
        f.second.setNoAi(true);
        third.setNoAi(true);
        f.system.publish(f.session);
        for (int tick = 10; tick <= 220; tick += 5) {
            helper.runAtTickTime(tick, () -> f.first.hurtTime = 10);
        }
        helper.runAtTickTime(75, () -> {
            helper.assertTrue(f.session.run.stage == 0 && SquadSignals.current(third) == null,
                    "the second wave still waits for the first wave");
            helper.assertTrue(SquadSignals.current(f.second).action() == Action.WITHDRAW,
                    "the first wave received withdrawal while the rear guard was still under pressure");
            assertNear(helper, f.first, f.firstReady);
            f.second.setNoAi(false);
        });
        helper.runAtTickTime(155, () -> {
            helper.assertTrue(f.session.run.stage == 1 && SquadSignals.current(third).action() == Action.WITHDRAW,
                    "arrival by the preceding wave releases the next wave despite pressure on the rear guard");
            helper.assertTrue(SquadSignals.current(f.first).action() == Action.COVER, "the rear guard is still covering");
            assertNear(helper, f.second, f.secondGoal);
            third.setNoAi(false);
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished, "ordered withdrawal completes");
            assertNear(helper, f.second, f.secondGoal);
            assertNear(helper, third, lastWaveGoal);
            assertNear(helper, f.first, f.firstGoal);
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 310)
    public static void flagShieldBlocksRealArrowWhileArcherReturnsFireThenWithdraws(GameTestHelper helper) {
        var f = fixture(helper);
        var shooter = setUpVolley(helper, f, new ItemStack(Items.SHIELD), 1);
        float startingHealth = f.first.getHealth();
        AtomicBoolean firedUnderShield = new AtomicBoolean();
        helper.runAtTickTime(100, () -> {
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            helper.assertTrue(f.first.isBlocking() && f.second.getTarget() == null,
                    "the shield is up while the archer waits for an actual projectile attack");
            fireIncomingArrow(helper, shooter, f.first);
        });
        helper.runAtTickTime(112, () -> {
            helper.assertTrue(f.first.getHealth() == startingHealth && f.first.getOffhandItem().getDamageValue() > 0,
                    "an incoming vanilla arrow was blocked: health=" + f.first.getHealth() + "/" + startingHealth
                            + ", shield damage=" + f.first.getOffhandItem().getDamageValue()
                            + ", alert=" + f.session.run.volleyShooter + ", facing=" + f.first.getYRot());
            helper.assertTrue(shooter.getUUID().equals(f.session.run.volleyShooter),
                    "the real incoming arrow identifies the shooter");
        });
        helper.runAtTickTime(125, () -> {
            if (f.session.run.stage != 0 || f.second.getPersonalInventory().getItem(0).isEmpty()) return;
            var guard = SquadSignals.current(f.first);
            var archer = SquadSignals.current(f.second);
            helper.assertTrue(SquadSignals.returnFireTarget(f.second) == shooter,
                    "the archer can respond after the shield block: " + f.session.run.note
                            + ", elapsed=" + (helper.getLevel().getGameTime() - f.session.run.volleyShotAt)
                            + ", shooter=" + shooter.isAlive() + "/" + (helper.getLevel().getEntity(shooter.getUUID()) == shooter)
                            + ", shield=" + f.first.isBlocking() + "/" + guard.arrived(f.first)
                            + " distance from post=" + f.first.position().distanceTo(guard.destination())
                            + " target=" + f.first.getTarget()
                            + ", archer=" + archer.arrived(f.second) + "/" + archer.action()
                            + ", distance=" + f.second.distanceToSqr(shooter)
                            + ", weapon=" + f.second.getMainHandItem() + ", ammo=" + f.second.getPersonalInventory().getItem(0)
                            + ", target=" + f.second.getTarget());
        });
        for (int tick = 113; tick <= 230; tick++) {
            helper.runAtTickTime(tick, () -> {
                if (f.first.isBlocking() && f.second.getPersonalInventory().getItem(0).isEmpty()
                        && !helper.getLevel().getEntitiesOfClass(AbstractArrow.class, f.second.getBoundingBox().inflate(16),
                        arrow -> arrow.getOwner() == f.second).isEmpty()) {
                    firedUnderShield.set(true);
                }
            });
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished && firedUnderShield.get(),
                    "the archer fired real ammunition while the shield remained raised, and both withdrawals completed: "
                            + f.session.run.stage + " " + f.session.run.note
                            + ", blocking=" + f.first.isBlocking() + ", archer target=" + f.second.getTarget()
                            + ", ammo=" + f.second.getPersonalInventory().getItem(0)
                            + ", in position=" + SquadSignals.current(f.second).arrived(f.second));
            assertNear(helper, f.second, f.secondReady);
            assertNear(helper, f.first, f.firstReady);
            helper.assertFalse(f.first.isBlocking(), "a completed withdrawal lowers the shield");
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 300)
    public static void flagBrokenShieldTriggersWithdrawalWhileTheArchersStillHaveAmmo(GameTestHelper helper) {
        var f = fixture(helper);
        ItemStack shield = new ItemStack(Items.SHIELD);
        shield.setDamageValue(shield.getMaxDamage() - 1);
        var shooter = setUpVolley(helper, f, shield, 4);
        helper.runAtTickTime(100, () -> {
            helper.assertTrue(f.first.isBlocking(), "the worn shield is usable before the incoming shot");
            f.second.setNoAi(true);
            fireIncomingArrow(helper, shooter, f.first);
        });
        helper.runAtTickTime(145, () -> {
            helper.assertTrue(f.first.getOffhandItem().isEmpty(), "the last durability of the shield was spent on a real block");
            helper.assertTrue(f.session.run.stage == 1 && SquadSignals.current(f.second).action() == Action.WITHDRAW,
                    "loss of all shields releases the archer withdrawal even while arrows remain");
            helper.assertTrue(f.second.getPersonalInventory().getItem(0).getCount() == 4
                            && SquadSignals.current(f.first).action() == Action.SHIELD,
                    "the archer did not fire without cover, and the shield squad still has to wait its turn");
            f.second.setNoAi(false);
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished, "both squads finish withdrawing after the shield breaks");
            assertNear(helper, f.second, f.secondReady);
            assertNear(helper, f.first, f.firstReady);
            f.player.discard();
        });
    }

    private static Mob setUpVolley(GameTestHelper helper, Fixture f, ItemStack shield, int arrows) {
        f.session.tactic = SignalTactic.VOLLEY;
        f.session.marking = SquadSignals.Mark.OBJECTIVE;
        f.system.mark(f.session, helper.absolutePos(new BlockPos(3, 1, 11)));
        f.first.setItemSlot(EquipmentSlot.OFFHAND, shield);
        f.second.setProfession(NpcProfession.ARCHER);
        f.second.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        f.second.getPersonalInventory().setItem(0, new ItemStack(Items.ARROW, arrows));
        var shooter = helper.spawn(EntityType.SKELETON, new BlockPos(3, 1, 11));
        shooter.setNoAi(true);
        shooter.setInvulnerable(true);
        f.system.publish(f.session);
        return shooter;
    }

    private static void fireIncomingArrow(GameTestHelper helper, Mob shooter, NpcBase defender) {
        var arrow = ProjectileUtil.getMobArrow(shooter, new ItemStack(Items.ARROW), 1.0F, new ItemStack(Items.BOW));
        arrow.setPos(shooter.getX(), defender.getY(0.65D), shooter.getZ());
        arrow.shoot(defender.getX() - arrow.getX(), 0, defender.getZ() - arrow.getZ(), 1.8F, 0);
        helper.getLevel().addFreshEntity(arrow);
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 300)
    public static void flagLeapfrogWaitsAtTheOldPostUntilTheOtherSquadCanTakeOver(GameTestHelper helper) {
        var f = fixture(helper);
        f.session.tactic = SignalTactic.LEAPFROG;
        f.system.publish(f.session);
        for (int tick = 20; tick <= 120; tick += 5) {
            helper.runAtTickTime(tick, () -> f.second.hurtTime = 10);
        }
        helper.runAtTickTime(115, () -> {
            assertNear(helper, f.first, f.firstReady);
            assertNear(helper, f.second, f.secondGoal);
            helper.assertTrue(f.session.run.stage == 1 && f.session.run.note.contains("守点受压"),
                    "the old cover stays at its post until the advancing squad can actually assume cover");
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished, "both squads finish after the handoff");
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 290)
    public static void flagReliefUsesNearbySeparateStationsBeforeWithdrawal(GameTestHelper helper) {
        var f = fixture(helper);
        f.session.tactic = SignalTactic.RELIEF;
        try {
            f.system.publish(f.session);
            helper.fail("a distant handoff point should be rejected");
        } catch (IllegalArgumentException invalid) {
            helper.assertTrue(invalid.getMessage().contains("原守点"), "the rejection should identify the far handoff");
        }
        String secondId = CommandGroupAttachments.get(f.player).squadOf(f.second.getCharacterId());
        f.session.drafts.get(secondId).goal = f.firstReady;
        f.second.setNoAi(true);
        f.system.publish(f.session);
        helper.runAtTickTime(100, () -> {
            helper.assertTrue(f.session.run.stage == 1, "the handoff should be waiting for the incoming squad");
            assertNear(helper, f.first, f.firstReady);
            var outgoing = SquadSignals.current(f.first);
            var incoming = SquadSignals.current(f.second);
            helper.assertTrue(outgoing.action() == Action.HOLD && incoming.anchor().equals(f.firstReady)
                            && !incoming.station().equals(outgoing.station()),
                    "the incoming squad shares the post without being assigned the outgoing squad's standing block");
            f.second.setNoAi(false);
        });
        for (int tick = 100; tick <= 160; tick += 5) {
            helper.runAtTickTime(tick, () -> f.second.hurtTime = 10);
        }
        helper.runAtTickTime(160, () -> {
            assertNear(helper, f.second, SquadSignals.current(f.second).station());
            helper.assertTrue(SquadSignals.current(f.first).action() == Action.HOLD && f.session.run.stage == 1,
                    "arrival alone does not let the old guard leave while the incoming guard is under pressure");
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished, "the original guard leaves after the relief actually holds");
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, SquadSignals.current(f.second).station());
            f.player.discard();
        });
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 300)
    public static void flagReserveWaitsForOnePersistentDisruptedPost(GameTestHelper helper) {
        var f = fixture(helper);
        var reserve = recruit(helper, f.player, 5, 4);
        var groups = CommandGroupAttachments.get(f.player);
        groups.select(reserve.getCharacterId());
        String reserveId = groups.createSquadFromSelection();
        groups.clearSelection();
        f.system.select(f.session, reserveId, true);
        BlockPos waiting = helper.absolutePos(new BlockPos(5, 1, 6));
        f.session.drafts.get(reserveId).ready = waiting;
        f.session.tactic = SignalTactic.RESERVE;
        f.system.publish(f.session);
        helper.runAtTickTime(100, () -> {
            assertNear(helper, f.first, f.firstGoal);
            assertNear(helper, f.second, f.secondGoal);
            assertNear(helper, reserve, waiting);
            helper.assertTrue(f.session.run.reserveWatching && f.session.run.stage == 0, "the reserve waits when both posts are clear");
            f.first.setNoAi(true);
            f.second.setNoAi(true);
            moveTo(f.first, f.firstReady.north(3));
            moveTo(f.second, f.secondReady.north(3));
        });
        helper.runAtTickTime(145, () -> {
            helper.assertTrue(f.session.run.stage == 0 && f.session.run.note.contains("同时告急"),
                    "with both posts disrupted the reserve must not guess which post to reinforce");
            assertNear(helper, reserve, waiting);
            moveTo(f.second, f.secondGoal);
        });
        helper.runAtTickTime(165, () -> helper.assertTrue(f.session.run.stage == 0,
                "a fresh report of only one troubled post must still persist"));
        helper.succeedWhen(() -> {
            helper.assertTrue(f.session.run.finished && f.session.run.stage == 1, "the reserve reaches the persistently disrupted post");
            var order = SquadSignals.current(reserve);
            helper.assertTrue(order.anchor().equals(f.firstGoal) && order.action() == Action.HOLD,
                    "the response destination is chosen from the affected post, with a hold order");
            assertNear(helper, reserve, order.station());
            assertNear(helper, f.second, f.secondGoal);
            helper.assertTrue(SquadSignals.current(f.second).anchor().equals(f.secondGoal), "the other guard keeps its original order");
            f.player.discard();
        });
    }

    private static void moveTo(Entity entity, BlockPos point) {
        Vec3 pos = Vec3.atBottomCenterOf(point);
        entity.setPos(pos.x(), pos.y(), pos.z());
    }

    @GameTest(template = "fieldwork_empty", batch = "squad_signals", timeoutTicks = 60)
    public static void flagTemplatesKeepTheirDifferentDependencies(GameTestHelper helper) {
        var actions = List.of(Action.ADVANCE, Action.HIDE, Action.RALLY);
        var cover = SignalTactic.GUARD_ADVANCE.stages(actions);
        helper.assertTrue(cover.getFirst().getFirst().action() == Action.HOLD
                && cover.getFirst().getFirst().point() == Point.GOAL && cover.get(1).size() == 2,
                "guard posts before the remaining squads release");
        var gate = SignalTactic.GATE_QUEUE.stages(actions);
        helper.assertTrue(gate.size() == 7 && gate.get(1).getFirst().file()
                && gate.get(1).getFirst().point() == Point.GATE && gate.get(3).getFirst().squad() == 1,
                "each following squad waits for its preceding squad to pass and clear the gate");
        var relief = SignalTactic.RELIEF.stages(actions.subList(0, 2));
        helper.assertTrue(relief.get(1).getFirst().squad() == 1 && relief.get(1).getFirst().action() == Action.HOLD
                && relief.getLast().getFirst().action() == Action.WITHDRAW, "replacement holds before the first squad leaves");
        var fallback = SignalTactic.FALLBACK.stages(actions);
        helper.assertTrue(fallback.getFirst().get(1).squad() == 1 && fallback.getLast().getFirst().squad() == 0,
                "guard squad withdraws last");
        var stations = SignalTactic.STATIONS.stages(actions);
        helper.assertTrue(stations.getLast().stream().allMatch(leg -> leg.action() == Action.HOLD && leg.point() == Point.GOAL),
                "each final station is physically held");
        helper.succeed();
    }

    private static void assertNear(GameTestHelper helper, NpcBase npc, BlockPos target) {
        helper.assertTrue(npc.position().distanceToSqr(Vec3.atBottomCenterOf(target)) <= 1.21,
                "original NPC did not walk to " + target.toShortString() + " · " + npc.position());
    }

    private static Fixture fixture(GameTestHelper h) {
        for (int x = 0; x < 12; x++) for (int z = 0; z < 12; z++) h.setBlock(x, 0, z, Blocks.STONE);
        var level = h.getLevel();
        var server = level.getServer();
        var profile = new GameProfile(UUID.randomUUID(), "SignalTest");
        var player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        // Local server fixture without a client handshake or global player-login broadcasts.
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        player.connection = new ServerGamePacketListenerImpl(server, connection, player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) {}
        };
        Vec3 stance = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(5, 1, 2)));
        player.setPos(stance.x(), stance.y(), stance.z());
        level.addNewPlayer(player);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.JOINT_SIGNAL_FLAG.get()));
        NpcBase first = recruit(h, player, 3, 4);
        NpcBase second = recruit(h, player, 8, 4);
        var groups = CommandGroupAttachments.get(player);
        groups.select(second.getCharacterId());
        String secondId = groups.createSquadFromSelection();
        groups.clearSelection();
        var system = SquadSignals.get(h.getLevel().getServer());
        var session = system.access(player);
        system.select(session, PlayerCommandData.MAIN_SQUAD, true);
        system.select(session, secondId, true);
        BlockPos firstReady = h.absolutePos(new BlockPos(3, 1, 7));
        BlockPos secondReady = h.absolutePos(new BlockPos(8, 1, 7));
        BlockPos firstGoal = h.absolutePos(new BlockPos(3, 1, 9));
        BlockPos secondGoal = h.absolutePos(new BlockPos(8, 1, 9));
        session.drafts.get(PlayerCommandData.MAIN_SQUAD).ready = firstReady;
        session.drafts.get(PlayerCommandData.MAIN_SQUAD).goal = firstGoal;
        session.drafts.get(secondId).ready = secondReady;
        session.drafts.get(secondId).goal = secondGoal;
        session.single = PlayerCommandData.MAIN_SQUAD;
        return new Fixture(player, first, second, system, session, firstReady, secondReady, firstGoal, secondGoal);
    }

    private static NpcBase recruit(GameTestHelper h, ServerPlayer player, int x, int z) {
        var npc = h.spawn(NpcEntityTypes.NPC_BASE.get(), new BlockPos(x, 1, z));
        npc.setProfession(NpcProfession.WARRIOR);
        npc.setOwner(player);
        npc.setCommand(NpcCommand.IDLE);
        npc.setPersistenceRequired();
        var service = ServiceRelationshipData.get(h.getLevel().getServer());
        service.beginVoluntaryEmployment(CharacterRegistry.currentId(player), npc.getCharacterId(), h.getLevel().getGameTime());
        CommandGroupAttachments.registerNpc(player, npc);
        return npc;
    }

    private record Fixture(ServerPlayer player, NpcBase first, NpcBase second, SquadSignals system,
                           SquadSignals.Session session, BlockPos firstReady, BlockPos secondReady,
                           BlockPos firstGoal, BlockPos secondGoal) {}
}
