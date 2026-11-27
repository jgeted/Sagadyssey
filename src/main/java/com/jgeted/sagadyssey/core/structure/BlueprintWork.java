package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.npc.brain.execution.NpcEntityExecutionContext;
import com.jgeted.sagadyssey.npc.brain.execution.NpcExecutionContext;
import com.jgeted.sagadyssey.npc.brain.execution.NpcTaskExecutor;
import com.jgeted.sagadyssey.npc.brain.execution.PlanCancellationReason;
import com.jgeted.sagadyssey.npc.brain.execution.TaskTickResult;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkDiscovery;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.npc.brain.plan.NpcPlan;
import com.jgeted.sagadyssey.npc.brain.plan.NpcPlanKind;
import com.jgeted.sagadyssey.npc.brain.plan.NpcPlanPhase;
import com.jgeted.sagadyssey.npc.brain.plan.NpcPlanPriority;
import com.jgeted.sagadyssey.npc.brain.plan.NpcPlanStatus;
import com.jgeted.sagadyssey.npc.brain.plan.NpcPlanStep;
import com.jgeted.sagadyssey.npc.brain.plan.NpcPlanStepStatus;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.life.NpcSchedulePlanner;
import com.jgeted.sagadyssey.social.logistics.LogisticsData;
import com.jgeted.sagadyssey.social.logistics.WarehouseRecord;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ConsumptionService;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.ExpectedRevision;
import com.jgeted.sagadyssey.worldsim.transfer.TransferEndpoint;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import com.jgeted.sagadyssey.worldsim.transfer.TransferService;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkStorage;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** An explicitly assigned blueprint using the worker's real inventory and task scheduler. */
public final class BlueprintWork extends NbtSavedData {
    private static final String NAME = "sagadyssey_blueprint_work_v1";
    private static final Factory<BlueprintWork> FACTORY = new Factory<>(BlueprintWork::new, BlueprintWork::load);
    private static final Identifier EXECUTOR = Identifier.parse("sagadyssey:blueprint_work");
    private static final int MAX_JOBS = 128;
    private static final int MAX_CELLS = 512;
    private static final int MAX_SITE_CELLS = 4096;
    private static final int MAX_WORLD_CELLS = 65_536;
    private final LinkedHashMap<UUID, CompoundTag> jobs = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, CompoundTag> queued = new LinkedHashMap<>();

    private java.util.stream.Stream<CompoundTag> allJobs() {
        return java.util.stream.Stream.concat(jobs.values().stream(), queued.values().stream());
    }

