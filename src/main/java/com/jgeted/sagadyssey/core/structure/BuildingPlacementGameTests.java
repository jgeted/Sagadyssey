package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTest;
import com.jgeted.sagadyssey.gametest.PortedGameTests.GameTestHolder;
import com.jgeted.sagadyssey.gametest.PortedGameTests.PrefixGameTestTemplate;
import com.jgeted.sagadyssey.registry.ModItems;
import com.jgeted.sagadyssey.npc.brain.execution.NpcEntityExecutionContext;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.logistics.LogisticsData;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.social.settlement.SettlementType;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.AssetRight;
import com.jgeted.sagadyssey.worldsim.rights.RightGrant;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.TagParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import java.util.UUID;

@GameTestHolder("sagadyssey_building_tool")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = Sagadyssey.MOD_ID)
public final class BuildingPlacementGameTests {
    private BuildingPlacementGameTests() {}

    @SubscribeEvent
    public static void fixture(ServerStartedEvent event) throws CommandSyntaxException {
        if (!(event.getServer() instanceof GameTestServer)
                || !System.getProperty("neoforge.enabledGameTestNamespaces", "").equals("sagadyssey_building_tool")) return;
        var level = event.getServer().overworld();
        level.getStructureManager().getOrCreate(Identifier.parse("sagadyssey_building_tool:building_empty"))
                .load(level.holderLookup(Registries.BLOCK), TagParser.parseCompoundFully(
                        "{size:[8,4,8],entities:[],blocks:[],palette:[{Name:\"minecraft:air\"}]}"));
    }

    private static ServerPlayer builder(net.minecraft.server.level.ServerLevel level, String name) {
        return builder(level, new GameProfile(UUID.randomUUID(), name));
    }

    private static ServerPlayer builder(net.minecraft.server.level.ServerLevel level, GameProfile profile) {
        return new ServerPlayer(level.getServer(), level, profile,
                ClientInformation.createDefault()) {
            private final ItemStack wand = new ItemStack(ModItems.BUILDING_WAND.get());
            @Override public GameType gameMode() { return GameType.CREATIVE; }
            @Override public PermissionSet permissions() { return LevelBasedPermissionSet.OWNER; }
            @Override public ItemStack getMainHandItem() { return wand; }
        };
    }

