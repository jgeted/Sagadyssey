package com.jgeted.sagadyssey.npc.network;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.network.NetworkRateLimiter;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.identity.NpcConversationAction;
import com.jgeted.sagadyssey.npc.identity.NpcConversationService;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.UUID;

public record NpcConversationPacket(int npcId, UUID characterId, UUID conversationId, int revision,
                                    NpcConversationAction action) implements CustomPacketPayload {
    public static final Type<NpcConversationPacket> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(Sagadyssey.MOD_ID, "npc_conversation"));

    public static final StreamCodec<ByteBuf, NpcConversationPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, NpcConversationPacket::npcId,
            UUIDUtil.STREAM_CODEC, NpcConversationPacket::characterId,
            UUIDUtil.STREAM_CODEC, NpcConversationPacket::conversationId,
            ByteBufCodecs.VAR_INT, NpcConversationPacket::revision,
            NpcConversationAction.STREAM_CODEC, NpcConversationPacket::action,
            NpcConversationPacket::new);

    @Override
    public Type<NpcConversationPacket> type() {
        return TYPE;
    }

    public static void handle(NpcConversationPacket request, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (request.action() == NpcConversationAction.CLOSE) {
                NpcConversationService.close(player, request.conversationId());
                return;
            }
            if (!NetworkRateLimiter.allow(player, "npc_conversation", 1)) return;
            var entity = player.level().getEntity(request.npcId());
            NpcConversationService.Response response;
            if (entity instanceof NpcBase npc && npc.getCharacterId().equals(request.characterId())) {
                response = NpcConversationService.respond(player, npc, request.conversationId(),
                        request.revision(), request.action());
            } else {
                NpcConversationService.close(player, request.conversationId());
                response = new NpcConversationService.Response(
                        Component.translatable("dialogue.sagadyssey.social.unavailable"), List.of());
            }
            PacketDistributor.sendToPlayer(player, new NpcConversationReplyPayload(
                    request.conversationId(), request.revision(), response.line(), response.choices()));
        });
    }
}
