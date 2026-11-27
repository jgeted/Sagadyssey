package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.worldsim.ChunkTickets;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@EventBusSubscriber(modid = Sagadyssey.MOD_ID)
public final class BuildingPlacementJob {
    private static final Map<MinecraftServer, BuildingPlacementJob> ACTIVE = new HashMap<>();
    private static final int CELLS_PER_TICK = 4096;
    private static final long NANOS_PER_TICK = 4_000_000;
    private static final int CHUNK_WAIT_TICKS = 600;
    private static final int CHUNK_LOOKAHEAD = 8;
    // Native templates are committed together to preserve neighbour and block-entity handling.
    private static final int MAX_TEMPLATE_CHUNKS = 256;

    interface Blocks {
        int size();
        BlockPos position(int index);
        BlockState state(int index);
        default BlockState expected(int index) { return null; }
        default CompoundTag decoration(int index) { return null; }
        default CompoundTag expectedDecoration(int index) { return null; }
        default void checkConflict(BlockPos at, BlockState existing) throws CommandSyntaxException {}
    }

    interface Listener {
        void progress(String message);
        void conflict(int count, BlockPos first);
        void finished(boolean success, String message);
    }

    private record ChunkWork(ChunkPos pos, IntArrayList indices) {}

    private final ServerPlayer player;
    private final ServerLevel level;
    private final Blocks blocks;
    private final BuildingTool.TemplatePlacement template;
    private final boolean replace;
    private final BuildingHistory replayHistory;
    private final BuildingHistory.Entry replayEntry;
    private final boolean redo;
    private final BuildingHistory.Capture history;
    private final Listener listener;
    private List<ChunkWork> chunks;
    private final List<ChunkPos> adjacentChunks;
    private final boolean keepChunks;
    private final Map<Long, Integer> projectedIndices;
    private final BuildingStairs originalStairs;
    private final BuildingStairs plannedStairs;
    private BuildingDecoration.Supports originalSupports;
    private BuildingDecoration.Supports plannedSupports;
    private final boolean requestedRecovery;
    private final Identifier templateId;
    private BuildingRecovery.Capture recoveryCapture;
    private String recoveryLimitation = "";
    private BuildingRecovery recovery;
    private Map<Long, Integer> recoveryIndices = Map.of();
    private BlockPos stairUpdateSource;
    private boolean journalsStairs;
    private boolean journalsHangingSigns;
    private boolean checkHangingOrder;
    private final Set<ChunkPos> leased = new HashSet<>();
    private int chunkIndex;
    private int nextLease;
    private int adjacentChunkIndex;
    private int cellIndex;
    private int processed;
    private int conflicts;
    private BlockPos firstConflict;
    private int changed;
    private int replaced;
    private int elapsed;
    private int loadWait;
    private boolean writing;

