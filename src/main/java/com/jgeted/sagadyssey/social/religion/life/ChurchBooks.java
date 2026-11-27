package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The physical book carries a reference. Only the church ledger carries the original text. */
@EventBusSubscriber(modid = "sagadyssey")
public final class ChurchBooks {
    private static final String DOCUMENT = "ChurchDocument";
    private static final String SEALED = "SagadysseySealedDocument";
    private static final String ORIGINAL_COMPONENTS = "SagadysseyDocumentComponents";
    private static final String BOOK_ID = "minecraft:written_book";
    private static final Set<Integer> ARCHIVE_IDENTITIES = ConcurrentHashMap.newKeySet();
    private static volatile HolderLookup.Provider registries;

    private ChurchBooks() {}

    private static final class Cover {
        private static final WrittenBookContent CONTENT = new WrittenBookContent(Filterable.passThrough("登记文书"),
                "Sagadyssey", 0, List.of(Filterable.passThrough(Component.translatable("church.sagadyssey.book.sealed"))), true);
    }

    static ItemStack create(ChurchRecord record) {
        var stack = new ItemStack(Items.WRITTEN_BOOK);
        var tag = new CompoundTag();
        tag.store(DOCUMENT, UUIDUtil.CODEC, record.id());
        tag.putBoolean(SEALED, true);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, Cover.CONTENT);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        if (record.physical() != null && !record.physical().matches(stack)) {
            // Existing production runs, archive claims and settled transfers keep their original fingerprint.
            tag.putInt(ORIGINAL_COMPONENTS, record.physical().componentsHash());
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        return stack;
    }

    static @Nullable UUID reference(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().read(DOCUMENT, UUIDUtil.CODEC).orElse(null);
    }

    static boolean managed(ItemStack stack) {
        if (!stack.is(Items.WRITTEN_BOOK)) return false;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(DOCUMENT) || tag.getBooleanOr(SEALED, false);
    }

    static void register(ItemFingerprint fingerprint) {
        if (BOOK_ID.equals(fingerprint.itemId())) ARCHIVE_IDENTITIES.add(fingerprint.componentsHash());
    }

    static void sealImported(ItemStack stack, UUID record, ItemFingerprint original) {
        var tag = new CompoundTag();
        tag.store(DOCUMENT, UUIDUtil.CODEC, record);
        tag.putBoolean(SEALED, true);
        tag.putInt(ORIGINAL_COMPONENTS, original.componentsHash());
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, Cover.CONTENT);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        register(original);
    }

    /** Applies to the component patch Minecraft uses for saving, slot hashes and network encoding. */
    public static DataComponentPatch serializedPatch(DataComponentPatch patch) {
        if (patch.isEmpty() || DataComponents.WRITTEN_BOOK_CONTENT == null) return patch;
        var content = patch.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null || content.isEmpty() || content.get().equals(Cover.CONTENT)) return patch;
        var custom = patch.get(DataComponents.CUSTOM_DATA);
        var tag = custom == null || custom.isEmpty() ? new CompoundTag() : custom.get().copyTag();
        if (!tag.contains(DOCUMENT) && !tag.getBooleanOr(SEALED, false) && ARCHIVE_IDENTITIES.isEmpty()) return patch;
        int identity = ItemFingerprint.encodeComponents(patch, registries);
        if (!tag.contains(DOCUMENT) && !tag.getBooleanOr(SEALED, false) && !ARCHIVE_IDENTITIES.contains(identity)) return patch;
        var serialized = DataComponentPatch.builder();
        patch.entrySet().forEach(entry -> {
            if (entry.getKey() != DataComponents.WRITTEN_BOOK_CONTENT && entry.getKey() != DataComponents.CUSTOM_DATA)
                copyEntry(serialized, entry.getKey(), entry.getValue().orElse(null));
        });
        var safeTag = new CompoundTag();
        tag.read(DOCUMENT, UUIDUtil.CODEC).ifPresent(id -> safeTag.store(DOCUMENT, UUIDUtil.CODEC, id));
        safeTag.putBoolean(SEALED, true);
        safeTag.putInt(ORIGINAL_COMPONENTS, identity);
        return serialized.set(DataComponents.WRITTEN_BOOK_CONTENT, Cover.CONTENT)
                .set(DataComponents.CUSTOM_DATA, CustomData.of(safeTag)).build();
    }

    @SuppressWarnings("unchecked")
    private static <T> void copyEntry(DataComponentPatch.Builder builder, DataComponentType<T> type, @Nullable Object value) {
        if (value == null) builder.remove(type);
        else builder.set(type, (T) value);
    }

    public static @Nullable Integer originalComponents(DataComponentPatch patch) {
        var content = patch.get(DataComponents.WRITTEN_BOOK_CONTENT);
        var custom = patch.get(DataComponents.CUSTOM_DATA);
        if (content == null || content.isEmpty() || !content.get().equals(Cover.CONTENT) || custom == null || custom.isEmpty()) return null;
        var tag = custom.get().copyTag();
        return tag.getBooleanOr(SEALED, false) ? tag.getInt(ORIGINAL_COMPONENTS).orElse(null) : null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void loadArchiveIdentities(ServerAboutToStartEvent event) {
        ARCHIVE_IDENTITIES.clear();
        registries = event.getServer().registryAccess();
        var directory = event.getServer().getWorldPath(LevelResource.ROOT).resolve("data");
        var file = directory.resolve(ChurchLifeData.NAME + ".dat");
        if (!Files.exists(file) && !Files.exists(directory.resolve(ChurchLifeData.NAME + ".dat_old"))) return;
        try {
            var tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data").orElseThrow();
            var archive = ChurchLifeData.load(tag, registries);
            for (var record : archive.records()) if (record.physical() != null) register(record.physical());
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException("无法确认既有教区库藏的保密范围，请恢复完整的教区存档", error);
        }
    }

    @SubscribeEvent
    public static void clearArchiveIdentities(ServerStoppedEvent event) {
        ARCHIVE_IDENTITIES.clear();
        registries = null;
    }
}
