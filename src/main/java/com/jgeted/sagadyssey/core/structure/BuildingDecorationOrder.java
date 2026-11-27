package com.jgeted.sagadyssey.core.structure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Function;

final class BuildingDecorationOrder {
    private BuildingDecorationOrder() {}

    /** Returns input slots in dependency order, preserving the existing order where possible. */
    static IntList sort(ServerLevel level, BuildingPlacementJob.Blocks blocks, IntList input,
                        Map<Long, Integer> projected, Function<BlockPos, BlockState> original,
                        Function<BlockPos, BlockState> target) throws CommandSyntaxException {
        var before = new BuildingDecoration.Supports(level, original);
        var after = new BuildingDecoration.Supports(level, target);
        int[] slotOf = new int[input.size()];
        int[] prerequisites = new int[input.size()];
        var followers = new HashMap<Integer, IntArrayList>();
        for (int slot = 0; slot < input.size(); slot++) slotOf[input.getInt(slot)] = slot;
        for (int slot = 0; slot < input.size(); slot++) {
            BlockPos at = blocks.position(input.getInt(slot));
            BlockState old = original.apply(at);
            BlockState next = target.apply(at);
            if (BuildingDecoration.supports(next)) {
                BlockPos parent = after.parent(at);
                if (parent == null) throw missingAnchor(at);
                while (parent != null) {
                    Integer index = projected.get(parent.asLong());
                    if (index != null) {
                        link(slotOf[index], slot, prerequisites, followers);
                        break;
                    }
                    parent = BuildingDecoration.supports(target.apply(parent)) ? after.parent(parent) : null;
                }
            }
            if (BuildingDecoration.supports(old)) {
                BlockPos child = at;
                BlockPos parent = before.parent(at);
                while (parent != null) {
                    Integer index = projected.get(parent.asLong());
                    if (index != null && !original.apply(parent).equals(target.apply(parent))) {
                        var support = parent;
                        if (!BuildingDecoration.supportPositions(level, child, original.apply(child),
                                pos -> pos.equals(support) ? target.apply(pos) : original.apply(pos)).contains(support)) {
                            link(slot, slotOf[index], prerequisites, followers);
                        }
                        break;
                    }
                    child = parent;
                    parent = BuildingDecoration.supports(original.apply(parent)) ? before.parent(parent) : null;
                }
            }
            if (!old.equals(next)) checkOutsideNeighbors(level, at, projected, original, before, after);
        }
        var ready = new PriorityQueue<Integer>();
        for (int slot = 0; slot < input.size(); slot++) {
            if (prerequisites[slot] == 0) ready.add(slot);
        }
        var order = new IntArrayList(input.size());
        while (!ready.isEmpty()) {
            int slot = ready.remove();
            order.add(slot);
            var dependent = followers.get(slot);
            if (dependent == null) continue;
            for (int next : dependent) if (--prerequisites[next] == 0) ready.add(next);
        }
        if (order.size() != input.size()) throw BuildingTool.error("告示牌支撑的更换顺序有冲突，请先调整支撑。");
        return order;
    }

    private static void link(int before, int after, int[] prerequisites, Map<Integer, IntArrayList> followers) {
        followers.computeIfAbsent(before, ignored -> new IntArrayList()).add(after);
        prerequisites[after]++;
    }

    static void checkOutsideNeighbors(ServerLevel level, BlockPos at, Map<Long, Integer> projected,
                                      Function<BlockPos, BlockState> original,
                                      BuildingDecoration.Supports before, BuildingDecoration.Supports after)
            throws CommandSyntaxException {
        for (Direction direction : Direction.values()) {
            var neighbor = at.relative(direction);
            if (projected.containsKey(neighbor.asLong())) continue;
            var outside = original.apply(neighbor);
            if (BuildingDecoration.hanging(outside)
                    && BuildingDecoration.supportPositions(level, neighbor, outside, original).contains(at)
                    && before.distance(neighbor) >= 0 && (after.distance(neighbor) < 0
                    || !BuildingDecoration.supportPositions(level, neighbor, outside, after::state).contains(at))) {
                throw BuildingTool.error("此操作会移除蓝图外悬挂告示牌的支撑：" + neighbor.toShortString());
            }
        }
    }

    static CommandSyntaxException missingAnchor(BlockPos at) {
        return BuildingTool.error("装饰方块缺少通往实体方块的支撑：" + at.toShortString());
    }
}