    @GameTest(template = "building_empty", timeoutTicks = 1800)
    public static void warnsBeforeReplacingAcross1024Blocks(GameTestHelper helper) throws CommandSyntaxException {
        String phase = System.getProperty("sagadyssey.buildingRecoveryPhase", "");
        if (!phase.isEmpty()) {
            recoveryAcrossServerRestart(helper, phase);
            return;
        }
        var level = helper.getLevel();
        var player = builder(level, "BuildingTest");
        helper.assertTrue(BuildingWandPackets.canBuild(player), "Test player needs building permission");
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1)).atY(level.getMaxY() - 5);
        warnsBeforeReplacing(helper, player, origin);
    }

    private static void recoveryAcrossServerRestart(GameTestHelper helper, String phase) throws CommandSyntaxException {
        var level = helper.getLevel();
        var player = builder(level, new GameProfile(UUID.fromString("2cc00ce7-70d0-43e2-873b-57476bd028ef"), "RecoveryRestart"));
        var material = Blocks.STONE_BRICKS.defaultBlockState();
        var stair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.SHAPE, StairsShape.OUTER_LEFT);
        var stairNeighbor = Blocks.OAK_STAIRS.defaultBlockState();
        if (phase.equals("prepare")) {
            var fixture = helper.absolutePos(new BlockPos(2, 2, 2));
            var origin = new BlockPos((fixture.getX() & ~15) + 31, fixture.getY(), fixture.getZ() + 24);
            level.setBlockAndUpdate(origin, material);
            var stairAt = origin.south(3);
            level.setBlockAndUpdate(stairAt.east(), Blocks.AIR.defaultBlockState());
            level.setBlock(stairAt, stair, net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                    | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
            var capture = new BuildingRecovery.Capture(10);
            capture.add(0, origin, Blocks.AIR.defaultBlockState(), material);
            capture.add(1, stairAt, Blocks.AIR.defaultBlockState(), stair);
            var roof = origin.east(16);
            level.setBlockAndUpdate(roof, material);
            var hanging = roof.below();
            var hangingState = Blocks.OAK_HANGING_SIGN.defaultBlockState();
            level.setBlockAndUpdate(hanging, hangingState);
            var hangingText = (SignBlockEntity) level.getBlockEntity(hanging);
            hangingText.setText(hangingText.getFrontText().setMessage(0, Component.literal("ceiling checkpoint")), true);
            var hangingData = BuildingDecoration.snapshot(level, hanging);
            level.setBlockAndUpdate(hanging, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(roof, Blocks.AIR.defaultBlockState());
            capture.add(2, roof, Blocks.AIR.defaultBlockState(), material);
            capture.add(3, origin.east(2), Blocks.GOLD_BLOCK.defaultBlockState(), Blocks.DIAMOND_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(origin.east(2), Blocks.GOLD_BLOCK.defaultBlockState());
            capture.add(4, hanging, Blocks.AIR.defaultBlockState(), hangingState);
            helper.assertTrue(capture.addDecoration(4, null, hangingData), "Hanging sign exceeded the journal limits");
            var sign = origin.above();
            var signState = Blocks.OAK_SIGN.defaultBlockState();
            level.setBlockAndUpdate(sign, signState);
            var text = (SignBlockEntity) level.getBlockEntity(sign);
            text.setText(text.getFrontText().setMessage(0, Component.literal("restart checkpoint")), true);
            var decoration = BuildingDecoration.snapshot(level, sign);
            level.setBlockAndUpdate(sign, Blocks.AIR.defaultBlockState());
            capture.add(5, sign, Blocks.AIR.defaultBlockState(), signState);
            helper.assertTrue(capture.addDecoration(5, null, decoration), "Sign snapshot exceeded the journal limits");
            capture.add(6, stairAt.east(), Blocks.AIR.defaultBlockState(), stairNeighbor);
            capture.add(7, origin.east(), Blocks.AIR.defaultBlockState(), material);
            var side = Blocks.OAK_WALL_HANGING_SIGN.defaultBlockState();
            // This separate row crosses the same chunk boundary as the stairs.
            var first = origin.south(8);
            var anchor = first.west();
            var second = first.east();
            level.setBlockAndUpdate(anchor, material);
            level.setBlockAndUpdate(first, side);
            level.setBlockAndUpdate(second, side);
            var sideText = (SignBlockEntity) level.getBlockEntity(second);
            sideText.setText(sideText.getFrontText().setMessage(0, Component.literal("chain checkpoint")), true);
            var sideData = BuildingDecoration.snapshot(level, second);
            level.setBlockAndUpdate(second, Blocks.AIR.defaultBlockState());
            capture.add(8, second, Blocks.AIR.defaultBlockState(), side);
            helper.assertTrue(capture.addDecoration(8, null, sideData), "Chained sign exceeded journal limits");
            capture.add(9, anchor, material, material);
            var journal = capture.save(player, null);
            journal.beforeWrite(0, 2);
            journal.checkpoint(1, false, false);
            helper.succeed();
            return;
        }
        var journal = BuildingRecovery.read(player);
        helper.assertTrue(journal != null && journal.verified() == 1 && !journal.completed(),
                "Restart did not reopen the pending journal");
        var origin = journal.position(0);
        helper.assertTrue(level.getBlockState(journal.position(1)).equals(stair),
                "The previously written corner changed before resume: " + level.getBlockState(journal.position(1)));
        var neighbor = origin.south(4);
        level.setBlockAndUpdate(neighbor, stair.setValue(StairBlock.SHAPE, StairsShape.STRAIGHT));
        // An actual external edit can also update the already-written corner.
        level.setBlockAndUpdate(journal.position(1), stair);
        send(player, BuildingWandPackets.Action.RESUME_BUILD, 1, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        helper.assertTrue(BuildingPlacementJob.active(player), "Resume did not start after server restart");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for changed staircase neighbor validation")).thenExecute(() -> {
            var receipt = BuildingHistory.get(player).receipt(player);
            helper.assertTrue(receipt != null && !receipt.success() && receipt.message().contains("楼梯附近"),
                    "Resume did not reject the new neighboring staircase");
            helper.assertTrue(level.getBlockState(origin.east(2)).is(Blocks.GOLD_BLOCK)
                    && level.getBlockState(journal.position(2)).isAir(), "Failed preflight modified the world");
            level.setBlockAndUpdate(neighbor, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(journal.position(1), stair);
            send(player, BuildingWandPackets.Action.RESUME_BUILD, 2, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
            helper.assertTrue(BuildingPlacementJob.active(player), "Corrected resume did not start");
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for the restored world to be reconciled")).thenExecute(() -> {
            var receipt = BuildingHistory.get(player).receipt(player);
            helper.assertTrue(receipt != null && receipt.success() && receipt.message().contains("已放置 7 格"),
                    "Recovery repeated a verified or already placed cell: " + receipt);
            helper.assertTrue(level.getBlockState(origin).equals(material)
                    && level.getBlockState(origin.east()).equals(material)
                    && level.getBlockState(origin.east(2)).is(Blocks.DIAMOND_BLOCK), "Resume did not use persisted world blocks");
            helper.assertTrue(level.getBlockEntity(origin.above()) instanceof SignBlockEntity text
                    && text.getFrontText().getMessage(0, false).getString().equals("restart checkpoint"),
                    "Resume did not restore a persisted decoration");
            var roof = journal.position(2);
            helper.assertTrue(level.getBlockState(roof).equals(material)
                    && level.getBlockEntity(roof.below()) instanceof SignBlockEntity text
                    && text.getFrontText().getMessage(0, false).getString().equals("ceiling checkpoint"),
                    "Resume lost the journal order across chunks or the hanging sign text");
            helper.assertTrue(level.getBlockState(origin.south(3)).equals(stair)
                    && level.getBlockState(origin.south(3).east()).equals(stairNeighbor),
                    "Resume changed the checkpointed staircase corner");
            helper.assertTrue(level.getBlockEntity(journal.position(8)) instanceof SignBlockEntity chained
                    && chained.getFrontText().getMessage(0, false).getString().equals("chain checkpoint"),
                    "Resume did not preserve the chained sign text");
        }).thenSucceed();
    }

    private static void verifyResumedUndo(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var player = builder(level, "UndoRestart");
        var air = Blocks.AIR.defaultBlockState();
        var bricks = Blocks.STONE_BRICKS.defaultBlockState();
        level.setBlockAndUpdate(origin, air);
        level.setBlockAndUpdate(origin.east(), bricks);
        try {
            var capture = new BuildingRecovery.Capture(2);
            capture.add(0, origin, bricks, air);
            capture.add(1, origin.east(), bricks, air);
            var journal = capture.save(player, null, "undo");
            journal.beforeWrite(0, 1);
            journal.checkpoint(1, false, true);
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
        send(player, BuildingWandPackets.Action.RESUME_BUILD, 1, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for interrupted undo")).thenExecute(() -> {
            helper.assertTrue(level.getBlockState(origin.east()).isAir(), "Undo did not restore air");
            send(player, BuildingWandPackets.Action.REDO, 2, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
            helper.assertTrue(BuildingPlacementJob.active(player), "Resumed undo did not reconstruct the redo record");
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for redo"))
                .thenExecute(() -> {
                    var receipt = BuildingHistory.get(player).receipt(player);
                    helper.assertTrue(level.getBlockState(origin).equals(bricks) && level.getBlockState(origin.east()).equals(bricks),
                            "Redo lost the already restored prefix: " + level.getBlockState(origin) + ", "
                                    + level.getBlockState(origin.east()) + ", " + receipt);
                })
                .thenExecute(() -> verifyDecoratedTemplate(helper, origin.offset(7, 0, 0)));
    }

    private static void verifyDecoratedTemplate(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var player = builder(level, "DecorationBuilder");
        var sign = origin.above();
        var banner = origin.east().above();
        var log = Blocks.OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X);
        var signState = Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 3);
        var target = origin.south(4);
        var signTarget = target.above();
        var bannerTarget = signTarget.south();
        level.setBlockAndUpdate(origin, log);
        level.setBlockAndUpdate(origin.east(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(sign, signState);
        var sourceSign = (SignBlockEntity) level.getBlockEntity(sign);
        sourceSign.setText(sourceSign.getFrontText().setMessage(0, Component.literal("blueprint text")), true);
        level.setBlockAndUpdate(banner, Blocks.WHITE_BANNER.defaultBlockState());
        var sourceBanner = (BannerBlockEntity) level.getBlockEntity(banner);
        var layers = new BannerPatternLayers.Builder().addIfRegistered(level.holderLookup(Registries.BANNER_PATTERN),
                BannerPatterns.STRIPE_CENTER, DyeColor.BLUE).build();
        var bannerData = sourceBanner.saveWithoutMetadata(level.registryAccess());
        var patterns = new net.minecraft.nbt.ListTag();
        var stripe = new CompoundTag();
        stripe.putString("pattern", "minecraft:stripe_center");
        stripe.putString("color", "blue");
        patterns.add(stripe);
        bannerData.put("patterns", patterns);
        try {
            BuildingDecoration.restore(level, banner, bannerData);
            helper.assertTrue(sourceBanner.getPatterns().equals(layers), "The fixture did not load the original banner pattern");
            BuildingTool.save(player, level, BuildingTool.Area.between(origin, banner), "decorated_test");
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
        for (var pos : java.util.List.of(target, target.south(), signTarget, bannerTarget)) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        send(player, BuildingWandPackets.Action.TEMPLATE, 1, 0, "decorated_test", BlockPos.ZERO, 0, 0, 0, 0);
        send(player, BuildingWandPackets.Action.PLACE, 2, 1, "", target, 90, 0, 0, 0);
        helper.assertTrue(BuildingPlacementJob.active(player), "Decorated template did not start");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for decorated template")).thenExecute(() -> {
            assertDecoration(helper, target, signTarget, bannerTarget, signState, layers);
            try {
                var journal = BuildingRecovery.read(player);
                helper.assertTrue(journal != null && journal.completed(), "Decorated template did not enter recovery journal");
            } catch (CommandSyntaxException ex) {
                helper.fail(ex.getRawMessage().getString());
            }
            var text = (SignBlockEntity) level.getBlockEntity(signTarget);
            text.setText(text.getFrontText().setMessage(0, Component.literal("later edit")), true);
            send(player, BuildingWandPackets.Action.UNDO, 3, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for changed-sign validation")).thenExecuteAfter(3, () -> {
            var text = (SignBlockEntity) level.getBlockEntity(signTarget);
            helper.assertTrue(text.getFrontText().getMessage(0, false).getString().equals("later edit")
                    && !level.getBlockState(target).isAir(), "Undo overwrote an edited sign or another cell");
            text.setText(text.getFrontText().setMessage(0, Component.literal("blueprint text")), true);
            send(player, BuildingWandPackets.Action.UNDO, 4, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for decoration undo")).thenExecute(() -> {
            helper.assertTrue(level.getBlockState(signTarget).isAir() && level.getBlockState(bannerTarget).isAir()
                    && level.getBlockState(target).isAir(), "Undo did not remove the original decorations");
            send(player, BuildingWandPackets.Action.REDO, 5, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for decoration redo")).thenExecute(() ->
                assertDecoration(helper, target, signTarget, bannerTarget, signState, layers))
                .thenExecute(() -> verifySupportedTemplate(helper, origin.south(8)));
    }

    private static void verifySupportedTemplate(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var player = builder(level, "SupportedBuilder");
        var target = new BlockPos((origin.getX() & ~15) + 15, origin.getY(), origin.getZ() + 8);
        var material = Blocks.STONE_BRICKS.defaultBlockState();
        var wallSign = Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
        var sideSign = Blocks.OAK_WALL_HANGING_SIGN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        var ceilingSign = Blocks.OAK_HANGING_SIGN.defaultBlockState();
        var stair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST);
        var offsets = java.util.List.of(BlockPos.ZERO.east(), BlockPos.ZERO.south().east(), BlockPos.ZERO.south(2).above(),
                BlockPos.ZERO, BlockPos.ZERO.south(), BlockPos.ZERO.south(2), BlockPos.ZERO.south(3));
        var states = java.util.List.of(material, material, material, wallSign, sideSign, ceilingSign, stair);
        for (int i = 0; i < offsets.size(); i++) {
            var offset = offsets.get(i);
            level.setBlockAndUpdate(target.offset(offset), Blocks.AIR.defaultBlockState());
            var source = origin.offset(offset);
            level.setBlockAndUpdate(source, states.get(i));
            if (level.getBlockEntity(source) instanceof SignBlockEntity text) {
                text.setText(text.getFrontText().setMessage(0, Component.literal("mounted " + i)), true);
            }
        }
        try {
            BuildingTool.save(player, level, BuildingTool.Area.between(origin, origin.offset(1, 1, 3)), "supported_test");
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
        send(player, BuildingWandPackets.Action.TEMPLATE, 1, 0, "supported_test", BlockPos.ZERO, 0, 0, 0, 0);
        send(player, BuildingWandPackets.Action.PLACE, 2, 1, "", target, 0, 0, 0, 0);
        helper.assertTrue(BuildingPlacementJob.active(player), "Mounted template did not start");
        java.util.function.Consumer<String> assertPlaced = replay -> {
            for (int i = 0; i < offsets.size(); i++) {
                var at = target.offset(offsets.get(i));
                helper.assertTrue(level.getBlockState(at).equals(states.get(i)), "Mounted template lost a state at " + at);
                if (states.get(i).hasBlockEntity()) {
                    helper.assertTrue(level.getBlockEntity(at) instanceof SignBlockEntity text
                            && text.getFrontText().getMessage(0, false).getString().equals("mounted " + i),
                            "Mounted template lost sign text at " + at);
                }
            }
            try {
                var journal = BuildingRecovery.read(player);
                helper.assertTrue(journal != null && journal.completed() && journal.hasStairs()
                        && journal.replay().equals(replay), "Mounted template used native fallback");
            } catch (CommandSyntaxException ex) {
                helper.fail(ex.getRawMessage().getString());
            }
        };
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for cross-chunk mounted template")).thenExecute(() -> {
            assertPlaced.accept("");
            send(player, BuildingWandPackets.Action.UNDO, 3, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for mounted template undo")).thenExecute(() -> {
            for (var offset : offsets) {
                helper.assertTrue(level.getBlockState(target.offset(offset)).isAir(), "Undo left a support or decoration behind");
            }
            try {
                var journal = BuildingRecovery.read(player);
                helper.assertTrue(journal != null && journal.completed() && journal.replay().equals("undo"),
                        "Mounted undo did not enter recovery journal");
            } catch (CommandSyntaxException ex) {
                helper.fail(ex.getRawMessage().getString());
            }
            send(player, BuildingWandPackets.Action.REDO, 4, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for mounted template redo")).thenExecute(() -> assertPlaced.accept("redo"))
                .thenExecute(() -> verifyConnectedStairs(helper, origin.south(16)));
    }

    private static void verifyConnectedStairs(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var player = builder(level, "CornerBuilder");
        var target = new BlockPos((origin.getX() & ~15) + 15, origin.getY(), origin.getZ() + 8);
        var stair = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.TOP);
        var inner = stair.setValue(StairBlock.FACING, Direction.SOUTH).setValue(StairBlock.SHAPE, StairsShape.INNER_RIGHT);
        var outer = stair.setValue(StairBlock.FACING, Direction.SOUTH).setValue(StairBlock.SHAPE, StairsShape.OUTER_RIGHT);
        var turn = stair.setValue(StairBlock.FACING, Direction.WEST);
        var offsets = java.util.List.of(BlockPos.ZERO, BlockPos.ZERO.east(3).south(), BlockPos.ZERO.south(), BlockPos.ZERO.east(3));
        var states = java.util.List.of(turn, turn, inner, outer);
        var size = new net.minecraft.core.Vec3i(4, 1, 2);
        var mirror = Mirror.FRONT_BACK;
        for (int i = 0; i < offsets.size(); i++) {
            level.setBlockAndUpdate(origin.offset(offsets.get(i)), states.get(i));
            level.setBlockAndUpdate(target.offset(BuildingTool.transformOffset(offsets.get(i), size, 90, mirror)),
                    Blocks.AIR.defaultBlockState());
        }
        try {
            BuildingTool.save(player, level, BuildingTool.Area.between(origin, origin.offset(3, 0, 1)), "corner_test");
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
        var innerAt = target.offset(BuildingTool.transformOffset(offsets.get(2), size, 90, mirror));
        var outerAt = target.offset(BuildingTool.transformOffset(offsets.get(3), size, 90, mirror));
        var facing = Direction.WEST;
        Runnable checkCorners = () -> {
            helper.assertTrue(level.getBlockState(innerAt).equals(inner.setValue(StairBlock.FACING, facing)
                            .setValue(StairBlock.SHAPE, StairsShape.INNER_LEFT)),
                    "Mirror and rotation changed the inside corner: " + level.getBlockState(innerAt));
            helper.assertTrue(level.getBlockState(outerAt).equals(outer.setValue(StairBlock.FACING, facing)
                            .setValue(StairBlock.SHAPE, StairsShape.OUTER_LEFT)),
                    "Mirror and rotation changed the outside corner: " + level.getBlockState(outerAt));
        };
        send(player, BuildingWandPackets.Action.TEMPLATE, 1, 0, "corner_test", BlockPos.ZERO, 0, 0, 0, 0);
        send(player, BuildingWandPackets.Action.PLACE, 2, 1, "", target, 90, mirror.ordinal(), 0, 0);
        helper.assertTrue(BuildingPlacementJob.active(player), "Connected staircase template did not start");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for mirrored staircase")).thenExecute(() -> {
            checkCorners.run();
            assertStairJournal(helper, player, "");
            send(player, BuildingWandPackets.Action.UNDO, 3, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for staircase undo"))
                .thenExecute(() -> {
                    helper.assertTrue(level.getBlockState(innerAt).isAir() && level.getBlockState(outerAt).isAir(),
                            "Undo left staircase corners behind");
                    assertStairJournal(helper, player, "undo");
                    send(player, BuildingWandPackets.Action.REDO, 4, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for staircase redo"))
                .thenExecute(() -> {
                    checkCorners.run();
                    assertStairJournal(helper, player, "redo");
                }).thenExecute(() -> verifyHangingChains(helper, origin.south(16)));
    }

    private static void verifyHangingChains(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var player = builder(level, "HangingChainBuilder");
        var target = new BlockPos((origin.getX() & ~15) + 14, origin.getY(), origin.getZ() + 8);
        var solid = Blocks.STONE_BRICKS.defaultBlockState();
        var side = Blocks.OAK_WALL_HANGING_SIGN.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        var hanging = Blocks.OAK_HANGING_SIGN.defaultBlockState()
                .setValue(BlockStateProperties.ROTATION_16, 2);
        var offsets = java.util.List.of(BlockPos.ZERO.east(3), BlockPos.ZERO.east(2), BlockPos.ZERO.east(),
                BlockPos.ZERO.east(2).below(), BlockPos.ZERO.east(3).south(2).above(),
                BlockPos.ZERO.east(3).south(2), BlockPos.ZERO.east(3).south(2).below());
        var states = java.util.List.of(solid, side, side, hanging, solid, hanging, hanging);
        for (int i = 0; i < offsets.size(); i++) {
            var from = origin.offset(offsets.get(i));
            level.setBlockAndUpdate(from, states.get(i));
            level.setBlockAndUpdate(target.offset(offsets.get(i)), Blocks.AIR.defaultBlockState());
            if (level.getBlockEntity(from) instanceof SignBlockEntity text) {
                text.setText(text.getFrontText().setMessage(0, Component.literal("chain " + i)), true);
            }
        }
        var minimum = BlockPos.ZERO.east().below();
        try {
            BuildingTool.save(player, level, BuildingTool.Area.between(origin.offset(minimum), origin.offset(3, 1, 2)), "chain_test");
            BuildingTool.save(player, level, BuildingTool.Area.between(origin.east(), origin.east(2)), "floating_chain_test");
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
        var anchor = target.offset(minimum);
        java.util.function.Consumer<String> check = replay -> {
            for (int i = 0; i < offsets.size(); i++) {
                var at = target.offset(offsets.get(i));
                helper.assertTrue(level.getBlockState(at).equals(states.get(i)), "Chained block state changed at " + at);
                if (states.get(i).hasBlockEntity()) {
                    helper.assertTrue(level.getBlockEntity(at) instanceof SignBlockEntity text
                            && text.getFrontText().getMessage(0, false).getString().equals("chain " + i),
                            "Chained text changed at " + at);
                }
            }
            try {
                var journal = BuildingRecovery.read(player);
                helper.assertTrue(journal != null && journal.completed() && journal.hasHangingSigns()
                        && journal.replay().equals(replay), "Chained signs did not use the journal for " + replay);
            } catch (CommandSyntaxException ex) {
                helper.fail(ex.getRawMessage().getString());
            }
        };
        var unsupported = anchor.south(5);
        for (int x = -1; x <= 2; x++) level.setBlockAndUpdate(unsupported.east(x), Blocks.AIR.defaultBlockState());
        send(player, BuildingWandPackets.Action.TEMPLATE, 1, 0, "floating_chain_test", BlockPos.ZERO, 0, 0, 0, 0);
        send(player, BuildingWandPackets.Action.PLACE, 2, 1, "", unsupported, 0, 0, 0, 0);
        helper.assertTrue(BuildingPlacementJob.active(player), "Floating chain preflight did not start");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for unsupported chain validation")).thenExecute(() -> {
            var receipt = BuildingHistory.get(player).receipt(player);
            helper.assertTrue(receipt != null && !receipt.success() && receipt.message().contains("支撑")
                    && level.getBlockState(unsupported).isAir() && level.getBlockState(unsupported.east()).isAir(),
                    "A chain without a solid anchor entered the world");
            send(player, BuildingWandPackets.Action.TEMPLATE, 3, 0, "chain_test", BlockPos.ZERO, 0, 0, 0, 0);
            send(player, BuildingWandPackets.Action.PLACE, 4, 3, "", anchor, 0, 0, 0, 0);
            helper.assertTrue(BuildingPlacementJob.active(player), "Chained template did not start");
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for hanging sign chains")).thenExecute(() -> {
            check.accept("");
            send(player, BuildingWandPackets.Action.UNDO, 5, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for chain undo"))
                .thenExecute(() -> {
                    for (var offset : offsets) {
                        helper.assertTrue(level.getBlockState(target.offset(offset)).isAir(), "Undo left a chained block");
                    }
                    send(player, BuildingWandPackets.Action.REDO, 6, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for chain redo"))
                .thenExecute(() -> {
                    check.accept("redo");
                    level.setBlockAndUpdate(target, side);
                    send(player, BuildingWandPackets.Action.UNDO, 7, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
                    helper.assertTrue(BuildingPlacementJob.active(player), "Outside sign validation did not start");
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for outside sign validation"))
                .thenExecute(() -> {
                    var receipt = BuildingHistory.get(player).receipt(player);
                    helper.assertTrue(receipt != null && !receipt.success() && receipt.message().contains("蓝图外")
                            && level.getBlockState(target).equals(side), "Undo removed an outside hanging sign");
                    check.accept("redo");
                }).thenExecute(() -> verifySolidAndHollowSpheres(helper, origin.south(27)));
    }

    private static void verifySolidAndHollowSpheres(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var player = builder(level, "SphereBuilder");
        var material = Blocks.STONE_BRICKS.defaultBlockState();
        int materialId = net.minecraft.world.level.block.Block.getId(material);
        int radius = 6;
        var solid = origin.atY(96);
        var hollow = solid.east(16);
        send(player, BuildingWandPackets.Action.SHAPE, 1, 0, "SPHERE", BlockPos.ZERO, radius, 0, 0, materialId);
        send(player, BuildingWandPackets.Action.PLACE, 2, 1, "", solid, 0, 0, 0, 0);
        helper.assertTrue(BuildingPlacementJob.active(player), "Solid sphere placement did not start");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for solid sphere")).thenExecute(() -> {
            assertSphere(helper, solid, radius, material, false);
            send(player, BuildingWandPackets.Action.SHAPE, 3, 0, "HSPHERE", BlockPos.ZERO, radius, 0, 0, materialId);
            send(player, BuildingWandPackets.Action.PLACE, 4, 3, "", hollow, 0, 0, 0, 0);
            helper.assertTrue(BuildingPlacementJob.active(player), "Hollow sphere placement did not start");
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for hollow sphere")).thenExecute(() -> assertSphere(helper, hollow, radius, material, true))
                .thenExecute(() -> verifyDraftingPaper(helper, helper.absolutePos(new BlockPos(2, 2, 2)).atY(112)));
    }

    private static void verifyDraftingPaper(GameTestHelper helper, BlockPos source) {
        var level = helper.getLevel();
        var player = builder(level, "DraftingPaper");
        var stone = Blocks.STONE_BRICKS.defaultBlockState();
        var target = source.east(4);
        if (!level.setBlockAndUpdate(source, stone)) helper.assertTrue(level.getBlockState(source).equals(stone),
                "Fixture could not put stone in the selection");
        send(player, BuildingWandPackets.Action.SELECT, 1, 0, "", source, 0, 0, 0, 0);
        helper.startSequence().thenExecuteAfter(3, () -> {
            send(player, BuildingWandPackets.Action.SELECT, 2, 0, "", source, 1, 0, 0, 0);
            writePaper(player, 3, "paper_test|石砖手稿", source);
            helper.assertTrue(!BuildingTool.saved(player, level).contains("paper_test"), "Saved without blank paper");
            player.getInventory().setItem(2, new ItemStack(ModItems.BLANK_BUILDING_PAPER.get(), 2));
            helper.assertTrue(BuildingWandItem.blankPapers(player) == 2, "Fixture could not put sheets in inventory");
        }).thenExecuteAfter(3, () -> {
            helper.assertTrue(BuildingSelection.get(player, level).equals(new BuildingSelection(source, source)),
                    "Fixture could not record the selected block");
            helper.assertTrue(level.getBlockState(source).equals(stone), "Fixture lost the block before drafting");
            writePaper(player, 4, "paper_test|石砖手稿", source);
            helper.assertTrue(BuildingWandItem.blankPapers(player) == 1
                    && BuildingTool.saved(player, level).contains("paper_test")
                    && "石砖手稿".equals(BuildingLibrary.get(player).paperTitles().get("paper_test")),
                    "Writing did not consume exactly one sheet and save the named blueprint. Sheets "
                            + BuildingWandItem.blankPapers(player) + ", library " + BuildingTool.saved(player, level)
                            + ", loaded = " + level.hasChunkAt(source));
        }).thenExecuteAfter(3, () -> {
            writePaper(player, 5, "paper_test|同名手稿", source);
            helper.assertTrue(BuildingWandItem.blankPapers(player) == 1, "Failed write consumed a blank sheet");
            send(player, BuildingWandPackets.Action.TEMPLATE, 6, 0, "paper_test", BlockPos.ZERO, 0, 0, 0, 0);
            send(player, BuildingWandPackets.Action.PLACE, 7, 6, "", target, 0, 0, 0, 0);
            helper.assertTrue(BuildingPlacementJob.active(player), "Saved manuscript did not open a usable projection");
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for drafted blueprint"))
                .thenExecute(() -> {
                    helper.assertTrue(level.getBlockState(target).equals(stone)
                            && BuildingWandItem.blankPapers(player) == 1, "Reading the paper failed or consumed another sheet");
                    var outsider = builder(level, "OtherPaperOwner");
                    send(outsider, BuildingWandPackets.Action.ARCHIVE_PAPER, 1, 0, "paper_test", BlockPos.ZERO, 0, 0, 0, 0);
                    helper.assertTrue(BuildingTool.saved(player, level).contains("paper_test"),
                            "A different player archived the source paper");
                    send(player, BuildingWandPackets.Action.ARCHIVE_PAPER, 8, 0, "paper_test", BlockPos.ZERO, 0, 0, 0, 0);
                    helper.assertTrue(!BuildingTool.saved(player, level).contains("paper_test")
                            && level.getBlockState(target).equals(stone)
                            && BuildingWandItem.blankPapers(player) == 1, "Archiving affected the wrong data");
                    try {
                        String revision = BuildingTool.archived(player).getFirst();
                        BuildingTool.restoreTemplate(player, revision, "paper_restored");
                        helper.assertTrue("石砖手稿".equals(BuildingLibrary.get(player).paperTitles().get("paper_restored"))
                                && BuildingTool.loadTemplate(player, level, Identifier.withDefaultNamespace("paper_restored"))
                                .cells().getFirst().state().equals(stone), "Archive restore lost the paper title or blocks");
                    } catch (CommandSyntaxException ex) {
                        helper.fail(ex.getRawMessage().getString());
                    }
                })
                .thenExecute(() -> verifyAssembly(helper));
    }

    private static void writePaper(ServerPlayer player, int sequence, String name, BlockPos at) {
        BuildingWandPackets.handle(player, new BuildingWandPackets.Request(BuildingWandPackets.Action.SAVE,
                sequence, 0, name, at, at, 0, 0, 0, 0));
    }

    private static void assertSphere(GameTestHelper helper, BlockPos anchor, int radius,
                                     BlockState material, boolean hollow) {
        var center = anchor.offset(radius, radius, radius);
        int count = 0;
        for (var pos : BlockPos.betweenClosed(anchor, center.offset(radius, radius, radius))) {
            if (helper.getLevel().getBlockState(pos).equals(material)) count++;
        }
        helper.assertTrue(count == (hollow ? 414 : 1189), "Unexpected radius-six sphere block count: " + count);
        for (int x = -radius; x <= radius; x++) {
            var actual = helper.getLevel().getBlockState(center.east(x));
            helper.assertTrue(hollow && Math.abs(x) < radius ? actual.isAir() : actual.equals(material),
                    "Sphere has the wrong material at " + center.east(x));
        }
    }

    private static void assertStairJournal(GameTestHelper helper, ServerPlayer player, String replay) {
        try {
            var journal = BuildingRecovery.read(player);
            helper.assertTrue(journal != null && journal.completed() && journal.hasStairs()
                    && journal.replay().equals(replay), "Staircase did not use the recovery journal for " + replay);
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
    }

    private static void assertDecoration(GameTestHelper helper, BlockPos target, BlockPos sign, BlockPos banner,
                                         BlockState signState, BannerPatternLayers layers) {
        var level = helper.getLevel();
        helper.assertTrue(level.getBlockState(target).is(Blocks.OAK_LOG)
                && level.getBlockState(target).getValue(BlockStateProperties.AXIS) == Direction.Axis.Z,
                "Rotated log did not preserve its transformed axis");
        helper.assertTrue(level.getBlockState(sign).equals(signState.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90))
                && level.getBlockEntity(sign) instanceof SignBlockEntity text
                && text.getFrontText().getMessage(0, false).getString().equals("blueprint text"),
                "Sign rotation or saved text was lost");
        helper.assertTrue(level.getBlockEntity(banner) instanceof BannerBlockEntity flag && flag.getPatterns().equals(layers),
                "Banner pattern did not survive placement or redo: " + level.getBlockEntity(banner));
    }

    private static void verifyAssembly(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = builder(level, "AssemblyBuilder");
        var first = helper.absolutePos(new BlockPos(1, 2, 1));
        var second = first.east(2);
        level.setBlockAndUpdate(first, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(second, Blocks.GOLD_BLOCK.defaultBlockState());
        send(player, BuildingWandPackets.Action.SHAPE, 1, 0, "BOX", BlockPos.ZERO, 1, 1, 1,
                net.minecraft.world.level.block.Block.getId(Blocks.STONE_BRICKS.defaultBlockState()));
        var selected = java.util.List.of(new BuildingWandPackets.AssemblyPose(1, first, 0, Mirror.NONE),
                new BuildingWandPackets.AssemblyPose(2, second, 0, Mirror.NONE));
        helper.startSequence().thenExecuteAfter(3, () -> {
            send(player, BuildingWandPackets.Action.SHAPE, 2, 1, "BOX", BlockPos.ZERO, 1, 1, 1,
                    net.minecraft.world.level.block.Block.getId(Blocks.DIAMOND_BLOCK.defaultBlockState()));
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.busy(player), "Waiting for world slot"))
                .thenExecute(() -> groupRequest(player, BuildingWandPackets.Action.PLACE_ASSEMBLY, 3, 2, selected))
                .thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for group check"))
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(level.getBlockState(first).isAir() && level.getBlockState(second).is(Blocks.GOLD_BLOCK),
                            "Conflict check partially wrote the group");
                    level.setBlockAndUpdate(second, Blocks.IRON_BLOCK.defaultBlockState());
                    groupRequest(player, BuildingWandPackets.Action.REPLACE_ASSEMBLY, 4, 2, selected);
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for stale warning check"))
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(level.getBlockState(first).isAir() && level.getBlockState(second).is(Blocks.IRON_BLOCK),
                            "Old warning authorized a changed conflict");
                    groupRequest(player, BuildingWandPackets.Action.PLACE_ASSEMBLY, 5, 2, selected);
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for refreshed warning"))
                .thenExecuteAfter(3, () -> groupRequest(player, BuildingWandPackets.Action.REPLACE_ASSEMBLY, 6, 2, selected))
                .thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for assembly write"))
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(level.getBlockState(first).is(Blocks.STONE_BRICKS)
                            && level.getBlockState(second).is(Blocks.DIAMOND_BLOCK), "Both selected instances must be written");
                    send(player, BuildingWandPackets.Action.SELECT_BUILT, 7, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
                    var selection = BuildingSelection.get(player, level);
                    helper.assertTrue(first.equals(selection.first()) && second.equals(selection.second()),
                            "Record did not select the combined world footprint");
                    send(player, BuildingWandPackets.Action.UNDO, 8, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for assembly undo"))
                .thenExecute(() -> helper.assertTrue(level.getBlockState(first).isAir()
                        && level.getBlockState(second).is(Blocks.IRON_BLOCK), "Assembly undo must restore both prior cells"))
                .thenSucceed();
    }

    private static void groupRequest(ServerPlayer player, BuildingWandPackets.Action action, int sequence, int ticket,
                                     java.util.List<BuildingWandPackets.AssemblyPose> poses) {
        BuildingWandPackets.handleAssembly(player, new BuildingWandPackets.AssemblyRequest(action, sequence, ticket,
                poses, false, "", poses.getFirst().anchor()));
    }

    @GameTest(template = "building_empty", timeoutTicks = 120)
    public static void survivalBookCanSubmitAndWithdrawRealWork(GameTestHelper helper) throws CommandSyntaxException {
        var level = helper.getLevel();
        var server = level.getServer();
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "PaperEmployer"));
        var at = helper.absolutePos(new BlockPos(4, 2, 4));
        var depot = at.west(2).south();
        level.setBlockAndUpdate(depot, Blocks.BARREL.defaultBlockState());
        var stock = (net.minecraft.world.Container) level.getBlockEntity(depot);
        stock.setItem(0, new ItemStack(Items.STONE_BRICKS, 3));
        level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        var worker = new NpcBase(NpcEntityTypes.NPC_BASE.get(), level);
        worker.setProfession(NpcProfession.WORKER);
        worker.setCommand(NpcCommand.WORK);
        worker.setWorkZone(at.offset(-3, -1, -1), at.offset(2, 3, 1));
        worker.snapTo(at.getX() - 1.5, at.getY(), at.getZ() + .5, 0, 0);
        owner.snapTo(at.getX() - 4.5, at.getY(), at.getZ() + .5, 0, 0);
        owner.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(ModItems.BUILDING_WAND.get()));
        level.addNewPlayer(owner);
        try {
            worker.setOwner(owner);
            var registry = SettlementRegistryData.get(server);
            String dimension = level.dimension().identifier().toString();
            UUID character = CharacterRegistry.currentId(owner);
            var village = registry.create(server, "Paper site", SettlementType.HAMLET, dimension, depot, 12, "",
                    character, level.getGameTime());
            var warehouse = LogisticsData.get(server).registerWarehouse(server, village.id(), "Paper depot",
                    dimension, depot, character, level.getGameTime());
            var rights = RightsStateData.get(server);
            var principal = SubjectRef.character(character);
            rights.ensureContext(warehouse.id(), "paper-depot", principal, principal, AccessPolicy.PRIVATE);
            send(owner, BuildingWandPackets.Action.SHAPE, 1, 0, "BOX", BlockPos.ZERO, 1, 1, 1,
                    net.minecraft.world.level.block.Block.getId(Blocks.STONE_BRICKS.defaultBlockState()));
            var poses = java.util.List.of(new BuildingWandPackets.AssemblyPose(1, at, 0, Mirror.NONE));
            var task = new BlueprintWork.Task();
            var context = new NpcEntityExecutionContext(worker, level);
            var intent = UUID.randomUUID();
            BuildingWandPackets.handleAssembly(owner, new BuildingWandPackets.AssemblyRequest(
                    BuildingWandPackets.Action.SUBMIT_CONSTRUCTION, 2, 1, poses, false, intent.toString(), at));
            helper.assertTrue(level.getBlockState(at).isAir() && stock.getItem(0).getCount() == 3,
                    "Book submission must defer world writes and stock handling to the worker");
            helper.assertTrue(BlueprintWork.latestStatus(owner, false).contains("待工人"),
                    "Site must queue until an authorized worker is available");
            level.addFreshEntity(worker);
            var active = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, active, active.currentStep());
            helper.assertTrue(level.getBlockState(at).isAir() && stock.getItem(0).getCount() == 2,
                    "Worker must physically receive material before building");
            BlueprintWork.latestStatus(owner, true);
            task.tick(context, active, active.currentStep());
            active = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, active, active.currentStep());
            helper.assertTrue(stock.getItem(0).getCount() == 3 && level.getBlockState(at).isAir(),
                    "Withdrawal must return the unconsumed material and leave the target unchanged");
            var samePlan = BuildingAssembly.combine(java.util.List.of(new BuildingPlacementJob.Blocks() {
                @Override public int size() { return 1; }
                @Override public BlockPos position(int index) { return at; }
                @Override public BlockState state(int index) { return Blocks.STONE_BRICKS.defaultBlockState(); }
            }), false, null);
            BlueprintWork.submit(owner, samePlan, intent);
            helper.assertTrue(BlueprintWork.choose(worker, level.getGameTime()).isEmpty(),
                    "Repeating the same construction ticket must not reopen the project");
            BlueprintWork.submit(owner, samePlan, UUID.randomUUID());
            active = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, active, active.currentStep());
            task.tick(context, active, active.currentStep());
            active = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, active, active.currentStep());
            helper.assertTrue(level.getBlockState(at).is(Blocks.STONE_BRICKS)
                    && stock.getItem(0).getCount() == 2 && registry.buildingCount(village.id()) == 1,
                    "Completed work must consume real stock and register the verified building");
            BlueprintWork.selectLatest(owner);
            helper.assertTrue(at.equals(BuildingSelection.get(owner, level).first()), "Finished site cannot be selected");
            level.setBlockAndUpdate(at, Blocks.BRICKS.defaultBlockState());
            owner.getInventory().add(new ItemStack(ModItems.BLANK_BUILDING_PAPER.get()));
            BuildingWandPackets.handle(owner, new BuildingWandPackets.Request(BuildingWandPackets.Action.SAVE,
                    5, 1, "official_edited", at, at, 0, 0, 0, 0));
            var paper = BuildingTool.loadTemplate(owner, level, Identifier.withDefaultNamespace("official_edited"));
            helper.assertTrue(paper.cells().getFirst().state().is(Blocks.BRICKS) && BuildingWandItem.blankPapers(owner) == 0,
                    "Saving the edited site must read actual blocks and spend one paper");
            BlueprintWork.requestDismantle(owner);
            active = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, active, active.currentStep());
            helper.assertTrue(level.getBlockState(at).is(Blocks.BRICKS) && registry.buildingCount(village.id()) == 1,
                    "Dismantling must stop at an altered site");
            level.setBlockAndUpdate(at, Blocks.STONE_BRICKS.defaultBlockState());
            active = BlueprintWork.choose(worker, level.getGameTime() + 102).orElseThrow();
            task.start(context, active, active.currentStep());
            active = BlueprintWork.choose(worker, level.getGameTime() + 102).orElseThrow();
            task.start(context, active, active.currentStep());
            helper.assertTrue(level.getBlockState(at).isAir() && registry.buildingCount(village.id()) == 0
                    && BlueprintWork.latestStatus(owner, false).contains("拆除完毕"), "Fully dismantled project must close and release its site record");
        } finally {
            worker.discard();
            owner.discard();
        }
        helper.succeed();
    }

    private static void verifyProjectionInstances(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = builder(level, "ProjectionSwitch");
        var origin = helper.absolutePos(new BlockPos(1, 2, 1));
        var second = origin.east(3);
        var occupied = origin.south(3);
        var idle = origin.east(5);
        for (BlockPos at : java.util.List.of(origin, second, idle)) {
            level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(occupied, Blocks.GOLD_BLOCK.defaultBlockState());
        send(player, BuildingWandPackets.Action.SHAPE, 1, 0, "BOX", BlockPos.ZERO, 1, 1, 1,
                net.minecraft.world.level.block.Block.getId(Blocks.STONE_BRICKS.defaultBlockState()));
        helper.startSequence().thenExecuteAfter(3, () -> {
            send(player, BuildingWandPackets.Action.SHAPE, 2, 1, "BOX", BlockPos.ZERO, 1, 1, 1,
                    net.minecraft.world.level.block.Block.getId(Blocks.DIAMOND_BLOCK.defaultBlockState()));
            send(player, BuildingWandPackets.Action.PLACE, 3, 2, "", occupied, 0, 0, 0, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for conflict check")).thenExecuteAfter(5, () -> {
            helper.assertTrue(level.getBlockState(occupied).is(Blocks.GOLD_BLOCK), "Warning overwrote target");
            send(player, BuildingWandPackets.Action.SWITCH_PROJECTION, 4, 2, "", BlockPos.ZERO, 1, 0, 0, 0);
            send(player, BuildingWandPackets.Action.REPLACE, 5, 2, "", occupied, 0, 0, 0, 0);
            helper.assertTrue(!BuildingPlacementJob.active(player), "Old instance confirmation started a job");
            send(player, BuildingWandPackets.Action.PLACE, 6, 4, "", origin, 0, 0, 0, 0);
            helper.assertTrue(BuildingPlacementJob.active(player), "Selected instance did not start a job");
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for the first placement")).thenExecute(() -> {
            helper.assertTrue(level.getBlockState(origin).is(Blocks.STONE_BRICKS) && level.getBlockState(second).isAir(),
                    "Placement did not use the selected instance alone");
            send(player, BuildingWandPackets.Action.SWITCH_PROJECTION, 7, 0, "", BlockPos.ZERO, 2, 0, 0, 0);
            send(player, BuildingWandPackets.Action.PLACE, 8, 7, "", second, 0, 0, 1, 0);
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for the second placement")).thenExecuteAfter(3, () -> {
            helper.assertTrue(level.getBlockState(second).is(Blocks.DIAMOND_BLOCK)
                    && level.getBlockState(occupied).is(Blocks.GOLD_BLOCK) && level.getBlockState(idle).isAir(),
                    "The second instance used the wrong plan or stale conflict");
            send(player, BuildingWandPackets.Action.PLACE, 9, 7, "", idle, 0, 0, 0, 0);
            helper.assertTrue(BuildingPlacementJob.active(player), "Continuous placement did not retain the active instance");
        }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player),
                "Waiting for continuous placement")).thenExecute(() -> {
            helper.assertTrue(level.getBlockState(idle).is(Blocks.DIAMOND_BLOCK)
                    && level.getBlockState(origin).is(Blocks.STONE_BRICKS) && level.getBlockState(occupied).is(Blocks.GOLD_BLOCK),
                    "Continuous placement changed another instance's target");
        }).thenExecute(() -> verifyRecovery(helper, origin.south(5)));
    }

    private static void verifyRecovery(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var player = builder(level, "RecoveryBuilder");
        var material = Blocks.STONE_BRICKS.defaultBlockState();
        var untouched = origin.east(3);
        var confirmed = origin.east(2);
        var uncertain = origin.east();
        level.setBlockAndUpdate(untouched, Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(origin, material);
        level.setBlockAndUpdate(confirmed, Blocks.DIAMOND_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(uncertain, Blocks.AIR.defaultBlockState());
        try {
            var capture = new BuildingRecovery.Capture(4);
            capture.add(0, origin, Blocks.AIR.defaultBlockState(), material);
            capture.add(1, uncertain, Blocks.AIR.defaultBlockState(), material);
            capture.add(2, confirmed, material, material);
            capture.add(3, untouched, Blocks.IRON_BLOCK.defaultBlockState(), Blocks.DIAMOND_BLOCK.defaultBlockState());
            var journal = capture.save(player, null);
            journal.beforeWrite(0, 2);
            journal.checkpoint(1, false, false);
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
        send(player, BuildingWandPackets.Action.RESUME_BUILD, 1, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for uncertain recovery"))
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(level.getBlockState(uncertain).isAir() && level.getBlockState(untouched).is(Blocks.IRON_BLOCK),
                            "Recovery rewrote a potentially removed cell or wrote before validation");
                    level.setBlockAndUpdate(uncertain, material);
                    send(player, BuildingWandPackets.Action.RESUME_BUILD, 2, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for changed-cell recovery"))
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(level.getBlockState(confirmed).is(Blocks.DIAMOND_BLOCK)
                            && level.getBlockState(untouched).is(Blocks.IRON_BLOCK), "Recovery overwrote a changed cell");
                    level.setBlockAndUpdate(confirmed, material);
                    send(player, BuildingWandPackets.Action.RESUME_BUILD, 3, 0, "", BlockPos.ZERO, 0, 0, 0, 0);
                }).thenWaitUntil(() -> helper.assertTrue(!BuildingPlacementJob.active(player), "Waiting for clean recovery"))
                .thenExecute(() -> {
                    helper.assertTrue(level.getBlockState(untouched).is(Blocks.DIAMOND_BLOCK), "Recovery did not finish the approved replacement");
                    try {
                        var journal = BuildingRecovery.read(player);
                        helper.assertTrue(journal.completed() && journal.verified() == 4, "Completed job was not checkpointed");
                    } catch (CommandSyntaxException ex) {
                        helper.fail(ex.getRawMessage().getString());
                    }
                }).thenExecute(() -> verifyResumedUndo(helper, origin.south(1)));
    }

    private static void send(ServerPlayer player, BuildingWandPackets.Action action, int sequence, int ticket,
                             String name, BlockPos at, int a, int b, int c, int material) {
        BuildingWandPackets.handle(player, new BuildingWandPackets.Request(action, sequence, ticket, name, at,
                BlockPos.ZERO, a, b, c, material));
    }

    private static void warnsBeforeReplacing(GameTestHelper helper, ServerPlayer player, BlockPos origin)
            throws CommandSyntaxException {
        var level = helper.getLevel();
        BlockPos conflict = origin.east();
        BlockPos outside = origin.south();
        level.setBlockAndUpdate(conflict, Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(outside, Blocks.DIAMOND_BLOCK.defaultBlockState());
        var blocks = new BuildingPlacementJob.Blocks() {
            @Override public int size() { return 1024; }
            @Override public BlockPos position(int index) { return origin.east(index); }
            @Override public BlockState state(int index) { return Blocks.STONE_BRICKS.defaultBlockState(); }
        };
        BuildingPlacementJob.start(player, blocks, null, false, new BuildingPlacementJob.Listener() {
            @Override public void progress(String message) {}

            @Override public void conflict(int count, BlockPos first) {
                helper.assertTrue(count == 1 && first.equals(conflict), "Wrong conflict location or count");
                helper.assertTrue(level.getBlockState(origin).isAir(), "Check wrote to the world");
                helper.assertTrue(level.getBlockState(conflict).is(Blocks.GOLD_BLOCK), "Conflict changed before confirmation");
                try {
                    BuildingPlacementJob.start(player, blocks, null, true, new BuildingPlacementJob.Listener() {
                        @Override public void progress(String message) {}
                        @Override public void conflict(int count, BlockPos first) { helper.fail("Override warned again"); }
                        @Override public void finished(boolean success, String message) {
                            helper.assertTrue(success, message);
                            helper.assertTrue(level.getBlockState(conflict).is(Blocks.STONE_BRICKS), "Conflict was not replaced");
                            helper.assertTrue(level.getBlockState(outside).is(Blocks.DIAMOND_BLOCK), "Outside block was replaced");
                            helper.assertTrue(level.getBlockState(origin.east(1023)).is(Blocks.STONE_BRICKS), "Far end missing");
                            verifyTemplate(helper, player, origin.south(3));
                        }
                    });
                } catch (CommandSyntaxException ex) {
                    helper.fail(ex.getRawMessage().getString());
                }
            }

            @Override public void finished(boolean success, String message) {
                helper.fail("Expected a warning before placement: " + message);
            }
        });
    }

    @GameTest(template = "building_empty", timeoutTicks = 100)
    public static void sharedSnapshotRequiresItsGrant(GameTestHelper helper) throws CommandSyntaxException {
        var level = helper.getLevel();
        var author = builder(level, "BlueprintAuthor");
        var recipient = builder(level, "BlueprintReader");
        var outsider = builder(level, "BlueprintOther");
        var at = helper.absolutePos(new BlockPos(1, 2, 1));
        BuildingSelection.set(author, level, at, true);
        var remembered = Identifier.withDefaultNamespace("build_sample");
        BuildingLibrary.opened(author, remembered);
        BuildingLibrary.toggle(author, remembered);
        var draft = new BuildingDraft("shape", "HEMISPHERE", 3, 0, 0, "{Name:\"minecraft:stone_bricks\"}", "",
                at, 90, net.minecraft.world.level.block.Mirror.FRONT_BACK);
        BuildingDraft.save(author, draft);
        var receipt = BuildingHistory.get(author);
        receipt.record(author, BuildingWandPackets.Action.PLACE, level.dimension().identifier().toString(),
                "completed after confirmation", true, true);
        var reconnected = new ServerPlayer(level.getServer(), level, author.getGameProfile(), ClientInformation.createDefault());
        MinecraftApi.loadEntity(reconnected, MinecraftApi.saveEntity(author));
        helper.assertTrue(at.equals(BuildingSelection.get(reconnected, level).first())
                && BuildingSelection.get(reconnected, level).second() == null, "Selection did not survive player save/load");
        helper.assertTrue(BuildingLibrary.get(reconnected).favorites().equals(java.util.List.of(remembered))
                && BuildingLibrary.get(reconnected).recent().equals(java.util.List.of(remembered)),
                "Favorite or recent templates did not survive player save/load");
        helper.assertTrue(draft.equals(BuildingDraft.get(reconnected)), "Projection pose did not survive player save/load");
        var reloaded = BuildingHistory.load(receipt.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
        helper.assertTrue(reloaded.receipt(reconnected) != null && reloaded.receipt(reconnected).success()
                && reloaded.receipt(outsider) == null, "Receipt did not survive world save/load or leaked between accounts");
        level.setBlockAndUpdate(at, Blocks.GOLD_BLOCK.defaultBlockState());
        BuildingTool.save(author, level, BuildingTool.Area.between(at, at), "build_sample");
        var original = BuildingTool.loadTemplate(author, level, remembered).revision();
        helper.assertTrue(original.equals(BuildingTool.loadTemplate(author, level, remembered).revision()),
                "Unchanged template revision is unstable");
        var version = BuildingTool.share(author, recipient, "build_sample");
        BuildingTool.renameTemplate(author, "build_sample", "source_renamed");
        BuildingTool.archiveTemplate(author, "source_renamed");
        String archive = BuildingTool.archived(author).getFirst();
        helper.assertTrue(BuildingTool.archived(outsider).isEmpty(), "Private archive leaked to another player");
        BuildingTool.restoreTemplate(author, archive, "source_restored");
        helper.assertTrue(BuildingTool.loadTemplate(author, level, Identifier.withDefaultNamespace("source_restored"))
                .cells().getFirst().state().is(Blocks.GOLD_BLOCK), "Restored archive changed its block state");
        level.setBlockAndUpdate(at, Blocks.EMERALD_BLOCK.defaultBlockState());
        BuildingTool.save(author, level, BuildingTool.Area.between(at, at), "build_sample");
        helper.assertTrue(!original.equals(BuildingTool.loadTemplate(author, level, remembered).revision()),
                "Modified blueprint matched the saved draft revision");
        helper.assertTrue(BuildingTool.shared(recipient).contains(version.toString()), "Recipient library lacks grant");
        helper.assertTrue(BuildingTool.loadTemplate(recipient, level, version).cells().getFirst().state().is(Blocks.GOLD_BLOCK),
                "Sharing must preserve the original snapshot after renaming");
        try {
            BuildingTool.loadTemplate(outsider, level, version);
            helper.fail("Uninvited player read a shared version");
        } catch (CommandSyntaxException expected) {
            helper.assertTrue(BuildingTool.shared(outsider).isEmpty(), "Uninvited player sees shared catalog");
        }
        BuildingTool.revoke(author, recipient, version);
        try {
            BuildingTool.checkSharedAccess(recipient, version);
            helper.fail("Stale preview still has access after revocation");
        } catch (CommandSyntaxException expected) {
            helper.assertTrue(BuildingTool.shared(recipient).isEmpty(), "Revoked version still listed");
        }
        helper.succeed();
    }

    @GameTest(template = "building_empty", timeoutTicks = 100)
    public static void survivalUsesOnePhysicalItem(GameTestHelper helper) throws CommandSyntaxException {
        var level = helper.getLevel();
        var at = helper.absolutePos(new BlockPos(2, 2, 2));
        var support = at.below();
        level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "SurvivalBlueprint"));
        player.setGameMode(GameType.SURVIVAL);
        var material = new ItemStack(Items.STONE_BRICKS, 2);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, material);
        player.snapTo(at.getX() + .5, at.getY() + .25, at.getZ() + .5, 0, 90);
        BuildingWandPackets.placeSurvivalCell(player, at, Blocks.STONE_BRICKS.defaultBlockState());
        helper.assertTrue(material.getCount() == 1 && level.getBlockState(at).is(Blocks.STONE_BRICKS),
                "Native placement must consume exactly one survival item");
        try {
            BuildingWandPackets.placeSurvivalCell(player, at, Blocks.STONE_BRICKS.defaultBlockState());
            helper.fail("Survival wrote an occupied target");
        } catch (CommandSyntaxException expected) {
            helper.assertTrue(material.getCount() == 1, "Refused placement consumed a material");
        }
        helper.succeed();
    }

    @GameTest(template = "building_empty", timeoutTicks = 120)
    public static void workerConsumesMaterialsAndCancellationKeepsBlocks(GameTestHelper helper) throws CommandSyntaxException {
        var level = helper.getLevel();
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "BlueprintEmployer"));
        var at = helper.absolutePos(new BlockPos(4, 2, 4));
        var from = at.north(2);
        level.setBlockAndUpdate(from, Blocks.STONE_BRICKS.defaultBlockState());
        level.setBlockAndUpdate(from.east(), Blocks.STONE_BRICKS.defaultBlockState());
        level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(at.east(), Blocks.AIR.defaultBlockState());
        var worker = new NpcBase(NpcEntityTypes.NPC_BASE.get(), level);
        worker.setProfession(NpcProfession.WORKER);
        worker.setCommand(NpcCommand.WORK);
        worker.setWorkZone(at.offset(-3, -1, -1), at.offset(2, 3, 1));
        worker.snapTo(at.getX() - 1.5, at.getY(), at.getZ() + .5, 0, 0);
        owner.snapTo(at.getX() - 4.5, at.getY(), at.getZ() + .5, 0, 0);
        level.addNewPlayer(owner);
        try {
            worker.setOwner(owner);
            BuildingTool.save(owner, level, BuildingTool.Area.between(from, from.east()), "worker_test");
            BlueprintWork.assign(owner, worker, Identifier.withDefaultNamespace("worker_test"), at, 0);
            var context = new NpcEntityExecutionContext(worker, level);
            var task = new BlueprintWork.Task();
            var emptyPlan = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, emptyPlan, emptyPlan.currentStep());
            helper.assertTrue(level.getBlockState(at).isAir(), "Worker created a block without materials");
            var warehousePos = at.west(2).south();
            level.setBlockAndUpdate(warehousePos, Blocks.BARREL.defaultBlockState());
            var warehouseBox = (net.minecraft.world.Container) level.getBlockEntity(warehousePos);
            warehouseBox.setItem(0, new ItemStack(Items.STONE_BRICKS, 2));
            var server = level.getServer();
            var dimension = level.dimension().identifier().toString();
            UUID character = CharacterRegistry.currentId(owner);
            var settlement = SettlementRegistryData.get(server).create(server, "Recovery test depot",
                    SettlementType.HAMLET, dimension, warehousePos, 16, "", character, level.getGameTime());
            var warehouse = LogisticsData.get(server).registerWarehouse(server, settlement.id(), "Test depot",
                    dimension, warehousePos, character, level.getGameTime());
            var rights = RightsStateData.get(server);
            var principal = SubjectRef.character(character);
            var stranger = SubjectRef.character(UUID.randomUUID());
            rights.ensureContext(warehouse.id(), "test-warehouse", stranger, stranger, AccessPolicy.PRIVATE);
            BlueprintWork.bindWarehouse(owner, worker, warehouse.id());
            var denied = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, denied, denied.currentStep());
            helper.assertTrue(warehouseBox.getItem(0).getCount() == 2 && level.getBlockState(at).isAir(),
                    "Worker took stock belonging to another character");
            rights.grant(new RightGrant(UUID.randomUUID(), warehouse.id(), principal, java.util.Set.of(AssetRight.TRANSFER),
                    "verified depot test", level.getGameTime(), null, true));
            BlueprintWork.bindWarehouse(owner, worker, warehouse.id());
            var suppliedPlan = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, suppliedPlan, suppliedPlan.currentStep());
            helper.assertTrue(warehouseBox.getItem(0).getCount() == 1 && level.getBlockState(at).isAir(),
                    "Pickup did not move exactly one item to the worker before construction");
            task.tick(context, suppliedPlan, suppliedPlan.currentStep());
            helper.assertTrue(level.getBlockState(at).is(Blocks.STONE_BRICKS), "Worker failed to place the first cell");
            helper.assertTrue(!worker.getPersonalInventory().contains(stack -> stack.is(Items.STONE_BRICKS)),
                    "Worker did not pay one physical item");
            BlueprintWork.status(owner, worker, true);
            helper.assertTrue(BlueprintWork.choose(worker, level.getGameTime() + 102).isEmpty()
                    && level.getBlockState(at).is(Blocks.STONE_BRICKS) && level.getBlockState(at.east()).isAir()
                    && warehouseBox.getItem(0).getCount() == 1, "Cancellation changed already settled work");
            assertRegistrationDenied(helper, owner, worker, settlement.id());
            BlueprintWork.assign(owner, worker, Identifier.withDefaultNamespace("worker_test"), at, 0);
            BlueprintWork.bindWarehouse(owner, worker, warehouse.id());
            var matchingPlan = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, matchingPlan, matchingPlan.currentStep());
            var finalPlan = BlueprintWork.choose(worker, level.getGameTime()).orElseThrow();
            task.start(context, finalPlan, finalPlan.currentStep());
            task.tick(context, finalPlan, finalPlan.currentStep());
            level.setBlockAndUpdate(at.east(), Blocks.EMERALD_BLOCK.defaultBlockState());
            assertRegistrationDenied(helper, owner, worker, settlement.id());
            level.setBlockAndUpdate(at.east(), Blocks.STONE_BRICKS.defaultBlockState());
            var registry = SettlementRegistryData.get(server);
            long before = registry.buildingCount(settlement.id());
            String building = BlueprintWork.registerCompletedSite(owner, worker, settlement.id());
            helper.assertTrue(building.equals(BlueprintWork.registerCompletedSite(owner, worker, settlement.id()))
                    && registry.buildingCount(settlement.id()) == before + 1
                    && registry.buildingAt(dimension, at, building).category().equals("construction"),
                    "Verified construction did not register exactly one generic record");
        } finally {
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
            worker.discard();
        }
        helper.succeed();
    }

    private static void assertRegistrationDenied(GameTestHelper helper, ServerPlayer owner, NpcBase worker, UUID settlement) {
        try {
            BlueprintWork.registerCompletedSite(owner, worker, settlement);
            helper.fail("An incomplete or modified site was registered");
        } catch (CommandSyntaxException expected) {
            // Registration stays blocked until the completed physical structure matches the work order.
        }
    }

    private static void verifyTemplate(GameTestHelper helper, ServerPlayer player, BlockPos origin) {
        var level = helper.getLevel();
        var template = new StructureTemplate();
        try {
            template.load(level.holderLookup(Registries.BLOCK), TagParser.parseCompoundFully("""
                    {size:[3,1,1],entities:[],blocks:[{pos:[0,0,0],state:0},{pos:[2,0,0],state:0}],
                     palette:[{Name:"minecraft:stone_bricks"}]}
                    """));
            var source = new BuildingTool.TemplateSource(template, java.util.List.of(
                    new BuildingTool.Cell(BlockPos.ZERO, Blocks.STONE_BRICKS.defaultBlockState()),
                    new BuildingTool.Cell(new BlockPos(2, 0, 0), Blocks.STONE_BRICKS.defaultBlockState())),
                    "回归蓝图", new BlockPos(-4, 2, 9));
            for (String format : java.util.List.of("nbt", "schem", "litematic")) {
                var restored = BuildingFormats.decode(level, format, BuildingFormats.encode(format, source, "round_trip"));
                helper.assertTrue(restored.getListOrEmpty("blocks").size() == 2, format + " lost blocks or filled a gap");
                helper.assertTrue(java.util.Arrays.equals(restored.getIntArray("SagadysseyOffset").orElseThrow(),
                        new int[] {-4, 2, 9}), format + " lost its source offset");
            }
            // Rotate the long axis onto Z. The empty middle of the blueprint must remain untouched.
            level.setBlockAndUpdate(origin, Blocks.GOLD_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(origin.south(), Blocks.DIAMOND_BLOCK.defaultBlockState());
            var placement = BuildingTool.prepare(level, source, origin, 90,
                    net.minecraft.world.level.block.Mirror.FRONT_BACK, true);
            var blocks = new BuildingPlacementJob.Blocks() {
                @Override public int size() { return placement.cells().size(); }
                @Override public BlockPos position(int index) {
                    return placement.position(placement.cells().get(index));
                }
                @Override public BlockState state(int index) {
                    return placement.state(placement.cells().get(index));
                }
            };
            BuildingPlacementJob.start(player, blocks, placement, true, true, null, new BuildingPlacementJob.Listener() {
                @Override public void progress(String message) {}
                @Override public void conflict(int count, BlockPos first) { helper.fail("Override warned again"); }
                @Override public void finished(boolean success, String message) {
                    helper.assertTrue(success, message);
                    helper.assertTrue(level.getBlockState(origin).is(Blocks.STONE_BRICKS), "Template did not overwrite");
                    helper.assertTrue(level.getBlockState(origin.south()).is(Blocks.DIAMOND_BLOCK), "Template cleared a gap");
                    helper.assertTrue(level.getBlockState(origin.south(2)).is(Blocks.STONE_BRICKS), "Rotated block missing");
                    try {
                        var saved = BuildingRecovery.read(player);
                        helper.assertTrue(saved != null && saved.completed() && saved.size() == 2,
                                "Plain template did not write a recovery checkpoint");
                    } catch (CommandSyntaxException ex) {
                        helper.fail(ex.getRawMessage().getString());
                    }
                    verifyHistory(helper, player, origin);
                }
            });
        } catch (CommandSyntaxException ex) {
            helper.fail(Component.literal(ex.getRawMessage().getString()));
        }
    }

    private static void verifyHistory(GameTestHelper helper, ServerPlayer player, BlockPos origin) {
        var level = helper.getLevel();
        var saved = BuildingHistory.get(player).save(new CompoundTag(), level.registryAccess());
        var reloaded = BuildingHistory.load(saved, level.registryAccess());
        level.setBlockAndUpdate(origin.south(2), Blocks.EMERALD_BLOCK.defaultBlockState());
        try {
            reloaded.replay(player, false, new BuildingPlacementJob.Listener() {
                @Override public void progress(String message) {}
                @Override public void conflict(int count, BlockPos first) {}
                @Override public void finished(boolean success, String message) {
                    helper.assertTrue(!success, "Changed target must block undo");
                    helper.assertTrue(level.getBlockState(origin).is(Blocks.STONE_BRICKS), "Blocked undo changed another block");
                    level.setBlockAndUpdate(origin.south(2), Blocks.STONE_BRICKS.defaultBlockState());
                    replayAndCheck(helper, player, reloaded, origin, false);
                }
            });
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
    }

    private static void replayAndCheck(GameTestHelper helper, ServerPlayer player, BuildingHistory history,
                                       BlockPos origin, boolean redo) {
        try {
            history.replay(player, redo, new BuildingPlacementJob.Listener() {
                @Override public void progress(String message) {}
                @Override public void conflict(int count, BlockPos first) {}
                @Override public void finished(boolean success, String message) {
                    helper.assertTrue(success, message);
                    var level = helper.getLevel();
                    helper.assertTrue(level.getBlockState(origin).is(redo ? Blocks.STONE_BRICKS : Blocks.GOLD_BLOCK),
                            "Wrong restored state");
                    helper.assertTrue(level.getBlockState(origin.south()).is(Blocks.DIAMOND_BLOCK), "Replay changed a gap");
                    if (redo) verifyProjectionInstances(helper);
                    else replayAndCheck(helper, player, history, origin, true);
                }
            });
        } catch (CommandSyntaxException ex) {
            helper.fail(ex.getRawMessage().getString());
        }
    }
}
