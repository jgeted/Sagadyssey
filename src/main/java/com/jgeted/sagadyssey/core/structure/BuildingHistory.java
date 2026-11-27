package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Stores direct block changes, with a bounded world-wide budget. */
final class BuildingHistory extends NbtSavedData {
    private static final String DATA_NAME = "sagadyssey_building_history_v1";
    private static final Factory<BuildingHistory> FACTORY = new Factory<>(BuildingHistory::new, BuildingHistory::load);
    private static final int MAX_ENTRIES = 32;
    private static final int MAX_CELLS = 262_144;
    static final int MAX_REPLAY_BLOCKS = 65_536;

    record Snapshot(BlockPos at, BlockState before, CompoundTag decoration) {}
    record Change(BlockPos at, BlockState before, BlockState after, CompoundTag beforeData, CompoundTag afterData) {
        int decorationSize() { return size(beforeData) + size(afterData); }
    }
    record Entry(String dimension, List<Change> changes, boolean reversible, boolean undone) {}
    record Receipt(String action, String dimension, long tick, String message, boolean finished, boolean success) {}
    private record BuiltSite(String dimension, BuildingTool.Area area) {}

    private final LinkedHashMap<UUID, Entry> entries = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, Receipt> receipts = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, BuiltSite> sites = new LinkedHashMap<>();

    static BuildingHistory get(ServerPlayer player) {
        return PersistentDataAccess.getOrCreate(player.level().getServer(), FACTORY, DATA_NAME);
    }

    Receipt receipt(ServerPlayer player) {
        return receipts.get(player.getUUID());
    }

    void selectBuilt(ServerPlayer player) throws CommandSyntaxException {
        var entry = entries.get(player.getUUID());
        var site = sites.get(player.getUUID());
        if (site != null && (entry == null || !entry.undone())) {
            if (!site.dimension().equals(player.level().dimension().identifier().toString())) {
                throw BuildingTool.error("请先回到建筑所在维度。");
            }
            BuildingSelection.setArea(player, site.area());
            return;
        }
        if (entry == null || entry.undone() || entry.changes().isEmpty()) {
            throw BuildingTool.error("没有可取景的放置记录，请在现场设置 A、B 点。");
        }
        if (!entry.dimension().equals(player.level().dimension().identifier().toString())) {
            throw BuildingTool.error("请先回到建筑所在维度。");
        }
        var min = entry.changes().getFirst().at();
        var max = min;
        for (var change : entry.changes()) {
            var at = change.at();
            min = new BlockPos(Math.min(min.getX(), at.getX()), Math.min(min.getY(), at.getY()), Math.min(min.getZ(), at.getZ()));
            max = new BlockPos(Math.max(max.getX(), at.getX()), Math.max(max.getY(), at.getY()), Math.max(max.getZ(), at.getZ()));
        }
        BuildingSelection.setArea(player, BuildingTool.Area.between(min, max));
    }

    void recordArea(ServerPlayer player, String dimension, BuildingTool.Area area) {
        sites.putLast(player.getUUID(), new BuiltSite(dimension, area));
        if (sites.size() > 256) sites.pollFirstEntry();
        setDirty();
    }

    void record(ServerPlayer player, BuildingWandPackets.Action action, String dimension, String message,
                boolean finished, boolean success) {
        receipts.putLast(player.getUUID(), new Receipt(action.name(), dimension, player.level().getGameTime(),
                message, finished, success));
        if (receipts.size() > 256) receipts.pollFirstEntry();
        setDirty();
    }

    static final class Capture {
        private final BuildingHistory history;
        private final ServerPlayer player;
        private final ServerLevel level;
        private final List<Change> changes = new ArrayList<>();
        private boolean reversible = true;
        private boolean touched;
        private int decorationCharacters;
        private int changed;

        Capture(ServerPlayer player) {
            this.player = player;
            this.level = player.level();
            this.history = get(player);
        }

        Snapshot before(BlockPos at, BlockState state, BlockState planned) {
            CompoundTag decoration = null;
            if ((state.hasBlockEntity() && !BuildingDecoration.supports(state))
                    || (planned.hasBlockEntity() && !BuildingDecoration.supports(planned))) reversible = false;
            if (reversible && state.hasBlockEntity()) {
                try {
                    decoration = BuildingDecoration.snapshot(level, at);
                } catch (CommandSyntaxException ex) {
                    reversible = false;
                }
            }
            return new Snapshot(at.immutable(), state, decoration);
        }

        void after(Snapshot before) {
            BlockState after = level.getBlockState(before.at());
            CompoundTag afterData = null;
            if (reversible && after.hasBlockEntity()) {
                try {
                    afterData = BuildingDecoration.snapshot(level, before.at());
                } catch (CommandSyntaxException ex) {
                    reversible = false;
                }
            }
            if (reversible && before.before().equals(after) && Objects.equals(before.decoration(), afterData)) return;
            if (!before.before().equals(after) || (reversible && !Objects.equals(before.decoration(), afterData))) changed++;
            if (!reversible) return;
            touched = true;
            decorationCharacters += size(before.decoration()) + size(afterData);
            if (changes.size() == MAX_REPLAY_BLOCKS || decorationCharacters > 1024 * 1024) {
                changes.clear();
                reversible = false;
            }
            if (reversible) changes.add(new Change(before.at(), before.before(), after, before.decoration(), afterData));
        }

