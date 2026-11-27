package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.core.network.NetworkRateLimiter;
import com.jgeted.sagadyssey.registry.ModItems;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.BiConsumer;

/** The server authorizes every preview and is the only writer of world blocks. */
@EventBusSubscriber(modid = Sagadyssey.MOD_ID)
public final class BuildingWandPackets {
    public enum Action { TEMPLATE, SHAPE, SAVE, PLACE, CANCEL, REPLACE, STOP, SELECT, CLEAR_SELECTION,
        SWAP_SELECTION, QUERY, UNDO, REDO, BUILD_ONE, REPLACE_MATERIAL, BIND_SURVIVAL, RECEIPT, FAVORITE,
        SAVE_DRAFT, RESTORE_DRAFT, SWITCH_PROJECTION, DISCARD_PROJECTION, RESUME_BUILD, FORGET_BUILD, ARCHIVE_PAPER,
        UPDATE_SHAPE, DUPLICATE_PROJECTION, SELECT_BUILT, PLACE_ASSEMBLY, REPLACE_ASSEMBLY,
        SAVE_ASSEMBLY, LOAD_ASSEMBLY, SUBMIT_CONSTRUCTION, CONSTRUCTION_STATUS, WITHDRAW_CONSTRUCTION, SELECT_CONSTRUCTION,
        DISMANTLE_CONSTRUCTION }

    public record Request(Action action, int sequence, int ticket, String name, BlockPos position,
                          BlockPos second, int a, int b, int c, int material) implements CustomPacketPayload {
        public static final Type<Request> TYPE = typeOf("building_wand_request");
        static final StreamCodec<ByteBuf, Request> CODEC = codec((buf, r) -> {
            buf.writeEnum(r.action);
            buf.writeVarInt(r.sequence);
            buf.writeVarInt(r.ticket);
            buf.writeUtf(r.name, 128);
            buf.writeBlockPos(r.position);
            buf.writeBlockPos(r.second);
            buf.writeVarInt(r.a);
            buf.writeVarInt(r.b);
            buf.writeVarInt(r.c);
            buf.writeVarInt(r.material);
        }, buf -> new Request(buf.readEnum(Action.class), buf.readVarInt(), buf.readVarInt(), buf.readUtf(128),
                buf.readBlockPos(), buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt()));

        @Override public Type<Request> type() { return TYPE; }
    }

    public record AssemblyPose(int instance, BlockPos anchor, int angle, Mirror mirror) {}

    public record AssemblyLayer(int id, Ghost ghost) {}

    public record AssemblyPreview(int sequence, List<AssemblyLayer> layers) implements CustomPacketPayload {
        public static final Type<AssemblyPreview> TYPE = typeOf("building_assembly_preview");
        static final StreamCodec<ByteBuf, AssemblyPreview> CODEC = codec((buf, packet) -> {
            buf.writeVarInt(packet.sequence());
            buf.writeVarInt(packet.layers().size());
            for (var layer : packet.layers()) {
                buf.writeVarInt(layer.id());
                Ghost.CODEC.encode(buf, layer.ghost());
            }
        }, buf -> {
            int sequence = buf.readVarInt();
            int count = boundedCount(buf, MAX_PROJECTIONS);
            var layers = new ArrayList<AssemblyLayer>(count);
            for (int i = 0; i < count; i++) layers.add(new AssemblyLayer(buf.readVarInt(), Ghost.CODEC.decode(buf)));
            return new AssemblyPreview(sequence, List.copyOf(layers));
        });

        @Override public Type<AssemblyPreview> type() { return TYPE; }
    }

    public record AssemblyRequest(Action action, int sequence, int ticket, List<AssemblyPose> poses,
                                  boolean lastWins, String name, BlockPos origin) implements CustomPacketPayload {
        public static final Type<AssemblyRequest> TYPE = typeOf("building_assembly_request");
        static final StreamCodec<ByteBuf, AssemblyRequest> CODEC = codec((buf, r) -> {
            buf.writeEnum(r.action());
            buf.writeVarInt(r.sequence());
            buf.writeVarInt(r.ticket());
            buf.writeBoolean(r.lastWins());
            buf.writeUtf(r.name(), 64);
            buf.writeBlockPos(r.origin());
            buf.writeVarInt(r.poses().size());
            for (var pose : r.poses()) {
                buf.writeVarInt(pose.instance());
                buf.writeBlockPos(pose.anchor());
                buf.writeVarInt(pose.angle());
                buf.writeEnum(pose.mirror());
            }
        }, buf -> {
            var action = buf.readEnum(Action.class);
            int sequence = buf.readVarInt(), ticket = buf.readVarInt();
            boolean lastWins = buf.readBoolean();
            String name = buf.readUtf(64);
            BlockPos origin = buf.readBlockPos();
            int size = boundedCount(buf, MAX_PROJECTIONS);
            var poses = new ArrayList<AssemblyPose>(size);
            for (int i = 0; i < size; i++) {
                poses.add(new AssemblyPose(buf.readVarInt(), buf.readBlockPos(), buf.readVarInt(), buf.readEnum(Mirror.class)));
            }
            return new AssemblyRequest(action, sequence, ticket, List.copyOf(poses), lastWins, name, origin);
        });

        @Override public Type<AssemblyRequest> type() { return TYPE; }
    }

    public record Library(boolean open, boolean directPlacement, List<String> builtin, List<String> personal, List<String> shared,
                          List<String> favorites, List<String> recent, Map<String, String> paperTitles)
            implements CustomPacketPayload {
        public static final Type<Library> TYPE = typeOf("building_wand_library");
        static final StreamCodec<ByteBuf, Library> CODEC = codec((buf, p) -> {
            buf.writeBoolean(p.open);
            buf.writeBoolean(p.directPlacement);
            writeNames(buf, p.builtin);
            writeNames(buf, p.personal);
            writeNames(buf, p.shared);
            writeNames(buf, p.favorites);
            writeNames(buf, p.recent);
            buf.writeVarInt(p.paperTitles.size());
            p.paperTitles.forEach((id, title) -> {
                buf.writeUtf(id, 32);
                buf.writeUtf(title, 64);
            });
        }, buf -> new Library(buf.readBoolean(), buf.readBoolean(), readNames(buf), readNames(buf), readNames(buf), readNames(buf), readNames(buf),
                readPaperTitles(buf)));

        @Override public Type<Library> type() { return TYPE; }
    }

    public record SelectionUpdate(BlockPos first, BlockPos second) implements CustomPacketPayload {
        public static final Type<SelectionUpdate> TYPE = typeOf("building_wand_selection");
        static final StreamCodec<ByteBuf, SelectionUpdate> CODEC = codec((buf, p) -> {
            buf.writeNullable(p.first, (buffer, pos) -> buffer.writeBlockPos(pos));
            buf.writeNullable(p.second, (buffer, pos) -> buffer.writeBlockPos(pos));
        }, buf -> new SelectionUpdate(buf.readNullable(buffer -> buffer.readBlockPos()),
                buf.readNullable(buffer -> buffer.readBlockPos())));

        @Override public Type<SelectionUpdate> type() { return TYPE; }
    }

