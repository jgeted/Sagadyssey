package com.jgeted.sagadyssey.npc.network;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.npc.identity.NpcConversationAction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.UUID;

/** The line and choices that this listener is allowed to receive. */
public record NpcConversationReplyPayload(UUID conversationId, int requestRevision, Component line,
                                          List<NpcConversationAction> choices) implements CustomPacketPayload {
    public static final Type<NpcConversationReplyPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(Sagadyssey.MOD_ID, "npc_conversation_reply"));

    public static final StreamCodec<RegistryFriendlyByteBuf, NpcConversationReplyPayload> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, NpcConversationReplyPayload::conversationId,
                    ByteBufCodecs.VAR_INT, NpcConversationReplyPayload::requestRevision,
                    ComponentSerialization.STREAM_CODEC, NpcConversationReplyPayload::line,
                    NpcConversationAction.STREAM_CODEC.apply(ByteBufCodecs.list(4)),
                    NpcConversationReplyPayload::choices,
                    NpcConversationReplyPayload::new);

    public NpcConversationReplyPayload {
        choices = List.copyOf(choices);
    }

    @Override
    public Type<NpcConversationReplyPayload> type() {
        return TYPE;
    }
}