        int changed() { return changed; }

        void finish() {
            if (touched || !reversible) {
                history.put(player.getUUID(), new Entry(level.dimension().identifier().toString(),
                        reversible ? List.copyOf(changes) : List.of(), reversible, false));
            }
        }
    }

    private static int size(CompoundTag tag) { return tag == null ? 0 : tag.toString().length(); }

    private void put(UUID player, Entry entry) {
        entries.remove(player);
        entries.put(player, entry);
        long cells = entries.values().stream().mapToLong(e -> e.changes().size()).sum();
        long decoration = entries.values().stream().mapToLong(BuildingHistory::decorationSize).sum();
        while (entries.size() > MAX_ENTRIES || cells > MAX_CELLS || decoration > 8 * 1024 * 1024) {
            var removed = entries.pollFirstEntry().getValue();
            cells -= removed.changes().size();
            decoration -= decorationSize(removed);
        }
        setDirty();
    }

    private static long decorationSize(Entry entry) {
        return entry.changes().stream().mapToLong(Change::decorationSize).sum();
    }

    void replay(ServerPlayer player, boolean redo, BuildingPlacementJob.Listener listener) throws CommandSyntaxException {
        var entry = entries.get(player.getUUID());
        if (entry == null || entry.undone() != redo) throw BuildingTool.error(redo ? "没有可重做的建筑。" : "没有可撤销的建筑。");
        if (!entry.reversible()) throw BuildingTool.error("最近的操作涉及方块实体或超过 " + MAX_REPLAY_BLOCKS
                + " 格，无法安全撤销。");
        if (!entry.dimension().equals(player.level().dimension().identifier().toString())) {
            throw BuildingTool.error("请回到原建筑所在维度再操作。");
        }
        BuildingPlacementJob.startReplay(player, this, entry, redo, listener);
    }

    void completeReplay(ServerPlayer player, Entry entry, boolean redo) {
        put(player.getUUID(), new Entry(entry.dimension(), entry.changes(), true, !redo));
    }

    void completeRecovery(ServerPlayer player, BuildingRecovery recovery) {
        var changes = new ArrayList<Change>(Math.min(MAX_REPLAY_BLOCKS, recovery.size()));
        boolean undo = recovery.replay().equals("undo");
        for (int i = 0; i < recovery.size(); i++) {
            BlockState before = recovery.expected(i);
            BlockState after = recovery.state(i);
            CompoundTag beforeData = recovery.originalDecoration(i);
            CompoundTag afterData = recovery.targetDecoration(i);
            if (before.equals(after) && Objects.equals(beforeData, afterData)) continue;
            if (changes.size() == MAX_REPLAY_BLOCKS) {
                put(player.getUUID(), new Entry(recovery.dimension(), List.of(), false, false));
                return;
            }
            changes.add(new Change(recovery.position(i), undo ? after : before, undo ? before : after,
                    undo ? afterData : beforeData, undo ? beforeData : afterData));
        }
        if (changes.isEmpty()) return;
        if (undo) java.util.Collections.reverse(changes);
        put(player.getUUID(), new Entry(recovery.dimension(), List.copyOf(changes), true, undo));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var rows = new ListTag();
        for (var row : entries.entrySet()) {
            var entry = row.getValue();
            var record = new CompoundTag();
            record.store("Player", UUIDUtil.CODEC, row.getKey());
            record.putString("Dimension", entry.dimension());
            record.putBoolean("Reversible", entry.reversible());
            record.putBoolean("Undone", entry.undone());
            var palette = new ListTag();
            Map<BlockState, Integer> indices = new HashMap<>();
            long[] positions = new long[entry.changes().size()];
            int[] states = new int[positions.length * 2];
            var decoration = new ListTag();
            for (int i = 0; i < positions.length; i++) {
                var change = entry.changes().get(i);
                positions[i] = change.at().asLong();
                states[2 * i] = paletteIndex(palette, indices, change.before());
                states[2 * i + 1] = paletteIndex(palette, indices, change.after());
                if (change.beforeData() != null || change.afterData() != null) {
                    var cell = new CompoundTag();
                    cell.putInt("Index", i);
                    if (change.beforeData() != null) cell.put("Before", change.beforeData());
                    if (change.afterData() != null) cell.put("After", change.afterData());
                    decoration.add(cell);
                }
            }
            record.put("Palette", palette);
            record.putLongArray("Positions", positions);
            record.putIntArray("States", states);
            if (!decoration.isEmpty()) record.put("Decorations", decoration);
            rows.add(record);
        }
        tag.put("Entries", rows);
        var latest = new ListTag();
        receipts.forEach((player, receipt) -> {
            var row = new CompoundTag();
            row.store("Player", UUIDUtil.CODEC, player);
            row.putString("Action", receipt.action());
            row.putString("Dimension", receipt.dimension());
            row.putLong("Tick", receipt.tick());
            row.putString("Message", receipt.message());
            row.putBoolean("Finished", receipt.finished());
            row.putBoolean("Success", receipt.success());
            latest.add(row);
        });
        tag.put("Receipts", latest);
        var footprints = new ListTag();
        sites.forEach((player, site) -> {
            var row = new CompoundTag();
            row.store("Player", UUIDUtil.CODEC, player);
            row.putString("Dimension", site.dimension());
            row.putLong("Min", site.area().min().asLong());
            row.putLong("Max", site.area().max().asLong());
            footprints.add(row);
        });
        tag.put("BuiltSites", footprints);
        return tag;
    }