    private BuildingPlacementJob(ServerPlayer player, Blocks blocks, BuildingTool.TemplatePlacement template,
                                 boolean replace, BuildingHistory replayHistory, BuildingHistory.Entry entry,
                                 boolean redo, boolean recordRecovery,
                                 BuildingRecovery recovery, Identifier templateId, Listener listener)
            throws CommandSyntaxException {
        this.player = player;
        this.level = player.level();
        this.blocks = blocks;
        this.template = template;
        this.replace = replace;
        this.replayHistory = replayHistory;
        this.replayEntry = entry;
        this.redo = redo;
        this.listener = listener;
        this.templateId = templateId;
        requestedRecovery = recordRecovery;
        this.recovery = recovery;
        recoveryCapture = recordRecovery ? new BuildingRecovery.Capture(blocks.size()) : null;
        boolean hasDecorations = recovery != null && recovery.hasDecorations();
        journalsStairs = recovery != null && recovery.hasStairs();
        journalsHangingSigns = recovery != null && recovery.hasHangingSigns();
        boolean hasPlannedStairs = journalsStairs;
        checkHangingOrder = journalsHangingSigns;
        if (recordRecovery && (template != null || entry != null || blocks instanceof BuildingAssembly)) {
            for (int i = 0; i < blocks.size() && !(hasDecorations && hasPlannedStairs && checkHangingOrder); i++) {
                var planned = blocks.state(i);
                hasDecorations |= BuildingDecoration.supports(planned)
                        || (entry != null && BuildingDecoration.supports(blocks.expected(i)));
                hasPlannedStairs |= StairBlock.isStairs(planned)
                        || (entry != null && StairBlock.isStairs(blocks.expected(i)));
                checkHangingOrder |= BuildingDecoration.hanging(planned)
                        || (entry != null && BuildingDecoration.hanging(blocks.expected(i)));
            }
        }
        boolean usesProjectedNeighbors = template != null || entry != null || hasDecorations || journalsStairs;
        projectedIndices = usesProjectedNeighbors ? new HashMap<>() : Map.of();
        if (usesProjectedNeighbors) {
            for (int i = 0; i < blocks.size(); i++) projectedIndices.put(blocks.position(i).asLong(), i);
        }
        if (journalsStairs || journalsHangingSigns) recoveryIndices = projectedIndices;
        if (journalsHangingSigns) {
            originalSupports = new BuildingDecoration.Supports(level, this::originalState);
            plannedSupports = new BuildingDecoration.Supports(level, this::plannedState);
        }
        originalStairs = new BuildingStairs(level, this::originalState);
        plannedStairs = new BuildingStairs(level, this::plannedState);
        keepChunks = usesProjectedNeighbors;
        chunks = recovery == null ? groupBlocks(blocks, hasDecorations, entry != null) : orderedBlocks(blocks);
        if (keepChunks && chunks.stream().map(ChunkWork::pos).distinct().count() > MAX_TEMPLATE_CHUNKS) {
            throw BuildingTool.error("模板跨越超过 " + MAX_TEMPLATE_CHUNKS + " 个区块，请拆成几个模板放置。");
        }
        adjacentChunks = hasPlannedStairs || hasDecorations ? adjacentChunks() : List.of();
        history = entry != null ? null : new BuildingHistory.Capture(player);
        writing = replace && template == null && !recordRecovery;
    }

    private static List<ChunkWork> groupBlocks(Blocks blocks, boolean decorations, boolean replay) {
        var removed = new LinkedHashMap<ChunkPos, IntArrayList>();
        var ordinary = new LinkedHashMap<ChunkPos, IntArrayList>();
        var installed = new LinkedHashMap<ChunkPos, IntArrayList>();
        for (int i = 0; i < blocks.size(); i++) {
            var group = ordinary;
            if (decorations && BuildingDecoration.supports(blocks.state(i))) group = installed;
            else if (decorations && replay && BuildingDecoration.supports(blocks.expected(i))) group = removed;
            group.computeIfAbsent(new ChunkPos(blocks.position(i)), key -> new IntArrayList()).add(i);
        }
        var result = new ArrayList<ChunkWork>();
        for (var group : List.of(removed, ordinary, installed)) {
            group.forEach((pos, indices) -> result.add(new ChunkWork(pos, indices)));
        }
        return result;
    }

    private static List<ChunkWork> orderedBlocks(Blocks blocks) {
        return orderedBlocks(blocks, null);
    }

    private static List<ChunkWork> orderedBlocks(Blocks blocks, IntArrayList order) {
        // Checkpoints address a prefix of the persisted order, including repeated chunks.
        var result = new ArrayList<ChunkWork>();
        ChunkWork work = null;
        for (int slot = 0; slot < blocks.size(); slot++) {
            int i = order == null ? slot : order.getInt(slot);
            var pos = new ChunkPos(blocks.position(i));
            if (work == null || !work.pos().equals(pos)) {
                work = new ChunkWork(pos, new IntArrayList());
                result.add(work);
            }
            work.indices().add(i);
        }
        return result;
    }

    static boolean active(ServerPlayer player) {
        var job = ACTIVE.get(player.level().getServer());
        return job != null && job.player == player;
    }

    static boolean busy(ServerPlayer player) {
        return ACTIVE.containsKey(player.level().getServer());
    }

    public static boolean preservesStairShape(LevelReader level, BlockPos pos, BlockPos neighbor) {
        if (!(level instanceof ServerLevel serverLevel)) return false;
        var job = ACTIVE.get(serverLevel.getServer());
        return job != null && job.level == serverLevel && job.stairUpdateSource != null
                && (job.stairUpdateSource.equals(neighbor) || job.stairUpdateSource.equals(pos));
    }

    static void start(ServerPlayer player, Blocks blocks, BuildingTool.TemplatePlacement template,
                      boolean replace, Listener listener) throws CommandSyntaxException {
        start(player, blocks, template, replace, false, null, listener);
    }

