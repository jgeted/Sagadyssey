package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.mixin.StairShapeAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.util.function.Function;

/** Lets vanilla evaluate a stair against the original or final cells of a journal. */
record BuildingStairs(ServerLevel level, Function<BlockPos, BlockState> states) implements BlockGetter {
    boolean matches(BlockPos at, BlockState state) {
        return !StairBlock.isStairs(state) || state.getValue(StairBlock.SHAPE)
                == StairShapeAccessor.sagadyssey$getStairsShape(state, this, at);
    }

    @Override public BlockState getBlockState(BlockPos pos) { return states.apply(pos); }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
    @Override public int getMinY() { return level.getMinY(); }
    @Override public int getHeight() { return level.getHeight(); }
}
