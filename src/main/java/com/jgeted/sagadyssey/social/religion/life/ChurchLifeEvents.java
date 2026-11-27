package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.social.religion.ReligionService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="sagadyssey")
public final class ChurchLifeEvents {
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){if(e.getServer().overworld().getGameTime()%20==0)ChurchLifeService.tick(e.getServer());}
    @SubscribeEvent
    public static void book(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var result = openBook(player, event.getItemStack(), null);
        if (result != null) {
            event.setCanceled(true);
            event.setCancellationResult(result);
        }
    }

    @SubscribeEvent
    public static void lectern(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getLevel().getBlockEntity(event.getPos()) instanceof LecternBlockEntity lectern)) return;
        var result = openBook(player, lectern.getBook(), lectern);
        if (result != null) {
            event.setCanceled(true);
            event.setCancellationResult(result);
        }
    }

    private static InteractionResult openBook(ServerPlayer player, ItemStack book, LecternBlockEntity lectern) {
        if (!book.has(DataComponents.WRITTEN_BOOK_CONTENT)) return null;
        var server = player.level().getServer();
        var person = ReligionService.currentCharacter(player);
        if (person == null || player.isSpectator() || !ChurchLifeService.learnBook(server, person, book)) {
            if (player.connection != null) player.sendSystemMessage(Component.translatable("church.sagadyssey.book.unreadable"));
            return InteractionResult.FAIL;
        }
        var records = ChurchLifeService.recordsForBook(server, book);
        if (records.isEmpty()) return null;
        var reference = ChurchBooks.reference(book);
        var document = records.stream().filter(record -> record.id().equals(reference)).findFirst().orElse(records.getFirst());
        if (player.connection != null) {
            int menuId = lectern == null ? -1 : player.openMenu(lectern).orElse(-1);
            if (lectern != null && menuId < 0) return InteractionResult.FAIL;
            PacketDistributor.sendToPlayer(player, new ChurchBookPayload(document.title(), document.text(), menuId));
        }
        return InteractionResult.SUCCESS;
    }
}