    public record Ghost(int sequence, String title, BlockPos sourceOffset, BuildingTool.Preview preview,
                        RestoredPose restoredPose)
            implements CustomPacketPayload {
        public static final Type<Ghost> TYPE = typeOf("building_wand_ghost");
        static final StreamCodec<ByteBuf, Ghost> CODEC = codec((buf, p) -> {
            buf.writeVarInt(p.sequence);
            buf.writeUtf(p.title, 64);
            buf.writeInt(p.sourceOffset.getX());
            buf.writeInt(p.sourceOffset.getY());
            buf.writeInt(p.sourceOffset.getZ());
            buf.writeNullable(p.restoredPose, (buffer, pose) -> {
                buffer.writeBlockPos(pose.anchor());
                buffer.writeVarInt(pose.angle());
                buffer.writeEnum(pose.mirror());
                buffer.writeBoolean(pose.template());
            });
            var size = p.preview.size();
            buf.writeVarInt(size.getX());
            buf.writeVarInt(size.getY());
            buf.writeVarInt(size.getZ());
            buf.writeVarInt(p.preview.totalCells());
            buf.writeVarInt(p.preview.cells().size());
            for (var cell : p.preview.cells()) {
                var at = cell.offset();
                buf.writeVarInt((at.getY() * size.getZ() + at.getZ()) * size.getX() + at.getX());
                buf.writeVarInt(Block.getId(cell.state()));
            }
            buf.writeVarInt(p.preview.materials().size());
            for (var material : p.preview.materials()) {
                buf.writeVarInt(Block.getId(material.block().defaultBlockState()));
                buf.writeVarInt(material.count());
            }
        }, buf -> {
            int sequence = buf.readVarInt();
            String title = buf.readUtf(64);
            var sourceOffset = new BlockPos(buf.readInt(), buf.readInt(), buf.readInt());
            var pose = buf.readNullable(buffer -> new RestoredPose(buffer.readBlockPos(), buffer.readVarInt(),
                    buffer.readEnum(Mirror.class), buffer.readBoolean()));
            int w = buf.readVarInt(), h = buf.readVarInt(), d = buf.readVarInt();
            if (w < 1 || h < 1 || d < 1 || w > BuildingTool.MAX_SPAN
                    || h > BuildingTool.MAX_SPAN || d > BuildingTool.MAX_SPAN) {
                throw new DecoderException("Invalid building dimensions");
            }
            int total = boundedCount(buf, BuildingTool.MAX_SHAPE_BLOCKS);
            int count = boundedCount(buf, BuildingTool.MAX_BLOCKS);
            if (count > total || total > w * h * d) throw new DecoderException("Invalid building cell count");
            var cells = new ArrayList<BuildingTool.Cell>(count);
            for (int i = 0; i < count; i++) {
                int index = buf.readVarInt();
                if (index < 0 || index >= w * h * d) throw new DecoderException("Invalid projection cell");
                var offset = new BlockPos(index % w, index / w / d, index / w % d);
                cells.add(new BuildingTool.Cell(offset, Block.stateById(buf.readVarInt())));
            }
            int materialCount = boundedCount(buf, Math.min(total, BuildingTool.MAX_BLOCKS));
            var materials = new ArrayList<BuildingTool.MaterialCount>(materialCount);
            long materialTotal = 0;
            for (int i = 0; i < materialCount; i++) {
                Block block = Block.stateById(buf.readVarInt()).getBlock();
                int quantity = boundedCount(buf, total);
                materials.add(new BuildingTool.MaterialCount(block, quantity));
                materialTotal += quantity;
            }
            if (materialTotal != total) throw new DecoderException("Invalid building material totals");
            return new Ghost(sequence, title, sourceOffset, new BuildingTool.Preview(new Vec3i(w, h, d), cells, total, materials), pose);
        });

        @Override public Type<Ghost> type() { return TYPE; }
    }

    public record RestoredPose(BlockPos anchor, int angle, Mirror mirror, boolean template) {}

    public record Result(int sequence, Action action, boolean success, String message) implements CustomPacketPayload {
        public static final Type<Result> TYPE = typeOf("building_wand_result");
        static final StreamCodec<ByteBuf, Result> CODEC = codec((buf, p) -> {
            buf.writeVarInt(p.sequence);
            buf.writeEnum(p.action);
            buf.writeBoolean(p.success);
            buf.writeUtf(p.message, 256);
        }, buf -> new Result(buf.readVarInt(), buf.readEnum(Action.class), buf.readBoolean(), buf.readUtf(256)));

        @Override public Type<Result> type() { return TYPE; }
    }

    public record PlacementNotice(int sequence, String progress, int conflicts, BlockPos first)
            implements CustomPacketPayload {
        public static final Type<PlacementNotice> TYPE = typeOf("building_wand_placement_notice");
        static final StreamCodec<ByteBuf, PlacementNotice> CODEC = codec((buf, p) -> {
            buf.writeVarInt(p.sequence);
            buf.writeUtf(p.progress, 256);
            buf.writeVarInt(p.conflicts);
            buf.writeBlockPos(p.first);
        }, buf -> new PlacementNotice(buf.readVarInt(), buf.readUtf(256),
                boundedCount(buf, BuildingTool.MAX_SHAPE_BLOCKS), buf.readBlockPos()));

        @Override public Type<PlacementNotice> type() { return TYPE; }
    }

    private sealed interface Plan permits TemplatePlan, ShapePlan {
        void start(ServerPlayer player, BlockPos anchor, int angle, Mirror mirror, boolean replace,
                   BuildingPlacementJob.Listener listener)
                throws CommandSyntaxException;
        BlockState at(BlockPos offset);
        Vec3i size();
        int cellCount();
        BuildingPlacementJob.Blocks blocks(ServerLevel level, BlockPos at, int angle, Mirror mirror)
                throws CommandSyntaxException;
    }

    private record TemplatePlan(Identifier id, BuildingTool.TemplateSource source, boolean derived) implements Plan {
        @Override public Vec3i size() { return source.template().getSize(); }
        @Override public int cellCount() { return source.cells().size(); }
        @Override public BlockState at(BlockPos offset) {
            return source.cells().stream().filter(cell -> cell.offset().equals(offset))
                    .map(BuildingTool.Cell::state).findFirst().orElse(null);
        }
        public void start(ServerPlayer player, BlockPos anchor, int angle, Mirror mirror, boolean replace,
                          BuildingPlacementJob.Listener listener) throws CommandSyntaxException {
            var placement = BuildingTool.prepare(player.level(), source, anchor, angle, mirror, replace);
            BuildingPlacementJob.start(player, blocks(placement), placement, replace, true, id, listener);
        }
        public BuildingPlacementJob.Blocks blocks(ServerLevel level, BlockPos at, int angle, Mirror mirror)
                throws CommandSyntaxException {
            return blocks(BuildingTool.prepare(level, source, at, angle, mirror, false));
        }
        private BuildingPlacementJob.Blocks blocks(BuildingTool.TemplatePlacement placement) {
            return new BuildingPlacementJob.Blocks() {
                @Override public int size() { return placement.cells().size(); }
                @Override public BlockPos position(int index) {
                    return placement.position(placement.cells().get(index));
                }
                @Override public BlockState state(int index) {
                    return placement.state(placement.cells().get(index));
                }
                @Override public net.minecraft.nbt.CompoundTag decoration(int index) {
                    return placement.cells().get(index).decoration();
                }
            };
        }
    }

