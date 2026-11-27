package com.jgeted.sagadyssey.mixin;

import com.jgeted.sagadyssey.social.religion.life.ChurchBooks;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.PatchedDataComponentMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PatchedDataComponentMap.class)
abstract class ChurchBookComponentsMixin {
    @Inject(method = "asPatch", at = @At("RETURN"), cancellable = true)
    private void sagadyssey$sealChurchBook(CallbackInfoReturnable<DataComponentPatch> callback) {
        var original = callback.getReturnValue();
        var sealed = ChurchBooks.serializedPatch(original);
        if (original != sealed) callback.setReturnValue(sealed);
    }
}
