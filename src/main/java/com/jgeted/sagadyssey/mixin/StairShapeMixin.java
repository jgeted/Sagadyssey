package com.jgeted.sagadyssey.mixin;

import com.jgeted.sagadyssey.core.structure.BuildingPlacementJob;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StairBlock.class)
abstract class StairShapeMixin {
    @Inject(method = "updateShape", at = @At("HEAD"), cancellable = true)
    private void sagadyssey$preserveJournalShape(BlockState state, LevelReader level, ScheduledTickAccess ticks,
                                               BlockPos pos, Direction direction, BlockPos neighbor,
                                               BlockState neighborState, RandomSource random,
                                               CallbackInfoReturnable<BlockState> cir) {
        if (direction.getAxis().isHorizontal() && state.getFluidState().isEmpty()
                && BuildingPlacementJob.preservesStairShape(level, pos, neighbor)) {
            cir.setReturnValue(state);
        }
    }
}
