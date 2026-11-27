package com.jgeted.sagadyssey.core.structure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Absolute, deduplicated write set shared by whole-plan placement and NPC work. */
final class BuildingAssembly implements BuildingPlacementJob.Blocks {
    record Target(BlockPos position, BlockState state, CompoundTag decoration, int instance) {}
    static final class Overlap extends CommandSyntaxException {
        private final BlockPos position;

        Overlap(Target first, Target second) {
            super(new SimpleCommandExceptionType(Component.literal("组合重叠")),
                    Component.literal("第 " + (first.instance() + 1) + " 与第 " + (second.instance() + 1)
                            + " 件计划重叠：" + second.position().toShortString()));
            position = second.position();
        }

        BlockPos position() { return position; }
    }
    private final List<Target> targets;
    private final Map<Long, BlockState> conflicts = new LinkedHashMap<>();
    private final Map<Long, BlockState> confirmed;

    private BuildingAssembly(List<Target> targets, Map<Long, BlockState> confirmed) {
        this.targets = targets;
        this.confirmed = confirmed;
    }

    static BuildingAssembly combine(List<BuildingPlacementJob.Blocks> parts, boolean lastWins,
                                    Map<Long, BlockState> confirmed) throws CommandSyntaxException {
        var cells = new LinkedHashMap<Long, Target>();
        for (int part = 0; part < parts.size(); part++) {
            var blocks = parts.get(part);
            for (int i = 0; i < blocks.size(); i++) {
                var target = new Target(blocks.position(i).immutable(), blocks.state(i), blocks.decoration(i), part);
                long key = target.position().asLong();
                var previous = cells.get(key);
                if (previous != null) {
                    if (previous.state().equals(target.state()) && Objects.equals(previous.decoration(), target.decoration())) continue;
                    if (!lastWins) throw new Overlap(previous, target);
                }
                cells.put(key, target);
                if (cells.size() > BuildingTool.MAX_SHAPE_BLOCKS) {
                    throw BuildingTool.error("所选实例实际写入超过 " + BuildingTool.MAX_SHAPE_BLOCKS + " 格。");
                }
            }
        }
        if (cells.isEmpty()) throw BuildingTool.error("选中的实例没有可写入方块。");
        return new BuildingAssembly(List.copyOf(cells.values()), confirmed);
    }

    @Override public int size() { return targets.size(); }
    @Override public BlockPos position(int i) { return targets.get(i).position(); }
    @Override public BlockState state(int i) { return targets.get(i).state(); }
    @Override public CompoundTag decoration(int i) { return targets.get(i).decoration(); }

    @Override public void checkConflict(BlockPos position, BlockState state) throws CommandSyntaxException {
        long key = position.asLong();
        if (confirmed == null) {
            conflicts.put(key, state);
        } else if (!state.equals(confirmed.get(key))) {
            throw BuildingTool.error("现场冲突已变化，请重新检查：" + position.toShortString());
        }
    }

    Map<Long, BlockState> conflicts() { return conflicts; }

    BuildingTool.Area bounds() {
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0;
        int x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (var target : targets) {
            var p = target.position();
            x0 = Math.min(x0, p.getX());
            y0 = Math.min(y0, p.getY());
            z0 = Math.min(z0, p.getZ());
            x1 = Math.max(x1, p.getX());
            y1 = Math.max(y1, p.getY());
            z1 = Math.max(z1, p.getZ());
        }
        return new BuildingTool.Area(new BlockPos(x0, y0, z0), new BlockPos(x1, y1, z1));
    }
}