    static void start(ServerPlayer player, Blocks blocks, BuildingTool.TemplatePlacement template,
                      boolean replace, boolean recordRecovery, Identifier templateId, Listener listener) throws CommandSyntaxException {
        if (busy(player)) throw BuildingTool.error("服务端已有建筑作业，请等当前作业完成。");
        var job = new BuildingPlacementJob(player, blocks, template, replace, null, null, false,
                recordRecovery, null, templateId, listener);
        ACTIVE.put(player.level().getServer(), job);
        listener.progress(replace ? "正在准备覆盖放置…" : "正在检查目标方块…");
    }

    static void resume(ServerPlayer player, Listener listener) throws CommandSyntaxException {
        if (busy(player)) throw BuildingTool.error("服务端已有建筑作业，请等当前作业完成。");
        var recovery = BuildingRecovery.read(player);
        if (recovery == null || recovery.completed()) throw BuildingTool.error("没有待续作的建筑作业。");
        if (!recovery.dimension().equals(player.level().dimension().identifier().toString())) {
            throw BuildingTool.error("请返回作业维度 " + recovery.dimension() + " 再续作。");
        }
        recovery.checkAccess(player);
        var job = new BuildingPlacementJob(player, recovery, null, true, null, null, false, false, recovery, null, listener);
        job.writing = false;
        ACTIVE.put(player.level().getServer(), job);
        listener.progress("正在核对建筑作业的记录和实际方块…");
    }

    static void startReplay(ServerPlayer player, BuildingHistory history, BuildingHistory.Entry entry,
                            boolean redo, Listener listener)
            throws CommandSyntaxException {
        if (busy(player)) throw BuildingTool.error("服务端已有建筑作业，请等当前作业完成。");
        if (entry.changes().size() > BuildingHistory.MAX_REPLAY_BLOCKS) {
            throw BuildingTool.error("该记录超过一次可安全恢复的 " + BuildingHistory.MAX_REPLAY_BLOCKS + " 格。");
        }
        List<BuildingHistory.Change> changes = redo ? entry.changes() : entry.changes().reversed();
        var job = new BuildingPlacementJob(player, new Blocks() {
            @Override public int size() { return changes.size(); }
            @Override public BlockPos position(int index) { return changes.get(index).at(); }
            @Override public BlockState state(int index) {
                var change = changes.get(index);
                return redo ? change.after() : change.before();
            }
            @Override public BlockState expected(int index) {
                var change = changes.get(index);
                return redo ? change.before() : change.after();
            }
            @Override public CompoundTag decoration(int index) {
                var change = changes.get(index);
                return redo ? change.afterData() : change.beforeData();
            }
            @Override public CompoundTag expectedDecoration(int index) {
                var change = changes.get(index);
                return redo ? change.beforeData() : change.afterData();
            }
        }, null, true, history, entry, redo, true, null, null, listener);
        ACTIVE.put(player.level().getServer(), job);
        listener.progress(redo ? "正在检查重做范围…" : "正在检查撤销范围…");
    }

