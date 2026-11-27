package com.jgeted.sagadyssey.mixin;

import com.jgeted.sagadyssey.social.religion.life.IntestateEstateService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.transfer.item.ContainerOrHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
public class HopperEstateSealMixin {
    @Inject(method = "getContainerOrHandlerAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;DDDLnet/minecraft/core/Direction;)Lnet/neoforged/neoforge/transfer/item/ContainerOrHandler;",
            at = @At("HEAD"), cancellable = true)
    private static void sagadyssey$protectSealedStock(Level level, BlockPos position, BlockState state,
                                                    double x, double y, double z, Direction side,
                                                    CallbackInfoReturnable<ContainerOrHandler> callback) {
        if (level instanceof ServerLevel serverLevel && IntestateEstateService.lockedAt(serverLevel, position))
            callback.setReturnValue(ContainerOrHandler.EMPTY);
    }
}