    private static int paletteIndex(ListTag palette, Map<BlockState, Integer> indices, BlockState state) {
        return indices.computeIfAbsent(state, value -> {
            int index = palette.size();
            palette.add(NbtUtils.writeBlockState(value));
            return index;
        });
    }

    static BuildingHistory load(CompoundTag tag, HolderLookup.Provider registries) {
        var history = new BuildingHistory();
        var latest = tag.getListOrEmpty("Receipts");
        for (int i = 0; i < Math.min(latest.size(), 256); i++) {
            var row = latest.getCompoundOrEmpty(i);
            row.read("Player", UUIDUtil.CODEC).ifPresent(player -> history.receipts.put(player, new Receipt(
                    row.getStringOr("Action", ""), row.getStringOr("Dimension", ""), row.getLongOr("Tick", 0),
                    row.getStringOr("Message", ""), row.getBooleanOr("Finished", false), row.getBooleanOr("Success", false))));
        }
        var sites = tag.getListOrEmpty("BuiltSites");
        for (int i = 0; i < Math.min(sites.size(), 256); i++) {
            var row = sites.getCompoundOrEmpty(i);
            if (!row.contains("Min") || !row.contains("Max")) continue;
            var area = BuildingTool.Area.between(BlockPos.of(row.getLongOr("Min", 0)), BlockPos.of(row.getLongOr("Max", 0)));
            row.read("Player", UUIDUtil.CODEC).ifPresent(player ->
                    history.sites.put(player, new BuiltSite(row.getStringOr("Dimension", ""), area)));
        }
        var blocks = registries.lookupOrThrow(Registries.BLOCK);
        var rows = tag.getListOrEmpty("Entries");
        int totalCells = 0;
        long totalDecoration = 0;
        for (int i = 0; i < rows.size() && i < MAX_ENTRIES; i++) {
            var row = rows.getCompoundOrEmpty(i);
            var uuid = row.read("Player", UUIDUtil.CODEC);
            long[] positions = row.getLongArray("Positions").orElse(new long[0]);
            int[] states = row.getIntArray("States").orElse(new int[0]);
            if (uuid.isEmpty() || positions.length > MAX_CELLS - totalCells || states.length != 2 * positions.length) continue;
            var palette = row.getListOrEmpty("Palette");
            var decoded = new ArrayList<BlockState>(palette.size());
            for (int p = 0; p < palette.size(); p++) {
                decoded.add(NbtUtils.readBlockState(blocks, palette.getCompoundOrEmpty(p)));
            }
            var changes = new ArrayList<Change>(positions.length);
            Map<Integer, BuildingRecovery.Decoration> decorations;
            try {
                decorations = BuildingRecovery.decodeDecorations(row, positions.length);
            } catch (java.io.IOException ex) {
                continue;
            }
            boolean valid = true;
            for (int p = 0; p < positions.length; p++) {
                int before = states[p * 2];
                int after = states[p * 2 + 1];
                if (before < 0 || after < 0 || before >= decoded.size() || after >= decoded.size()) {
                    valid = false;
                    break;
                }
                var data = decorations.get(p);
                var beforeData = data == null ? null : data.before();
                var afterData = data == null ? null : data.after();
                if (decoded.get(before).hasBlockEntity() != (beforeData != null)
                        || decoded.get(after).hasBlockEntity() != (afterData != null)) {
                    valid = false;
                    break;
                }
                changes.add(new Change(BlockPos.of(positions[p]), decoded.get(before), decoded.get(after), beforeData, afterData));
            }
            long decorationSize = changes.stream().mapToLong(Change::decorationSize).sum();
            if (!valid || totalDecoration + decorationSize > 8 * 1024 * 1024) continue;
            totalDecoration += decorationSize;
            totalCells += changes.size();
            history.entries.put(uuid.get(), new Entry(row.getStringOr("Dimension", ""),
                    List.copyOf(changes), row.getBooleanOr("Reversible", false), row.getBooleanOr("Undone", false)));
        }
        return history;
    }
}