    static void stop(ServerPlayer player) {
        var job = ACTIVE.get(player.level().getServer());
        if (job != null && job.player == player) job.stop("已停止建筑作业。", true);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var job = ACTIVE.get(event.getServer());
        if (job == null) return;
        if (job.player.level() != job.level || job.player.hasDisconnected()
                || !BuildingWandPackets.hasBuildPermission(job.player)) {
            job.stop("玩家离开、切换维度或失去建筑权限，作业已停止。", true);
            return;
        }
        try {
            job.advance();
        } catch (CommandSyntaxException ex) {
            job.stop(ex.getRawMessage().getString());
        } catch (RuntimeException ex) {
            Sagadyssey.LOGGER.error("Building placement stopped", ex);
            job.stop("世界写入发生错误，请检查已处理的位置。");
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        var job = ACTIVE.get(event.getServer());
        if (job != null) job.stop("服务器关闭，建筑作业已停止。", true);
    }

    private void advance() throws CommandSyntaxException {
        if (templateId != null) BuildingTool.checkSharedAccess(player, templateId);
        else if (recovery != null) recovery.checkAccess(player);
        if (++elapsed % 20 == 0) {
            listener.progress((writing ? "正在放置 " : "正在检查 ") + processed + " / " + blocks.size() + " 格"
                    + (loadWait > 0 ? " · 等待区块载入" : ""));
        }
        if (!loadAdjacentChunks()) return;
        if (chunkIndex == chunks.size()) {
            finishPass();
            return;
        }
        long deadline = System.nanoTime() + NANOS_PER_TICK;
        int budget = CELLS_PER_TICK;
        leaseAhead();
        while (chunkIndex < nextLease && budget > 0 && System.nanoTime() < deadline) {
            ChunkWork work = chunks.get(chunkIndex);
            if (!level.getWorldBorder().isWithinBounds(work.pos())) throw BuildingTool.error("目标区块超出世界边界。");
            if (level.getChunkSource().getChunkNow(work.pos().x, work.pos().z) == null) {
                if (++loadWait >= CHUNK_WAIT_TICKS) stop("目标区块载入超时。", true);
                return;
            }
            loadWait = 0;
            while (cellIndex < work.indices().size() && budget > 0) {
                apply(work.indices().getInt(cellIndex++));
                processed++;
                budget--;
                if ((budget & 63) == 0 && System.nanoTime() >= deadline) break;
            }
            if (cellIndex < work.indices().size()) break;
            if (!keepChunks) release(work.pos());
            chunkIndex++;
            cellIndex = 0;
        }
        if (writing && recovery != null && processed - recovery.verified() >= CELLS_PER_TICK) {
            recovery.checkpoint(processed, false, false);
        }
    }

    private void leaseAhead() {
        int limit = Math.min(chunkIndex + CHUNK_LOOKAHEAD, chunks.size());
        while (nextLease < limit) {
            ChunkPos pos = chunks.get(nextLease++).pos();
            lease(pos);
        }
    }

    private List<ChunkPos> adjacentChunks() {
        var neighbors = new HashSet<ChunkPos>();
        for (int i = 0; i < blocks.size(); i++) {
            var at = blocks.position(i);
            var chunk = new ChunkPos(at);
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                var neighbor = new ChunkPos(at.relative(direction, 2));
                if (!neighbor.equals(chunk) && level.getWorldBorder().isWithinBounds(neighbor)) neighbors.add(neighbor);
            }
        }
        return List.copyOf(neighbors);
    }

