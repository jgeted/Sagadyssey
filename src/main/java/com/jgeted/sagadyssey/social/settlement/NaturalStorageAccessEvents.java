package com.jgeted.sagadyssey.social.settlement;

import com.jgeted.sagadyssey.core.structure.NaturalVillageLifeData;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.religion.life.IntestateEstateService;
import com.jgeted.sagadyssey.worldsim.rights.AssetRight;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsService;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.RightsVerdict;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

public final class NaturalStorageAccessEvents {
    private static boolean denied(ServerLevel level, ServerPlayer player, BlockPos pos) {
        var id = NaturalVillageLifeData.managedStore(level.getServer(), level.dimension().identifier().toString(), pos);
        if (id == null) id=com.jgeted.sagadyssey.social.growth.DartmoorStorage.managedStore(level,pos);
        if (id == null) return false;
        var principal = CharacterRegistry.currentId(player);
        if (!player.isAlive() || principal == null) return true;
        var actor = SubjectRef.character(principal);
        var resolver = new RightsService(RightsStateData.get(level.getServer()));
        long now = level.getGameTime();
        if (resolver.can(actor, AssetRight.MANAGE, id, -1, new ItemFingerprint("minecraft:carrot", 0), now).status()
                != RightsVerdict.Status.ALLOW) return true;
        if (level.getBlockEntity(pos) instanceof Container container) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                var stack = container.getItem(slot);
                if (!stack.isEmpty() && resolver.can(actor, AssetRight.TRANSFER, id, slot, ItemFingerprint.of(stack), now).status()
                        != RightsVerdict.Status.ALLOW) return true;
            }
        }
        return false;
    }

    @SubscribeEvent public static void open(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        boolean sealed = IntestateEstateService.lockedAt(level, event.getPos());
        if (!sealed && !denied(level, player, event.getPos())) return;
        event.setCanceled(true);
        player.displayClientMessage(Component.literal(sealed ? "死者私仓已封存，请到原教区办理"
                : "此仓储由持有者管理，成员可通过交付领取食物"), true);
    }

    @SubscribeEvent public static void destroy(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getPlayer() instanceof ServerPlayer player
                && (IntestateEstateService.locked(level.getBlockEntity(event.getPos())) || denied(level, player, event.getPos())))
            event.setCanceled(true);
    }

    @SubscribeEvent public static void explosion(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level)
            event.getAffectedBlocks().removeIf(pos -> IntestateEstateService.locked(level.getBlockEntity(pos)));
    }
}
