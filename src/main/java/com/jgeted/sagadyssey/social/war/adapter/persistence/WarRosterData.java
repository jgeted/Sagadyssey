package com.jgeted.sagadyssey.social.war.adapter.persistence;

import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Field assignments keyed by service agreement. The original agreement retains its consent and pay terms. */
public final class WarRosterData extends NbtSavedData {
    private static final String NAME = "sagadyssey_war_field_roster";
    private static final Factory<WarRosterData> FACTORY = new Factory<>(WarRosterData::new, WarRosterData::load);
    private final Map<UUID, UUID> assignments = new HashMap<>();

    public static WarRosterData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY.type(NAME));
    }

    public UUID unit(UUID agreement, UUID original) {
        return assignments.getOrDefault(agreement, original);
    }

    public void assign(UUID agreement, UUID original, UUID destination) {
        if (original.equals(destination)) assignments.remove(agreement);
        else assignments.put(agreement, destination);
        setDirty();
    }

    public void release(UUID agreement) {
        if (assignments.remove(agreement) != null) setDirty();
    }

    private static WarRosterData load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new WarRosterData();
        for (var entry : tag.getListOrEmpty("Assignments")) {
            if (!(entry instanceof CompoundTag row)) throw new IllegalArgumentException("invalid field roster row");
            var agreement = row.read("Agreement", UUIDUtil.CODEC).orElseThrow();
            var unit = row.read("Unit", UUIDUtil.CODEC).orElseThrow();
            if (data.assignments.putIfAbsent(agreement, unit) != null) throw new IllegalArgumentException("duplicate field assignment");
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var rows = new ListTag();
        assignments.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var row = new CompoundTag();
            row.store("Agreement", UUIDUtil.CODEC, entry.getKey());
            row.store("Unit", UUIDUtil.CODEC, entry.getValue());
            rows.add(row);
        });
        tag.put("Assignments", rows);
        return tag;
    }
}