    private boolean loadAdjacentChunks() {
        if (adjacentChunkIndex == adjacentChunks.size()) return true;
        int end = Math.min(adjacentChunkIndex + CHUNK_LOOKAHEAD, adjacentChunks.size());
        for (int i = adjacentChunkIndex; i < end; i++) lease(adjacentChunks.get(i));
        while (adjacentChunkIndex < end) {
            var pos = adjacentChunks.get(adjacentChunkIndex);
            if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null) {
                if (++loadWait >= CHUNK_WAIT_TICKS) stop("相邻区块载入超时。", true);
                return false;
            }
            loadWait = 0;
            adjacentChunkIndex++;
        }
        return adjacentChunkIndex == adjacentChunks.size();
    }

    private void lease(ChunkPos pos) {
        if (leased.add(pos)) level.getChunkSource().addTicketWithRadius(ticketType(), pos, 0);
    }

    private void apply(int index) throws CommandSyntaxException {
        BlockPos at = blocks.position(index);
        BlockState planned = blocks.state(index);
        BlockState existing = level.getBlockState(at);
        boolean alreadyMatches = existing.equals(planned);
        if (replayEntry != null && recovery == null) {
            if (!matchesReplay(index, at, existing)) throw BuildingTool.error(
                    "方块已被改动，无法安全" + (redo ? "重做：" : "撤销：") + at.toShortString());
            if (recoveryCapture != null) captureCell(index, at, existing, planned);
            return;
        }
        if (recovery != null) {
            if (!level.isInWorldBounds(at) || !level.getWorldBorder().isWithinBounds(at) || !level.mayInteract(player, at)) {
                throw BuildingTool.error("该位置已超出范围或缺少建造权限：" + at.toShortString());
            }
            alreadyMatches = recovery.check(processed, existing,
                    existing.hasBlockEntity() ? BuildingDecoration.snapshot(level, at) : null);
            if (isStair(recovery.expected(processed), planned) && !canJournalStairs(at, recovery.expected(processed), planned)) {
                throw BuildingTool.error("楼梯附近的方块已变化，作业暂停：" + at.toShortString());
            }
        }
        boolean conflict = BuildingTool.conflicts(existing, planned);
        if (conflict) blocks.checkConflict(at, existing);
        if (!writing) {
            if (recovery != null) {
                if (planned.hasBlockEntity() && (journalsHangingSigns ? plannedSupports.distance(at) < 0
                        : !BuildingDecoration.hasSupport(level, at, planned, this::plannedState))) {
                    throw BuildingDecorationOrder.missingAnchor(at);
                }
                if (journalsHangingSigns && !recovery.expected(processed).equals(planned)) {
                    BuildingDecorationOrder.checkOutsideNeighbors(level, at, projectedIndices, this::originalState,
                            originalSupports, plannedSupports);
                }
            }
            if (recoveryCapture != null) captureCell(index, at, existing, planned);
            if (conflict) {
                conflicts++;
                if (firstConflict == null) firstConflict = at;
            }
            return;
        }
        CompoundTag decoration = recovery == null ? null : recovery.targetDecoration(processed);
        if (decoration != null) {
            if (journalsHangingSigns) {
                var current = new BuildingDecoration.Supports(level, pos -> pos.equals(at) ? planned : loadedState(pos));
                if (current.distance(at) < 0) throw BuildingDecorationOrder.missingAnchor(at);
            } else if (!BuildingDecoration.hasSupport(level, at, planned, this::loadedState)) {
                throw BuildingDecorationOrder.missingAnchor(at);
            }
        }
        if (alreadyMatches) return;
        if (conflict && !replace) throw BuildingTool.occupied(at);
        if (recovery != null) recovery.beforeWrite(processed, CELLS_PER_TICK);
        var before = history == null ? null : history.before(at, existing, planned);
        if (!existing.equals(planned)) {
            try {
                // Keep journaled shapes stable while only a prefix of the final layout exists.
                if (journalsStairs) stairUpdateSource = at;
                if (!level.setBlock(at, planned, Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS)) {
                    throw BuildingTool.error("无法写入方块 " + at.toShortString() + "。");
                }
            } finally {
                stairUpdateSource = null;
            }
        }
        if (decoration != null) BuildingDecoration.restore(level, at, decoration);
        if (before != null) history.after(before);
        changed++;
        if (recovery != null && (!level.getBlockState(at).equals(planned) || (decoration != null
                && !decoration.equals(BuildingDecoration.snapshot(level, at))))) {
            throw BuildingTool.error("方块在写入后已变化，无法确认作业进度：" + at.toShortString());
        }
        if (conflict) replaced++;
    }

    private void captureCell(int index, BlockPos at, BlockState before, BlockState after) {
        if (!BuildingTool.canResumeBlock(before)) {
            skipRecovery("现场方块 " + BuiltInRegistries.BLOCK.getKey(before.getBlock()) + " 无法记录");
            return;
        }
        if (!BuildingTool.canResumeBlock(after)) {
            skipRecovery("目标方块 " + BuiltInRegistries.BLOCK.getKey(after.getBlock()) + " 无法记录");
            return;
        }
        if (isStair(before, after) && ((template == null && replayEntry == null) || !canJournalStairs(at, before, after))) {
            skipRecovery("楼梯的邻接状态无法记录");
            return;
        }
        if (after.hasBlockEntity() && !BuildingDecoration.hanging(after)
                && !BuildingDecoration.hasSupport(level, at, after, this::plannedState)) {
            skipRecovery("目标装饰缺少支撑");
            return;
        }
        if (before.hasBlockEntity() && !BuildingDecoration.hanging(before) && replayEntry == null
                && !BuildingDecoration.hasSupport(level, at, before, this::plannedState)) {
            skipRecovery("覆盖会改变现场装饰的支撑");
            return;
        }
        if (before.hasBlockEntity() || after.hasBlockEntity()) {
            try {
                CompoundTag original = before.hasBlockEntity() ? BuildingDecoration.snapshot(level, at) : null;
                CompoundTag target = after.hasBlockEntity()
                        ? replayEntry == null ? BuildingDecoration.planned(level, at, after, blocks.decoration(index))
                        : blocks.decoration(index) : null;
                if (!recoveryCapture.addDecoration(processed, original, target)) {
                    skipRecovery("装饰数据超过日志容量");
                    return;
                }
            } catch (CommandSyntaxException ex) {
                skipRecovery("装饰数据无法安全记录");
                return;
            }
        }
        recoveryCapture.add(processed, at, before, after);
    }

    private void skipRecovery(String reason) {
        recoveryCapture = null;
        recoveryLimitation = reason;
    }

    private BlockState loadedState(BlockPos at) {
        return level.hasChunkAt(at) ? level.getBlockState(at) : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
    }

    private BlockState plannedState(BlockPos at) {
        Integer index = projectedIndices.get(at.asLong());
        return index == null ? loadedState(at) : blocks.state(index);
    }

    private BlockState originalState(BlockPos at) {
        Integer index = recoveryIndices.get(at.asLong());
        return index == null ? loadedState(at) : recovery.expected(index);
    }

    private static boolean isStair(BlockState before, BlockState after) {
        return StairBlock.isStairs(before) || StairBlock.isStairs(after);
    }

    private boolean canJournalStairs(BlockPos at, BlockState before, BlockState after) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            var neighbor = at.relative(direction);
            boolean included = projectedIndices.containsKey(neighbor.asLong());
            if ((!included || recovery == null) && !level.hasChunkAt(neighbor)) return false;
            if (included) continue;
            var outside = loadedState(neighbor);
            if (StairBlock.isStairs(outside)) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (!level.hasChunkAt(neighbor.relative(side))) return false;
                }
                if (!originalStairs.matches(neighbor, outside) || !plannedStairs.matches(neighbor, outside)) return false;
            }
        }
        return originalStairs.matches(at, before) && plannedStairs.matches(at, after);
    }

    private boolean matchesReplay(int index, BlockPos at, BlockState existing) throws CommandSyntaxException {
        return existing.equals(blocks.expected(index)) && (!existing.hasBlockEntity()
                || Objects.equals(blocks.expectedDecoration(index), BuildingDecoration.snapshot(level, at)));
    }

    private void finishPass() throws CommandSyntaxException {
        if (!writing && conflicts > 0 && !replace) {
            close();
            listener.conflict(conflicts, firstConflict);
            return;
        }
        if (!writing && recovery == null && keepChunks && (checkHangingOrder || (recoveryCapture != null
                && recoveryCapture.hasHangingSigns()))) {
            var input = new IntArrayList(blocks.size());
            for (var chunk : chunks) input.addAll(chunk.indices());
            var slots = BuildingDecorationOrder.sort(level, blocks, input, projectedIndices, this::loadedState, this::plannedState);
            var order = new IntArrayList(blocks.size());
            for (int slot : slots) order.add(input.getInt(slot));
            if (recoveryCapture != null) recoveryCapture = recoveryCapture.reordered(slots);
            chunks = orderedBlocks(blocks, order);
        }
        if (replayEntry != null && recoveryCapture == null && recovery == null) {
            // Revalidate the entire edit before writing any inverse changes.
            for (int i = 0; i < blocks.size(); i++) apply(i);
            for (var chunk : chunks) {
                for (int i : chunk.indices()) {
                    BlockPos at = blocks.position(i);
                    var state = blocks.state(i);
                    if (!level.getBlockState(at).equals(state)
                            && !level.setBlock(at, state, Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS)) {
                        throw BuildingTool.error("无法恢复方块 " + at.toShortString() + "。");
                    }
                    var decoration = blocks.decoration(i);
                    if (decoration != null) BuildingDecoration.restore(level, at, decoration);
                    changed++;
                }
            }
            replayHistory.completeReplay(player, replayEntry, redo);
            close();
            listener.finished(true, (redo ? "已重做 " : "已撤销 ") + changed + " 格。" + recoveryNotice());
            return;
        }
        if (!writing && recoveryCapture != null) {
            if (replayEntry != null) {
                for (int i = 0; i < blocks.size(); i++) {
                    BlockPos at = blocks.position(i);
                    if (!matchesReplay(i, at, level.getBlockState(at))) {
                        throw BuildingTool.error("方块在核对后已变化：" + at.toShortString());
                    }
                }
            }
            String replayMode = replayEntry == null ? "" : redo ? "redo" : "undo";
            Identifier shared = templateId != null && BuildingTool.isShared(templateId) ? templateId : null;
            recovery = recoveryCapture.save(player, shared, replayMode);
            journalsStairs = recovery.hasStairs();
            journalsHangingSigns = recovery.hasHangingSigns();
            if (journalsStairs || journalsHangingSigns) {
                recoveryIndices = new HashMap<>();
                for (int i = 0; i < recovery.size(); i++) recoveryIndices.put(recovery.position(i).asLong(), i);
            }
            recoveryCapture = null;
        }
        if (!writing && (template == null || recovery != null)) {
            if (requestedRecovery && recovery == null) {
                listener.progress("正在准备放置。" + recoveryNotice());
            }
            writing = true;
            if (replayEntry != null) {
                // Keep the first execution of undo/redo together after full preflight.
                // A crash during this pass is reconciled from the journal on the next run.
                processed = 0;
                for (var chunk : chunks) {
                    for (int i = 0; i < chunk.indices().size(); i++) {
                        apply(chunk.indices().getInt(i));
                        processed++;
                    }
                }
            } else {
                chunkIndex = 0;
                nextLease = 0;
                processed = 0;
                return;
            }
        }
        if (!writing && template != null) {
            // The world may have changed while later chunks were being checked.
            var before = new ArrayList<BuildingHistory.Snapshot>(blocks.size());
            int overwritten = 0;
            for (int i = 0; i < blocks.size(); i++) {
                BlockPos at = blocks.position(i);
                BlockState state = blocks.state(i);
                BlockState existing = level.getBlockState(at);
                if (BuildingTool.conflicts(existing, state)) {
                    if (!replace) throw BuildingTool.occupied(at);
                    overwritten++;
                }
                before.add(history.before(at, existing, state));
            }
            try {
                template.write(level);
            } finally {
                before.forEach(history::after);
                changed = history.changed();
            }
            replaced = overwritten;
        }
        if (recovery != null) {
            if (journalsHangingSigns) {
                var supports = new BuildingDecoration.Supports(level, this::loadedState);
                for (int i = 0; i < recovery.size(); i++) {
                    var target = recovery.state(i);
                    if (!BuildingDecoration.hanging(target)) continue;
                    var at = recovery.position(i);
                    if (!target.equals(loadedState(at)) || supports.distance(at) < 0) {
                        throw BuildingDecorationOrder.missingAnchor(at);
                    }
                }
            }
            if (journalsStairs) {
                for (int i = 0; i < recovery.size(); i++) {
                    var original = recovery.expected(i);
                    var target = recovery.state(i);
                    if (!isStair(original, target)) continue;
                    var at = recovery.position(i);
                    if (!loadedState(at).equals(target) || !canJournalStairs(at, original, target)) {
                        throw BuildingTool.error("楼梯在放置过程中已变化，作业暂停：" + at.toShortString());
                    }
                }
            }
            recovery.checkpoint(blocks.size(), true, true);
            if (replayEntry == null && !recovery.replay().isEmpty()) BuildingHistory.get(player).completeRecovery(player, recovery);
        }
        if (replayEntry != null) replayHistory.completeReplay(player, replayEntry, redo);
        else if (recovery == null || recovery.replay().isEmpty()) history.finish();
        close();
        String operation = recovery == null ? "" : recovery.replay();
        String verb = operation.equals("undo") ? "已撤销 " : operation.equals("redo") ? "已重做 " : "已放置 ";
        listener.finished(true, verb + changed + " 格" + (replaced > 0 && operation.isEmpty() ? "，其中覆盖 " + replaced + " 格" : "") + "。"
                + recoveryNotice());
    }

    private void stop(String message) {
        stop(message, false);
    }

    private void stop(String message, boolean settleRecovery) {
        if (recovery != null && writing && !recovery.completed()) {
            try {
                recovery.checkpoint(processed, false, settleRecovery);
            } catch (CommandSyntaxException ex) {
                message = ex.getRawMessage().getString();
            }
        }
        if (history != null) history.finish();
        close();
        listener.finished(false, (changed > 0 ? "已放置 " + changed + " 格后停止。" : "") + message
                + (writing || changed > 0 ? recoveryNotice() : ""));
    }

    private String recoveryNotice() {
        return requestedRecovery && recovery == null ? "无续作记录（" + recoveryLimitation + "）。" : "";
    }

    private void close() {
        for (ChunkPos pos : leased) level.getChunkSource().removeTicketWithRadius(ticketType(), pos, 0);
        leased.clear();
        ACTIVE.remove(level.getServer(), this);
    }

    private void release(ChunkPos pos) {
        level.getChunkSource().removeTicketWithRadius(ticketType(), pos, 0);
        leased.remove(pos);
    }

    private static net.minecraft.server.level.TicketType ticketType() {
        return ChunkTickets.kind("building-tool").type().get();
    }
}
