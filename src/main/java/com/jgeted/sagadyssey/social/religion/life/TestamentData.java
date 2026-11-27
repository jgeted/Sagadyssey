package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.SimpleContainer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** An instrument and the actual stacks entrusted to its chapel are saved together. */
final class TestamentData extends NbtSavedData {
    private static final String NAME = "sagadyssey_testaments";
    private static final Factory<TestamentData> FACTORY = new Factory<>(TestamentData::new, TestamentData::load);
    private final Map<UUID, CompoundTag> deeds = new LinkedHashMap<>();

    static TestamentData get(MinecraftServer server) {
        return PersistentDataAccess.getOrCreate(server, FACTORY, NAME);
    }

    CompoundTag deed(UUID id) {
        var deed = deeds.get(id);
        if (deed == null) throw new IllegalArgumentException("找不到可由本人办理的遗嘱");
        return deed;
    }

    boolean hasOpenDeed(UUID author) {
        return deeds.values().stream().anyMatch(deed -> author.equals(id(deed, "Author"))
                && !deed.getStringOr("State", "").equals("CLOSED"));
    }

    List<UUID> knownDeeds(UUID person) {
        return deeds.values().stream().filter(deed -> List.of("Author", "Witness", "Executor", "Beneficiary")
                .stream().anyMatch(field -> person.equals(id(deed, field))))
                .sorted(java.util.Comparator.comparing((CompoundTag deed) -> deed.getStringOr("State", "").equals("CLOSED"))
                        .thenComparing(java.util.Comparator.comparingLong(
                                (CompoundTag deed) -> deed.getLongOr("AttestedAt", 0)).reversed()))
                .limit(20).map(deed -> id(deed, "Id")).toList();
    }

    void add(UUID id, CompoundTag deed) {
        if (deeds.size() >= 4096 || deeds.putIfAbsent(id, deed) != null)
            throw new IllegalStateException("遗嘱登记已满或编号已存在");
        setDirty();
    }

    static UUID id(CompoundTag deed, String field) {
        return deed.read(field, UUIDUtil.CODEC).orElseThrow();
    }

    SimpleContainer custody(CompoundTag deed, HolderLookup.Provider registries) {
        var container = new SimpleContainer(1) {
            @Override public void setChanged() {
                super.setChanged();
                deed.put("Custody", com.jgeted.sagadyssey.core.MinecraftApi.saveItem(getItem(0), registries));
                TestamentData.this.setDirty();
            }
        };
        var contents = deed.getCompoundOrEmpty("Custody");
        if (!contents.isEmpty())
            container.setItem(0, com.jgeted.sagadyssey.core.MinecraftApi.parseItemOptional(registries, contents));
        return container;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Schema", 1);
        var rows = new ListTag();
        deeds.values().forEach(deed -> rows.add(deed.copy()));
        tag.put("Deeds", rows);
        return tag;
    }

    static TestamentData load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.getIntOr("Schema", 0) != 1) throw new IllegalArgumentException("unsupported testament schema");
        var data = new TestamentData();
        for (var value : PersistentDataAccess.compounds(tag, "Deeds")) {
            var deed = ((CompoundTag) value).copy();
            UUID id = id(deed, "Id");
            TestamentService.validate(deed, registries);
            if (data.deeds.size() >= 4096 || data.deeds.putIfAbsent(id, deed) != null)
                throw new IllegalArgumentException("duplicate testament");
        }
        return data;
    }

    void begin(CompoundTag deed, TransferRequest request, String operation) {
        deed.store("PendingId", UUIDUtil.CODEC, request.transferId());
        deed.put("Pending", request.identity());
        deed.putString("Operation", operation);
        setDirty();
    }

    void clearPending(CompoundTag deed) {
        deed.remove("PendingId");
        deed.remove("Pending");
        deed.remove("Operation");
        deed.remove("PendingDebt");
        setDirty();
    }
}
