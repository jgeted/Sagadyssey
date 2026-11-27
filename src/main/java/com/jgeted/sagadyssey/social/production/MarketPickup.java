package com.jgeted.sagadyssey.social.production;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;

import java.util.Objects;
import java.util.UUID;

/** A promised day to check an existing order at the market. Completion stays with production. */
public record MarketPickup(UUID order, UUID settlement, long bookedAt, long gameDay) {
    public MarketPickup {
        Objects.requireNonNull(order);
        Objects.requireNonNull(settlement);
        if (bookedAt < 0 || gameDay <= bookedAt / 24_000 || gameDay > bookedAt / 24_000 + 7)
            throw new IllegalArgumentException("invalid market appointment");
    }

    public int marketDay() { return Math.floorMod(gameDay, 7) + 1; }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.store("Order", UUIDUtil.CODEC, order);
        tag.store("Settlement", UUIDUtil.CODEC, settlement);
        tag.putLong("Booked", bookedAt);
        tag.putLong("Day", gameDay);
        return tag;
    }

    static MarketPickup load(CompoundTag tag) {
        return new MarketPickup(tag.read("Order", UUIDUtil.CODEC).orElseThrow(),
                tag.read("Settlement", UUIDUtil.CODEC).orElseThrow(), tag.getLongOr("Booked", -1), tag.getLongOr("Day", -1));
    }
}
