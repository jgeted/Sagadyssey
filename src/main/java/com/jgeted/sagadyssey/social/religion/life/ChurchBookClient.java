package com.jgeted.sagadyssey.social.religion.life;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.world.inventory.LecternMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.stream.Collectors;

@EventBusSubscriber(modid = "sagadyssey", value = Dist.CLIENT)
public final class ChurchBookClient {
    private ChurchBookClient() {}

    @SubscribeEvent
    public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(ChurchBookPayload.TYPE, (payload, context) -> context.enqueueWork(() -> {
            var game = Minecraft.getInstance();
            var pages = new ArrayList<Component>();
            var lines = game.font.getSplitter().splitLines(payload.title() + "\n\n" + payload.body(), 114, Style.EMPTY);
            for (int start = 0; start < lines.size(); start += 13) {
                String page = lines.subList(start, Math.min(start + 13, lines.size())).stream()
                        .map(FormattedText::getString).collect(Collectors.joining("\n"));
                pages.add(Component.literal(page));
            }
            var contents = new BookViewScreen.BookAccess(pages);
            if (payload.lecternMenu() < 0) {
                game.setScreen(new BookViewScreen(contents));
            } else if (game.player != null && game.player.containerMenu instanceof LecternMenu menu
                    && menu.containerId == payload.lecternMenu()) {
                game.setScreen(new RegisteredLecternView(contents, menu));
            }
        }));
    }

    private static final class RegisteredLecternView extends BookViewScreen {
        private final LecternMenu menu;

        RegisteredLecternView(BookAccess content, LecternMenu menu) {
            super(content);
            this.menu = menu;
        }

        @Override protected void init() {
            super.init();
            if (minecraft.player.mayBuild()) {
                addRenderableWidget(Button.builder(Component.translatable("lectern.take_book"), button ->
                        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, LecternMenu.BUTTON_TAKE_BOOK))
                        .bounds(width / 2 - 100, 220, 200, 20).build());
            }
        }

        @Override public void tick() {
            if (minecraft.player == null || minecraft.player.containerMenu != menu) minecraft.setScreen(null);
            else if (menu.getBook().isEmpty()) onClose();
        }

        @Override public void onClose() {
            closeContainerOnServer();
            super.onClose();
        }

        @Override protected void closeContainerOnServer() {
            if (minecraft.player != null && minecraft.player.containerMenu == menu) minecraft.player.closeContainer();
        }
    }
}
