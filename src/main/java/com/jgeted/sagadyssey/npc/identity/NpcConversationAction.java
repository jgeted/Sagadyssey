package com.jgeted.sagadyssey.npc.identity;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Locale;

public enum NpcConversationAction {
    OPEN, WORK, BACKGROUND, NEWS, SOURCE, TOPICS, CLOSE, RECENT_LIFE, SHARE_NEWS,
    WHY, LOCAL_AFFAIRS, INSPECT_TOOL;

    public static final StreamCodec<ByteBuf, NpcConversationAction> STREAM_CODEC =
            ByteBufCodecs.idMapper(NpcConversationAction::byId, NpcConversationAction::ordinal);

    private static NpcConversationAction byId(int id) {
        NpcConversationAction[] actions = values();
        if (id < 0 || id >= actions.length) throw new DecoderException("Invalid conversation action");
        return actions[id];
    }

    public Component label() {
        return Component.translatable("dialogue.sagadyssey.social.choice." + name().toLowerCase(Locale.ROOT));
    }
}
