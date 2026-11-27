package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** A write-ahead target list and a separately flushed prefix of verified writes. */
final class BuildingRecovery implements BuildingPlacementJob.Blocks {
    private final Path planFile;
    private final Path checkpointFile;
    private final String id;
    private final String dimension;
    private final long[] positions;
    private final List<BlockState> palette;
    private final int[] before;
    private final int[] after;
    private final BitSet legacyMatching;
    private final Identifier sharedTemplate;
    private final String replay;
    private final Map<Integer, Decoration> decorations;
    private int verified;
    private int attempted;
    private int uncertainUntil;
    private boolean completed;

    private BuildingRecovery(Path planFile, String id, String dimension, long[] positions, List<BlockState> palette,
                             int[] before, int[] after, BitSet legacyMatching, Identifier sharedTemplate, String replay,
                             Map<Integer, Decoration> decorations) {
        this.planFile = planFile;
        this.checkpointFile = planFile.resolveSibling(planFile.getFileName() + ".checkpoint");
        this.id = id;
        this.dimension = dimension;
        this.positions = positions;
        this.palette = palette;
        this.before = before;
        this.after = after;
        this.legacyMatching = legacyMatching;
        this.sharedTemplate = sharedTemplate;
        this.replay = replay;
        this.decorations = decorations;
    }

    record Decoration(CompoundTag before, CompoundTag after) {}

    static final class Capture {
        private final long[] positions;
        private final int[] before;
        private final int[] after;
        private final LinkedHashMap<BlockState, Integer> palette = new LinkedHashMap<>();
        private final Map<Integer, Decoration> decorations = new LinkedHashMap<>();
        private int decorationCharacters;

        Capture(int size) {
            positions = new long[size];
            before = new int[size];
            after = new int[size];
        }

        void add(int index, BlockPos at, BlockState original, BlockState target) {
            positions[index] = at.asLong();
            before[index] = palette.computeIfAbsent(original, state -> palette.size());
            after[index] = palette.computeIfAbsent(target, state -> palette.size());
        }

        boolean addDecoration(int index, CompoundTag original, CompoundTag target) {
            decorationCharacters += (original == null ? 0 : original.toString().length())
                    + (target == null ? 0 : target.toString().length());
            if (decorations.size() >= 4096 || decorationCharacters > 2 * 1024 * 1024) return false;
            decorations.put(index, new Decoration(original, target));
            return true;
        }

        boolean hasHangingSigns() { return palette.keySet().stream().anyMatch(BuildingDecoration::hanging); }

        Capture reordered(IntList order) {
            var result = new Capture(positions.length);
            result.palette.putAll(palette);
            for (int i = 0; i < order.size(); i++) {
                int source = order.getInt(i);
                result.positions[i] = positions[source];
                result.before[i] = before[source];
                result.after[i] = after[source];
                var decoration = decorations.get(source);
                if (decoration != null) result.decorations.put(i, decoration);
            }
            result.decorationCharacters = decorationCharacters;
            return result;
        }

        BuildingRecovery save(ServerPlayer player, Identifier sharedTemplate) throws CommandSyntaxException {
            return save(player, sharedTemplate, "");
        }

        BuildingRecovery save(ServerPlayer player, Identifier sharedTemplate, String replay) throws CommandSyntaxException {
            var previous = read(player);
            if (previous != null && !previous.completed) {
                throw BuildingTool.error("已有未完成的建筑作业，请从历史页续作或放弃。");
            }
            String id = UUID.randomUUID().toString();
            String dimension = player.level().dimension().identifier().toString();
            var states = List.copyOf(palette.keySet());
            var record = new BuildingRecovery(file(player), id, dimension, positions, states, before, after, null, sharedTemplate,
                    replay, Map.copyOf(decorations));
            var tag = new CompoundTag();
            tag.putInt("Version", 3);
            tag.putString("Id", id);
            tag.putString("Dimension", dimension);
            tag.putLongArray("Positions", positions);
            tag.putIntArray("Before", before);
            tag.putIntArray("After", after);
            var encoded = new ListTag();
            for (var state : states) encoded.add(NbtUtils.writeBlockState(state));
            tag.put("Palette", encoded);
            if (!decorations.isEmpty()) {
                var data = new ListTag();
                decorations.forEach((index, decoration) -> {
                    var row = new CompoundTag();
                    row.putInt("Index", index);
                    if (decoration.before() != null) row.put("Before", decoration.before());
                    if (decoration.after() != null) row.put("After", decoration.after());
                    data.add(row);
                });
                tag.put("Decorations", data);
            }
            if (sharedTemplate != null) tag.putString("SharedTemplate", sharedTemplate.toString());
            if (!replay.isEmpty()) tag.putString("Replay", replay);
            write(record.planFile, tag);
            return record;
        }
    }

