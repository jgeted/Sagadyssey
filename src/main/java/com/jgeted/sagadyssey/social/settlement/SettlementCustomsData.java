package com.jgeted.sagadyssey.social.settlement;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A settlement keeps its registered customs when new historical profiles are added. */
public final class SettlementCustomsData extends NbtSavedData {
    private static final String NAME = "sagadyssey_settlement_customs";
    private static final Factory<SettlementCustomsData> FACTORY =
            new Factory<>(SettlementCustomsData::new, SettlementCustomsData::load);
    private final Map<UUID, Customs> settlements = new HashMap<>();

    public enum Era { ENGLAND_1300, ENGLAND_AFTER_1351 }

    public record Customs(Era era, int marketDay, int marketOpen, int marketClose) {
        public Customs {
            if (era == null || marketDay < 0 || marketDay > 6 || marketOpen < 0
                    || marketClose <= marketOpen || marketClose > 24_000)
                throw new IllegalArgumentException("Invalid local calendar");
        }

        public boolean marketOpen(long gameTime, long dayTime) {
            int day = Math.floorMod(Math.floorDiv(gameTime, 24_000), 7);
            long hour = Math.floorMod(dayTime, 24_000);
            return day == marketDay && hour >= marketOpen && hour < marketClose;
        }

        /** The later English profile uses the documented public hiring provision. */
        public boolean publicHiringRequired() {
            return era == Era.ENGLAND_AFTER_1351;
        }
    }

    public static SettlementCustomsData get(MinecraftServer server) {
        return PersistentDataAccess.getOrCreate(server, FACTORY, NAME);
    }

    @Nullable
    public Customs forSettlement(@Nullable UUID settlement) {
        return settlement == null ? null : settlements.get(settlement);
    }

    public boolean bind(UUID settlement, Customs customs) {
        Customs current = settlements.get(settlement);
        if (current != null) return current.equals(customs);
        settlements.put(settlement, customs);
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        settlements.forEach((id, customs) -> {
            var entry = new CompoundTag();
            entry.store("Settlement", UUIDUtil.CODEC, id);
            entry.putString("Era", customs.era().name());
            entry.putInt("MarketDay", customs.marketDay());
            entry.putInt("Open", customs.marketOpen());
            entry.putInt("Close", customs.marketClose());
            entries.add(entry);
        });
        tag.put("Settlements", entries);
        return tag;
    }

    private static SettlementCustomsData load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new SettlementCustomsData();
        for (Tag value : MinecraftApi.listOfType(tag, "Settlements", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            UUID id = entry.read("Settlement", UUIDUtil.CODEC).orElseThrow();
            data.settlements.put(id, new Customs(Era.valueOf(entry.getStringOr("Era", "")),
                    entry.getIntOr("MarketDay", -1), entry.getIntOr("Open", -1), entry.getIntOr("Close", -1)));
        }
        return data;
    }
}
