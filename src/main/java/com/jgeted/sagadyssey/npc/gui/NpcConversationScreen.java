package com.jgeted.sagadyssey.npc.gui;

import com.jgeted.sagadyssey.knowledge.projection.NpcViewSnapshot;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.identity.NpcConversationAction;
import com.jgeted.sagadyssey.npc.identity.NpcConversationService;
import com.jgeted.sagadyssey.npc.network.NpcConversationPacket;
import com.jgeted.sagadyssey.npc.network.NpcConversationReplyPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

public final class NpcConversationScreen extends Screen {
    private static final String TEXT = "screen.sagadyssey.npc_conversation.";
    private static final int LINE_HEIGHT = 12;
    private final Screen parent;
    private final NpcViewSnapshot view;
    private final UUID bodyId;
    private final UUID conversationId = UUID.randomUUID();
    private final Deque<Component> transcript = new ArrayDeque<>();
    private List<NpcConversationAction> choices = List.of();
    private List<FormattedCharSequence> wrapped = List.of();
    private int revision;
    private int waitingTicks;
    private boolean waiting;
    private int scroll;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private int textTop;
    private int rows;

    public NpcConversationScreen(Screen parent, NpcViewSnapshot view, UUID bodyId) {
        super(Component.translatable(TEXT + "title", view.identity().name()));
        this.parent = parent;
        this.view = view;
        this.bodyId = bodyId;
    }

    public void open() {
        request(NpcConversationAction.OPEN);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(420, width - 12);
        panelHeight = Math.min(242, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        textTop = top + 28;
        int actionTop = top + panelHeight - 75;
        rows = Math.max(1, (actionTop - textTop - 4) / LINE_HEIGHT);
        wrapTranscript();

        int buttonWidth = (panelWidth - 30) / 2;
        for (int i = 0; i < choices.size(); i++) {
            NpcConversationAction action = choices.get(i);
            addRenderableWidget(Button.builder(action.label(), button -> request(action))
                    .bounds(left + 12 + (i % 2) * (buttonWidth + 6),
                            actionTop + (i / 2) * 23, buttonWidth, 20).build()).active = !waiting;
        }
        addRenderableWidget(Button.builder(Component.translatable(TEXT + "close"), button -> onClose())
                .bounds(left + (panelWidth - 98) / 2, top + panelHeight - 24, 98, 20).build());
    }

    private void request(NpcConversationAction action) {
        if (waiting) return;
        if (action != NpcConversationAction.OPEN) {
            append(Component.translatable(TEXT + "player_line", action.label()).withStyle(ChatFormatting.GOLD));
        }
        waiting = true;
        waitingTicks = 0;
        rebuildWidgets();
        send(action);
    }

    private void send(NpcConversationAction action) {
        ClientPacketDistributor.sendToServer(new NpcConversationPacket(
                view.bodyEntityId(), view.characterId(), conversationId, revision, action));
    }

    public void receive(NpcConversationReplyPayload reply) {
        if (!waiting || !conversationId.equals(reply.conversationId()) || revision != reply.requestRevision()
                || !isNearby()) return;
        waiting = false;
        revision++;
        choices = reply.choices();
        Component line = choices.isEmpty() ? reply.line()
                : Component.translatable(TEXT + "npc_line", view.identity().name(), reply.line());
        append(line);
        rebuildWidgets();
    }

    private void append(Component line) {
        transcript.addLast(line);
        while (transcript.size() > 9) transcript.removeFirst();
        scroll = 0;
    }

    private void wrapTranscript() {
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (Component line : transcript) lines.addAll(font.split(line, Math.max(1, panelWidth - 28)));
        if (waiting) lines.addAll(font.split(Component.translatable(TEXT + "waiting")
                .withStyle(ChatFormatting.GRAY), Math.max(1, panelWidth - 28)));
        wrapped = lines;
        scroll = Math.min(scroll, Math.max(0, wrapped.size() - rows));
    }

    @Override
    public void tick() {
        if (!isNearby()) {
            minecraft.setScreen(null);
        } else if (waiting && ++waitingTicks >= 120) {
            waiting = false;
            choices = List.of();
            append(Component.translatable(TEXT + "timeout"));
            rebuildWidgets();
        }
    }

    private boolean isNearby() {
        if (minecraft == null || minecraft.player == null || minecraft.level == null || !minecraft.player.isAlive()) {
            return false;
        }
        return minecraft.level.getEntity(view.bodyEntityId()) instanceof NpcBase npc
                && npc.isAlive() && bodyId.equals(npc.getUUID())
                && minecraft.player.distanceToSqr(npc) <= NpcConversationService.MAX_DISTANCE_SQUARED;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xFF090B0E);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xFF211E1A);
        graphics.fill(left, top, left + panelWidth, top + 2, 0xFFE2B55B);
        String heading = font.plainSubstrByWidth(title.getString(), panelWidth - 24);
        graphics.drawCenteredString(font, heading, left + panelWidth / 2, top + 11, 0xFFF1E9DA);
        int first = Math.max(0, wrapped.size() - rows - scroll);
        for (int i = first; i < Math.min(wrapped.size(), first + rows); i++) {
            graphics.drawString(font, wrapped.get(i), left + 12, textTop + (i - first) * LINE_HEIGHT, 0xFFF1E9DA);
        }
        if (wrapped.size() > rows) {
            int y = textTop + (int) ((long) (rows * LINE_HEIGHT - 6) * first / (wrapped.size() - rows));
            graphics.fill(left + panelWidth - 8, y, left + panelWidth - 6, y + 6, 0xFFBC9C65);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (wrapped.size() <= rows || scrollY == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        scroll = Math.clamp(scroll + (scrollY > 0 ? 2 : -2), 0, wrapped.size() - rows);
        return true;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(isNearby() ? parent : null);
    }

    @Override
    public void removed() {
        if (minecraft != null && minecraft.getConnection() != null) send(NpcConversationAction.CLOSE);
        super.removed();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