    private record ShapePlan(BuildingGeometry.Layout layout, BuildingTool.ShapeSpec spec) implements Plan {
        @Override public Vec3i size() { return layout.size(); }
        @Override public int cellCount() { return layout.cells().size(); }
        @Override public BlockState at(BlockPos offset) {
            var size = layout.size();
            if (offset.getX() < 0 || offset.getY() < 0 || offset.getZ() < 0
                    || offset.getX() >= size.getX() || offset.getY() >= size.getY() || offset.getZ() >= size.getZ()) return null;
            int index = (offset.getY() * size.getZ() + offset.getZ()) * size.getX() + offset.getX();
            return java.util.Arrays.binarySearch(layout.cells().elements(), 0, layout.cells().size(), index) >= 0
                    ? spec.state() : null;
        }
        public void start(ServerPlayer player, BlockPos anchor, int angle, Mirror mirror, boolean replace,
                          BuildingPlacementJob.Listener listener) throws CommandSyntaxException {
            BuildingPlacementJob.start(player, blocks(player.level(), anchor, angle, mirror), null, replace, true, null, listener);
        }
        public BuildingPlacementJob.Blocks blocks(ServerLevel level, BlockPos anchor, int angle, Mirror mirror)
                throws CommandSyntaxException {
            var state = BuildingTool.transformState(spec.state(), mirror, BuildingTool.rotation(angle));
            BuildingTool.validateBounds(level,
                    BuildingTool.footprint(anchor, BuildingTool.rotatedSize(layout.size(), angle)));
            return new BuildingPlacementJob.Blocks() {
                @Override public int size() { return layout.cells().size(); }
                @Override public BlockPos position(int index) {
                    return anchor.offset(BuildingTool.transformOffset(layout.offset(index), layout.size(), angle, mirror));
                }
                @Override public BlockState state(int index) { return state; }
            };
        }
    }

    private record Pending(int id, int ticket, Plan plan) {}
    private static final class Projections {
        final ResourceKey<Level> dimension;
        final Map<Integer, Pending> parked = new LinkedHashMap<>();
        Pending active;
        int lastTicket;
        int nextLoadedId = -1;

        Projections(ResourceKey<Level> dimension) {
            this.dimension = dimension;
        }

        void add(int sequence, Plan plan, boolean replace) throws CommandSyntaxException {
            if (sequence <= 0 || sequence <= lastTicket) throw BuildingTool.error("投影请求已失效，请重新操作。");
            int slots = parked.size() + (active == null || replace ? 0 : 1);
            long cells = plan.cellCount() + (active == null || replace ? 0 : active.plan().cellCount());
            cells += parked.values().stream().mapToLong(entry -> entry.plan().cellCount()).sum();
            if (slots >= MAX_PROJECTIONS || cells > 2L * BuildingTool.MAX_SHAPE_BLOCKS) {
                throw BuildingTool.error("投影已达 8 个实例或总方块预算，请先移除一个投影。");
            }
            if (replace) {
                active = new Pending(active.id(), sequence, plan);
            } else {
                parkActive();
                active = new Pending(sequence, sequence, plan);
            }
            lastTicket = sequence;
        }

        void parkActive() {
            if (active != null) parked.put(active.id(), active);
        }

    }
    private record Warning(int ticket, BlockPos anchor, int angle, Mirror mirror) {}
    private record SurvivalPosition(int ticket, BlockPos anchor, int angle, Mirror mirror) {}
    private record Operation(Request request, Result result, PlacementNotice notice) {}
    private record ProjectionReply(int sequence, CustomPacketPayload payload) {}
    private record AssemblyWarning(int ticket, List<AssemblyPose> poses, boolean lastWins, Map<Long, BlockState> conflicts) {}
    private static final Map<ServerPlayer, Projections> PROJECTIONS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Warning> WARNINGS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Operation> OPERATIONS = new WeakHashMap<>();
    private static final Map<ServerPlayer, ProjectionReply> PROJECTION_REPLIES = new WeakHashMap<>();
    private static final Map<ServerPlayer, SurvivalPosition> SURVIVAL = new WeakHashMap<>();
    private static final Map<ServerPlayer, AssemblyWarning> ASSEMBLY_WARNINGS = new WeakHashMap<>();
    private static final Map<ServerPlayer, AssemblyRequest> ASSEMBLY_REQUESTS = new WeakHashMap<>();
    private static final int MAX_NAMES = 4096;
    public static final int MAX_PROJECTIONS = 8;

    private BuildingWandPackets() {}