    static String submit(ServerPlayer player, BuildingAssembly plan, UUID intent) throws CommandSyntaxException {
        var level = player.level();
        var server = level.getServer();
        var owner = CharacterRegistry.currentId(player);
        if (owner == null || !player.isAlive()) throw BuildingTool.error("请先使用有效角色。");
        var data = PersistentDataAccess.getOrCreate(server, FACTORY, NAME);
        for (var job : data.allJobs().toList()) {
            if (job.read("Id", UUIDUtil.CODEC).filter(intent::equals).isPresent()
                    && job.read("Owner", UUIDUtil.CODEC).filter(owner::equals).isPresent()) return describe(job);
        }
        if (plan.size() > MAX_SITE_CELLS) {
            throw BuildingTool.error("此工单最多 " + MAX_SITE_CELLS + " 格。请分阶段提交工程。");
        }
        var area = plan.bounds();
        var settlement = permittedSettlement(player, area);
        var logistics = LogisticsData.get(server);
        var warehouse = logistics.warehouses().stream().filter(row -> row.settlementId().equals(settlement.id()))
                .filter(row -> source(level, row) != null && level.mayInteract(player, row.position()))
                .min(Comparator.comparingDouble(row -> row.position().distSqr(area.min()))).orElse(null);
        var bounds = new AABB(area.min().getX(), area.min().getY(), area.min().getZ(),
                area.max().getX() + 1, area.max().getY() + 1, area.max().getZ() + 1).inflate(48);
        var candidates = new ArrayList<>(level.getEntitiesOfClass(NpcBase.class, bounds,
                npc -> workerAuthorized(player, npc)
                        && (data.jobs.get(npc.getCharacterId()) == null || closed(data.jobs.get(npc.getCharacterId())))));
        candidates.sort(Comparator.comparingDouble(npc -> npc.blockPosition().distSqr(area.min())));
        var order = new ArrayList<Integer>();
        for (int i = 0; i < plan.size(); i++) order.add(i);
        order.sort(Comparator.comparingInt(i -> plan.position(i).getY()));
        var cells = new ListTag();
        for (int index : order) {
            var at = plan.position(index);
            var state = plan.state(index);
            BuildingTool.validateMaterial(state);
            if (plan.decoration(index) != null || !(state.getBlock().asItem() instanceof BlockItem)
                    || state.getBlock() instanceof net.minecraft.world.level.block.DoorBlock
                    || state.getBlock() instanceof net.minecraft.world.level.block.BedBlock
                    || state.getBlock() instanceof net.minecraft.world.level.block.DoublePlantBlock
                    || state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE)
                        && state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE)
                            == net.minecraft.world.level.block.state.properties.SlabType.DOUBLE
                    || !level.mayInteract(player, at)) {
                throw BuildingTool.error("此方块需要成组安装、多个物品或额外装饰数据：" + at.toShortString());
            }
            var row = new CompoundTag();
            row.putLong("At", at.asLong());
            row.put("State", NbtUtils.writeBlockState(state));
            cells.add(row);
        }
        var worker = candidates.stream().filter(npc -> order.stream().allMatch(index -> {
            var at = plan.position(index);
            return FieldworkDiscovery.allowed(npc, at) && npc.isWorkAllowedAt(at);
        })).findFirst().orElse(null);
        int allocated = data.allJobs().mapToInt(job -> job.getListOrEmpty("Cells").size()).sum();
        var old = worker == null ? null : data.jobs.get(worker.getCharacterId());
        if (old != null) allocated -= old.getListOrEmpty("Cells").size();
        if (allocated + plan.size() > MAX_WORLD_CELLS) throw BuildingTool.error("施工工单的总方块预算已满。");
        if (old == null && data.jobs.size() + data.queued.size() >= MAX_JOBS) {
            var stale = data.queued.entrySet().stream().filter(entry -> closed(entry.getValue())).findFirst().orElse(null);
            var oldest = data.jobs.entrySet().stream().filter(entry -> closed(entry.getValue())).findFirst().orElse(null);
            if (stale != null) data.queued.remove(stale.getKey());
            else if (oldest != null) data.jobs.remove(oldest.getKey());
            else throw BuildingTool.error("活动工单数量达到上限。");
        }
        var job = new CompoundTag();
        job.store("Id", UUIDUtil.CODEC, intent);
        job.store("Owner", UUIDUtil.CODEC, owner);
        job.store("Account", UUIDUtil.CODEC, player.getUUID());
        job.store("Settlement", UUIDUtil.CODEC, settlement.id());
        job.putString("Dimension", level.dimension().identifier().toString());
        job.putLong("SubmittedAt", level.getGameTime());
        job.put("Cells", cells);
        job.putLong("Anchor", area.min().asLong());
        job.putLong("End", area.max().asLong());
        var size = area.size();
        job.putString("Size", size.getX() + "×" + size.getY() + "×" + size.getZ());
        job.putString("Pause", worker == null ? "待工人，请让已授权工人的工作区覆盖工地" : "等待工人领料");
        if (warehouse != null) {
            job.store("Warehouse", UUIDUtil.CODEC, warehouse.id());
            job.put("WarehouseOwner", source(level, warehouse).owner().save());
        }
        if (worker == null) data.queued.put(intent, job);
        else {
            job.putString("WorkerName", worker.getName().getString());
            data.jobs.putLast(worker.getCharacterId(), job);
        }
        data.setDirty();
        return describe(job);
    }

    private static boolean workerAuthorized(ServerPlayer player, NpcBase npc) {
        return npc.isAlive() && npc.isOwnedBy(player.getUUID()) && npc.getProfession() == NpcProfession.WORKER
                && npc.hasWorkZone() && npc.getCommand() == NpcCommand.WORK;
    }

    private static com.jgeted.sagadyssey.social.settlement.SettlementRecord permittedSettlement(
            ServerPlayer player, BuildingTool.Area area) throws CommandSyntaxException {
        var level = player.level();
        var settlement = SettlementRegistryData.get(level.getServer()).nearest(level.dimension().identifier().toString(),
                area.min(), 512);
        var owner = CharacterRegistry.currentId(player);
        if (settlement == null || owner == null || !owner.equals(settlement.founderCharacterId())
                || !within(area, settlement.center(), settlement.radius())) {
            throw BuildingTool.error("请在当前角色管理的聚落地块内操作。");
        }
        return settlement;
    }

    private static boolean within(BuildingTool.Area area, BlockPos center, int radius) {
        double x = Math.max(Math.abs(center.getX() - area.min().getX()), Math.abs(center.getX() - area.max().getX()));
        double y = Math.max(Math.abs(center.getY() - area.min().getY()), Math.abs(center.getY() - area.max().getY()));
        double z = Math.max(Math.abs(center.getZ() - area.min().getZ()), Math.abs(center.getZ() - area.max().getZ()));
        return x * x + y * y + z * z <= (double) radius * radius;
    }

    static void checkRecord(ServerPlayer player, BuildingTool.Area area) throws CommandSyntaxException {
        if (BuildingWandPackets.hasBuildPermission(player)) return;
        var size = area.size();
        if ((long) size.getX() * size.getY() * size.getZ() > BuildingTool.MAX_CAPTURE_VOLUME)
            throw BuildingTool.error("取景体积超过当前稿纸容量。");
        BuildingTool.validateArea(player.level(), area);
        permittedSettlement(player, area);
        for (var at : BlockPos.betweenClosed(area.min(), area.max())) {
            if (!player.level().mayInteract(player, at)) throw BuildingTool.error("取景范围中有无权记录的方块。");
        }
    }

    private CompoundTag latest(ServerPlayer player) throws CommandSyntaxException {
        var owner = CharacterRegistry.currentId(player);
        var dimension = player.level().dimension().identifier().toString();
        return allJobs().filter(job -> job.contains("Settlement"))
                .filter(job -> job.getStringOr("Dimension", "").equals(dimension)
                        && job.read("Owner", UUIDUtil.CODEC).filter(id -> id.equals(owner)).isPresent())
                .max(Comparator.comparingLong(job -> job.getLongOr("SubmittedAt", 0)))
                .orElseThrow(() -> BuildingTool.error("当前角色在此维度没有手稿工单。"));
    }

    static String latestStatus(ServerPlayer player, boolean withdraw) throws CommandSyntaxException {
        var data = existing(player.level());
        if (data == null) throw BuildingTool.error("当前没有手稿工单。");
        var job = data.latest(player);
        if (withdraw && !closed(job)) {
            if (job.getBooleanOr("Review", false)) throw BuildingTool.error("请先核对中断的材料或施工回执。");
            if (job.getBooleanOr("Dismantling", false)) {
                job.remove("Dismantling");
                job.putBoolean("Done", false);
                job.putBoolean("Cancelled", true);
            } else if (job.contains("Held") || job.contains("Pickup")) job.putBoolean("CancelRequested", true);
            else job.putBoolean("Cancelled", true);
            job.remove("Retry");
            data.setDirty();
        }
        return describe(job);
    }

    static String requestDismantle(ServerPlayer player) throws CommandSyntaxException {
        var data = existing(player.level());
        if (data == null) throw BuildingTool.error("当前没有手稿工单。");
        var job = data.latest(player);
        if (!closed(job) || job.getBooleanOr("Dismantled", false))
            throw BuildingTool.error("请先等施工结束或撤回完成。");
        var area = siteArea(job);
        permittedSettlement(player, area);
        var cells = job.getListOrEmpty("Cells");
        int cursor = cells.size() - 1;
        while (cursor >= 0 && !cells.getCompoundOrEmpty(cursor).getBooleanOr("Written", false)) cursor--;
        if (cursor < 0) throw BuildingTool.error("工单里没有可核对并拆除的实物。");
        job.putBoolean("Dismantling", true);
        job.putInt("DismantleIndex", cursor);
        job.putString("Pause", "等待工人拆除");
        job.remove("Retry");
        data.setDirty();
        return describe(job);
    }

    private static BuildingTool.Area siteArea(CompoundTag job) {
        return new BuildingTool.Area(BlockPos.of(job.getLongOr("Anchor", 0)), BlockPos.of(job.getLongOr("End", 0)));
    }

    static void selectLatest(ServerPlayer player) throws CommandSyntaxException {
        var data = existing(player.level());
        if (data == null) throw BuildingTool.error("当前没有手稿工单。");
        var job = data.latest(player);
        if (!job.getBooleanOr("Done", false)) throw BuildingTool.error("请在工程竣工后从实物另存。");
        var area = siteArea(job);
        checkRecord(player, area);
        BuildingSelection.setArea(player, area);
    }

    private static String describe(CompoundTag job) {
        String phase = job.getBooleanOr("Dismantled", false) ? "拆除完毕"
                : job.getBooleanOr("Dismantling", false) ? "拆除工单 · " + job.getStringOr("Pause", "拆除中")
                : job.getBooleanOr("Cancelled", false) ? "已撤回，现有实物保留"
                : job.getBooleanOr("CancelRequested", false) ? "撤回中 · " + job.getStringOr("Pause", "归还未用材料")
                : job.getBooleanOr("Done", false) ? "已竣工"
                : job.getBooleanOr("Review", false) ? "材料或施工记录待核对"
                : job.getStringOr("Pause", "施工中");
        String worker = job.getStringOr("WorkerName", "工人");
        if (worker.length() > 28) worker = worker.substring(0, 28);
        return phase + " · " + worker + " · " + job.getIntOr("Next", 0) + "/" + job.getListOrEmpty("Cells").size()
                + " 格 · 已用 " + job.getIntOr("Used", 0) + " · 已领取 " + job.getIntOr("Collected", 0)
                + (job.getIntOr("Returned", 0) == 0 ? "" : " · 已归还 " + job.getIntOr("Returned", 0))
                + (job.getIntOr("Removed", 0) == 0 ? "" : " · 已拆 " + job.getIntOr("Removed", 0))
                + (job.contains("BlockedAt") && !closed(job) ? " · " + BlockPos.of(job.getLongOr("BlockedAt", 0)).toShortString() : "");
    }

    public static int assign(ServerPlayer player, NpcBase npc, Identifier template, BlockPos corner, int angle)
            throws CommandSyntaxException {
        UUID owner = CharacterRegistry.currentId(player);
        if (owner == null || !npc.isAlive() || npc.level() != player.level() || !npc.isOwnedBy(player.getUUID())
                || npc.getProfession() != NpcProfession.WORKER || !npc.hasWorkZone()) {
            throw BuildingTool.error("请选择同维度、已授权且设有工作区的工人。");
        }
        var level = player.level();
        var data = PersistentDataAccess.getOrCreate(level.getServer(), FACTORY, NAME);
        var existing = data.jobs.get(npc.getCharacterId());
        if (existing != null && !closed(existing)) throw BuildingTool.error("该工人已有蓝图工单。");
        if (existing == null && data.jobs.size() >= MAX_JOBS
                && data.jobs.values().stream().noneMatch(BlueprintWork::closed)) throw BuildingTool.error("活动工单数量达到上限。");
        var placement = BuildingTool.prepare(level, BuildingTool.loadTemplate(player, level, template), corner, angle, false);
        if (placement.cells().size() > MAX_CELLS) throw BuildingTool.error("工人蓝图最多 " + MAX_CELLS + " 格。");
        var ordered = new ArrayList<>(placement.cells());
        ordered.sort(Comparator.comparingInt(cell -> placement.position(cell).getY()));
        var cells = new ListTag();
        for (var cell : ordered) {
            BlockPos at = placement.position(cell);
            var state = placement.state(cell);
            BuildingTool.validateMaterial(state);
            if (!(state.getBlock().asItem() instanceof BlockItem) || !state.equals(state.getBlock().defaultBlockState())
                    || !level.hasChunkAt(at) || !state.isCollisionShapeFullBlock(level, at)
                    || !FieldworkDiscovery.allowed(npc, at) || !npc.isWorkAllowedAt(at)
                    || !level.mayInteract(player, at)) {
                throw BuildingTool.error("工单需要工作区内已加载且可合法放置的单格实心方块：" + at.toShortString());
            }
            var row = new CompoundTag();
            row.putLong("At", at.asLong());
            row.put("State", NbtUtils.writeBlockState(state));
            cells.add(row);
        }
        var job = new CompoundTag();
        job.store("Owner", UUIDUtil.CODEC, owner);
        job.store("Account", UUIDUtil.CODEC, player.getUUID());
        job.store("Id", UUIDUtil.CODEC, UUID.randomUUID());
        job.putString("Dimension", level.dimension().identifier().toString());
        job.put("Cells", cells);
        job.putLong("Anchor", corner.asLong());
        var size = placement.area().size();
        job.putString("Size", size.getX() + "×" + size.getY() + "×" + size.getZ());
        if (existing == null && data.jobs.size() >= MAX_JOBS) {
            var oldest = data.jobs.entrySet().stream().filter(entry -> closed(entry.getValue())).findFirst().orElseThrow();
            data.jobs.remove(oldest.getKey());
        }
        data.jobs.put(npc.getCharacterId(), job);
        data.setDirty();
        return cells.size();
    }

    public static String status(ServerPlayer player, NpcBase npc, boolean cancel) throws CommandSyntaxException {
        var data = existing(player.level());
        var job = data == null ? null : data.jobs.get(npc.getCharacterId());
        UUID owner = CharacterRegistry.currentId(player);
        if (job == null || owner == null || !job.read("Owner", UUIDUtil.CODEC).filter(owner::equals).isPresent()) {
            throw BuildingTool.error("没有由当前角色发出的工单。");
        }
        if (cancel && !closed(job)) {
            job.putBoolean("Cancelled", true);
            data.setDirty();
        }
        String phase = job.getBooleanOr("Cancelled", false) ? "已取消"
                : job.getBooleanOr("Done", false) ? "已完工"
                : job.getBooleanOr("Review", false) ? "提交结果待核对"
                : job.getStringOr("Pause", "施工中");
        return phase
                + " · 已核对 " + job.getIntOr("Next", 0) + "/" + job.getListOrEmpty("Cells").size() + " 格"
                + " · 已耗用 " + job.getIntOr("Used", 0) + " 件材料"
                + " · 仓库领取 " + job.getIntOr("Collected", 0) + " 件";
    }

    public static void bindWarehouse(ServerPlayer player, NpcBase npc, UUID warehouseId) throws CommandSyntaxException {
        var level = player.level();
        var data = existing(level);
        var job = data == null ? null : data.jobs.get(npc.getCharacterId());
        UUID owner = CharacterRegistry.currentId(player);
        if (job == null || closed(job) || owner == null || !job.read("Owner", UUIDUtil.CODEC).filter(owner::equals).isPresent()
                || !npc.isOwnedBy(player.getUUID()) || job.contains("Pickup") || job.contains("Held")) {
            throw BuildingTool.error("请选择自己委托且未结案的工单。");
        }
        var warehouse = LogisticsData.get(level.getServer()).warehouse(warehouseId);
        var source = source(level, warehouse);
        if (source == null || !level.mayInteract(player, source.position())) {
            throw BuildingTool.error("请选择同维度内有权利记录的已加载仓库。");
        }
        job.store("Warehouse", UUIDUtil.CODEC, warehouseId);
        job.put("WarehouseOwner", source.owner().save());
        job.remove("Retry");
        job.remove("Pause");
        data.setDirty();
    }

    public static String registerCompletedSite(ServerPlayer player, NpcBase npc, UUID settlementId)
            throws CommandSyntaxException {
        var level = player.level();
        var server = level.getServer();
        var data = existing(level);
        var job = data == null ? null : data.jobs.get(npc.getCharacterId());
        UUID owner = CharacterRegistry.currentId(player);
        if (job == null || owner == null || !job.read("Owner", UUIDUtil.CODEC).filter(owner::equals).isPresent()
                || !job.getBooleanOr("Done", false) || job.getBooleanOr("Review", false)
                || !job.getStringOr("Dimension", "").equals(level.dimension().identifier().toString())) {
            throw BuildingTool.error("当前角色在此维度没有可登记的已完工工单。");
        }
        var registry = SettlementRegistryData.get(server);
        var settlement = registry.byId(settlementId);
        if (settlement == null || !settlement.dimension().equals(level.dimension().identifier().toString())
                || !owner.equals(settlement.founderCharacterId())) {
            throw BuildingTool.error("请由同维度目标聚落的建立者登记该工单。");
        }
        var cells = job.getListOrEmpty("Cells");
        if (cells.isEmpty() || job.getIntOr("Next", 0) != cells.size()) throw BuildingTool.error("工单完工记录不完整。");
        double limit = (double) settlement.radius() * settlement.radius();
        for (int i = 0; i < cells.size(); i++) {
            var row = cells.getCompoundOrEmpty(i);
            var at = BlockPos.of(row.getLongOr("At", 0));
            var state = NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), row.getCompoundOrEmpty("State"));
            if (at.distSqr(settlement.center()) > limit || state.isAir() || !level.hasChunkAt(at)
                    || !level.mayInteract(player, at) || !level.getBlockState(at).equals(state)) {
                throw BuildingTool.error("施工格越界、未载入或现场与蓝图不一致：" + at.toShortString());
            }
        }
        var at = job.contains("Anchor") ? BlockPos.of(job.getLongOr("Anchor", 0))
                : BlockPos.of(cells.getCompoundOrEmpty(0).getLongOr("At", 0));
        if (at.distSqr(settlement.center()) > limit) throw BuildingTool.error("建筑基准点超出聚落范围。");
        String structure = "sagadyssey:blueprint_work/" + job.read("Id", UUIDUtil.CODEC).orElseThrow();
        var previous = registry.buildingAt(settlement.dimension(), at, structure);
        if (previous != null && !settlementId.equals(previous.settlementId())) {
            throw BuildingTool.error("该工单已在其他聚落登记。");
        }
        registry.registerConstructedBuilding(server, settlement.dimension(), at, structure, "construction",
                job.getStringOr("Size", cells.size() + " blocks"), settlementId, level.getGameTime());
        return structure;
    }

    private static FieldworkStorage source(ServerLevel level, WarehouseRecord warehouse) {
        var server = level.getServer();
        if (warehouse == null || !warehouse.dimension().equals(level.dimension().identifier().toString())
                || SettlementRegistryData.get(server).byId(warehouse.settlementId()) == null
                || !level.hasChunkAt(warehouse.position())) return null;
        var context = RightsStateData.get(server).context(warehouse.id());
        if (context == null) return null;
        return new FieldworkStorage(warehouse.dimension(), warehouse.position(), warehouse.id(),
                context.defaultBeneficialOwner(), context.accessPolicy(), TransferIntent.DELIVERY, "blueprint-supply");
    }

    private static BlueprintWork existing(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().get(FACTORY.type(NAME));
    }

    private static boolean closed(CompoundTag job) {
        return !job.getBooleanOr("Dismantling", false)
                && (job.getBooleanOr("Done", false) || job.getBooleanOr("Cancelled", false));
    }

    private static boolean eligible(NpcBase npc, CompoundTag job, ServerLevel level) {
        if (closed(job) || job.getBooleanOr("Review", false) || !npc.isAlive()
                || npc.getCommand() != NpcCommand.WORK || npc.getProfession() != NpcProfession.WORKER
                || !NpcSchedulePlanner.allowsWork(npc)
                || npc.getTarget() != null || !npc.hasWorkZone()
                || !job.getStringOr("Dimension", "").equals(level.dimension().identifier().toString())) return false;
        var player = job.read("Account", UUIDUtil.CODEC).map(level::getPlayerByUUID).orElse(null);
        return player instanceof ServerPlayer serverPlayer
                && job.read("Owner", UUIDUtil.CODEC).filter(id -> id.equals(CharacterRegistry.currentId(serverPlayer))).isPresent()
                && npc.isOwnedBy(serverPlayer.getUUID());
    }

    public static Optional<NpcPlan> choose(NpcBase npc, long now) {
        if (!(npc.level() instanceof ServerLevel level)) return Optional.empty();
        var data = existing(level);
        var job = data == null ? null : data.jobs.get(npc.getCharacterId());
        if (data != null && (job == null || closed(job))) job = data.takeQueued(npc, level);
        if (job == null || job.getLongOr("Retry", 0) > now || !eligible(npc, job, level)) return Optional.empty();
        String id = job.read("Id", UUIDUtil.CODEC).orElseThrow().toString();
        var step = new NpcPlanStep(0, NpcPlanPhase.ACTING, EXECUTOR, Map.of("job", id),
                NpcPlanStepStatus.PENDING, now, "按蓝图施工");
        return Optional.of(new NpcPlan(UUID.randomUUID(), npc.getUUID(), "blueprint:" + id, EXECUTOR,
                NpcPlanKind.COMMITMENT, NpcPlanPriority.NORMAL, NpcPlanStatus.SELECTED, List.of(step),
                0, now, now, now + 10, now + 220, null, "实际耗材施工"));
    }

    private CompoundTag takeQueued(NpcBase npc, ServerLevel level) {
        if (queued.isEmpty() || !npc.isAlive() || npc.getProfession() != NpcProfession.WORKER
                || npc.getCommand() != NpcCommand.WORK || !npc.hasWorkZone()) return null;
        var entries = queued.entrySet().iterator();
        while (entries.hasNext()) {
            var job = entries.next().getValue();
            if (!eligible(npc, job, level)) continue;
            var cells = job.getListOrEmpty("Cells");
            boolean included = true;
            for (int i = 0; i < cells.size(); i++) {
                var at = BlockPos.of(cells.getCompoundOrEmpty(i).getLongOr("At", 0));
                if (!FieldworkDiscovery.allowed(npc, at) || !npc.isWorkAllowedAt(at)) {
                    included = false;
                    break;
                }
            }
            if (!included) continue;
            job.putString("WorkerName", npc.getName().getString());
            job.putString("Pause", "等待工人领料");
            jobs.putLast(npc.getCharacterId(), job);
            entries.remove();
            setDirty();
            return job;
        }
        return null;
    }

    public static final class Task implements NpcTaskExecutor {
        @Override public Identifier id() { return EXECUTOR; }
        @Override public TaskTickResult start(NpcExecutionContext context, NpcPlan plan, NpcPlanStep step) {
            return tick(context, plan, step);
        }
        @Override public TaskTickResult recover(NpcExecutionContext context, NpcPlan plan, NpcPlanStep step) {
            return tick(context, plan, step);
        }
        @Override public void cancel(NpcExecutionContext context, NpcPlan plan, NpcPlanStep step,
                                     PlanCancellationReason reason) {
            if (context instanceof NpcEntityExecutionContext entity) entity.npc().getNavigation().stop();
        }

        @Override public TaskTickResult tick(NpcExecutionContext context, NpcPlan plan, NpcPlanStep step) {
            if (!(context instanceof NpcEntityExecutionContext entity)) return TaskTickResult.failed("工人未载入");
            var npc = entity.npc();
            var level = entity.level();
            var data = existing(level);
            var job = data == null ? null : data.jobs.get(npc.getCharacterId());
            if (job == null || !job.read("Id", UUIDUtil.CODEC).map(UUID::toString)
                    .filter(id -> id.equals(step.params().get("job"))).isPresent()
                    || !eligible(npc, job, level)) {
                npc.getNavigation().stop();
                return TaskTickResult.stepSucceeded("工单暂停");
            }
            return data.work(entity, plan, job);
        }
    }

    private TaskTickResult work(NpcEntityExecutionContext context, NpcPlan plan, CompoundTag job) {
        var npc = context.npc();
        var level = context.level();
        long now = context.gameTime();
        if (job.getBooleanOr("Dismantling", false)) return dismantle(context, job);
        if (job.contains("Pickup")) {
            var id = job.read("Pickup", UUIDUtil.CODEC).orElseThrow();
            var receipt = TransferLedgerData.get(level.getServer()).receipt(id);
            if (receipt == null) {
                job.putBoolean("Review", true);
                return pause(npc, job, npc.blockPosition(), now, "领料中断，原转移回执缺失，请核对库存");
            }
            job.remove("Pickup");
            if (receipt.successful()) {
                job.putInt("Collected", job.getIntOr("Collected", 0) + 1);
                if (job.contains("PickupItem")) job.put("Held", job.getCompoundOrEmpty("PickupItem"));
            }
            job.remove("PickupItem");
            setDirty();
        }
        if (job.contains("ReturnReceipt")) {
            var receipt = job.read("ReturnReceipt", UUIDUtil.CODEC)
                    .map(TransferLedgerData.get(level.getServer())::receipt).orElse(null);
            if (receipt == null) {
                job.putBoolean("Review", true);
                return pause(npc, job, npc.blockPosition(), now, "归还回执缺失，库存待核对");
            }
            job.remove("ReturnReceipt");
            if (receipt.successful()) clearReturned(job);
            setDirty();
        }
        if (job.getBooleanOr("CancelRequested", false)) {
            if (job.contains("Held")) return returnHeld(context, job);
            job.putBoolean("Cancelled", true);
            job.remove("CancelRequested");
            setDirty();
            return TaskTickResult.stepSucceeded("工单已撤回");
        }
        int index = job.getIntOr("Next", 0);
        var cells = job.getListOrEmpty("Cells");
        if (index >= cells.size()) {
            if (job.contains("Held")) return returnHeld(context, job);
            if (job.contains("Settlement")) {
                var registry = SettlementRegistryData.get(level.getServer());
                var settlement = job.read("Settlement", UUIDUtil.CODEC).map(registry::byId).orElse(null);
                if (settlement == null || job.read("Owner", UUIDUtil.CODEC)
                        .filter(id -> id.equals(settlement.founderCharacterId())).isEmpty()) {
                    return pause(npc, job, npc.blockPosition(), now, "聚落施工授权已变化");
                }
                for (int i = 0; i < cells.size(); i++) {
                    var cell = cells.getCompoundOrEmpty(i);
                    var point = BlockPos.of(cell.getLongOr("At", 0));
                    var expect = NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), cell.getCompoundOrEmpty("State"));
                    if (!level.hasChunkAt(point) || !level.getBlockState(point).equals(expect)) {
                        return pause(npc, job, point, now, "竣工核对时有施工格未加载或已经变化");
                    }
                }
                var origin = BlockPos.of(job.getLongOr("Anchor", 0));
                registry.registerConstructedBuilding(level.getServer(), settlement.dimension(), origin,
                        "sagadyssey:blueprint_work/" + job.read("Id", UUIDUtil.CODEC).orElseThrow(),
                        "construction", job.getStringOr("Size", ""), settlement.id(), now);
            }
            job.putBoolean("Done", true);
            job.remove("Pause");
            job.remove("BlockedAt");
            setDirty();
            return TaskTickResult.stepSucceeded("蓝图施工完工");
        }
        var row = cells.getCompoundOrEmpty(index);
        var at = BlockPos.of(row.getLongOr("At", 0));
        var state = NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), row.getCompoundOrEmpty("State"));
        var player = job.read("Account", UUIDUtil.CODEC).map(level::getPlayerByUUID).orElse(null);
        if (now - plan.createdAt() >= 200 || state.isAir() || !level.hasChunkAt(at)
                || !FieldworkDiscovery.allowed(npc, at) || !npc.isWorkAllowedAt(at)
                || !(player instanceof ServerPlayer owner) || !level.mayInteract(owner, at)) {
            return pause(npc, job, at, now, "施工点不可用，工单保留进度");
        }
        if (job.contains("Settlement")) {
            var registry = SettlementRegistryData.get(level.getServer());
            var settlement = job.read("Settlement", UUIDUtil.CODEC).map(registry::byId).orElse(null);
            if (settlement == null || !java.util.Objects.equals(CharacterRegistry.currentId(owner), settlement.founderCharacterId())
                    || at.distSqr(settlement.center()) > (double) settlement.radius() * settlement.radius()) {
                return pause(npc, job, at, now, "聚落施工授权或范围已变化");
            }
        }
        if (level.getBlockState(at).equals(state)) {
            if (job.contains("Held")) return returnHeld(context, job);
            return completed(job, index, false);
        }
        if (!level.getBlockState(at).isAir() || !state.canSurvive(level, at)
                || !level.getWorldBorder().isWithinBounds(at)) {
            return pause(npc, job, at, now, "施工格受阻，保留实际材料");
        }
        var rights = RightsStateData.get(level.getServer());
        var inventory = npc.getPersonalInventory();
        var container = ContainerIds.npcPersonal(npc.getCharacterId());
        var actor = SubjectRef.character(npc.getCharacterId());
        var item = ItemFingerprint.of(new ItemStack(state.getBlock().asItem()));
        if (job.contains("Held") && !ItemFingerprint.load(job.getCompoundOrEmpty("Held")).equals(item)) {
            return returnHeld(context, job);
        }
        rights.ensureContext(container, "npc:" + npc.getCharacterId() + ":personal", actor, actor, AccessPolicy.PRIVATE);
        if (job.contains("Warehouse") && SupplyFlowService.count(inventory, item) == 0) {
            return pickup(context, job, owner, container, item);
        }
        if (!FieldworkRoutes.closeEnough(npc, at)) {
            if (npc.getNavigation().isDone() || now % 20 == 0) {
                var route = FieldworkRoutes.plan(npc, at, false);
                if (route == null) return pause(npc, job, at, now, "施工点没有可达站位");
                FieldworkRoutes.move(npc, route.stand());
            }
            return TaskTickResult.running("前往施工格");
        }
        npc.getNavigation().stop();
        if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(at)).isEmpty()) {
            return pause(npc, job, at, now, "施工格仍有人");
        }
        var beforeRights = rights.snapshotFor(Set.of(container));
        var beforeItems = new ItemStack[inventory.getContainerSize()];
        for (int slot = 0; slot < beforeItems.length; slot++) beforeItems[slot] = inventory.getItem(slot).copy();
        String token = "blueprint:" + job.read("Id", UUIDUtil.CODEC).orElseThrow() + ":" + index;
        job.putBoolean("Review", true);
        setDirty();
        var payment = new ConsumptionService(rights).consume(container, inventory, actor,
                item, 1, token, now);
        if (!payment.successful()) {
            job.remove("Review");
            return pause(npc, job, at, now, payment.reason());
        }
        int updates = job.contains("Settlement") ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_ALL;
        if (!level.setBlock(at, state, updates) && !level.getBlockState(at).equals(state)) {
            for (int slot = 0; slot < beforeItems.length; slot++) inventory.setItem(slot, beforeItems[slot]);
            inventory.setChanged();
            rights.restore(beforeRights);
            job.remove("Review");
            return pause(npc, job, at, now, "方块未能写入，材料已归还");
        }
        return completed(job, index, true);
    }

    private TaskTickResult dismantle(NpcEntityExecutionContext context, CompoundTag job) {
        var npc = context.npc();
        var level = context.level();
        long now = context.gameTime();
        var registry = SettlementRegistryData.get(level.getServer());
        var settlement = job.read("Settlement", UUIDUtil.CODEC).map(registry::byId).orElse(null);
        if (settlement == null || job.read("Owner", UUIDUtil.CODEC).filter(id -> id.equals(settlement.founderCharacterId())).isEmpty()
                || !within(siteArea(job), settlement.center(), settlement.radius()))
            return pause(npc, job, npc.blockPosition(), now, "聚落拆除授权或范围已变化");
        var cells = job.getListOrEmpty("Cells");
        int index = job.getIntOr("DismantleIndex", -1);
        while (index >= 0 && !cells.getCompoundOrEmpty(index).getBooleanOr("Written", false)) index--;
        if (index < 0) {
            job.remove("Dismantling");
            job.putBoolean("Done", false);
            job.putBoolean("Dismantled", true);
            job.putBoolean("Cancelled", true);
            setDirty();
            return TaskTickResult.stepSucceeded("原工单写入的方块已拆除");
        }
        var cell = cells.getCompoundOrEmpty(index);
        var at = BlockPos.of(cell.getLongOr("At", 0));
        var player = job.read("Account", UUIDUtil.CODEC).map(level::getPlayerByUUID).orElse(null);
        var expected = NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), cell.getCompoundOrEmpty("State"));
        if (!(player instanceof ServerPlayer owner) || !level.hasChunkAt(at) || !level.mayInteract(owner, at)
                || !level.getWorldBorder().isWithinBounds(at) || !FieldworkDiscovery.allowed(npc, at) || !npc.isWorkAllowedAt(at)
                || !level.getBlockState(at).equals(expected))
            return pause(npc, job, at, now, "拆除格未载入、无权操作或已被改动");
        if (!FieldworkRoutes.closeEnough(npc, at)) {
            if (npc.getNavigation().isDone() || now % 20 == 0) {
                var route = FieldworkRoutes.plan(npc, at, false);
                if (route == null) return pause(npc, job, at, now, "拆除点没有可达站位");
                FieldworkRoutes.move(npc, route.stand());
            }
            return TaskTickResult.running("前往拆除位置");
        }
        npc.getNavigation().stop();
        if (!level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE))
            return pause(npc, job, at, now, "该方块暂时无法拆除");
        registry.removeConstructionRecord(settlement.dimension(), siteArea(job).min(),
                "sagadyssey:blueprint_work/" + job.read("Id", UUIDUtil.CODEC).orElseThrow(), settlement.id());
        cell.remove("Written");
        job.putInt("DismantleIndex", index - 1);
        job.putInt("Removed", job.getIntOr("Removed", 0) + 1);
        setDirty();
        return TaskTickResult.stepSucceeded("已拆除一格已核对的原施工方块");
    }

    private TaskTickResult pickup(NpcEntityExecutionContext context, CompoundTag job, ServerPlayer owner,
                                  UUID destination, ItemFingerprint item) {
        var npc = context.npc();
        var level = context.level();
        var server = level.getServer();
        long now = context.gameTime();
        var warehouse = job.read("Warehouse", UUIDUtil.CODEC).map(LogisticsData.get(server)::warehouse).orElse(null);
        var point = source(level, warehouse);
        if (point == null || !point.owner().equals(SubjectRef.load(job.getCompoundOrEmpty("WarehouseOwner")))
                || !level.mayInteract(owner, point.position())) {
            return pause(npc, job, npc.blockPosition(), now, "仓库失效或权限已变化");
        }
        var stock = SupplyFlowService.container(server, point);
        var principal = SubjectRef.character(CharacterRegistry.currentId(owner));
        if (stock == null || SupplyFlowService.available(server, point, principal, item, now) < 1) {
            return pause(npc, job, point.position(), now, "仓库没有委托人有权调拨的可用材料");
        }
        if (!FieldworkRoutes.closeEnough(npc, point.position())) {
            if (npc.getNavigation().isDone() || now % 20 == 0) {
                var route = FieldworkRoutes.plan(npc, point.position(), false);
                if (route == null) return pause(npc, job, point.position(), now, "仓库没有可达站位");
                FieldworkRoutes.move(npc, route.stand());
            }
            return TaskTickResult.running("前往仓库领料");
        }
        npc.getNavigation().stop();
        var rights = RightsStateData.get(server);
        var id = UUID.randomUUID();
        var from = point.containerId();
        var request = new TransferRequest(id, principal, TransferIntent.DELIVERY,
                List.of(new TransferLeg(from, destination, item, 1)),
                List.of(new ExpectedRevision(from, rights.context(from).revision()),
                        new ExpectedRevision(destination, rights.context(destination).revision())),
                "blueprint-supply", now);
        job.store("Pickup", UUIDUtil.CODEC, id);
        if (job.contains("Settlement")) job.put("PickupItem", item.save());
        setDirty();
        var receipt = new TransferService(rights, TransferLedgerData.get(server)).submit(request,
                Map.of(from, new TransferEndpoint(from, stock),
                        destination, new TransferEndpoint(destination, npc.getPersonalInventory())), now);
        job.remove("Pickup");
        job.remove("PickupItem");
        if (!receipt.successful()) return pause(npc, job, point.position(), now, receipt.reason());
        job.putInt("Collected", job.getIntOr("Collected", 0) + 1);
        if (job.contains("Settlement")) job.put("Held", item.save());
        setDirty();
        return TaskTickResult.running("材料已领用，前往施工格");
    }

    private TaskTickResult returnHeld(NpcEntityExecutionContext context, CompoundTag job) {
        var npc = context.npc();
        var level = context.level();
        var server = level.getServer();
        long now = context.gameTime();
        var warehouse = job.read("Warehouse", UUIDUtil.CODEC).map(LogisticsData.get(server)::warehouse).orElse(null);
        var point = source(level, warehouse);
        if (point == null || !point.owner().equals(SubjectRef.load(job.getCompoundOrEmpty("WarehouseOwner"))))
            return pause(npc, job, npc.blockPosition(), now, "原仓库不可用，保留未用材料");
        var stock = SupplyFlowService.container(server, point);
        if (stock == null) return pause(npc, job, point.position(), now, "等待原仓库载入");
        if (!FieldworkRoutes.closeEnough(npc, point.position())) {
            if (npc.getNavigation().isDone() || now % 20 == 0) {
                var route = FieldworkRoutes.plan(npc, point.position(), false);
                if (route == null) return pause(npc, job, point.position(), now, "原仓库没有可达站位");
                FieldworkRoutes.move(npc, route.stand());
            }
            return TaskTickResult.running("携未用材料返回原仓库");
        }
        npc.getNavigation().stop();
        var item = ItemFingerprint.load(job.getCompoundOrEmpty("Held"));
        var from = ContainerIds.npcPersonal(npc.getCharacterId());
        var to = point.containerId();
        var rights = RightsStateData.get(server);
        if (rights.context(from) == null || rights.context(to) == null)
            return pause(npc, job, point.position(), now, "原材料权利记录不可用");
        var id = UUID.randomUUID();
        var request = new TransferRequest(id, SubjectRef.character(npc.getCharacterId()), TransferIntent.DELIVERY,
                List.of(new TransferLeg(from, to, item, 1)),
                List.of(new ExpectedRevision(from, rights.context(from).revision()),
                        new ExpectedRevision(to, rights.context(to).revision())),
                "blueprint-supply-return", now);
        job.store("ReturnReceipt", UUIDUtil.CODEC, id);
        setDirty();
        var receipt = new TransferService(rights, TransferLedgerData.get(server)).submit(request,
                Map.of(from, new TransferEndpoint(from, npc.getPersonalInventory()), to, new TransferEndpoint(to, stock)), now);
        job.remove("ReturnReceipt");
        if (!receipt.successful()) return pause(npc, job, point.position(), now, receipt.reason());
        clearReturned(job);
        setDirty();
        return TaskTickResult.stepSucceeded("未用材料已归还原仓库");
    }

    private static void clearReturned(CompoundTag job) {
        job.remove("Held");
        job.putInt("Returned", job.getIntOr("Returned", 0) + 1);
        job.remove("Pause");
    }

    private TaskTickResult completed(CompoundTag job, int index, boolean consumed) {
        job.putInt("Next", index + 1);
        if (!job.contains("Settlement") && index + 1 == job.getListOrEmpty("Cells").size()) job.putBoolean("Done", true);
        job.remove("Review");
        job.remove("Pause");
        job.remove("BlockedAt");
        if (consumed) {
            if (job.contains("Settlement")) job.getListOrEmpty("Cells").getCompoundOrEmpty(index).putBoolean("Written", true);
            job.remove("Held");
            job.putInt("Used", job.getIntOr("Used", 0) + 1);
        }
        setDirty();
        return TaskTickResult.stepSucceeded(consumed ? "实物施工已结算" : "方块已经符合蓝图");
    }

    private TaskTickResult pause(NpcBase npc, CompoundTag job, BlockPos at, long now, String reason) {
        job.putLong("Retry", now + 100);
        job.putString("Pause", reason);
        job.putLong("BlockedAt", at.asLong());
        setDirty();
        npc.getNavigation().stop();
        npc.reportWorkActivity("蓝图施工暂停", at, reason);
        return TaskTickResult.stepSucceeded(reason);
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var rows = new ListTag();
        jobs.forEach((id, value) -> {
            var row = value.copy();
            row.store("Worker", UUIDUtil.CODEC, id);
            rows.add(row);
        });
        tag.put("Jobs", rows);
        var pending = new ListTag();
        queued.values().forEach(job -> pending.add(job.copy()));
        tag.put("Queued", pending);
        return tag;
    }

    private static BlueprintWork load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new BlueprintWork();
        var rows = tag.getListOrEmpty("Jobs");
        for (int i = 0; i < rows.size() && i < MAX_JOBS; i++) {
            var row = rows.getCompoundOrEmpty(i);
            if (row.getListOrEmpty("Cells").size() > (row.contains("Settlement") ? MAX_SITE_CELLS : MAX_CELLS)) continue;
            row.read("Worker", UUIDUtil.CODEC).ifPresent(id -> data.jobs.put(id, row.copy()));
        }
        var pending = tag.getListOrEmpty("Queued");
        for (int i = 0; i < pending.size() && i + data.jobs.size() < MAX_JOBS; i++) {
            var row = pending.getCompoundOrEmpty(i);
            if (row.getListOrEmpty("Cells").size() > MAX_SITE_CELLS) continue;
            row.read("Id", UUIDUtil.CODEC).ifPresent(id -> data.queued.put(id, row.copy()));
        }
        return data;
    }
}
