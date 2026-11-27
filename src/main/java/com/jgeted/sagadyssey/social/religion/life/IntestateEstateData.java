package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.jgeted.sagadyssey.social.religion.life.TestamentData.id;

final class IntestateEstateData extends NbtSavedData {
    private static final String NAME = "sagadyssey_intestate_estates";
    private static final Factory<IntestateEstateData> FACTORY = new Factory<>(IntestateEstateData::new, IntestateEstateData::load);
    private final Map<UUID, CompoundTag> estates = new LinkedHashMap<>();

    static IntestateEstateData get(MinecraftServer server) {
        return PersistentDataAccess.getOrCreate(server, FACTORY, NAME);
    }

    static IntestateEstateData existing(MinecraftServer server) {
        return server.overworld().getDataStorage().get(FACTORY.type(NAME));
    }

    CompoundTag find(UUID deceased) { return estates.get(deceased); }

    boolean capture(UUID deceased, CompoundTag estate) {
        if (estates.size() >= 4096 || estates.putIfAbsent(deceased, estate) != null) return false;
        setDirty();
        return true;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Schema", 1);
        var rows = new ListTag();
        estates.values().forEach(estate -> rows.add(estate.copy()));
        tag.put("Estates", rows);
        return tag;
    }

    static IntestateEstateData load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.getIntOr("Schema", 0) != 1) throw new IllegalArgumentException("unsupported intestacy schema");
        var data = new IntestateEstateData();
        var rows = PersistentDataAccess.compounds(tag, "Estates");
        if (rows.size() > 4096) throw new IllegalArgumentException("intestacy ledger capacity exceeded");
        for (var value : rows) {
            var estate = ((CompoundTag) value).copy();
            IntestateEstateService.validate(estate, registries);
            if (data.estates.putIfAbsent(id(estate, "Deceased"), estate) != null)
                throw new IllegalArgumentException("duplicate intestate estate");
        }
        return data;
    }
}
