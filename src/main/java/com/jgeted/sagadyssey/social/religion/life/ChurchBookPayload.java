package com.jgeted.sagadyssey.social.religion.life;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Unicast only after the server authorizes the recipient's book interaction. */
public record ChurchBookPayload(String title, String body, int lecternMenu) implements CustomPacketPayload {
    public static final Type<ChurchBookPayload> TYPE = new Type<>(Identifier.parse("sagadyssey:church_book"));
    public static final StreamCodec<ByteBuf, ChurchBookPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(32), ChurchBookPayload::title,
            ByteBufCodecs.stringUtf8(4096), ChurchBookPayload::body,
            ByteBufCodecs.VAR_INT, ChurchBookPayload::lecternMenu,
            ChurchBookPayload::new);

    @Override public Type<ChurchBookPayload> type() { return TYPE; }
}