    @SubscribeEvent
    public static void dimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PROJECTIONS.remove(player);
            PROJECTION_REPLIES.remove(player);
            clearProjectionChecks(player);
        }
    }

    private static Projections projections(ServerPlayer player) {
        var result = PROJECTIONS.get(player);
        var dimension = player.level().dimension();
        if (result == null || !result.dimension.equals(dimension)) {
            result = new Projections(dimension);
            PROJECTIONS.put(player, result);
            clearProjectionChecks(player);
        }
        return result;
    }

    private static Pending active(ServerPlayer player, int ticket) throws CommandSyntaxException {
        Pending active = projections(player).active;
        if (active == null || active.ticket() != ticket) throw BuildingTool.error("当前投影已变化，请重新选择实例。");
        return active;
    }

    private static void clearProjectionChecks(ServerPlayer player) {
        WARNINGS.remove(player);
        ASSEMBLY_WARNINGS.remove(player);
        SURVIVAL.remove(player);
    }

    public static boolean holding(Player player) {
        return player.getMainHandItem().is(ModItems.BUILDING_WAND.get())
                || player.getOffhandItem().is(ModItems.BUILDING_WAND.get());
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) handle(player, payload);
        }));
        registrar.playToServer(AssemblyRequest.TYPE, AssemblyRequest.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) handleAssembly(player, payload);
        }));
        registrar.playToClient(Library.TYPE, Library.CODEC);
        registrar.playToClient(Ghost.TYPE, Ghost.CODEC);
        registrar.playToClient(Result.TYPE, Result.CODEC);
        registrar.playToClient(PlacementNotice.TYPE, PlacementNotice.CODEC);
        registrar.playToClient(SelectionUpdate.TYPE, SelectionUpdate.CODEC);
        registrar.playToClient(AssemblyPreview.TYPE, AssemblyPreview.CODEC);
    }

    public static void open(ServerPlayer player) {
        if (!canPreview(player)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("请手持工具并使用生存模式，或具备建筑权限的创造模式。"), true);
            return;
        }
        if (NetworkRateLimiter.allow(player, "building_wand_open", 3)) {
            sendSelection(player, BuildingSelection.get(player, player.level()));
            sendLibrary(player, true);
        }
    }

    static void sendSelection(ServerPlayer player, BuildingSelection selection) {
        if (player.connection != null && !player.hasDisconnected()) {
            PacketDistributor.sendToPlayer(player, new SelectionUpdate(selection.first(), selection.second()));
        }
    }

    static boolean canBuild(ServerPlayer player) {
        return holding(player) && hasBuildPermission(player);
    }

    static boolean hasBuildPermission(ServerPlayer player) {
        boolean testWorld = Boolean.getBoolean("sagadyssey.building.testWorld")
                && player.gameMode() == net.minecraft.world.level.GameType.SURVIVAL;
        return (player.isCreative() || testWorld) && MinecraftApi.hasPermission(player.createCommandSourceStack(), 2);
    }

    private static boolean canPreview(ServerPlayer player) {
        return holding(player) && (player.isCreative() ? hasBuildPermission(player)
                : player.gameMode() == net.minecraft.world.level.GameType.SURVIVAL);
    }

    private static void sendLibrary(ServerPlayer player, boolean open) {
        if (player.connection == null || player.hasDisconnected()) return;
        var builtin = BuildingTool.builtin(player.level()).stream().filter(n -> n.length() <= 128).limit(MAX_NAMES).toList();
        var personal = BuildingTool.saved(player, player.level()).stream().limit(MAX_NAMES).toList();
        var shared = BuildingTool.shared(player);
        var accessible = new java.util.HashSet<>(builtin);
        accessible.addAll(personal);
        accessible.addAll(shared);
        var library = BuildingLibrary.get(player);
        var titles = new LinkedHashMap<String, String>();
        for (String id : personal) {
            String title = library.paperTitles().get(id);
            if (title != null) titles.put(id, title);
        }
        PacketDistributor.sendToPlayer(player, new Library(open, hasBuildPermission(player), builtin, personal, shared,
                visibleNames(library.favorites(), accessible), visibleNames(library.recent(), accessible), titles));
    }

    private static List<String> visibleNames(List<Identifier> names, java.util.Set<String> accessible) {
        return names.stream().map(id -> id.getNamespace().equals("minecraft") ? id.getPath() : id.toString())
                .filter(accessible::contains).toList();
    }

    static void handle(ServerPlayer player, Request request) {
        boolean allowed = switch (request.action()) {
            case TEMPLATE, SHAPE, UPDATE_SHAPE, DUPLICATE_PROJECTION, CANCEL, REPLACE_MATERIAL, FAVORITE, BUILD_ONE, BIND_SURVIVAL,
                    SAVE_DRAFT, RESTORE_DRAFT, SWITCH_PROJECTION, DISCARD_PROJECTION, QUERY,
                    SAVE, SELECT, CLEAR_SELECTION, SWAP_SELECTION, CONSTRUCTION_STATUS, WITHDRAW_CONSTRUCTION,
                    SELECT_CONSTRUCTION, DISMANTLE_CONSTRUCTION -> canPreview(player);
            default -> canBuild(player);
        };
        if (!allowed) {
            sendResult(player, request, false, "请手持建筑工具，并确认创造模式和建筑权限。");
            return;
        }
        if (!NetworkRateLimiter.allow(player, "building_wand_" + request.action(), 2)) {
            sendResult(player, request, false, "操作过快，请稍候。");
            return;
        }
        if (request.action() == Action.QUERY) {
            query(player, request.sequence());
            return;
        }
        Operation operation = OPERATIONS.get(player);
        if (isOperation(request.action()) && operation != null && request.sequence() <= operation.request().sequence()) {
            if (operation.request().equals(request)) query(player, request.sequence());
            else sendResult(player, request, false, "请求编号已使用，请重新发起操作。");
            return;
        }
        if (request.action() == Action.STOP) {
            BuildingPlacementJob.stop(player);
            return;
        }
        if (BuildingPlacementJob.active(player)) {
            sendResult(player, request, false, "当前建筑作业仍在执行。");
            return;
        }
        try {
            switch (request.action()) {
                case TEMPLATE -> {
                    var id = Identifier.tryParse(request.name());
                    if (id == null) {
                        sendResult(player, request, false, "无效的建筑名称。");
                        return;
                    }
                    var source = BuildingTool.loadTemplate(player, player.level(), id);
                    setPreview(player, request, new TemplatePlan(id, source, false), source.title(), source.offset(),
                            new BuildingTool.Preview(source.template().getSize(), source.cells()));
                    BuildingLibrary.opened(player, id);
                }
                case SHAPE, UPDATE_SHAPE -> {
                    if (request.action() == Action.UPDATE_SHAPE
                            && !(active(player, request.ticket()).plan() instanceof ShapePlan)) {
                        throw BuildingTool.error("当前投影不是可编辑的几何体。");
                    }
                    var spec = new BuildingTool.ShapeSpec(BuildingTool.Shape.valueOf(request.name()), request.a(),
                            request.b(), request.c(), Block.stateById(request.material()));
                    var size = spec.size();
                    if (size.getY() > player.level().getHeight()) {
                        throw BuildingTool.error("当前维度最多容纳 " + player.level().getHeight() + " 格高的图形。");
                    }
                    var layout = BuildingGeometry.raster(spec.shape(), size, spec.widthOrRadius());
                    setPreview(player, request, new ShapePlan(layout, spec), spec.shape().label(), BlockPos.ZERO,
                            BuildingTool.preview(layout, spec.state()));
                }
                case DUPLICATE_PROJECTION -> {
                    var pending = active(player, request.ticket());
                    var pose = new RestoredPose(request.position(), request.a(), readMirror(request.b()),
                            pending.plan() instanceof TemplatePlan);
                    BuildingTool.rotation(pose.angle());
                    BuildingTool.validateBounds(player.level(), BuildingTool.footprint(pose.anchor(),
                            BuildingTool.rotatedSize(pending.plan().size(), pose.angle())));
                    switch (pending.plan()) {
                        case TemplatePlan plan -> {
                            BuildingTool.checkSharedAccess(player, plan.id());
                            setPreview(player, request, plan, plan.source.title(), plan.source.offset(),
                                    new BuildingTool.Preview(plan.size(), plan.source.cells()), pose);
                        }
                        case ShapePlan plan -> setPreview(player, request, plan, plan.spec.shape().label(), BlockPos.ZERO,
                                BuildingTool.preview(plan.layout, plan.spec.state()), pose);
                    }
                }
                case SAVE -> {
                    String[] names = request.name().split("\\|", 2);
                    String title = names.length == 2 ? names[1] : "";
                    if (title.length() > 64 || title.codePoints().anyMatch(Character::isISOControl)) {
                        throw BuildingTool.error("显示名称最多 64 字，不能包含控制字符。");
                    }
                    var selection = BuildingSelection.get(player, player.level());
                    if (!request.position().equals(selection.first()) || !request.second().equals(selection.second())) {
                        throw BuildingTool.error("选区已改变，请核对 A、B 坐标再写入。");
                    }
                    var area = selection.area();
                    BlueprintWork.checkRecord(player, area);
                    int count = BuildingTool.saveOnPaper(player, player.level(), area, names[0], title);
                    sendResult(player, request, true, "已写成建筑稿纸，共 " + count + " 格。");
                    sendLibrary(player, false);
                }
                case ARCHIVE_PAPER -> {
                    BuildingTool.archiveTemplate(player, request.name());
                    sendResult(player, request, true, "已移除稿纸。输入 /saga build archived 查看归档。");
                    sendLibrary(player, false);
                }
                case PLACE, REPLACE -> place(player, request);
                case BUILD_ONE -> buildOne(player, request);
                case BIND_SURVIVAL -> bindSurvival(player, request);
                case REPLACE_MATERIAL -> {
                    if (!(active(player, request.ticket()).plan() instanceof TemplatePlan plan)) {
                        throw BuildingTool.error("请先载入一个建筑库模板。");
                    }
                    BuildingTool.checkSharedAccess(player, plan.id());
                    var source = BuildingTool.replaceMaterial(player.level(), plan.source(),
                            Block.stateById(request.a()).getBlock(), Block.stateById(request.b()).getBlock());
                    setPreview(player, request, new TemplatePlan(plan.id(), source, true), source.title(), source.offset(),
                            new BuildingTool.Preview(source.template().getSize(), source.cells()));
                }
                case SELECT -> {
                    if (request.a() < 0 || request.a() > 1) throw BuildingTool.error("选点类型无效。");
                    BuildingSelection.set(player, player.level(), request.position(), request.a() == 0);
                    sendResult(player, request, true, "已设置 " + (request.a() == 0 ? "A" : "B") + " 点 "
                            + request.position().toShortString() + "。");
                }
                case SELECT_BUILT -> {
                    BuildingHistory.get(player).selectBuilt(player);
                    sendResult(player, request, true, "已选中上次放置的范围。调整 A、B 点后可写入空白稿纸。");
                }
                case CONSTRUCTION_STATUS, WITHDRAW_CONSTRUCTION ->
                        sendResult(player, request, true, BlueprintWork.latestStatus(player, request.action() == Action.WITHDRAW_CONSTRUCTION));
                case DISMANTLE_CONSTRUCTION ->
                        sendResult(player, request, true, BlueprintWork.requestDismantle(player));
                case SELECT_CONSTRUCTION -> {
                    BlueprintWork.selectLatest(player);
                    sendResult(player, request, true, "已选中竣工范围。可调整 A、B 后写入空白稿纸。");
                }
                case CLEAR_SELECTION -> {
                    BuildingSelection.clear(player);
                    sendResult(player, request, true, "已清空选区。");
                }
                case SWAP_SELECTION -> {
                    BuildingSelection.swap(player);
                    sendResult(player, request, true, "已交换 A、B 点。");
                }
                case UNDO, REDO -> BuildingHistory.get(player).replay(player, request.action() == Action.REDO,
                        listener(player, request, null));
                case RECEIPT -> {
                    var journal = BuildingRecovery.read(player);
                    if (journal != null && !journal.completed()) {
                        sendResult(player, request, true, "建筑作业待核对 · 已记录 " + journal.verified()
                                + "/" + journal.size() + " 格 · " + journal.dimension());
                        break;
                    }
                    var receipt = BuildingHistory.get(player).receipt(player);
                    if (receipt == null) throw BuildingTool.error("没有已保存的建筑作业回执。");
                    sendResult(player, request, receipt.finished() && receipt.success(), receipt.finished()
                            ? receipt.message() + " · " + receipt.dimension()
                            : "上次作业缺少完成记录，请核对 " + receipt.dimension() + " 中的建筑。");
                }
                case RESUME_BUILD -> BuildingPlacementJob.resume(player, listener(player, request, null));
                case FORGET_BUILD -> {
                    BuildingRecovery.forget(player);
                    sendResult(player, request, true, "已放弃续作，已建方块保留。");
                }
                case FAVORITE -> {
                    if (!(active(player, request.ticket()).plan() instanceof TemplatePlan plan))
                        throw BuildingTool.error("请先载入建筑模板。");
                    BuildingTool.checkSharedAccess(player, plan.id());
                    boolean added = BuildingLibrary.toggle(player, plan.id());
                    sendResult(player, request, true, added ? "已加入收藏。" : "已取消收藏。");
                    sendLibrary(player, false);
                }
                case SAVE_DRAFT -> saveDraft(player, request);
                case RESTORE_DRAFT -> restoreDraft(player, request);
                case SWITCH_PROJECTION -> switchProjection(player, request);
                case DISCARD_PROJECTION -> {
                    var session = projections(player);
                    checkActiveTicket(session, request);
                    session.parked.remove(request.a());
                    sendResult(player, request, true, "已移除该投影。");
                }
                case CANCEL -> {
                    active(player, request.ticket());
                    if (request.sequence() <= request.ticket()) throw BuildingTool.error("取消请求已失效。");
                    projections(player).active = null;
                    clearProjectionChecks(player);
                    sendResult(player, request, true, "已移除当前投影。");
                }
                case PLACE_ASSEMBLY, REPLACE_ASSEMBLY, SAVE_ASSEMBLY, LOAD_ASSEMBLY, SUBMIT_CONSTRUCTION ->
                        throw BuildingTool.error("请从手稿的组合或工单入口操作。");
                case STOP, QUERY -> throw new IllegalStateException("Request already handled");
            }
        } catch (CommandSyntaxException ex) {
            sendResult(player, request, false, ex.getRawMessage().getString());
        } catch (IllegalArgumentException ex) {
            sendResult(player, request, false, "建筑或图形参数无效。");
        }
    }

    static void handleAssembly(ServerPlayer player, AssemblyRequest assembly) {
        var action = assembly.action();
        var request = new Request(action, assembly.sequence(), assembly.ticket(), assembly.name(), assembly.origin(),
                BlockPos.ZERO, 0, 0, 0, 0);
        try {
            if (!canPreview(player)) throw BuildingTool.error("请手持建筑手稿。");
            if (!NetworkRateLimiter.allow(player, "building_assembly", 2)) throw BuildingTool.error("操作过快，请稍候。");
            var previous = ASSEMBLY_REQUESTS.get(player);
            if (previous != null && previous.sequence() == assembly.sequence()) {
                if (!previous.equals(assembly)) throw BuildingTool.error("请求编号已经使用。");
                query(player, assembly.sequence());
                return;
            }
            var session = projections(player);
            checkActiveTicket(session, request);
            if (BuildingPlacementJob.active(player)) throw BuildingTool.error("当前建筑作业仍在执行。");
            switch (action) {
                case SAVE_ASSEMBLY -> { saveComposition(player, session, assembly, request); return; }
                case LOAD_ASSEMBLY -> { loadComposition(player, session, assembly); return; }
                case SUBMIT_CONSTRUCTION -> {
                    if (hasBuildPermission(player)) throw BuildingTool.error("创造或测试模式请使用直接放置。");
                    var blocks = assemblyBlocks(player, session, assembly, null);
                    sendResult(player, request, true, BlueprintWork.submit(player, blocks, java.util.UUID.fromString(assembly.name())));
                    return;
                }
                case PLACE_ASSEMBLY, REPLACE_ASSEMBLY -> {
                    if (!canBuild(player)) throw BuildingTool.error("直接放置需要创造模式和建造权限。");
                }
                default -> throw BuildingTool.error("无效的组合操作。");
            }
            boolean replace = action == Action.REPLACE_ASSEMBLY;
            var warning = ASSEMBLY_WARNINGS.remove(player);
            if (replace && (warning == null || warning.ticket() != assembly.ticket()
                    || !warning.poses().equals(assembly.poses()) || warning.lastWins() != assembly.lastWins())) {
                throw BuildingTool.error("组合或位置已变化，请重新检查冲突。");
            }
            var blocks = assemblyBlocks(player, session, assembly, replace ? warning.conflicts() : null);
            ASSEMBLY_REQUESTS.put(player, assembly);
            var delegate = listener(player, request, null, blocks.bounds());
            BuildingPlacementJob.start(player, blocks, null, replace, true, null, new BuildingPlacementJob.Listener() {
                @Override public void progress(String message) { delegate.progress(message); }

                @Override public void conflict(int count, BlockPos first) {
                    ASSEMBLY_WARNINGS.put(player, new AssemblyWarning(assembly.ticket(), assembly.poses(),
                            assembly.lastWins(), Map.copyOf(blocks.conflicts())));
                    delegate.conflict(count, first);
                }

                @Override public void finished(boolean success, String message) {
                    if (success) {
                        var ids = assembly.poses().stream().map(AssemblyPose::instance).toList();
                        session.parked.keySet().removeAll(ids);
                        if (session.active != null && ids.contains(session.active.id())) session.active = null;
                        clearProjectionChecks(player);
                    }
                    delegate.finished(success, "组合 " + assembly.poses().size() + " 件 · " + message);
                }
            });
        } catch (BuildingAssembly.Overlap ex) {
            if (player.connection != null && !player.hasDisconnected()) {
                PacketDistributor.sendToPlayer(player, new PlacementNotice(assembly.sequence(),
                        ex.getRawMessage().getString(), 0, ex.position()));
            }
            sendResult(player, request, false, ex.getRawMessage().getString());
        } catch (CommandSyntaxException ex) {
            sendResult(player, request, false, ex.getRawMessage().getString());
        } catch (IllegalArgumentException ex) {
            sendResult(player, request, false, "组合名称或参数无效。");
        }
    }

    private static void saveComposition(ServerPlayer player, Projections session, AssemblyRequest assembly, Request request)
            throws CommandSyntaxException {
        if (!BuildingTool.validName(assembly.name()) || assembly.poses().isEmpty()) {
            throw BuildingTool.error("请填写组合名称并勾选要保存的实例。");
        }
        var entries = new LinkedHashMap<>(player.getData(BuildingSelection.COMPOSITIONS.get()));
        if (entries.containsKey(assembly.name())) throw BuildingTool.error("该组合名称已存在，请换一个名称另存。");
        if (entries.size() >= 16) throw BuildingTool.error("个人组合最多 16 份。");
        var drafts = new ArrayList<BuildingDraft>();
        for (var pose : assembly.poses()) {
            var plan = instance(session, pose.instance()).plan();
            BuildingTool.rotation(pose.angle());
            BuildingTool.validateBounds(player.level(), BuildingTool.footprint(pose.anchor(),
                    BuildingTool.rotatedSize(plan.size(), pose.angle())));
            drafts.add(toDraft(player, plan, pose.anchor().subtract(assembly.origin()), pose.angle(), pose.mirror()));
        }
        entries.put(assembly.name(), List.copyOf(drafts));
        player.setData(BuildingSelection.COMPOSITIONS.get(), Map.copyOf(entries));
        sendResult(player, request, true, "已保存组合 " + assembly.name() + " · " + drafts.size() + " 件。");
    }

    private record LoadedDraft(Plan plan, BuildingTool.Preview preview, String title, BlockPos offset, RestoredPose pose) {}

    private static void loadComposition(ServerPlayer player, Projections session, AssemblyRequest assembly)
            throws CommandSyntaxException {
        var drafts = player.getData(BuildingSelection.COMPOSITIONS.get()).get(assembly.name());
        if (drafts == null) throw BuildingTool.error("没有同名组合。");
        if (session.parked.size() + (session.active == null ? 0 : 1) + drafts.size() > MAX_PROJECTIONS)
            throw BuildingTool.error("组合加上当前投影超过 8 件，请先移除一些实例。");
        long cells = session.parked.values().stream().mapToLong(entry -> entry.plan().cellCount()).sum()
                + (session.active == null ? 0 : session.active.plan().cellCount());
        var loaded = new ArrayList<LoadedDraft>();
        for (var draft : drafts) {
            var plan = loadDraft(player, draft, assembly.origin().offset(draft.anchor()));
            cells += plan.plan().cellCount();
            if (cells > 2L * BuildingTool.MAX_SHAPE_BLOCKS) throw BuildingTool.error("组合超过当前投影的方块预算。");
            loaded.add(plan);
        }
        var layers = new ArrayList<AssemblyLayer>();
        for (int i = 0; i < loaded.size(); i++) {
            int id = session.nextLoadedId--;
            var row = loaded.get(i);
            session.parkActive();
            session.active = new Pending(id, assembly.sequence(), row.plan());
            var preview = row.preview();
            if (preview.cells().size() > 4096) {
                var sample = new ArrayList<BuildingTool.Cell>();
                int step = Math.ceilDiv(preview.cells().size(), 4096);
                for (int n = 0; n < preview.cells().size(); n += step) sample.add(preview.cells().get(n));
                preview = new BuildingTool.Preview(preview.size(), sample, preview.totalCells(), preview.materials());
            }
            layers.add(new AssemblyLayer(id, new Ghost(assembly.sequence(), row.title(), row.offset(), preview, row.pose())));
        }
        session.lastTicket = assembly.sequence();
        clearProjectionChecks(player);
        var packet = new AssemblyPreview(assembly.sequence(), List.copyOf(layers));
        PROJECTION_REPLIES.put(player, new ProjectionReply(assembly.sequence(), packet));
        if (player.connection != null && !player.hasDisconnected()) PacketDistributor.sendToPlayer(player, packet);
    }

    private static Pending instance(Projections session, int id) throws CommandSyntaxException {
        var pending = session.active != null && session.active.id() == id ? session.active : session.parked.get(id);
        if (pending == null) throw BuildingTool.error("所选投影已失效，请重新选择。");
        return pending;
    }

    private static BuildingAssembly assemblyBlocks(ServerPlayer player, Projections session, AssemblyRequest assembly,
                                                   Map<Long, BlockState> confirmed) throws CommandSyntaxException {
        var parts = new ArrayList<BuildingPlacementJob.Blocks>();
        var seen = new java.util.HashSet<Integer>();
        for (var pose : assembly.poses()) {
            if (!seen.add(pose.instance())) throw BuildingTool.error("组合中有重复实例。");
            var plan = instance(session, pose.instance()).plan();
            if (plan instanceof TemplatePlan template) BuildingTool.checkSharedAccess(player, template.id());
            parts.add(plan.blocks(player.level(), pose.anchor(), pose.angle(), pose.mirror()));
        }
        return BuildingAssembly.combine(parts, assembly.lastWins(), confirmed);
    }

    private static void saveDraft(ServerPlayer player, Request request) throws CommandSyntaxException {
        var pending = active(player, request.ticket());
        if (request.b() < 0 || request.b() >= Mirror.values().length) throw BuildingTool.error("镜像参数无效。");
        var mirror = Mirror.values()[request.b()];
        BuildingTool.rotation(request.a());
        BuildingTool.validateBounds(player.level(), BuildingTool.footprint(request.position(),
                BuildingTool.rotatedSize(pending.plan().size(), request.a())));
        BuildingDraft draft = toDraft(player, pending.plan(), request.position(), request.a(), mirror);
        BuildingDraft.save(player, draft);
        sendResult(player, request, true, "已保存当前维度的投影草稿。");
    }

    private static BuildingDraft toDraft(ServerPlayer player, Plan pending, BlockPos anchor, int angle, Mirror mirror)
            throws CommandSyntaxException {
        return switch (pending) {
            case TemplatePlan plan -> {
                BuildingTool.checkSharedAccess(player, plan.id());
                if (plan.derived()) throw BuildingTool.error("材质已替换的投影只能在本次会话继续使用。");
                yield new BuildingDraft("template", plan.id().toString(), 0, 0, 0, "", plan.source().revision(),
                        anchor, angle, mirror);
            }
            case ShapePlan plan -> {
                var spec = plan.spec();
                String material = net.minecraft.nbt.NbtUtils.writeBlockState(spec.state()).toString();
                yield new BuildingDraft("shape", spec.shape().name(), spec.widthOrRadius(), spec.height(), spec.depth(),
                        material, "", anchor, angle, mirror);
            }
        };
    }

    private static void switchProjection(ServerPlayer player, Request request) throws CommandSyntaxException {
        var session = projections(player);
        checkActiveTicket(session, request);
        var target = session.parked.get(request.a());
        if (target == null) throw BuildingTool.error("该投影已经失效。");
        if (target.plan() instanceof TemplatePlan plan) BuildingTool.checkSharedAccess(player, plan.id());
        session.parkActive();
        session.parked.remove(target.id());
        session.active = new Pending(target.id(), request.sequence(), target.plan());
        session.lastTicket = request.sequence();
        clearProjectionChecks(player);
        sendResult(player, request, true, "已切换活动投影。");
    }

    private static void checkActiveTicket(Projections session, Request request) throws CommandSyntaxException {
        int ticket = session.active == null ? 0 : session.active.ticket();
        if (ticket != request.ticket() || request.sequence() <= session.lastTicket) {
            throw BuildingTool.error("当前投影已变化，请重新选择实例。");
        }
    }

    private static void restoreDraft(ServerPlayer player, Request request) throws CommandSyntaxException {
        var draft = BuildingDraft.get(player);
        if (draft == null) throw BuildingTool.error("当前维度没有保存的投影草稿。");
        var loaded = loadDraft(player, draft, draft.anchor());
        setPreview(player, request, loaded.plan(), loaded.title(), loaded.offset(), loaded.preview(), loaded.pose());
    }

    private static LoadedDraft loadDraft(ServerPlayer player, BuildingDraft draft, BlockPos anchor)
            throws CommandSyntaxException {
        BuildingTool.rotation(draft.angle());
        Plan plan;
        BuildingTool.Preview preview;
        String title;
        BlockPos offset;
        boolean template = draft.type().equals("template");
        if (template) {
            var id = Identifier.parse(draft.name());
            var source = BuildingTool.loadTemplate(player, player.level(), id);
            if (!source.revision().equals(draft.revision())) throw BuildingTool.error("源模板已有改动，请重新选择该模板。");
            plan = new TemplatePlan(id, source, false);
            preview = new BuildingTool.Preview(source.template().getSize(), source.cells());
            title = source.title().isBlank() ? id.getPath() : source.title();
            offset = source.offset();
        } else {
            var state = net.minecraft.nbt.NbtUtils.readBlockState(player.level().holderLookup(net.minecraft.core.registries.Registries.BLOCK),
                    net.minecraft.nbt.TagParser.parseCompoundFully(draft.material()));
            var spec = new BuildingTool.ShapeSpec(BuildingTool.Shape.valueOf(draft.name()), draft.a(), draft.b(), draft.c(), state);
            var layout = spec.layout();
            plan = new ShapePlan(layout, spec);
            preview = BuildingTool.preview(layout, state);
            title = spec.shape().label() + " · 草稿";
            offset = BlockPos.ZERO;
        }
        BuildingTool.validateBounds(player.level(), BuildingTool.footprint(anchor,
                BuildingTool.rotatedSize(plan.size(), draft.angle())));
        return new LoadedDraft(plan, preview, title, offset, new RestoredPose(anchor, draft.angle(), draft.mirror(), template));
    }

    private static void bindSurvival(ServerPlayer player, Request request) throws CommandSyntaxException {
        if (player.isCreative()) {
            throw BuildingTool.error("生存施工投影已经失效。");
        }
        Pending pending = active(player, request.ticket());
        if (pending.plan() instanceof TemplatePlan plan) BuildingTool.checkSharedAccess(player, plan.id());
        BuildingTool.rotation(request.a());
        if (request.b() < 0 || request.b() >= Mirror.values().length) throw BuildingTool.error("镜像参数无效。");
        BuildingTool.validateBounds(player.level(), BuildingTool.footprint(request.position(),
                BuildingTool.rotatedSize(pending.plan().size(), request.a())));
        SURVIVAL.put(player, new SurvivalPosition(request.ticket(), request.position(), request.a(),
                Mirror.values()[request.b()]));
        sendResult(player, request, true, "生存施工位置已锁定。");
    }

    private static void buildOne(ServerPlayer player, Request request) throws CommandSyntaxException {
        var level = player.level();
        if (player.isCreative()) throw BuildingTool.error("生存施工投影已经失效。");
        var pending = active(player, request.ticket());
        if (pending.plan() instanceof TemplatePlan plan) BuildingTool.checkSharedAccess(player, plan.id());
        var at = request.position();
        if (!level.isInWorldBounds(at) || !level.getWorldBorder().isWithinBounds(at) || !level.hasChunkAt(at)
                || !player.isWithinBlockInteractionRange(at, 0) || !player.mayBuild() || !level.mayInteract(player, at)) {
            throw BuildingTool.error("请靠近有建造权限的目标格。");
        }
        var source = pending.plan().at(request.second());
        if (source == null) throw BuildingTool.error("该位置不在蓝图中。");
        var pose = SURVIVAL.get(player);
        if (pose == null || pose.ticket() != pending.ticket() || !at.equals(pose.anchor().offset(
                BuildingTool.transformOffset(request.second(), pending.plan().size(), pose.angle(), pose.mirror())))) {
            throw BuildingTool.error("请先锁定当前施工投影的位置。");
        }
        var state = BuildingTool.transformState(source, pose.mirror(), BuildingTool.rotation(pose.angle()));
        placeSurvivalCell(player, at, state);
        sendResult(player, request, true, "已消耗手持材料并建造一格。");
    }

    static void placeSurvivalCell(ServerPlayer player, BlockPos at, BlockState state) throws CommandSyntaxException {
        var level = player.level();
        // Only simple, single-cell materials have an unambiguous one-item cost.
        BuildingTool.validateMaterial(state);
        if (!state.equals(state.getBlock().defaultBlockState()) || !state.isCollisionShapeFullBlock(level, at)
                || !(state.getBlock().asItem() instanceof net.minecraft.world.item.BlockItem)) {
            throw BuildingTool.error("该材料需按原版方式手动放置。");
        }
        if (!level.getBlockState(at).isAir() || !state.canSurvive(level, at)
                || !level.getEntitiesOfClass(LivingEntity.class, new AABB(at)).isEmpty()) {
            throw BuildingTool.error("目标已被占用。");
        }
        // Survival still uses ordinary Minecraft block placement, including protection events.
        var hand = player.getMainHandItem().is(state.getBlock().asItem()) ? net.minecraft.world.InteractionHand.MAIN_HAND
                : net.minecraft.world.InteractionHand.OFF_HAND;
        var stack = player.getItemInHand(hand);
        if (!stack.is(state.getBlock().asItem())) throw BuildingTool.error("请将对应材料拿在另一只手。");
        var hit = player.pick(player.blockInteractionRange(), 0, false);
        if (!(hit instanceof net.minecraft.world.phys.BlockHitResult block)
                || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK
                || !block.getBlockPos().relative(block.getDirection()).equals(at)
                || !level.mayInteract(player, block.getBlockPos())
                || !new net.minecraft.world.item.context.BlockPlaceContext(player, hand, stack, block)
                        .getClickedPos().equals(at)) {
            throw BuildingTool.error("请瞄准目标格旁的支撑面。");
        }
        var context = new net.minecraft.world.item.context.UseOnContext(player, hand, block);
        var result = stack.useOn(context);
        if (!result.consumesAction() || !level.getBlockState(at).equals(state)) {
            throw BuildingTool.error("原版放置未完成，请核对位置和材料。");
        }
    }

    private static boolean isOperation(Action action) {
        return action == Action.PLACE || action == Action.REPLACE || action == Action.UNDO || action == Action.REDO
                || action == Action.RESUME_BUILD || action == Action.PLACE_ASSEMBLY || action == Action.REPLACE_ASSEMBLY;
    }

    public static boolean changesProjection(Action action) {
        return action == Action.TEMPLATE || action == Action.SHAPE || action == Action.UPDATE_SHAPE
                || action == Action.DUPLICATE_PROJECTION || action == Action.REPLACE_MATERIAL || action == Action.LOAD_ASSEMBLY
                || action == Action.RESTORE_DRAFT || action == Action.SWITCH_PROJECTION
                || action == Action.DISCARD_PROJECTION || action == Action.CANCEL;
    }

    private static void query(ServerPlayer player, int sequence) {
        var reply = PROJECTION_REPLIES.get(player);
        if (reply != null && reply.sequence() == sequence) {
            if (reply.payload() instanceof Ghost ghost) {
                var session = PROJECTIONS.get(player);
                if (session == null || session.active == null || session.active.ticket() != sequence) {
                    PacketDistributor.sendToPlayer(player, new Result(sequence, Action.QUERY, false, "该投影已经失效。"));
                    return;
                }
                try {
                    if (session.active.plan() instanceof TemplatePlan plan) BuildingTool.checkSharedAccess(player, plan.id());
                } catch (CommandSyntaxException ex) {
                    session.active = null;
                    clearProjectionChecks(player);
                    PacketDistributor.sendToPlayer(player, new Result(ghost.sequence(), Action.QUERY, false,
                            ex.getRawMessage().getString()));
                    return;
                }
            }
            PacketDistributor.sendToPlayer(player, reply.payload());
            return;
        }
        var operation = OPERATIONS.get(player);
        if (operation == null || operation.request().sequence() != sequence) {
            PacketDistributor.sendToPlayer(player, new Result(sequence, Action.QUERY, false,
                    "服务端没有这次操作的回执，请核对世界后再重试。"));
            return;
        }
        if (operation.result() != null) PacketDistributor.sendToPlayer(player, operation.result());
        else if (operation.notice() != null) PacketDistributor.sendToPlayer(player, operation.notice());
    }

    private static void place(ServerPlayer player, Request request) throws CommandSyntaxException {
        Pending pending = active(player, request.ticket());
        if (BuildingPlacementJob.busy(player)) throw BuildingTool.error("服务端已有建筑作业，请稍候。");
        if (pending.plan() instanceof TemplatePlan plan) BuildingTool.checkSharedAccess(player, plan.id());
        Mirror mirror = readMirror(request.b());
        var warning = new Warning(pending.ticket(), request.position(), request.a(), mirror);
        boolean replace = request.action() == Action.REPLACE;
        if (replace && !warning.equals(WARNINGS.get(player))) {
            throw BuildingTool.error("位置已变化或冲突尚未检查，请重新检查后放置。");
        }
        WARNINGS.remove(player);
        var area = BuildingTool.footprint(request.position(), BuildingTool.rotatedSize(pending.plan().size(), request.a()));
        pending.plan().start(player, request.position(), request.a(), mirror, replace, listener(player, request, warning, area));
    }

    private static Mirror readMirror(int value) throws CommandSyntaxException {
        if (value < 0 || value >= Mirror.values().length) throw BuildingTool.error("镜像参数无效。");
        return Mirror.values()[value];
    }

    private static BuildingPlacementJob.Listener listener(ServerPlayer player, Request request, Warning warning) {
        return listener(player, request, warning, null);
    }

    private static BuildingPlacementJob.Listener listener(ServerPlayer player, Request request, Warning warning,
                                                           BuildingTool.Area area) {
        var history = BuildingHistory.get(player);
        String dimension = player.level().dimension().identifier().toString();
        return new BuildingPlacementJob.Listener() {
            private boolean started;

            @Override public void progress(String message) {
                if (!started) {
                    history.record(player, request.action(), dimension, message, false, false);
                    started = true;
                }
                var notice = new PlacementNotice(request.sequence(), message, 0, BlockPos.ZERO);
                OPERATIONS.put(player, new Operation(request, null, notice));
                if (player.connection != null && !player.hasDisconnected()) PacketDistributor.sendToPlayer(player, notice);
            }

            @Override public void conflict(int count, BlockPos first) {
                if (warning != null) WARNINGS.put(player, warning);
                history.record(player, request.action(), dimension,
                        "发现 " + count + " 格冲突，首处 " + first.toShortString() + "，等待覆盖确认。", true, false);
                var notice = new PlacementNotice(request.sequence(), "", count, first);
                OPERATIONS.put(player, new Operation(request, null, notice));
                if (player.connection != null && !player.hasDisconnected()) PacketDistributor.sendToPlayer(player, notice);
            }

            @Override public void finished(boolean success, String message) {
                history.record(player, request.action(), dimension, message, true, success);
                if (success && area != null) history.recordArea(player, dimension, area);
                if (success && warning != null) {
                    var session = PROJECTIONS.get(player);
                    if (session != null && session.active != null && session.active.ticket() == request.ticket()) {
                        if (request.c() == 0) session.active = null;
                        clearProjectionChecks(player);
                    }
                }
                var result = new Result(request.sequence(), request.action(), success, message);
                OPERATIONS.put(player, new Operation(request, result, null));
                if (player.connection != null && !player.hasDisconnected()) PacketDistributor.sendToPlayer(player, result);
            }
        };
    }

    private static void setPreview(ServerPlayer player, Request request, Plan plan, String title, BlockPos sourceOffset,
                                   BuildingTool.Preview preview) throws CommandSyntaxException {
        setPreview(player, request, plan, title, sourceOffset, preview, null);
    }

    private static void setPreview(ServerPlayer player, Request request, Plan plan, String title, BlockPos sourceOffset,
                                   BuildingTool.Preview preview, RestoredPose pose) throws CommandSyntaxException {
        projections(player).add(request.sequence(), plan,
                request.action() == Action.REPLACE_MATERIAL || request.action() == Action.UPDATE_SHAPE);
        clearProjectionChecks(player);
        var packet = new Ghost(request.sequence(), BuildingTool.displayTitle(title), sourceOffset, preview, pose);
        PROJECTION_REPLIES.put(player, new ProjectionReply(request.sequence(), packet));
        if (player.connection != null && !player.hasDisconnected()) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    private static void sendResult(ServerPlayer player, Request r, boolean success, String message) {
        var packet = new Result(r.sequence(), r.action(), success, message);
        if (changesProjection(r.action())) PROJECTION_REPLIES.put(player, new ProjectionReply(r.sequence(), packet));
        if (player.connection != null && !player.hasDisconnected()) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    private static void writeNames(FriendlyByteBuf buf, List<String> names) {
        buf.writeVarInt(names.size());
        for (String name : names) buf.writeUtf(name, 128);
    }

    private static List<String> readNames(FriendlyByteBuf buf) {
        int count = boundedCount(buf, MAX_NAMES);
        var names = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) names.add(buf.readUtf(128));
        return names;
    }

    private static Map<String, String> readPaperTitles(FriendlyByteBuf buf) {
        int count = boundedCount(buf, MAX_NAMES);
        var titles = new LinkedHashMap<String, String>();
        for (int i = 0; i < count; i++) titles.put(buf.readUtf(32), buf.readUtf(64));
        return Map.copyOf(titles);
    }

    private static int boundedCount(FriendlyByteBuf buf, int max) {
        int count = buf.readVarInt();
        if (count < 0 || count > max) throw new DecoderException("Invalid building tool list size");
        return count;
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> typeOf(String id) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Sagadyssey.MOD_ID, id));
    }

    private static <T> StreamCodec<ByteBuf, T> codec(BiConsumer<FriendlyByteBuf, T> writer,
                                                      Function<FriendlyByteBuf, T> reader) {
        return StreamCodec.of((buf, data) -> writer.accept(new FriendlyByteBuf(buf), data),
                buf -> reader.apply(new FriendlyByteBuf(buf)));
    }
}
