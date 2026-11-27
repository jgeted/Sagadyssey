package com.jgeted.sagadyssey.core.structure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

public record BuildingSelection(BlockPos first, BlockPos second) {
    private static final BuildingSelection EMPTY = new BuildingSelection(null, null);
    private static final Codec<BuildingSelection> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.optionalFieldOf("a").forGetter(selection -> Optional.ofNullable(selection.first())),
            BlockPos.CODEC.optionalFieldOf("b").forGetter(selection -> Optional.ofNullable(selection.second()))
    ).apply(instance, (a, b) -> new BuildingSelection(a.orElse(null), b.orElse(null))));
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, "sagadyssey");
    static final Supplier<AttachmentType<BuildingLibrary>> LIBRARY = ATTACHMENTS.register("building_library", () ->
            AttachmentType.builder(() -> BuildingLibrary.EMPTY).serialize(BuildingLibrary.CODEC).copyOnDeath().build());
    static final Supplier<AttachmentType<Map<Identifier, BuildingDraft>>> DRAFTS =
            ATTACHMENTS.register("building_drafts", () -> AttachmentType
                    .builder(() -> Map.<Identifier, BuildingDraft>of())
                    .serialize(Codec.unboundedMap(Identifier.CODEC, BuildingDraft.CODEC).fieldOf("dimensions"))
                    .copyOnDeath().build());
    static final Supplier<AttachmentType<Map<String, java.util.List<BuildingDraft>>>> COMPOSITIONS =
            ATTACHMENTS.register("building_compositions", () -> AttachmentType
                    .builder(() -> Map.<String, java.util.List<BuildingDraft>>of())
                    .serialize(Codec.unboundedMap(Codec.STRING, BuildingDraft.CODEC.listOf(1, BuildingWandPackets.MAX_PROJECTIONS))
                            .fieldOf("compositions"))
                    .copyOnDeath().build());
    private static final Supplier<AttachmentType<Map<Identifier, BuildingSelection>>> SELECTIONS =
            ATTACHMENTS.register("building_selection", () -> AttachmentType
                    .builder(() -> Map.<Identifier, BuildingSelection>of())
                    .serialize(Codec.unboundedMap(Identifier.CODEC, CODEC).fieldOf("dimensions"))
                    .copyOnDeath().build());

    public static BuildingSelection get(ServerPlayer player, ServerLevel level) {
        return player.getData(SELECTIONS.get()).getOrDefault(level.dimension().identifier(), EMPTY);
    }

    public static BuildingSelection set(ServerPlayer player, ServerLevel level, BlockPos at, boolean first)
            throws CommandSyntaxException {
        BuildingTool.validateBounds(level, BuildingTool.Area.between(at, at));
        var previous = get(player, level);
        var next = first ? new BuildingSelection(at.immutable(), previous.second())
                : new BuildingSelection(previous.first(), at.immutable());
        put(player, level, next);
        return next;
    }

    static void clear(ServerPlayer player) { put(player, player.level(), EMPTY); }

    static void setArea(ServerPlayer player, BuildingTool.Area area) throws CommandSyntaxException {
        BuildingTool.validateBounds(player.level(), area);
        put(player, player.level(), new BuildingSelection(area.min(), area.max()));
    }

    static void swap(ServerPlayer player) {
        var current = get(player, player.level());
        put(player, player.level(), new BuildingSelection(current.second(), current.first()));
    }

    private static void put(ServerPlayer player, ServerLevel level, BuildingSelection selection) {
        var selected = new HashMap<>(player.getData(SELECTIONS.get()));
        var dimension = level.dimension().identifier();
        if (selection.equals(EMPTY)) selected.remove(dimension);
        else selected.put(dimension, selection);
        player.setData(SELECTIONS.get(), Map.copyOf(selected));
        if (level == player.level()) BuildingWandPackets.sendSelection(player, selection);
    }

    public BuildingTool.Area area() throws CommandSyntaxException {
        if (first == null || second == null) throw BuildingTool.error("请先在当前维度选择 A、B 两个对角。");
        return BuildingTool.Area.between(first, second);
    }
}
