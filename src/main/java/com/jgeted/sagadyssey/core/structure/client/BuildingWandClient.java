package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.structure.BuildingTool;
import com.jgeted.sagadyssey.core.structure.BuildingWandPackets;
import com.jgeted.sagadyssey.core.structure.BuildingWandPackets.Action;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;

@EventBusSubscriber(modid = Sagadyssey.MOD_ID, value = Dist.CLIENT)
public final class BuildingWandClient {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(Sagadyssey.MOD_ID, "building"));
    static final KeyMapping ROTATE = new KeyMapping("key.sagadyssey.building_rotate", GLFW.GLFW_KEY_V, CATEGORY);
    static final KeyMapping LOCK = new KeyMapping("key.sagadyssey.building_lock", GLFW.GLFW_KEY_G, CATEGORY);
    static final KeyMapping SELECT_A = new KeyMapping("key.sagadyssey.building_select_a", GLFW.GLFW_KEY_UNKNOWN, CATEGORY);
    static final KeyMapping SELECT_B = new KeyMapping("key.sagadyssey.building_select_b", GLFW.GLFW_KEY_UNKNOWN, CATEGORY);

    private static ClientLevel world;
    private static List<String> builtin = List.of();
    private static List<String> personal = List.of();
    private static List<String> shared = List.of();
    private static List<String> favorites = List.of();
    private static List<String> recent = List.of();
    private static java.util.Map<String, String> paperTitles = java.util.Map.of();
    private static BlockPos first;
    private static BlockPos second;
    private static int sequence;
    private static int waiting;
    private static Action waitingAction;
    private static long requestTick;
    private static int ticket;
    private static int instance;
    private static int switchTarget;
    private static BuildingTool.Preview preview;
    private static BlockPos anchor;
    private static BlockPos sourceOffset = BlockPos.ZERO;
    private static boolean follow;
    private static int angle;
    private static Mirror mirror = Mirror.NONE;
    private static String name = "";
    private static String waitingName = "";
    private static BlockPos waitingCompositionAnchor;
    private static String status = "";
    private static long clientTicks;
    private static int checked;
    private static int localConflicts;
    private static int serverConflicts;
    private static BlockPos firstServerConflict;
    private static boolean unloaded;
    private static BuildingWandScreen panel;
    private static String savingName = "";
    private static boolean keepProjection;
    private static boolean templateProjection;
    private static boolean survivalBound;
    private static boolean directPlacement;
    private static boolean draggingPlacement;
    private static int minLayer;
    private static int maxLayer = BuildingTool.MAX_SPAN;
    private static int opacity = 102;
    private static int displayMode;
    private static Block displayMaterial;
    private static int displayRevision;
    private static final List<BlockPos> markers = new ArrayList<>();
    private static final HashMap<BlockState, BlockState> rotatedStates = new HashMap<>();
    private static final LinkedHashMap<Integer, Projection> parked = new LinkedHashMap<>();
    private static final java.util.LinkedHashSet<Integer> marked = new java.util.LinkedHashSet<>();
    private static final java.util.LinkedHashSet<Integer> group = new java.util.LinkedHashSet<>();
    private static final java.util.HashSet<Integer> removed = new java.util.HashSet<>();
    private static Runnable afterDiscard;
    private static final java.util.Deque<Layout> undoEdits = new java.util.ArrayDeque<>();
    private static final java.util.Deque<Layout> redoEdits = new java.util.ArrayDeque<>();
    private static Layout dragStart;
    private static Layout followStart;
    private static BuildingWandPackets.AssemblyRequest assembly;
    private static boolean assemblyWarning;
    private static BlockPos assemblyMarker;
    private static String constructionSummary = "";
    private static String constructionToken = "";
    private static List<BuildingWandPackets.AssemblyPose> constructionPoses = List.of();
    private static boolean constructionPriority;
    private static final HashMap<Integer, Geometry> geometries = new HashMap<>();
    private static Geometry requestedGeometry;
    private static Geometry restoreGeometry;
    private static boolean restoringGeometry;
    private static Geometry pendingGeometryReplay;
    private static int pendingGeometryId;
    private static long lastGeometryRequest = -100;

    record Geometry(BuildingTool.Shape shape, int a, int b, int c, BlockState material) {}

    private record Layout(java.util.Map<Integer, BuildingWandPackets.AssemblyPose> poses,
                          List<Integer> marked, List<Integer> group, java.util.Set<Integer> removed,
                          java.util.Map<Integer, Geometry> geometries) {}

    record Projection(int id, String name, BuildingTool.Preview preview, BlockPos anchor, BlockPos sourceOffset,
                      int angle, Mirror mirror, int minLayer, int maxLayer, int opacity, int mode,
                      Block material, boolean keep, boolean template) {}

    private BuildingWandClient() {}

    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(ROTATE);
        event.register(LOCK);
        event.register(SELECT_A);
        event.register(SELECT_B);
    }

    public static void registerPackets(RegisterClientPayloadHandlersEvent event) {
        event.register(BuildingWandPackets.Library.TYPE, (packet, context) -> context.enqueueWork(() -> library(packet)));
        event.register(BuildingWandPackets.Ghost.TYPE, (packet, context) -> context.enqueueWork(() -> projection(packet)));
        event.register(BuildingWandPackets.Result.TYPE, (packet, context) -> context.enqueueWork(() -> result(packet)));
        event.register(BuildingWandPackets.PlacementNotice.TYPE,
                (packet, context) -> context.enqueueWork(() -> notice(packet)));
        event.register(BuildingWandPackets.SelectionUpdate.TYPE,
                (packet, context) -> context.enqueueWork(() -> selection(packet)));
        event.register(BuildingWandPackets.AssemblyPreview.TYPE,
                (packet, context) -> context.enqueueWork(() -> assemblyPreview(packet)));
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        syncWorld();
        clientTicks++;
        boolean canUse = mc.player != null && !mc.player.isSpectator() && BuildingWandPackets.holding(mc.player);
        if (!canUse && mc.screen instanceof BuildingWandScreen) mc.setScreen(null);
        if (waiting != 0 && clientTicks - requestTick > 120) {
            if (placing() || BuildingWandPackets.changesProjection(waitingAction)) {
                requestTick = clientTicks;
                status = "正在查询服务端结果…";
                if (canUse) sendControl(Action.QUERY);
            } else {
                waiting = 0;
                waitingAction = null;
                setStatus("服务端响应超时，请再试一次。");
            }
        }
        if (canUse && pendingGeometryReplay != null && waiting == 0 && clientTicks - lastGeometryRequest >= 4) {
            var target = pendingGeometryReplay;
            pendingGeometryReplay = null;
            if (activeId() == pendingGeometryId) restoreGeometry(target);
        }
        while (ROTATE.consumeClick()) if (canUse && preview() != null && mc.screen == null) rotate();
        while (LOCK.consumeClick()) if (canUse && preview() != null && mc.screen == null) toggleFollow();
        if (canUse && preview() != null && follow && mc.screen == null && !busy()) {
            BlockPos target = limitCreativeHeight(aim(true));
            if (!target.equals(anchor)) {
                if (followStart == null) followStart = layout();
                moveAnchor(target);
            }
        } else finishFollowingMove();
        if (canUse && preview() != null && waiting == 0 && !draggingPlacement) scan();
        while (SELECT_A.consumeClick()) if (canUse && mc.screen == null) corner(true);
        while (SELECT_B.consumeClick()) if (canUse && mc.screen == null) corner(false);
        if (canUse && preview != null && mc.screen == null && clientTicks % 30 == 0) showControls();
    }

    private static void syncWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (world == next) return;
        world = next;
        displayMaterial = null;
        panel = null;
        builtin = List.of();
        personal = List.of();
        shared = List.of();
        favorites = List.of();
        recent = List.of();
        paperTitles = java.util.Map.of();
        first = second = null;
        status = "";
        parked.clear();
        removed.clear();
        afterDiscard = null;
        marked.clear();
        group.clear();
        undoEdits.clear();
        redoEdits.clear();
        dragStart = followStart = null;
        assembly = null;
        assemblyWarning = false;
        assemblyMarker = null;
        constructionSummary = "";
        constructionToken = "";
        constructionPoses = List.of();
        waitingCompositionAnchor = null;
        directPlacement = false;
        geometries.clear();
        requestedGeometry = restoreGeometry = null;
        pendingGeometryReplay = null;
        restoringGeometry = false;
        resetProjection();
    }

    private static void library(BuildingWandPackets.Library data) {
        syncWorld();
        directPlacement = data.directPlacement();
        var mc = Minecraft.getInstance();
        if (mc.player == null || !BuildingWandPackets.holding(mc.player)) return;
        builtin = data.builtin();
        personal = data.personal();
        shared = data.shared();
        favorites = data.favorites();
        recent = data.recent();
        paperTitles = data.paperTitles();
        if (data.open() && !(mc.screen instanceof BuildingWandScreen)) {
            finishFollowingMove();
            panel().openBook();
            mc.setScreen(panel());
        } else {
            refreshScreen();
        }
    }

    private static BuildingWandScreen panel() {
        if (panel == null) panel = new BuildingWandScreen();
        return panel;
    }

    private static void selection(BuildingWandPackets.SelectionUpdate data) {
        syncWorld();
        first = data.first();
        second = data.second();
        refreshScreen();
    }

    private static void projection(BuildingWandPackets.Ghost data) {
        syncWorld();
        if (data.sequence() != waiting) return;
        Action requested = waitingAction;
        BlockPos compositionAnchor = requested == Action.TEMPLATE ? waitingCompositionAnchor : null;
        waitingCompositionAnchor = null;
        var before = layout();
        boolean update = requested == Action.REPLACE_MATERIAL || requested == Action.UPDATE_SHAPE;
        var previous = preview;
        if (!update) {
            parkActive();
            instance = data.sequence();
        }
        waiting = 0;
        waitingAction = null;
        ticket = data.sequence();
        preview = data.preview();
        sourceOffset = data.sourceOffset();
        if (!update) {
            anchor = limitCreativeHeight(compositionAnchor == null ? aim(true) : compositionAnchor);
            follow = compositionAnchor == null;
            angle = 0;
            mirror = Mirror.NONE;
            minLayer = 0;
            maxLayer = preview.size().getY() - 1;
            displayMode = 0;
            displayMaterial = null;
            keepProjection = false;
        } else if (displayMaterial != null && preview.materials().stream().noneMatch(entry -> entry.block() == displayMaterial)) {
            displayMaterial = null;
        }
        var restored = data.restoredPose();
        if (restored != null) {
            anchor = restored.anchor();
            angle = restored.angle();
            mirror = restored.mirror();
            follow = false;
        }
        templateProjection = requested == Action.TEMPLATE || requested == Action.REPLACE_MATERIAL
                || (restored != null && restored.template());
        clearCheck();
        constructionToken = "";
        name = data.title().isBlank() ? waitingName : data.title();
        status = "";
        if (compositionAnchor != null) {
            marked.add(instance);
            clearAssemblyWarning();
            status = "已加入组合 · " + name;
            panel().showAddedCompositionPaper();
        } else if (requested == Action.SHAPE || requested == Action.UPDATE_SHAPE) {
            if (requestedGeometry != null) {
                geometries.put(instance, requestedGeometry);
                if (restoringGeometry) panel().restoreShapeFields(requestedGeometry.shape(), requestedGeometry.a(),
                        requestedGeometry.b(), requestedGeometry.c(), requestedGeometry.material());
            }
            requestedGeometry = null;
            if (!restoringGeometry) panel().shapeReady(previous, update);
        } else panel().showPlacement();
        if (!restoringGeometry) remember(before);
        restoringGeometry = false;
        refreshScreen();
        showControls();
    }

    private static void assemblyPreview(BuildingWandPackets.AssemblyPreview data) {
        syncWorld();
        if (waiting != data.sequence() || waitingAction != Action.LOAD_ASSEMBLY || data.layers().isEmpty()) return;
        var before = layout();
        waiting = 0;
        waitingAction = null;
        assembly = null;
        group.clear();
        marked.clear();
        for (var layer : data.layers()) {
            var ghost = layer.ghost();
            var pose = ghost.restoredPose();
            if (pose == null) return;
            parkActive();
            restore(new Projection(layer.id(), ghost.title(), ghost.preview(), pose.anchor(), ghost.sourceOffset(),
                    pose.angle(), pose.mirror(), 0, ghost.preview().size().getY() - 1, 102, 0, null, false, pose.template()),
                    data.sequence());
            marked.add(layer.id());
        }
        if (marked.size() > 1) group.addAll(marked);
        panel().showCompositionPlacement(false);
        remember(before);
        setStatus("已载入组合 " + data.layers().size() + " 件。拖动任一组内实例可整体移动。");
    }

    private static void result(BuildingWandPackets.Result data) {
        syncWorld();
        if (data.sequence() != waiting) return;
        if (waitingAction == Action.TEMPLATE) waitingCompositionAnchor = null;
        waiting = 0;
        waitingAction = null;
        if (data.action() == Action.PLACE_ASSEMBLY || data.action() == Action.REPLACE_ASSEMBLY) {
            if (data.success() && assembly != null) {
                panel().placementCompleted();
                var ids = assembly.poses().stream().map(BuildingWandPackets.AssemblyPose::instance).toList();
                parked.keySet().removeAll(ids);
                marked.removeAll(ids);
                group.removeAll(ids);
                geometries.keySet().removeAll(ids);
                if (ids.contains(instance)) resetProjection();
                undoEdits.clear();
                redoEdits.clear();
            }
            assembly = null;
            assemblyWarning = false;
        }
        if ((data.action() == Action.PLACE || data.action() == Action.REPLACE) && data.success()) {
            panel().placementCompleted();
            if (keepProjection) clearCheck();
            else {
                if (Minecraft.getInstance().screen instanceof BuildingWandScreen screen) screen.finishPlacement();
                resetProjection();
            }
        }
        if (data.success() && panel != null) {
            if (data.action() == Action.UNDO) panel.undoPlacement();
            if (data.action() == Action.REDO) panel.placementCompleted();
        }
        if (data.action() == Action.CANCEL && data.success()) {
            removed.remove(instance);
            geometries.remove(instance);
            resetProjection();
        }
        if (data.action() == Action.SWITCH_PROJECTION && data.success()) {
            var target = parked.remove(switchTarget);
            if (target != null) {
                parkActive();
                restore(target, data.sequence());
                panel().showCompositionPlacement(true);
            }
        }
        if (data.action() == Action.DISCARD_PROJECTION && data.success()) {
            parked.remove(switchTarget);
            marked.remove(switchTarget);
            group.remove(switchTarget);
            removed.remove(switchTarget);
            geometries.remove(switchTarget);
        }
        if (data.action() == Action.SAVE && data.success()) panel().showSaved(savingName);
        if (data.action() == Action.SELECT_BUILT && data.success()) panel().showRecord();
        if (data.action() == Action.SELECT_CONSTRUCTION && data.success()) panel().showRecord();
        if (data.action() == Action.SUBMIT_CONSTRUCTION || data.action() == Action.CONSTRUCTION_STATUS
                || data.action() == Action.WITHDRAW_CONSTRUCTION || data.action() == Action.DISMANTLE_CONSTRUCTION) {
            constructionSummary = data.message();
            if (data.action() == Action.SUBMIT_CONSTRUCTION && data.success()) panel().showWorkOrders();
        }
        if (data.action() == Action.BIND_SURVIVAL && data.success()) survivalBound = true;
        if (!data.success() && (data.action() == Action.SHAPE || data.action() == Action.UPDATE_SHAPE)) {
            requestedGeometry = null;
            if (restoringGeometry) restoringGeometry = false;
            else panel().shapeRejected();
        }
        setStatus(data.message());
        if (data.action() == Action.SWITCH_PROJECTION && restoreGeometry != null) {
            var target = restoreGeometry;
            restoreGeometry = null;
            if (data.success()) restoreGeometry(target);
            return;
        }
        if ((data.action() == Action.DISCARD_PROJECTION || data.action() == Action.CANCEL) && afterDiscard != null) {
            var continuation = afterDiscard;
            afterDiscard = null;
            if (data.success()) continuation.run();
        } else if (preview() == null && data.success() && switch (data.action()) {
            case PLACE, REPLACE, PLACE_ASSEMBLY, REPLACE_ASSEMBLY, CANCEL -> true;
            default -> false;
        }) {
            focusVisible();
        }
    }

    private static void notice(BuildingWandPackets.PlacementNotice data) {
        syncWorld();
        if (data.sequence() != waiting) return;
        requestTick = clientTicks;
        if (data.conflicts() > 0) {
            assemblyWarning = waitingAction == Action.PLACE_ASSEMBLY;
            waiting = 0;
            waitingAction = null;
            if (!assemblyWarning) {
                serverConflicts = data.conflicts();
                firstServerConflict = data.first();
                setStatus("");
            } else {
                assemblyMarker = data.first();
                setStatus("现场 " + data.conflicts() + " 格冲突，首处 " + data.first().toShortString() + "。");
            }
            var mc = Minecraft.getInstance();
            if (mc.screen == null && mc.player != null && BuildingWandPackets.holding(mc.player)) {
                panel().showPlacement();
                mc.setScreen(panel());
            }
        } else {
            if (assembly != null && data.progress().contains("计划重叠")) assemblyMarker = data.first();
            status = data.progress();
            if (Minecraft.getInstance().screen == null && Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.displayClientMessage(Component.literal(status), true);
            }
        }
    }

    static List<String> builtin() { return builtin; }
    static List<String> personal() { return personal; }
    static List<String> shared() { return shared; }
    static List<String> favorites() { return favorites; }
    static List<String> recent() { return recent; }
    static String paperTitle(String id) { return paperTitles.get(id); }
    static BlockPos first() { return first; }
    static BlockPos second() { return second; }
    static BuildingTool.Preview preview() { return removed.contains(instance) ? null : preview; }
    static Geometry activeGeometry() { return geometries.get(activeId()); }
    static boolean canRequestShape() { return !busy() && clientTicks - lastGeometryRequest >= 4; }
    static BlockPos anchor() { return anchor; }
    static BlockPos sourceOffset() { return sourceOffset; }
    static int angle() { return angle; }
    static Mirror mirror() { return mirror; }
    static String name() { return name; }
    static List<Projection> parked() { return parked.values().stream().filter(p -> !removed.contains(p.id())).toList(); }
    static int activeId() { return preview() == null ? 0 : instance; }
    static boolean marked(int id) { return marked.contains(id); }
    static boolean grouped(int id) { return group.contains(id); }
    static boolean hasGroup() { return !group.isEmpty(); }
    static boolean warnedAssembly() { return assemblyWarning; }
    static BlockPos assemblyMarker() { return assemblyMarker; }
    static void clearAssemblyWarning() {
        assemblyWarning = false;
        assemblyMarker = null;
    }
    static String constructionSummary() { return constructionSummary; }
    static int markedCount() { return marked.size(); }
    static boolean canEditHistory(boolean redo) { return !busy() && !(redo ? redoEdits : undoEdits).isEmpty(); }

    static void mark(int id) {
        if (busy()) return;
        var before = layout();
        if (!marked.remove(id)) marked.add(id);
        assemblyWarning = false;
        remember(before);
        refreshScreen();
    }

    static void groupMarked() {
        if (busy()) return;
        var before = layout();
        if (group.isEmpty()) {
            if (marked.size() < 2) return;
            group.addAll(marked);
        } else group.clear();
        remember(before);
        refreshScreen();
    }

    private static Layout layout() {
        var poses = new LinkedHashMap<Integer, BuildingWandPackets.AssemblyPose>();
        for (var p : parked.values()) {
            poses.put(p.id(), new BuildingWandPackets.AssemblyPose(p.id(), p.anchor(), p.angle(), p.mirror()));
        }
        if (preview != null && anchor != null) {
            poses.put(instance, new BuildingWandPackets.AssemblyPose(instance, anchor, angle, mirror));
        }
        return new Layout(java.util.Map.copyOf(poses), List.copyOf(marked), List.copyOf(group), java.util.Set.copyOf(removed),
                java.util.Map.copyOf(geometries));
    }

    private static void remember(Layout before) {
        if (before.equals(layout())) return;
        undoEdits.addLast(before);
        if (undoEdits.size() > 24) undoEdits.removeFirst();
        redoEdits.clear();
    }

    private static void finishFollowingMove() {
        if (followStart == null) return;
        remember(followStart);
        followStart = null;
    }

    static void editHistory(boolean redo) {
        var from = redo ? redoEdits : undoEdits;
        if (busy() || from.isEmpty()) return;
        (redo ? undoEdits : redoEdits).addLast(layout());
        var target = from.removeLast();
        target.poses().forEach((id, pose) -> {
            if (id == instance) {
                anchor = pose.anchor();
                angle = pose.angle();
                mirror = pose.mirror();
            } else {
                parked.computeIfPresent(id, (ignored, p) -> move(p, pose.anchor(), pose.angle(), pose.mirror()));
            }
        });
        removed.clear();
        removed.addAll(target.removed());
        layout().poses().keySet().stream().filter(id -> !target.poses().containsKey(id)).forEach(removed::add);
        removed.removeIf(id -> id != instance && !parked.containsKey(id));
        marked.clear();
        target.marked().stream().filter(id -> id == activeId() || parked.containsKey(id)).forEach(marked::add);
        group.clear();
        target.group().stream().filter(id -> id == activeId() || parked.containsKey(id)).forEach(group::add);
        follow = false;
        clearAssemblyWarning();
        clearCheck();
        setStatus(redo ? "已重做投影编辑" : "已撤销投影编辑");
        for (var entry : target.geometries().entrySet()) {
            var id = entry.getKey();
            if (!geometries.containsKey(id) || geometries.get(id).equals(entry.getValue()) || removed.contains(id)) continue;
            if (id == instance) restoreGeometry(entry.getValue());
            else {
                restoreGeometry = entry.getValue();
                switchProjection(id);
            }
            return;
        }
        focusVisible();
    }

    private static void restoreGeometry(Geometry target) {
        if (clientTicks - lastGeometryRequest < 4) {
            pendingGeometryReplay = target;
            pendingGeometryId = activeId();
            return;
        }
        restoringGeometry = true;
        shape(target.shape(), target.a(), target.b(), target.c(), target.material(), true);
    }

    private static Projection move(Projection p, BlockPos at, int turns, Mirror newMirror) {
        return new Projection(p.id(), p.name(), p.preview(), at, p.sourceOffset(), turns, newMirror,
                p.minLayer(), p.maxLayer(), p.opacity(), p.mode(), p.material(), p.keep(), p.template());
    }

    static void placeAssembly(boolean replace, boolean lastWins) {
        var poses = markedPoses();
        if (busy() || poses.isEmpty()) return;
        sendAssembly(replace ? Action.REPLACE_ASSEMBLY : Action.PLACE_ASSEMBLY, poses, lastWins, "", poses.getFirst().anchor());
    }

    static void removeInstance(int id) {
        if (busy() || id == 0 || removed.contains(id)) return;
        var before = layout();
        removed.add(id);
        marked.remove(id);
        group.remove(id);
        follow = false;
        assemblyWarning = false;
        remember(before);
        refreshScreen();
        focusVisible();
    }

    private static void focusVisible() {
        if (preview() != null || busy()) return;
        var candidates = parked();
        if (!candidates.isEmpty()) switchProjection(candidates.getFirst().id());
    }

    private static boolean freeSlot(Runnable continuation) {
        if (removed.isEmpty() || parked.size() + (preview == null ? 0 : 1) < BuildingWandPackets.MAX_PROJECTIONS) return false;
        int id = removed.iterator().next();
        afterDiscard = continuation;
        if (id == instance) cancel();
        else discardProjection(id);
        return true;
    }

    static void saveComposition(String name) {
        var poses = markedPoses();
        if (!busy() && !poses.isEmpty()) sendAssembly(Action.SAVE_ASSEMBLY, poses, false, name, poses.getFirst().anchor());
    }

    static void loadComposition(String name) {
        if (!busy()) sendAssembly(Action.LOAD_ASSEMBLY, List.of(), false, name, aim(true));
    }

    static void submitConstruction(boolean selected, boolean lastWins) {
        if (busy()) return;
        var active = layout().poses().get(activeId());
        var poses = selected ? markedPoses() : active == null ? List.<BuildingWandPackets.AssemblyPose>of() : List.of(active);
        if (poses.isEmpty()) return;
        if (constructionToken.isEmpty() || !constructionPoses.equals(poses) || constructionPriority != lastWins) {
            constructionToken = java.util.UUID.randomUUID().toString();
            constructionPoses = poses;
            constructionPriority = lastWins;
        }
        sendAssembly(Action.SUBMIT_CONSTRUCTION, poses, lastWins, constructionToken, poses.getFirst().anchor());
    }

    static void constructionStatus() {
        send(Action.CONSTRUCTION_STATUS, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void withdrawConstruction() {
        send(Action.WITHDRAW_CONSTRUCTION, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void recordConstruction() {
        send(Action.SELECT_CONSTRUCTION, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void dismantleConstruction() {
        send(Action.DISMANTLE_CONSTRUCTION, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    private static List<BuildingWandPackets.AssemblyPose> markedPoses() {
        var choices = layout().poses();
        return marked.stream().map(choices::get).filter(java.util.Objects::nonNull).toList();
    }

    private static void sendAssembly(Action action, List<BuildingWandPackets.AssemblyPose> poses, boolean lastWins,
                                     String name, BlockPos origin) {
        follow = false;
        assemblyMarker = null;
        waiting = ++sequence;
        waitingAction = action;
        requestTick = clientTicks;
        assembly = new BuildingWandPackets.AssemblyRequest(action, waiting, ticket, poses, lastWins, name, origin);
        setStatus("等待服务端…");
        ClientPacketDistributor.sendToServer(assembly);
    }
    static int projectionCount() { return parked().size() + (preview() == null ? 0 : 1); }
    static boolean following() { return follow; }
    static boolean busy() { return waiting != 0; }
    static String status() { return status; }
    static boolean placing() {
        return waitingAction == Action.PLACE || waitingAction == Action.REPLACE
                || waitingAction == Action.PLACE_ASSEMBLY || waitingAction == Action.REPLACE_ASSEMBLY
                || waitingAction == Action.UNDO || waitingAction == Action.REDO || waitingAction == Action.RESUME_BUILD;
    }

    static void receipt() {
        send(Action.RECEIPT, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void recoverBuild(boolean forget) {
        send(forget ? Action.FORGET_BUILD : Action.RESUME_BUILD, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void favorite() {
        send(Action.FAVORITE, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void saveDraft() {
        if (anchor != null) send(Action.SAVE_DRAFT, "", anchor, BlockPos.ZERO, angle, mirror.ordinal(), 0, 0);
    }

    static void restoreDraft() {
        waitingName = "已恢复的投影";
        send(Action.RESTORE_DRAFT, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void switchProjection(int id) {
        if (busy() || !parked.containsKey(id)) return;
        switchTarget = id;
        send(Action.SWITCH_PROJECTION, "", BlockPos.ZERO, BlockPos.ZERO, id, 0, 0, 0);
    }

    static void discardProjection(int id) {
        if (busy() || !parked.containsKey(id)) return;
        switchTarget = id;
        send(Action.DISCARD_PROJECTION, "", BlockPos.ZERO, BlockPos.ZERO, id, 0, 0, 0);
    }

    private static void parkActive() {
        if (preview == null) return;
        parked.put(instance, new Projection(instance, name, preview, anchor, sourceOffset, angle, mirror,
                minLayer, maxLayer, opacity, displayMode, displayMaterial, keepProjection, templateProjection));
    }

    private static void restore(Projection target, int newTicket) {
        instance = target.id();
        ticket = newTicket;
        name = target.name();
        preview = target.preview();
        anchor = target.anchor();
        sourceOffset = target.sourceOffset();
        angle = target.angle();
        mirror = target.mirror();
        minLayer = target.minLayer();
        maxLayer = target.maxLayer();
        opacity = target.opacity();
        displayMode = target.mode();
        displayMaterial = target.material();
        keepProjection = target.keep();
        templateProjection = target.template();
        follow = false;
        clearCheck();
    }
    static boolean canReplace() { return !busy() && serverConflicts > 0; }
    static boolean hasConflicts() { return localConflicts > 0 || serverConflicts > 0; }
    static List<BlockPos> markers() { return markers; }
    static BlockPos firstServerConflict() { return firstServerConflict; }
    static boolean keepProjection() { return keepProjection; }
    static boolean templateProjection() { return templateProjection; }
    static boolean creative() {
        return Minecraft.getInstance().player != null && directPlacement;
    }
    static boolean survivalBound() { return survivalBound; }
    static void toggleKeepProjection() { keepProjection = !keepProjection; refreshScreen(); }
    static int minLayer() { return minLayer; }
    static int maxLayer() { return maxLayer; }
    static int opacity() { return opacity; }
    static int displayMode() { return displayMode; }
    static int displayRevision() { return displayRevision; }
    static Block displayMaterial() { return displayMaterial; }
    static void filterMaterial(Block block) {
        displayMaterial = block;
        displayRevision++;
    }
    static void display(int minimum, int maximum, int mode, int alpha, Mirror newMirror) {
        minLayer = minimum;
        maxLayer = maximum;
        displayMode = mode;
        opacity = alpha;
        if (mirror != newMirror) {
            var before = layout();
            mirror = newMirror;
            clearAssemblyWarning();
            clearCheck();
            remember(before);
        }
    }

    static String placementCheck() {
        if (serverConflicts > 0) {
            return "冲突 " + serverConflicts + " 格 · 首处 " + firstServerConflict.toShortString();
        }
        if (localConflicts > 0) return "可见冲突 ≥ " + localConflicts + " 格";
        if (unloaded || preview.totalCells() > preview.cells().size() || checked < preview.cells().size()) {
            return "部分方块待服务端检查";
        }
        return "可见范围未发现冲突";
    }

    private static void scan() {
        if (world == null || anchor == null) return;
        // Scan a bounded number of cells per tick so large blueprints don't stall the client.
        if (checked == preview.cells().size() && clientTicks % 40 == 0) clearLocalCheck();
        int end = Math.min(checked + 2048, preview.cells().size());
        var rotation = switch (angle) {
            case 90 -> Rotation.CLOCKWISE_90;
            case 180 -> Rotation.CLOCKWISE_180;
            case 270 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
        for (; checked < end; checked++) {
            var cell = preview.cells().get(checked);
            BlockPos at = anchor.offset(BuildingTool.transformOffset(cell.offset(), preview.size(), angle, mirror));
            if (!world.hasChunkAt(at)) {
                unloaded = true;
                continue;
            }
            var planned = rotatedStates.computeIfAbsent(cell.state(), state -> BuildingTool.transformState(state, mirror, rotation));
            if (BuildingTool.conflicts(world.getBlockState(at), planned)) {
                localConflicts++;
                if (markers.size() < 48) markers.add(at);
            }
        }
    }

    private static void clearLocalCheck() {
        checked = 0;
        localConflicts = 0;
        unloaded = false;
        markers.clear();
        displayRevision++;
    }

    private static void clearCheck() {
        clearLocalCheck();
        rotatedStates.clear();
        serverConflicts = 0;
        firstServerConflict = null;
        survivalBound = false;
    }

    private static void moveAnchor(BlockPos next) {
        if (next.equals(anchor)) return;
        anchor = next;
        clearCheck();
    }

    static void template(String template, String label) {
        requestTemplate(template, label, null);
    }

    static void templateForComposition(String template, String label, BlockPos anchor) {
        requestTemplate(template, label, anchor);
    }

    private static void requestTemplate(String template, String label, BlockPos anchor) {
        if (busy() || freeSlot(() -> requestTemplate(template, label, anchor))) return;
        waitingName = label;
        waitingCompositionAnchor = anchor;
        send(Action.TEMPLATE, template, BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void replaceMaterial(Block from, Block to) {
        waitingName = name;
        send(Action.REPLACE_MATERIAL, "", BlockPos.ZERO, BlockPos.ZERO,
                Block.getId(from.defaultBlockState()), Block.getId(to.defaultBlockState()), 0, 0);
    }

    static void shape(BuildingTool.Shape shape, int a, int b, int c, BlockState material, boolean update) {
        if (busy() || (!update && freeSlot(() -> shape(shape, a, b, c, material, false)))) return;
        requestedGeometry = new Geometry(shape, a, b, c, material);
        lastGeometryRequest = clientTicks;
        waitingName = shape.label();
        send(update ? Action.UPDATE_SHAPE : Action.SHAPE, shape.name(), BlockPos.ZERO, BlockPos.ZERO, a, b, c,
                Block.getId(material));
    }

    static void duplicateProjection() {
        if (preview() == null || anchor == null || busy() || freeSlot(BuildingWandClient::duplicateProjection)) return;
        follow = false;
        int across = angle == 90 || angle == 270 ? preview.size().getZ() : preview.size().getX();
        waitingName = name;
        send(Action.DUPLICATE_PROJECTION, "", anchor.offset(across + 1, 0, 0), BlockPos.ZERO,
                angle, mirror.ordinal(), 0, 0);
    }

    static BlockState materialFromHand() {
        var player = Minecraft.getInstance().player;
        if (player == null) return null;
        for (var hand : net.minecraft.world.InteractionHand.values()) {
            if (player.getItemInHand(hand).getItem() instanceof BlockItem block) {
                return block.getBlock().defaultBlockState();
            }
        }
        return null;
    }

    static BlockState materialFromTarget() {
        BlockPos target = aim(false);
        return target == null || world == null ? null : world.getBlockState(target);
    }

    static void corner(boolean selectFirst) {
        BlockPos target = aim(false);
        if (target == null) {
            setStatus("未瞄准方块，保留原选点。");
            return;
        }
        setCorner(target, selectFirst);
    }

    static void setCorner(BlockPos at, boolean selectFirst) {
        send(Action.SELECT, "", at, BlockPos.ZERO, selectFirst ? 0 : 1, 0, 0, 0);
    }

    static void clearSelection() {
        send(Action.CLEAR_SELECTION, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void swapSelection() {
        send(Action.SWAP_SELECTION, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void save(String name, String title) {
        if (first == null || second == null) {
            setStatus("请先设置建筑的两个对角。");
            return;
        }
        savingName = name;
        send(Action.SAVE, name + "|" + title, first, second, 0, 0, 0, 0);
    }

    static void archivePaper(String id) {
        send(Action.ARCHIVE_PAPER, id, BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void rotate() {
        if (preview == null || busy()) return;
        finishFollowingMove();
        var before = layout();
        angle = (angle + 90) % 360;
        assemblyWarning = false;
        remember(before);
        clearCheck();
        refreshScreen();
        showControls();
    }

    static void cycleMirror() {
        if (preview == null || busy()) return;
        Mirror next = switch (mirror) {
            case NONE -> Mirror.FRONT_BACK;
            case FRONT_BACK -> Mirror.LEFT_RIGHT;
            case LEFT_RIGHT -> Mirror.NONE;
        };
        display(minLayer, maxLayer, displayMode, opacity, next);
        refreshScreen();
    }

    static void resetPose(BlockPos at, int initialAngle, Mirror initialMirror) {
        if (preview == null || busy() || at == null) return;
        var before = layout();
        follow = false;
        anchor = at;
        angle = initialAngle;
        mirror = initialMirror;
        clearAssemblyWarning();
        clearCheck();
        remember(before);
        refreshScreen();
    }

    static void toggleFollow() {
        setFollowing(!follow);
    }

    static void setFollowing(boolean enabled) {
        if (preview() == null || busy() || follow == enabled) return;
        if (!enabled) finishFollowingMove();
        follow = enabled;
        if (follow) survivalBound = false;
        refreshScreen();
        showControls();
    }

    static void nudge(int x, int y, int z) {
        if (anchor == null || busy()) return;
        setAnchor(anchor.offset(x, y, z));
    }

    static void setAnchor(BlockPos target) {
        if (dragAnchor(target)) {
            finishDrag();
            refreshScreen();
        }
    }

    static boolean dragAnchor(BlockPos target) {
        if (preview == null || busy()) return false;
        target = limitCreativeHeight(target);
        if (Math.abs((long) target.getX()) >= 30_000_000 || Math.abs((long) target.getZ()) >= 30_000_000
                || target.getY() < -2048 || target.getY() > 2047) {
            setStatus("坐标超出世界范围。");
            return false;
        }
        follow = false;
        if (dragStart == null) dragStart = layout();
        var delta = target.subtract(anchor);
        if (group.contains(instance) && !delta.equals(BlockPos.ZERO)) {
            for (int id : group) {
                var p = parked.get(id);
                if (p != null && !validAnchor(p.anchor().offset(delta))) {
                    setStatus("组内实例将超出世界坐标范围。");
                    return false;
                }
            }
            for (int id : group) parked.computeIfPresent(id, (ignored, p) ->
                    move(p, p.anchor().offset(delta), p.angle(), p.mirror()));
        }
        draggingPlacement = true;
        assemblyWarning = false;
        moveAnchor(target);
        return true;
    }

    static void finishDrag() {
        if (dragStart != null) {
            remember(dragStart);
            dragStart = null;
        }
        draggingPlacement = false;
    }

    static void alignGeometry(BlockPos target) {
        if (!validAnchor(target) || preview == null) return;
        follow = false;
        moveAnchor(limitCreativeHeight(target));
    }

    private static BlockPos limitCreativeHeight(BlockPos target) {
        if (!creative() || world == null || preview == null) return target;
        int min = world.getMinY();
        int max = world.getMaxY() - preview.size().getY() + 1;
        if (anchor != null && group.contains(instance)) {
            for (int id : group) {
                var p = parked.get(id);
                if (p == null) continue;
                int relativeY = p.anchor().getY() - anchor.getY();
                min = Math.max(min, world.getMinY() - relativeY);
                max = Math.min(max, world.getMaxY() - p.preview().size().getY() + 1 - relativeY);
            }
        }
        return min > max ? target : target.atY(Math.clamp(target.getY(), min, max));
    }

    private static boolean validAnchor(BlockPos target) {
        return Math.abs((long) target.getX()) < 30_000_000 && Math.abs((long) target.getZ()) < 30_000_000
                && target.getY() >= -2048 && target.getY() <= 2047;
    }

    static void place() {
        if (preview == null || busy()) return;
        String heightError = placementHeightError();
        if (!heightError.isEmpty()) {
            setStatus(heightError);
            return;
        }
        follow = false;
        serverConflicts = 0;
        firstServerConflict = null;
        send(Action.PLACE, "", anchor, BlockPos.ZERO, angle, mirror.ordinal(), keepProjection ? 1 : 0, 0);
    }

    static String placementHeightError() {
        return world == null || preview == null || anchor == null ? ""
                : BuildingTool.placementHeightError(world, anchor.getY(), preview.size().getY());
    }

    static void buildOne() {
        if (preview == null || busy() || creative() || !survivalBound) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        var hit = player.pick(player.blockInteractionRange(), 0, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) {
            setStatus("瞄准要建造的格子旁边的支撑面。");
            return;
        }
        var at = block.getBlockPos().relative(block.getDirection());
        var offset = at.subtract(anchor);
        for (var cell : preview.cells()) {
            if (!BuildingTool.transformOffset(cell.offset(), preview.size(), angle, mirror).equals(offset)) continue;
            send(Action.BUILD_ONE, "", at, cell.offset(), angle, mirror.ordinal(), 0, 0);
            return;
        }
        setStatus("准星旁的目标格不在当前投影中。");
    }

    static void bindSurvival() {
        if (preview == null || busy() || creative()) return;
        follow = false;
        send(Action.BIND_SURVIVAL, "", anchor, BlockPos.ZERO, angle, mirror.ordinal(), 0, 0);
    }

    static void replace() {
        if (preview == null || !canReplace()) return;
        follow = false;
        serverConflicts = 0;
        firstServerConflict = null;
        send(Action.REPLACE, "", anchor, BlockPos.ZERO, angle, mirror.ordinal(), keepProjection ? 1 : 0, 0);
    }

    static void stop() {
        if (!placing()) return;
        sendControl(Action.STOP);
    }

    static void history(boolean redo) {
        send(redo ? Action.REDO : Action.UNDO, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    static void selectBuilt() {
        send(Action.SELECT_BUILT, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    private static void sendControl(Action action) {
        ClientPacketDistributor.sendToServer(new BuildingWandPackets.Request(action, waiting, ticket,
                "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0));
    }

    static void cancel() {
        if (preview == null || busy()) return;
        send(Action.CANCEL, "", BlockPos.ZERO, BlockPos.ZERO, 0, 0, 0, 0);
    }

    private static void send(Action action, String name, BlockPos at, BlockPos second, int a, int b, int c, int block) {
        if (busy()) return;
        waiting = ++sequence;
        waitingAction = action;
        requestTick = clientTicks;
        setStatus("等待服务端…");
        ClientPacketDistributor.sendToServer(new BuildingWandPackets.Request(action, waiting, ticket,
                name, at, second, a, b, c, block));
    }

    static BlockPos aim(boolean adjacent) {
        var player = Minecraft.getInstance().player;
        if (player == null) return BlockPos.ZERO;
        var hit = player.pick(48, 0, false);
        if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
            return adjacent ? block.getBlockPos().relative(block.getDirection()) : block.getBlockPos();
        }
        return adjacent ? BlockPos.containing(player.getEyePosition().add(player.getViewVector(0).scale(8)))
                : null;
    }

    private static void resetProjection() {
        preview = null;
        anchor = null;
        waiting = 0;
        waitingAction = null;
        ticket = 0;
        instance = 0;
        clearCheck();
    }

    private static void refreshScreen() {
        if (Minecraft.getInstance().screen instanceof BuildingWandScreen screen) screen.refresh();
    }

    static void setStatus(String message) {
        status = message;
        refreshScreen();
        var mc = Minecraft.getInstance();
        if (mc.player != null && mc.screen == null) mc.player.displayClientMessage(Component.literal(message), true);
    }

    static void showControls() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || mc.screen != null || preview() == null
                || busy() || !BuildingWandPackets.holding(mc.player)) return;
        mc.player.displayClientMessage(Component.literal(name + "  " + angle + "°  "
                + (follow ? "跟随准星" : "已锁定") + "  ·  "
                + LOCK.getTranslatedKeyMessage().getString() + (follow ? " 锁定位置" : " 恢复跟随")
                + "  ·  " + ROTATE.getTranslatedKeyMessage().getString() + " 旋转  ·  右键打开书"
                + (hasConflicts() ? "  ·  有冲突" : "")), true);
    }
}