    static BuildingRecovery read(ServerPlayer player) throws CommandSyntaxException {
        Path file = file(player);
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        try {
            var tag = load(file, 64L * 1024 * 1024);
            var id = tag.getStringOr("Id", "");
            var dimension = tag.getStringOr("Dimension", "");
            var positions = tag.getLongArray("Positions").orElseThrow();
            if (id.isBlank() || dimension.isBlank() || positions.length == 0 || positions.length > BuildingTool.MAX_SHAPE_BLOCKS) {
                throw new IOException("Invalid building recovery plan");
            }
            var journal = decode(player, file, id, dimension, positions, tag);
            if (!Files.notExists(journal.checkpointFile, LinkOption.NOFOLLOW_LINKS)) {
                var checkpoint = load(journal.checkpointFile, 8192);
                if (id.equals(checkpoint.getStringOr("Id", ""))) {
                    journal.verified = checkpoint.getIntOr("Verified", -1);
                    journal.attempted = checkpoint.getIntOr("Attempted", journal.verified);
                    journal.uncertainUntil = journal.attempted;
                    journal.completed = checkpoint.getBooleanOr("Completed", false);
                }
            }
            if (journal.verified < 0 || journal.verified > positions.length
                    || journal.attempted < journal.verified || journal.attempted > positions.length
                    || (journal.completed && journal.verified != positions.length)) throw new IOException("Invalid checkpoint");
            return journal;
        } catch (IOException | RuntimeException ex) {
            throw BuildingTool.error("建筑作业日志无法读取，请保留原文件以便核对。");
        }
    }

    private static BuildingRecovery decode(ServerPlayer player, Path file, String id, String dimension, long[] positions,
                                           CompoundTag tag) throws IOException {
        int version = tag.getIntOr("Version", 1);
        if (version == 1) {
            var matching = BitSet.valueOf(tag.getLongArray("Matching").orElseThrow());
            var material = decodeState(player, tag.getCompoundOrEmpty("Material"));
            if (material.isAir() || matching.length() > positions.length) throw new IOException("Invalid legacy plan");
            return new BuildingRecovery(file, id, dimension, positions, List.of(material), null, null, matching, null, "", Map.of());
        }
        if (version != 2 && version != 3) throw new IOException("Unknown building journal version");
        var before = tag.getIntArray("Before").orElseThrow();
        var after = tag.getIntArray("After").orElseThrow();
        var encoded = tag.getListOrEmpty("Palette");
        String replay = tag.getStringOr("Replay", "");
        if (!replay.isEmpty() && !replay.equals("undo") && !replay.equals("redo")) throw new IOException("Invalid replay type");
        if (before.length != positions.length || after.length != positions.length || encoded.isEmpty()
                || encoded.size() > positions.length * 2) throw new IOException("Invalid recovery palette");
        var states = new ArrayList<BlockState>(encoded.size());
        for (int i = 0; i < encoded.size(); i++) states.add(decodeState(player, encoded.getCompoundOrEmpty(i)));
        var decorations = version == 3 ? decodeDecorations(tag, positions.length) : Map.<Integer, Decoration>of();
        for (int i = 0; i < positions.length; i++) {
            if (before[i] < 0 || before[i] >= states.size() || after[i] < 0 || after[i] >= states.size()
                    || (replay.isEmpty() && states.get(after[i]).isAir())) throw new IOException("Invalid recovery cell");
            var decoration = decorations.get(i);
            if (states.get(before[i]).hasBlockEntity() != (decoration != null && decoration.before() != null)
                    || states.get(after[i]).hasBlockEntity() != (decoration != null && decoration.after() != null)) {
                throw new IOException("Missing decoration snapshot");
            }
        }
        var shared = tag.getString("SharedTemplate").map(Identifier::parse).orElse(null);
        if (shared != null && !BuildingTool.isShared(shared)) throw new IOException("Invalid shared blueprint");
        return new BuildingRecovery(file, id, dimension, positions, List.copyOf(states), before, after, null, shared, replay, decorations);
    }

