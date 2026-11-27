package com.jgeted.sagadyssey.core.structure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Snapshot of the vanilla decoration fields supported by the template editor. */
final class BuildingDecoration {
    private static final Set<String> FIELDS = Set.of("id", "front_text", "back_text", "is_waxed", "patterns",
            "CustomName", "components");
    private BuildingDecoration() {}

    static boolean supported(BlockEntity entity) {
        var type = entity.getType();
        return type == BlockEntityType.SIGN || type == BlockEntityType.HANGING_SIGN || type == BlockEntityType.BANNER;
    }

    static boolean supports(BlockState state) {
        return BlockEntityType.SIGN.isValid(state) || BlockEntityType.HANGING_SIGN.isValid(state)
                || BlockEntityType.BANNER.isValid(state);
    }

    static boolean hasSupport(ServerLevel level, BlockPos at, BlockState state,
                              Function<BlockPos, BlockState> planned) {
        return !supportPositions(level, at, state, planned).isEmpty();
    }

    static boolean hanging(BlockState state) {
        return state.getBlock() instanceof WallHangingSignBlock || state.getBlock() instanceof CeilingHangingSignBlock;
    }

    static List<BlockPos> supportPositions(ServerLevel level, BlockPos at, BlockState state,
                                           Function<BlockPos, BlockState> states) {
        var block = state.getBlock();
        if (block instanceof StandingSignBlock || block instanceof BannerBlock) {
            return states.apply(at.below()).isSolid() ? List.of(at.below()) : List.of();
        }
        if (block instanceof CeilingHangingSignBlock) {
            var above = at.above();
            return states.apply(above).isFaceSturdy(level, above, Direction.DOWN, SupportType.CENTER)
                    ? List.of(above) : List.of();
        }
        if (block instanceof WallSignBlock || block instanceof WallBannerBlock) {
            var behind = at.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
            return states.apply(behind).isSolid() ? List.of(behind) : List.of();
        }
        if (block instanceof WallHangingSignBlock) {
            var facing = state.getValue(WallHangingSignBlock.FACING);
            var sides = new ArrayList<BlockPos>(2);
            for (Direction side : List.of(facing.getClockWise(), facing.getCounterClockWise())) {
                var support = at.relative(side);
                var candidate = states.apply(support);
                if (candidate.is(BlockTags.WALL_HANGING_SIGNS) && candidate.hasProperty(WallHangingSignBlock.FACING)) {
                    if (candidate.getValue(WallHangingSignBlock.FACING).getAxis() == facing.getAxis()) sides.add(support);
                } else if (candidate.isFaceSturdy(level, support, side.getOpposite(), SupportType.FULL)) {
                    sides.add(support);
                }
            }
            return sides;
        }
        return List.of();
    }

    /** Finds a path to a solid anchor. Two signs pointing to each other cannot start a path. */
    static final class Supports {
        private static final int MAX_VISITED = 4096;
        private final ServerLevel level;
        private final Function<BlockPos, BlockState> states;
        private final Map<BlockPos, Integer> distances = new HashMap<>();
        private final Map<BlockPos, BlockPos> parents = new HashMap<>();

        Supports(ServerLevel level, Function<BlockPos, BlockState> states) {
            this.level = level;
            this.states = states;
        }

        BlockState state(BlockPos at) { return states.apply(at); }

        BlockPos parent(BlockPos at) {
            return distance(at) < 0 ? null : parents.get(at);
        }

        int distance(BlockPos start) {
            Integer cached = distances.get(start);
            if (cached != null) return cached;
            var queue = new ArrayList<BlockPos>();
            var previous = new HashMap<BlockPos, BlockPos>();
            queue.add(start);
            previous.put(start, start);
            for (int i = 0; i < queue.size() && i < MAX_VISITED; i++) {
                BlockPos at = queue.get(i);
                for (BlockPos support : supportPositions(level, at, states.apply(at), states)) {
                    int anchorDistance = supports(states.apply(support)) ? distances.getOrDefault(support, -1) : 0;
                    if (anchorDistance >= 0) {
                        BlockPos child = at;
                        BlockPos anchor = support;
                        while (true) {
                            parents.put(child, anchor);
                            distances.put(child, ++anchorDistance);
                            if (child.equals(start)) return anchorDistance;
                            anchor = child;
                            child = previous.get(child);
                        }
                    }
                    if (previous.putIfAbsent(support, at) == null) queue.add(support);
                }
            }
            distances.put(start, -1);
            return -1;
        }
    }

    static CompoundTag snapshot(ServerLevel level, BlockPos at) throws CommandSyntaxException {
        var entity = level.getBlockEntity(at);
        if (entity == null || !supported(entity)) throw BuildingTool.error("装饰数据无法读取：" + at.toShortString());
        var data = entity.saveWithoutMetadata(level.registryAccess());
        if (!safe(data)) throw BuildingTool.error("装饰方块含有额外的存档数据：" + at.toShortString());
        return data;
    }

    static CompoundTag planned(ServerLevel level, BlockPos at, BlockState state, CompoundTag template)
            throws CommandSyntaxException {
        if (!(state.getBlock() instanceof EntityBlock block) || !supports(state)) {
            throw BuildingTool.error("该方块不支持装饰数据恢复。");
        }
        var entity = block.newBlockEntity(at, state);
        if (entity == null || !supported(entity)) throw BuildingTool.error("装饰类型不可用：" + at.toShortString());
        if (template != null) {
            var id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()).toString();
            if (!id.equals(template.getStringOr("id", "")) || !safe(template)) {
                throw BuildingTool.error("模板含不兼容的装饰数据：" + at.toShortString());
            }
            entity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), template));
        }
        var data = entity.saveWithoutMetadata(level.registryAccess());
        if (!safe(data)) throw BuildingTool.error("模板含额外的装饰数据：" + at.toShortString());
        return data;
    }

    static boolean safe(CompoundTag data) {
        return FIELDS.containsAll(data.keySet()) && (!data.contains("components")
                || data.getCompound("components").filter(CompoundTag::isEmpty).isPresent())
                && data.toString().length() <= 8192 && !hasDynamicComponent(data);
    }

    private static boolean hasDynamicComponent(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            for (String key : compound.keySet()) {
                if (key.equals("selector") || key.equals("nbt") || key.equals("score") || key.equals("click_event")
                        || key.equals("clickEvent") || hasDynamicComponent(compound.get(key))) return true;
            }
        } else if (tag instanceof ListTag list) {
            for (Tag item : list) if (hasDynamicComponent(item)) return true;
        }
        return false;
    }

    static void restore(ServerLevel level, BlockPos at, CompoundTag data) throws CommandSyntaxException {
        var entity = level.getBlockEntity(at);
        if (entity == null || !supported(entity) || !safe(data)) {
            throw BuildingTool.error("装饰方块数据不可恢复：" + at.toShortString());
        }
        entity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        entity.setChanged();
        var state = level.getBlockState(at);
        level.sendBlockUpdated(at, state, state, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }
}