    static Map<Integer, Decoration> decodeDecorations(CompoundTag tag, int cells) throws IOException {
        var rows = tag.getListOrEmpty("Decorations");
        if (rows.size() > 4096) throw new IOException("Too many decoration snapshots");
        var decorations = new HashMap<Integer, Decoration>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompoundOrEmpty(i);
            int index = row.getIntOr("Index", -1);
            var before = row.getCompound("Before").orElse(null);
            var after = row.getCompound("After").orElse(null);
            if (index < 0 || index >= cells || (before == null && after == null)
                    || (before != null && !BuildingDecoration.safe(before)) || (after != null && !BuildingDecoration.safe(after))
                    || decorations.putIfAbsent(index, new Decoration(before, after)) != null) {
                throw new IOException("Invalid decoration snapshot");
            }
        }
        return Map.copyOf(decorations);
    }

    private static BlockState decodeState(ServerPlayer player, CompoundTag tag) throws IOException {
        var lookup = player.level().holderLookup(Registries.BLOCK);
        var name = Identifier.tryParse(tag.getStringOr("Name", ""));
        if (name == null || lookup.get(ResourceKey.create(Registries.BLOCK, name)).isEmpty()) {
            throw new IOException("Unknown recovery block");
        }
        var state = NbtUtils.readBlockState(lookup, tag);
        if ((state.hasBlockEntity() && !BuildingDecoration.supports(state)) || !NbtUtils.writeBlockState(state).equals(tag)) {
            throw new IOException("Invalid recovery block state");
        }
        return state;
    }

    static void forget(ServerPlayer player) throws CommandSyntaxException {
        var journal = read(player);
        if (journal == null) throw BuildingTool.error("没有保存的建筑作业。");
        try {
            Files.delete(journal.planFile);
        } catch (IOException ex) {
            throw BuildingTool.error("无法移除建筑作业日志。");
        }
        try {
            Files.deleteIfExists(journal.checkpointFile);
        } catch (IOException ex) {
            Sagadyssey.LOGGER.warn("Old building checkpoint could not be removed: {}", journal.checkpointFile, ex);
        }
    }

    @Override public int size() { return positions.length; }
    @Override public BlockPos position(int index) { return BlockPos.of(positions[index]); }
    @Override public BlockState state(int index) { return palette.get(after == null ? 0 : after[index]); }
    @Override public BlockState expected(int index) {
        if (before != null) return palette.get(before[index]);
        return legacyMatching.get(index) ? state(index) : Blocks.AIR.defaultBlockState();
    }
    String dimension() { return dimension; }
    int verified() { return verified; }
    boolean completed() { return completed; }
    boolean hasDecorations() { return !decorations.isEmpty(); }
    boolean hasHangingSigns() { return palette.stream().anyMatch(BuildingDecoration::hanging); }
    boolean hasStairs() { return palette.stream().anyMatch(state -> state.getBlock() instanceof StairBlock); }
    String replay() { return replay; }
    CompoundTag targetDecoration(int index) {
        var decoration = decorations.get(index);
        return decoration == null ? null : decoration.after();
    }
    CompoundTag originalDecoration(int index) {
        var decoration = decorations.get(index);
        return decoration == null ? null : decoration.before();
    }

    void checkAccess(ServerPlayer player) throws CommandSyntaxException {
        if (sharedTemplate != null) BuildingTool.checkSharedAccess(player, sharedTemplate);
    }

    void check(int index, BlockState actual) throws CommandSyntaxException {
        check(index, actual, null);
    }

    boolean check(int index, BlockState actual, CompoundTag actualDecoration) throws CommandSyntaxException {
        var decoration = decorations.get(index);
        if (actual.equals(state(index)) && Objects.equals(actualDecoration, targetDecoration(index))) return true;
        boolean unchanged = before == null && !legacyMatching.get(index) ? actual.isAir() : actual.equals(expected(index));
        if (index < verified || !unchanged || !Objects.equals(actualDecoration, decoration == null ? null : decoration.before())) {
            throw BuildingTool.error("方块与恢复记录不一致，作业暂停：" + position(index).toShortString());
        }
        if (index < uncertainUntil) throw BuildingTool.error("停机时该格写入结果不明确，请核对：" + position(index).toShortString());
        return false;
    }

    void beforeWrite(int index, int batchSize) throws CommandSyntaxException {
        if (index >= attempted) persist(verified, Math.min(size(), index + batchSize), false);
    }

    void checkpoint(int progress, boolean complete, boolean settle) throws CommandSyntaxException {
        int checked = Math.max(progress, verified);
        int end = settle ? Math.max(checked, uncertainUntil) : Math.max(checked, attempted);
        if (checked != verified || end != attempted || complete) persist(checked, end, complete);
    }

    private void persist(int progress, int intended, boolean complete) throws CommandSyntaxException {
        var tag = new CompoundTag();
        tag.putString("Id", id);
        tag.putInt("Verified", progress);
        tag.putInt("Attempted", intended);
        tag.putBoolean("Completed", complete);
        write(checkpointFile, tag);
        verified = progress;
        attempted = intended;
        completed = complete;
    }

    private static Path file(ServerPlayer player) {
        return player.level().getServer().getWorldPath(LevelResource.ROOT)
                .resolve("sagadyssey-building-recovery").resolve(player.getUUID() + ".nbt");
    }

    private static CompoundTag load(Path path, long budget) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid journal file");
        return NbtIo.readCompressed(path, NbtAccounter.create(budget));
    }

    private static void write(Path path, CompoundTag tag) throws CommandSyntaxException {
        try {
            Files.createDirectories(path.getParent());
            var temporary = Files.createTempFile(path.getParent(), ".building-recovery-", ".tmp");
            try {
                NbtIo.writeCompressed(tag, temporary);
                try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                    channel.force(true);
                }
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException ex) {
            throw BuildingTool.error("无法保存建筑作业日志，已停止后续写入。");
        }
    }
}
