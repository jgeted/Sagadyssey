package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.core.structure.BuildingTool;
import com.jgeted.sagadyssey.core.structure.BuildingTool.Shape;
import com.jgeted.sagadyssey.core.structure.BuildingWandItem;
import com.jgeted.sagadyssey.core.structure.BuildingWandPackets;
import com.jgeted.sagadyssey.registry.ModItems;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.lwjgl.glfw.GLFW;

import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.ADJUST;
import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.COMMIT;
import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.DANGER;
import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.PRIMARY;

final class BuildingWandScreen extends BuildingBookScreen {
    private enum Page {
        BOOK("投影书页"), GEOMETRY("几何"), COMBINATION("组合"), WORK_ORDERS("工单"), RECORDS("记录");

        final String label;

        Page(String label) { this.label = label; }

        boolean hasCanvas() { return this == BOOK || this == GEOMETRY || this == COMBINATION; }
    }

    private static final Shape[] SHAPE_TYPES = Shape.values();
    private static final int INK = 0xFF3C2B20;
    private static final int NOTES = 0xFF735339;
    private static final int RED_INK = 0xFF882F25;
    private static final int GREEN_INK = 0xFF315343;
    private static final int MUTED = 0xFFCCB596;
    private static final int ACCENT = 0xFFA7C7AE;
    private static final int WARNING = 0xFFFFB5A8;
    private static final int EDIT_BUTTON_WIDTH = 34;
    private static final int PLACEMENT_UNDO_WIDTH = 62;

    private final List<BuildingPaperCard> rows = new ArrayList<>();
    private final ItemStack codex = new ItemStack(ModItems.BUILDING_WAND.get());
    private boolean blankInBook;
    private BuildingPaperCard blankCard;
    private BuildingPaperCard pressedCard;
    private BuildingPaperCard chosenCard;
    private Button bookSlot;
    private Button archiveSlot;
    private double dragStartX;
    private double dragStartY;
    private boolean draggingPaper;
    private int paperCount;
    private int shelfWidth;
    private int bookLeft;
    private int bookTop;
    private int artRight;
    private int artBottom;
    private int railLeft;
    private int paneTop;
    private int contentLeft;
    private int contentRight;
    private boolean leftCollapsed;
    private boolean rightCollapsed;
    private boolean topCollapsed;
    private boolean bottomCollapsed;
    private BlockPos sceneryAnchor;
    private BlockPos lastOpenedAt;
    private BlockPos localViewAnchor;
    private boolean viewingLocalSite;
    private boolean placementDetails;
    private enum PlacementState { NONE, PLACED, UNDONE }
    private PlacementState placementState = PlacementState.NONE;
    private enum CanvasDrag { ORBIT, PAN, GROUND, HEIGHT, RESIZE }
    private CanvasDrag canvasDrag;
    private int canvasButton;
    private boolean canvasMoved;
    private double canvasX;
    private double canvasY;
    private BlockPos dragAnchor;
    private BuildingBookProjection.DragPlane dragPlane;
    private boolean showConflicts = true;
    private final BuildingBookProjection sketch = new BuildingBookProjection();
    private PlacedPaper placedPaper;
    private BlockPos initialAnchor;
    private int initialAngle;
    private Mirror initialMirror = Mirror.NONE;
    private Page currentPage = Page.BOOK;
    private enum LibrarySource { BUILTIN, PERSONAL, SHARED, FAVORITES, RECENT }
    private LibrarySource librarySource = LibrarySource.BUILTIN;
    private String query = "";
    private String saveName = "";
    private String saveTitle = "";
    private int page;
    private int instancePage;
    private boolean compositionPapers = true;
    private boolean lastWins;
    private String compositionName = "courtyard";
    private BlockState material = Blocks.STONE_BRICKS.defaultBlockState();
    private int stepIndex;
    private static final int[] STEPS = {1, 5, 10, 16};
    private Shape shape = Shape.BOX;
    private boolean editingShape;
    private EditBox shapeWidth;
    private EditBox shapeHeight;
    private EditBox shapeDepth;
    private BuildingShapeResize resizeDrag;
    private BuildingShapeResize.Draft resizeDraft;
    private boolean resizeSubmitted;
    private ShapeDraft shapeDraft;
    private boolean insertingDraft;
    private boolean cuttingShape;
    private int alignment;
    private int shapeDelay = -1;
    private BlockPos selectionAnchor;
    private int lastFocusedInstance;
    private final EnumMap<Shape, Dimensions> dimensions = new EnumMap<>(Shape.class);
    private List<String> results = List.of();
    private Button previous;
    private Button next;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private Button save;
    private String fieldError = "";
    private record PlacedPaper(int id, BuildingTool.Preview preview, String title, BlockPos anchor, int angle, Mirror mirror) {}
    private record ShapeDraft(BuildingWandClient.Geometry geometry, BuildingTool.Preview preview, BlockPos anchor) {}

    private static final class Dimensions {
        String width = "5";
        String height = "3";
        String depth = "4";
    }

    BuildingWandScreen() {
        super(Component.literal("建筑手稿"));
    }

    @Override
    protected void init() {
        pressedCard = chosenCard = null;
        draggingPaper = false;
        rows.clear();
        blankCard = null;
        bookSlot = archiveSlot = previous = next = null;
        save = null;
        shapeWidth = shapeHeight = shapeDepth = null;
        panelWidth = Math.min(920, width - 12);
        panelHeight = Math.min(460, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        paneTop = top + (topCollapsed ? 22 : 34);
        paperCount = BuildingWandItem.blankPapers(minecraft.player);
        if (sceneryAnchor == null) sceneryAnchor = BuildingWandClient.aim(true);
        int closeX = left + panelWidth - 52;
        placementButton("合上书", "合上书并保留投影 · Esc", closeX, top + 8, 44, 16, this::onClose);
        edgeToggle(topCollapsed ? "▼" : "▲", closeX - 19, top + 8,
                topCollapsed ? "展开顶部导航" : "收起顶部导航", () -> topCollapsed = !topCollapsed);
        if (!topCollapsed) {
            var pages = Page.values();
            int tabWidth = (panelWidth - 102 - 3 * (pages.length - 1)) / pages.length;
            for (int i = 0; i < pages.length; i++) {
                Page page = pages[i];
                tab(page.label, left + 28 + i * (tabWidth + 3), top + 8, tabWidth, 18,
                        page == currentPage, () -> openPage(page));
            }
        }
        if (currentPage.hasCanvas()) {
            layoutCanvas();
            if (!topCollapsed) canvasHeader();
        }
        switch (currentPage) {
            case BOOK -> library();
            case GEOMETRY -> geometry();
            case COMBINATION -> instances();
            case WORK_ORDERS -> workOrders();
            case RECORDS -> records();
        }
        if (currentPage.hasCanvas() && !bottomCollapsed) editActions();
    }

    private void openPage(Page page) {
        if (page == Page.COMBINATION) sketch.reset();
        else if (page.hasCanvas()) sketch.focusSelected();
        currentPage = page;
        if (page == Page.GEOMETRY) useActiveGeometry();
        refresh();
    }

    private boolean hasBookProjection() {
        return BuildingWandClient.preview() != null || placedPaper != null;
    }

    private boolean hasRightPane() {
        return currentPage != Page.BOOK || hasBookProjection();
    }

    private void layoutCanvas() {
        contentLeft = left + 24;
        contentRight = left + panelWidth - 24;
        shelfWidth = Math.clamp(panelWidth / 5, 83, 150);
        int railWidth = Math.clamp(panelWidth / 5, 76, 145);
        boolean rightOpen = hasRightPane() && !rightCollapsed;
        railLeft = contentRight - (rightOpen ? railWidth : 0);
        bookLeft = contentLeft + (leftCollapsed ? 0 : shelfWidth + 5);
        artRight = railLeft - (rightOpen ? 5 : 0);
        bookTop = paneTop + (topCollapsed ? 0 : 21);
        int bottom = top + panelHeight;
        artBottom = bottom - (bottomCollapsed ? 20 : 58);
        int unfoldedWidth = contentRight - contentLeft - shelfWidth - 5 - (hasRightPane() ? railWidth + 5 : 0);
        sketch.viewport(artRight - bookLeft - 2, artBottom - bookTop - 2, unfoldedWidth - 2, panelHeight - 115);
        int sideY = (paneTop + artBottom - 14) / 2;
        edgeToggle(leftCollapsed ? "›" : "‹", left + 6, sideY,
                leftCollapsed ? "展开左栏" : "收起左栏", () -> leftCollapsed = !leftCollapsed);
        if (hasRightPane()) {
            edgeToggle(rightCollapsed ? "‹" : "›", contentRight + 3, sideY,
                    rightCollapsed ? "展开右栏" : "收起右栏", () -> rightCollapsed = !rightCollapsed);
        }
        edgeToggle(bottomCollapsed ? "▲" : "▼", (contentLeft + contentRight - 16) / 2, bottom - 17,
                bottomCollapsed ? "展开底部操作" : "收起底部操作", () -> bottomCollapsed = !bottomCollapsed);
    }

    private void edgeToggle(String glyph, int x, int y, String label, Runnable toggle) {
        action(glyph, x, y, 16, 13, ADJUST, () -> {
            toggle.run();
            refresh();
        }).setTooltip(Tooltip.create(Component.literal(label)));
    }

    private void canvasHeader() {
        var range = button(sketch.range().label, artRight - 37, paneTop + 2, 37, 16, () -> {
            sketch.nextRange();
            refresh();
        });
        range.setTooltip(Tooltip.create(Component.literal("切换近景 / 周边 / 广域")));
        if (showsGroupButton()) {
            button("全组", artRight - 72, paneTop + 2, 32, 16, () -> {
                viewingLocalSite = false;
                sketch.reset();
                refresh();
            });
        }
    }

    private boolean showsGroupButton() {
        return currentPage == Page.COMBINATION || currentPage == Page.BOOK && !BuildingWandClient.parked().isEmpty();
    }

    private void history(int x, int y, int width) {
        boolean available = BuildingWandClient.creative() && !BuildingWandClient.busy();
        int col = (width - 4) / 2;
        int other = x + col + 4;
        button("撤销放置", x, y, col, 17, () -> BuildingWandClient.history(false)).active = available;
        button("重做放置", other, y, width - col - 4, 17, () -> BuildingWandClient.history(true)).active = available;
        button("查询结果", x, y + 21, col, 17, BuildingWandClient::receipt).active = available;
        action("停止作业", other, y + 21, width - col - 4, 17, DANGER, BuildingWandClient::stop).active =
                BuildingWandClient.placing();
        button("核对并续作", x, y + 42, col, 17, () -> BuildingWandClient.recoverBuild(false)).active = available;
        action("放弃续作", other, y + 42, width - col - 4, 17, DANGER,
                () -> minecraft.setScreen(new BuildingBookConfirmScreen(confirmed -> {
            minecraft.setScreen(this);
            if (confirmed) BuildingWandClient.recoverBuild(true);
        }, Component.literal("放弃建筑作业续作？"), Component.literal("会移除续作日志，已放置的方块保留。"), "放弃续作")))
                .active = available;
        button("从上次放置取景", x, y + 63, width, 17, BuildingWandClient::selectBuilt).active = available;
        button("从竣工工单取景", x, y + 84, width, 17, BuildingWandClient::recordConstruction)
                .active = !BuildingWandClient.busy();
    }

    void refresh() {
        rebuildWidgets();
    }

    private void instances() {
        boolean enabled = !BuildingWandClient.busy();
        if (!leftCollapsed) compositionShelf();
        if (!rightCollapsed) compositionControls(enabled);
        if (bottomCollapsed) return;
        int y = artBottom + 23;
        worldActions(y);
        if (viewingLocalSite) {
            siteActions(y);
            return;
        }
        String label = BuildingWandClient.creative()
                ? BuildingWandClient.warnedAssembly() ? "确认覆盖所选" : "直接放置所选"
                : "提交所选施工";
        action(label, contentRight - 90, y, 90, 16, COMMIT, this::commitComposition)
                .active = enabled && BuildingWandClient.markedCount() > 0;
    }

    private void compositionShelf() {
        int half = (shelfWidth - 3) / 2;
        tab("稿纸", contentLeft, paneTop + 1, half, 16, compositionPapers, () -> {
            compositionPapers = true;
            refresh();
        });
        tab("投影", contentLeft + half + 3, paneTop + 1, shelfWidth - half - 3, 16, !compositionPapers, () -> {
            compositionPapers = false;
            refresh();
        });
        if (compositionPapers) paperShelf(paneTop + 21, false);
        else instanceList();
    }

    private void instanceList() {
        int x = contentLeft;
        int y = paneTop + 21;
        if (BuildingWandClient.preview() != null) {
            instanceRow(BuildingWandClient.activeId(), BuildingWandClient.name(), BuildingWandClient.anchor(), x, y,
                    true);
            y += 18;
        }
        var inactive = BuildingWandClient.parked();
        int bottom = artBottom - 16;
        int pageSize = Math.max(1, (bottom - y) / 18);
        int lastPage = Math.max(0, (inactive.size() - 1) / pageSize);
        instancePage = Math.min(instancePage, lastPage);
        for (var entry : inactive.subList(instancePage * pageSize, Math.min(inactive.size(), (instancePage + 1) * pageSize))) {
            instanceRow(entry.id(), entry.name(), entry.anchor(), x, y, false);
            y += 18;
        }
        if (lastPage > 0) {
            button("‹", x, bottom, 24, 15, () -> { instancePage--; refresh(); }).active = instancePage > 0;
            button("›", x + shelfWidth - 24, bottom, 24, 15, () -> { instancePage++; refresh(); }).active = instancePage < lastPage;
        }
    }

    private void compositionControls(boolean enabled) {
        int x = railLeft;
        int width = contentRight - railLeft;
        int y = paneTop + 14;
        int col = (width - 3) / 2;
        button(BuildingWandClient.hasGroup() ? "解组" : "编组", x, y, width, 16,
                BuildingWandClient::groupMarked).active = enabled && (BuildingWandClient.hasGroup() || BuildingWandClient.markedCount() >= 2);
        var priority = button(lastWins ? "后选优先" : "检查重叠", x, y + 20, width, 16,
                () -> { lastWins = !lastWins; BuildingWandClient.clearAssemblyWarning(); refresh(); });
        priority.setTooltip(Tooltip.create(Component.literal("重叠时让最后勾选的实例优先。相同方块会自动合并。")));
        var name = field("组合名称", compositionName, x, y + 42, width, 24, value -> compositionName = value);
        name.setFilter(value -> value.matches("[a-z0-9_-]{0,24}"));
        name.setHint(Component.literal("组合名称"));
        name.setTooltip(Tooltip.create(Component.literal("名称可用小写字母、数字、下划线和连字符")));
        button("保存", x, y + 63, col, 16, () -> BuildingWandClient.saveComposition(compositionName))
                .active = enabled && BuildingWandClient.markedCount() > 0;
        button("载入", x + col + 3, y + 63, width - col - 3, 16, () -> BuildingWandClient.loadComposition(compositionName))
                .active = enabled;
    }

    private void instanceRow(int id, String name, BlockPos anchor, int x, int y, boolean active) {
        boolean enabled = !BuildingWandClient.busy();
        button(BuildingWandClient.marked(id) ? "✓" : "选", x, y, 18, 16, () -> BuildingWandClient.mark(id))
                .active = enabled;
        String prefix = BuildingWandClient.grouped(id) ? "组 " : "";
        var entry = action(prefix + name, x + 20, y, shelfWidth - 40, 16, active ? COMMIT : BuildingBookButton.Style.PAPER, () -> {
            if (active) focusCompositionMember();
            else BuildingWandClient.switchProjection(id);
        });
        entry.active = enabled;
        entry.setTooltip(Tooltip.create(Component.literal((active ? "当前投影 " : "") + name + " · " + pos(anchor))));
        var remove = button("×", x + shelfWidth - 18, y, 18, 16, () -> BuildingWandClient.removeInstance(id));
        remove.active = enabled;
        remove.setTooltip(Tooltip.create(Component.literal("移除 " + name)));
    }

    private void commitComposition() {
        if (!BuildingWandClient.creative()) {
            BuildingWandClient.submitConstruction(true, lastWins);
        } else if (BuildingWandClient.warnedAssembly()) {
            minecraft.setScreen(new BuildingBookConfirmScreen(confirmed -> {
                minecraft.setScreen(this);
                if (confirmed) BuildingWandClient.placeAssembly(true, lastWins);
            }, Component.literal("覆盖所选组合的现场冲突？"), Component.literal(BuildingWandClient.status()), "覆盖并放置"));
        } else BuildingWandClient.placeAssembly(false, lastWins);
    }

    private void workOrders() {
        int x = left + 12;
        int width = panelWidth - 24;
        int col = (width - 12) / 3;
        int y = paneTop + 56;
        button("查询工单", x, y, col, 20, BuildingWandClient::constructionStatus).active = !BuildingWandClient.busy();
        button("从实物另存", x + col + 6, y, col, 20, BuildingWandClient::recordConstruction)
                .active = !BuildingWandClient.busy();
        action("撤回工单", x + 2 * (col + 6), y, col, 20, DANGER,
                () -> minecraft.setScreen(new BuildingBookConfirmScreen(confirmed -> {
                    minecraft.setScreen(this);
                    if (confirmed) BuildingWandClient.withdrawConstruction();
                }, Component.literal("撤回最新施工工单？"), Component.literal("NPC 将停止后续施工，已建方块会保留。"), "撤回工单")))
                .active = !BuildingWandClient.busy();
        action("申请拆除", x, y + 28, col, 20, DANGER,
                () -> minecraft.setScreen(new BuildingBookConfirmScreen(confirmed -> {
                    minecraft.setScreen(this);
                    if (confirmed) BuildingWandClient.dismantleConstruction();
                }, Component.literal("提交拆除工单？"), Component.literal("工人只拆除原工单放置且仍符合原记录的方块。"), "提交拆除")))
                .active = !BuildingWandClient.busy();
    }

    void showPlacement() {
        viewingLocalSite = false;
        int selected = BuildingWandClient.activeId();
        if (currentPage != Page.BOOK || selected != lastFocusedInstance) {
            sketch.focusSelected();
            lastFocusedInstance = selected;
        }
        currentPage = Page.BOOK;
        rememberPlacement();
    }

    void showCompositionPlacement(boolean focusMember) {
        if (currentPage == Page.COMBINATION) {
            rememberPlacement();
            if (focusMember) focusCompositionMember();
            else {
                viewingLocalSite = false;
                sketch.reset();
            }
        } else if (currentPage.hasCanvas()) showPlacement();
    }

    void showAddedCompositionPaper() {
        if (currentPage == Page.COMBINATION) {
            rememberPlacement();
            viewingLocalSite = false;
            sketch.showAll();
        } else if (currentPage == Page.BOOK) showPlacement();
        else if (currentPage == Page.GEOMETRY) useActiveGeometry();
    }

    private void focusCompositionMember() {
        viewingLocalSite = false;
        sketch.focusNearby();
        refresh();
    }

    private void rememberPlacement() {
        editingShape = false;
        shapeDelay = -1;
        blankInBook = false;
        placedPaper = null;
        initialAnchor = BuildingWandClient.anchor();
        initialAngle = BuildingWandClient.angle();
        initialMirror = BuildingWandClient.mirror();
    }

    void showRecord() {
        blankInBook = BuildingWandItem.blankPapers(minecraft.player) > 0;
        currentPage = Page.RECORDS;
    }

    void showWorkOrders() { currentPage = Page.WORK_ORDERS; }

    void finishPlacement() {
        placedPaper = new PlacedPaper(BuildingWandClient.activeId(), BuildingWandClient.preview(), BuildingWandClient.name(),
                BuildingWandClient.anchor(), BuildingWandClient.angle(), BuildingWandClient.mirror());
    }

    void placementCompleted() { placementState = PlacementState.PLACED; }

    void undoPlacement() {
        placementState = PlacementState.UNDONE;
        clearPlacementReceipt();
    }

    void clearPlacementReceipt() {
        placedPaper = null;
    }

    void openBook() {
        var player = minecraft != null ? minecraft.player : net.minecraft.client.Minecraft.getInstance().player;
        if (player == null) return;
        var position = player.blockPosition();
        sceneryAnchor = BuildingWandClient.aim(true);
        var projectionAnchor = BuildingWandClient.anchor();
        var previousSite = projectionAnchor != null ? projectionAnchor : placedPaper == null ? null : placedPaper.anchor;
        if (lastOpenedAt != null && !lastOpenedAt.closerThan(position, 8)) {
            viewingLocalSite = previousSite != null && !sceneryAnchor.closerThan(previousSite, 6)
                    && (projectionAnchor == null || !BuildingWandClient.following());
            localViewAnchor = previousSite;
            sketch.reset();
            if (shapeDraft != null && !insertingDraft) {
                var draft = shapeDraft;
                var target = alignment == 0 ? sceneryAnchor : sceneryAnchor.subtract(alignmentOffset(draft.preview(), 0));
                shapeDraft = new ShapeDraft(draft.geometry(), draft.preview(), target);
            }
        }
        lastOpenedAt = position;
    }

    void showSaved(String id) {
        blankInBook = false;
        saveName = "";
        saveTitle = "";
        currentPage = Page.BOOK;
        librarySource = LibrarySource.PERSONAL;
        query = id;
        page = 0;
    }

    private void library() {
        if (!leftCollapsed) paperShelf(paneTop + 2, true);
        if (!rightCollapsed && BuildingWandClient.preview() != null) placementControls();
        if (!bottomCollapsed) bookActions();
    }

    private boolean paperShelfOpen() {
        return !leftCollapsed && (currentPage == Page.BOOK || currentPage == Page.COMBINATION && compositionPapers);
    }

    private void paperShelf(int y, boolean book) {
        int x = contentLeft;
        int shelfTab = (shelfWidth - 4) / 3;
        String[] labels = {"内置", "我的", "共享", "收藏", "最近"};
        for (var source : LibrarySource.values()) {
            tab(labels[source.ordinal()], x + source.ordinal() % 3 * (shelfTab + 2),
                    y + source.ordinal() / 3 * 16, shelfTab, 15,
                    librarySource == source, () -> selectLibrary(source));
        }
        EditBox filter = field("搜索名称或编号", query, x, y + 34, shelfWidth, 64,
                value -> { query = value; page = 0; filter(); });
        filter.setHint(Component.literal("搜索建筑"));
        int bottom = artBottom - 16;
        int pageRows = Math.max(1, (bottom - 18 - (y + 54)) / 19);
        int shelfColumns = shelfWidth >= 145 || book && pageRows == 1 ? 2 : 1;
        int cardWidth = (shelfWidth - 5 * (shelfColumns - 1)) / shelfColumns;
        int count = pageRows * shelfColumns - (book ? 1 : 0);
        for (int i = 0; i < count; i++) {
            int row = i;
            rows.add(addRenderableWidget(new BuildingPaperCard(x + i % shelfColumns * (cardWidth + 5),
                    y + 54 + i / shelfColumns * 19, cardWidth, 19, false,
                    ignored -> selectPaper(rows.get(row)))));
        }
        if (book) {
            blankCard = addRenderableWidget(new BuildingPaperCard(x + count % shelfColumns * (cardWidth + 5),
                    y + 54 + count / shelfColumns * 19, cardWidth, 19, true, ignored -> selectPaper(blankCard)));
            updateBlankCard();
        }
        int shortButton = Math.min(40, (shelfWidth - 34) / 2);
        previous = button("‹", x, bottom, shortButton, 16, () -> { page--; filter(); });
        previous.setTooltip(Tooltip.create(Component.literal("上一页")));
        next = button("›", x + (book ? shortButton + 3 : shelfWidth - shortButton), bottom,
                shortButton, 16, () -> { page++; filter(); });
        next.setTooltip(Tooltip.create(Component.literal("下一页")));
        if (book) {
            int restoreWidth = shelfWidth - 2 * (shortButton + 3);
            var restore = button(restoreWidth >= 47 ? "恢复草稿" : "恢复", x + 2 * (shortButton + 3), bottom, restoreWidth, 16,
                    BuildingWandClient::restoreDraft);
            restore.setTooltip(Tooltip.create(Component.literal("恢复草稿")));
            restore.active = !BuildingWandClient.busy();
        }
        boolean canArchive = book && librarySource == LibrarySource.PERSONAL && BuildingWandClient.creative();
        int slotWidth = canArchive ? (shelfWidth - 3) / 2 : shelfWidth;
        bookSlot = action(book ? "放入书页" : "加入组合", x, bottom - 18, slotWidth, 16, COMMIT,
                () -> insertPaper(chosenCard, null));
        bookSlot.active = false;
        if (!book) bookSlot.setTooltip(Tooltip.create(Component.literal("也可直接把稿纸拖到画布上")));
        archiveSlot = canArchive ? action("移除", x + slotWidth + 3, bottom - 18,
                shelfWidth - 3 - slotWidth, 16, DANGER, this::confirmArchive) : null;
        if (archiveSlot != null) archiveSlot.active = false;
        filter();
    }

    private void updateBlankCard() {
        if (blankCard == null) return;
        blankCard.setMessage(Component.literal(paperCount > 0 ? "空白稿纸 ×" + paperCount : "空白稿纸"));
        blankCard.active = paperCount > 0 && !BuildingWandClient.busy();
        blankCard.setTooltip(Tooltip.create(Component.literal(paperCount > 0
                ? "拖入书页，记录有权取景的 A、B 选区" : "背包里没有空白稿纸。可用一张纸合成。")));
    }

    @Override public void tick() {
        if (viewingLocalSite && BuildingWandClient.preview() != null
                && !Objects.equals(localViewAnchor, BuildingWandClient.anchor())) {
            viewingLocalSite = false;
            sketch.focusSelected();
            refresh();
        }
        if (currentPage == Page.GEOMETRY && resizeDrag == null && shapeDelay >= 0
                && (shapeDelay == 0 || --shapeDelay == 0) && BuildingWandClient.canRequestShape()) chooseShape();
        int count = BuildingWandItem.blankPapers(minecraft.player);
        if (count != paperCount) {
            paperCount = count;
            if (currentPage == Page.BOOK) updateBlankCard();
            if (currentPage == Page.RECORDS) refresh();
        }
    }

    private void selectPaper(BuildingPaperCard card) {
        if (chosenCard != null) chosenCard.selected = false;
        chosenCard = card;
        if (chosenCard != null) chosenCard.selected = true;
        bookSlot.active = chosenCard != null && chosenCard.active;
        if (archiveSlot != null) archiveSlot.active = paperId(chosenCard) != null && !BuildingWandClient.busy();
    }

    private void insertPaper(BuildingPaperCard card, BlockPos drop) {
        if (card == null || !card.active || BuildingWandClient.busy()) return;
        if (card == blankCard) {
            blankInBook = true;
            openPage(Page.RECORDS);
        } else {
            String id = paperId(card);
            if (id == null) return;
            if (currentPage == Page.COMBINATION) {
                var target = drop != null ? drop : BuildingWandClient.aim(true);
                BuildingWandClient.templateForComposition(id, paperLabel(id), target);
            } else BuildingWandClient.template(id, paperLabel(id));
        }
    }

    private String paperId(BuildingPaperCard card) {
        int row = rows.indexOf(card);
        int index = page * cardsPerPage() + row;
        return row >= 0 && index < results.size() ? results.get(index) : null;
    }

    private void confirmArchive() {
        String id = paperId(chosenCard);
        if (id == null || librarySource != LibrarySource.PERSONAL || BuildingWandClient.busy()) return;
        minecraft.setScreen(new BuildingBookConfirmScreen(confirmed -> {
            minecraft.setScreen(this);
            if (confirmed) BuildingWandClient.archivePaper(id);
        }, Component.literal("移除建筑稿纸？"),
                Component.literal("「" + paperLabel(id) + "」将移入归档，可通过 /saga build archived 找回。"),
                "移除稿纸"));
    }

    private boolean overBook(double x, double y) {
        return x >= bookLeft && x < artRight && y >= bookTop && y < artBottom;
    }

    private boolean hasScene() {
        return currentPage.hasCanvas();
    }

    private boolean adjustableProjection() {
        return !viewingLocalSite && BuildingWandClient.preview() != null && (currentPage == Page.BOOK
                || currentPage == Page.COMBINATION || currentPage == Page.GEOMETRY && editingShape && shapeDraft == null);
    }

    private boolean editingCanvasShape() {
        return currentPage == Page.GEOMETRY && (shapeDraft != null || adjustableProjection());
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int index = event.button();
        boolean canvas = hasScene() && overBook(event.x(), event.y());
        if (canvas && currentPage == Page.BOOK && !hasBookProjection() && chosenCard != null
                && index == GLFW.GLFW_MOUSE_BUTTON_LEFT && !BuildingWandClient.busy()) {
            insertPaper(chosenCard, null);
            return true;
        }
        if (canvas && (index == GLFW.GLFW_MOUSE_BUTTON_LEFT || index == GLFW.GLFW_MOUSE_BUTTON_MIDDLE)) {
            var anchor = BuildingWandClient.anchor();
            var plane = sketch.dragPlane();
            boolean pan = index == GLFW.GLFW_MOUSE_BUTTON_MIDDLE
                    || GLFW.glfwGetKey(minecraft.getWindow().handle(), GLFW.GLFW_KEY_SPACE) == GLFW.GLFW_PRESS;
            canvasDrag = pan ? CanvasDrag.PAN : CanvasDrag.ORBIT;
            if (!pan && anchor != null && plane != null && adjustableProjection() && !BuildingWandClient.busy()) {
                if (event.hasControlDownWithQuirk()) canvasDrag = CanvasDrag.HEIGHT;
                else if (event.hasShiftDown()) canvasDrag = CanvasDrag.GROUND;
            }
            if (!pan && canvasDrag == CanvasDrag.ORBIT && !event.hasControlDownWithQuirk() && !event.hasShiftDown()
                    && editingCanvasShape() && !BuildingWandClient.busy() && beginResize(event.x(), event.y())) canvasDrag = CanvasDrag.RESIZE;
            if (canvasDrag == CanvasDrag.GROUND || canvasDrag == CanvasDrag.HEIGHT) {
                if (!BuildingWandClient.creative()) sketch.holdPosition(anchor);
                dragAnchor = anchor;
                dragPlane = plane;
            }
            canvasButton = index;
            canvasMoved = false;
            canvasX = event.x();
            canvasY = event.y();
            setFocused(null);
            return true;
        }
        if (paperShelfOpen() && event.button() == 0) {
            if (!BuildingWandClient.busy()) {
                for (var card : rows) if (card.visible && card.isMouseOver(event.x(), event.y())) return pressCard(card, event);
                if (blankCard != null && blankCard.isMouseOver(event.x(), event.y())) return pressCard(blankCard, event);
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private boolean pressCard(BuildingPaperCard card, MouseButtonEvent event) {
        selectPaper(card);
        pressedCard = card;
        dragStartX = event.x();
        dragStartY = event.y();
        setFocused(card);
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (canvasDrag != null && event.button() == canvasButton) {
            canvasMoved |= Math.hypot(event.x() - canvasX, event.y() - canvasY) > 3;
            if (!canvasMoved) return true;
            switch (canvasDrag) {
                case ORBIT -> sketch.orbit(dx, dy, artBottom - bookTop);
                case PAN -> sketch.pan(dx, dy);
                case GROUND, HEIGHT -> {
                    var delta = dragPlane.offset(event.x() - canvasX, event.y() - canvasY, canvasDrag == CanvasDrag.HEIGHT);
                    BuildingWandClient.dragAnchor(dragAnchor.offset(delta));
                }
                case RESIZE -> resizeShape(event.x() - canvasX, event.y() - canvasY);
            }
            return true;
        }
        if (pressedCard == null || event.button() != 0) return super.mouseDragged(event, dx, dy);
        if (Math.hypot(event.x() - dragStartX, event.y() - dragStartY) > 3) draggingPaper = true;
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (canvasDrag != null && event.button() == canvasButton) {
            if (!canvasMoved && canvasDrag == CanvasDrag.ORBIT
                    && (currentPage == Page.BOOK || currentPage == Page.COMBINATION)) selectAt(event.x(), event.y());
            if (canvasDrag == CanvasDrag.GROUND || canvasDrag == CanvasDrag.HEIGHT) BuildingWandClient.finishDrag();
            if (canvasDrag == CanvasDrag.RESIZE) finishResize();
            canvasDrag = null;
            return true;
        }
        if (pressedCard == null || event.button() != 0) return super.mouseReleased(event);
        var card = pressedCard;
        pressedCard = null;
        boolean dragged = draggingPaper;
        draggingPaper = false;
        if (dragged && overBook(event.x(), event.y())) {
            var target = currentPage == Page.COMBINATION ? sketch.terrainAt(event.x(), event.y()) : null;
            insertPaper(card, target);
        }
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (hasScene() && overBook(x, y)) {
            if (resizeDrag == null) sketch.zoom(vertical);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public void removed() {
        if (resizeDrag != null) clearResize(true);
        canvasDrag = null;
        BuildingWandClient.finishDrag();
        super.removed();
    }

    private void selectLibrary(LibrarySource source) {
        librarySource = source;
        page = 0;
        query = "";
        refresh();
    }

    private void filter() {
        if (previous == null || next == null) return;
        selectPaper(null);
        pressedCard = null;
        draggingPaper = false;
        String search = query.strip().toLowerCase(Locale.ROOT);
        var ids = switch (librarySource) {
            case BUILTIN -> BuildingWandClient.builtin();
            case PERSONAL -> BuildingWandClient.personal();
            case SHARED -> BuildingWandClient.shared();
            case FAVORITES -> BuildingWandClient.favorites();
            case RECENT -> BuildingWandClient.recent();
        };
        results = ids.stream()
                .filter(id -> id.toLowerCase(Locale.ROOT).contains(search)
                        || paperLabel(id).toLowerCase(Locale.ROOT).contains(search)).toList();
        page = Math.clamp(page, 0, pages() - 1);
        for (int row = 0; row < rows.size(); row++) {
            int index = page * cardsPerPage() + row;
            var entry = rows.get(row);
            entry.visible = index < results.size();
            entry.active = entry.visible && !BuildingWandClient.busy();
            if (entry.visible) {
                String name = paperLabel(results.get(index));
                entry.setMessage(Component.literal(name));
                entry.setTooltip(font.width(name) > entry.getWidth() - 30 ? Tooltip.create(Component.literal(name)) : null);
            }
        }
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    private int pages() {
        return Math.max(1, (results.size() + cardsPerPage() - 1) / cardsPerPage());
    }

    private int cardsPerPage() {
        return Math.max(1, rows.size());
    }

    private String paperLabel(String id) {
        String title = BuildingWandClient.paperTitle(id);
        return title == null || title.isBlank() ? label(id) : title;
    }

    private void geometry() {
        if (!leftCollapsed) shapeList();
        if (!rightCollapsed) geometryControls();
        if (!bottomCollapsed) {
            int bottom = artBottom + 23;
            button("查看世界", contentLeft, bottom, 58, 16, this::onClose);
            if (shape.usesSelection()) button("采用 A/B", contentLeft + 62, bottom, 56, 16, this::geometryFromSelection)
                    .active = BuildingWandClient.first() != null && BuildingWandClient.second() != null && !BuildingWandClient.busy();
            if (shapeDraft != null) {
                var insert = button("加入投影", contentLeft + (shape.usesSelection() ? 122 : 62), bottom, 60, 16, this::insertShapeDraft);
                insert.active = BuildingWandClient.canRequestShape() && BuildingWandClient.projectionCount() < BuildingWandPackets.MAX_PROJECTIONS;
                insert.setTooltip(Tooltip.create(Component.literal("投影已满时，可在组合页移除一项后加入。")));
            }
            button("回到投影书页", contentRight - 80, bottom, 80, 16, () -> { showPlacement(); refresh(); });
        }
        validateShape();
    }

    private void shapeList() {
        int firstY = paneTop + 3;
        int stride = Math.clamp((artBottom - firstY) / SHAPE_TYPES.length, 11, 20);
        for (int i = 0; i < SHAPE_TYPES.length; i++) {
            Shape option = SHAPE_TYPES[i];
            control(Component.literal(option.label()), contentLeft, firstY + i * stride, shelfWidth, stride - 2,
                    BuildingBookButton.Style.TAB, editingShape && option == shape, ignored -> selectShape(option))
                    .active = !BuildingWandClient.busy() && resizeDrag == null;
        }
    }

    private void selectShape(Shape option) {
        if (BuildingWandClient.busy() || resizeDrag != null) return;
        shape = option;
        refresh();
        chooseShape();
    }

    private void geometryControls() {
        int width = contentRight - railLeft;
        int inputWidth = width - 34;
        int y = paneTop + 1;
        Dimensions input = dimensions.computeIfAbsent(shape, ignored -> new Dimensions());
        shapeWidth = number(shape.usesSelection() ? "宽度" : "半径", input.width, y, inputWidth, value -> input.width = value);
        y += 19;
        if (shape.usesSelection() || shape.cylinder()) {
            shapeHeight = number("高度", input.height, y, inputWidth, value -> input.height = value);
            y += 19;
        }
        if (shape.usesSelection()) {
            shapeDepth = number("深度", input.depth, y, inputWidth, value -> input.depth = value);
            y += 19;
        }
        button("材料 · " + material.getBlock().getName().getString(), railLeft, y + 3, width, 16,
                () -> minecraft.setScreen(new BuildingMaterialScreen(this, material, value -> { material = value; queueShape(); })));
        String[] alignments = {"角点", "底面中心", "体心"};
        button("对齐 " + alignments[alignment], railLeft, y + 22, width, 16, () -> {
            alignment = (alignment + 1) % alignments.length;
            refresh();
        });
        button(cuttingShape ? "剖面 ✓" : "剖面", railLeft, y + 41, width, 16,
                () -> { cuttingShape = !cuttingShape; refresh(); }).active = editingCanvasShape();
    }

    private EditBox number(String name, String value, int y, int width, java.util.function.Consumer<String> changed) {
        var inputField = field(name, value, railLeft + 34, y, width, 4, input -> {
            changed.accept(input);
            if (resizeDrag != null || resizeSubmitted) return;
            validateShape();
            queueShape();
        });
        inputField.setFilter(s -> s.chars().allMatch(c -> c >= '0' && c <= '9'));
        return inputField;
    }

    private int[] shapeValues() {
        Dimensions input = dimensions.get(shape);
        int dimensionHeight = minecraft.level == null ? BuildingTool.MAX_SPAN : minecraft.level.getHeight();
        return new int[] {
                dimension(input.width, shape.usesSelection() ? "宽度" : "半径",
                        shape.usesSelection() ? BuildingTool.MAX_SPAN : shape.maxRadius(dimensionHeight)),
                shape.usesSelection() || shape.cylinder()
                        ? dimension(input.height, "当前维度中高度", Math.min(BuildingTool.MAX_SPAN, dimensionHeight)) : 0,
                shape.usesSelection() ? dimension(input.depth, "深度", BuildingTool.MAX_SPAN) : 0
        };
    }

    private static int dimension(String input, String label, int maximum) {
        int value = input.isEmpty() ? 0 : Integer.parseInt(input);
        if (value < 1 || value > maximum) throw new IllegalArgumentException(label + "须为 1–" + maximum + " 格。");
        return value;
    }

    private void validateShape() {
        dimensions.computeIfAbsent(shape, ignored -> new Dimensions());
        fieldError = "";
        try {
            int[] size = shapeValues();
            long count = shape == Shape.BOX ? (long) size[0] * size[1] * size[2]
                    : shape == Shape.HBOX ? (long) size[0] * size[1] * size[2]
                    - (long) Math.max(0, size[0] - 2) * Math.max(0, size[1] - 2) * Math.max(0, size[2] - 2) : 0;
            if (count > BuildingTool.MAX_SHAPE_BLOCKS) fieldError = "图形超过 " + BuildingTool.MAX_SHAPE_BLOCKS + " 格。";
        } catch (IllegalArgumentException ex) {
            fieldError = ex.getMessage();
        }
    }

    private void chooseShape() {
        validateShape();
        shapeDelay = -1;
        if (!fieldError.isEmpty()) {
            selectionAnchor = null;
            if (resizeSubmitted) {
                String error = fieldError;
                clearResize(true);
                BuildingWandClient.setStatus(error);
            }
            return;
        }
        if (!BuildingWandClient.canRequestShape()) {
            shapeDelay = 0;
            return;
        }
        int[] size = shapeValues();
        boolean update = !viewingLocalSite && BuildingWandClient.activeGeometry() != null && shapeDraft == null;
        if (shapeDraft != null || !update && BuildingWandClient.projectionCount() >= BuildingWandPackets.MAX_PROJECTIONS) {
            previewShapeDraft(size);
            return;
        }
        BuildingWandClient.shape(shape, size[0], size[1], size[2], material, update);
    }

    private void queueShape() {
        if (editingShape && !viewingLocalSite) shapeDelay = 5;
    }

    private void geometryFromSelection() {
        var area = BuildingTool.Area.between(BuildingWandClient.first(), BuildingWandClient.second());
        var dims = dimensions.get(shape);
        dims.width = Integer.toString(area.size().getX());
        dims.height = Integer.toString(area.size().getY());
        dims.depth = Integer.toString(area.size().getZ());
        viewingLocalSite = false;
        selectionAnchor = area.min();
        refresh();
        chooseShape();
    }

    void shapeReady(BuildingTool.Preview previous, boolean update) {
        boolean resized = resizeSubmitted && resizeDraft != null;
        BlockPos targetAnchor = resized ? resizeDraft.anchor() : selectionAnchor;
        clearResize(false);
        if (insertingDraft) {
            shapeDraft = null;
            insertingDraft = false;
        }
        viewingLocalSite = false;
        selectionAnchor = null;
        if (!update) sketch.focusNearby();
        var anchor = BuildingWandClient.anchor();
        if (targetAnchor != null) {
            BuildingWandClient.alignGeometry(targetAnchor);
        } else if (anchor != null && alignment != 0) {
            int angle = BuildingWandClient.angle();
            var target = anchor.subtract(alignmentOffset(BuildingWandClient.preview(), angle));
            if (update && previous != null) target = target.offset(alignmentOffset(previous, angle));
            BuildingWandClient.alignGeometry(target);
        }
        editingShape = true;
    }

    void shapeRejected() {
        insertingDraft = false;
        clearResize(true);
        selectionAnchor = null;
        if (shapeDelay < 0) useActiveGeometry();
    }

    private void useActiveGeometry() {
        var geometry = shapeDraft == null ? BuildingWandClient.activeGeometry() : shapeDraft.geometry();
        editingShape = geometry != null;
        if (geometry != null) {
            restoreShapeFields(geometry.shape(), geometry.a(), geometry.b(), geometry.c(), geometry.material());
        }
    }

    private boolean beginResize(double x, double y) {
        if (shapeDelay >= 0 || shapeDraft == null && !BuildingWandClient.canRequestShape()) return false;
        var geometry = shapeDraft == null ? BuildingWandClient.activeGeometry() : shapeDraft.geometry();
        var grip = sketch.resizeGrip(x, y);
        if (geometry == null || grip == null || minecraft.level == null) return false;
        resizeDrag = new BuildingShapeResize(geometry, shapeDraft == null ? BuildingWandClient.anchor() : shapeDraft.anchor(),
                shapeDraft == null ? BuildingWandClient.angle() : 0, grip, minecraft.level.getHeight());
        return true;
    }

    private void resizeShape(double dx, double dy) {
        var draft = resizeDrag.at(dx, dy);
        if (draft.equals(resizeDraft)) return;
        resizeDraft = draft;
        sketch.resizeTo(draft.drawing());
        var input = dimensions.get(shape);
        input.width = Integer.toString(draft.a());
        if (draft.b() > 0) input.height = Integer.toString(draft.b());
        if (draft.c() > 0) input.depth = Integer.toString(draft.c());
        if (shapeWidth != null) shapeWidth.setValue(input.width);
        if (shapeHeight != null) shapeHeight.setValue(input.height);
        if (shapeDepth != null) shapeDepth.setValue(input.depth);
    }

    private void finishResize() {
        var start = resizeDrag.initial();
        resizeDrag = null;
        if (resizeDraft == null || resizeDraft.a() == start.a() && resizeDraft.b() == start.b() && resizeDraft.c() == start.c()) {
            clearResize(false);
            return;
        }
        resizeSubmitted = true;
        chooseShape();
    }

    private void clearResize(boolean restore) {
        boolean changed = resizeDrag != null || resizeSubmitted;
        resizeDrag = null;
        resizeDraft = null;
        resizeSubmitted = false;
        sketch.clearResize();
        if (changed && restore) useActiveGeometry();
    }

    private void previewShapeDraft(int[] size) {
        try {
            var geometry = new BuildingWandClient.Geometry(shape, size[0], size[1], size[2], material);
            var spec = new BuildingTool.ShapeSpec(shape, size[0], size[1], size[2], material);
            var preview = BuildingTool.previewShape(spec);
            BlockPos anchor = resizeSubmitted ? resizeDraft.anchor() : selectionAnchor;
            if (anchor == null) {
                anchor = shapeDraft == null ? sceneryAnchor : shapeDraft.anchor();
                if (alignment != 0) {
                    anchor = anchor.subtract(alignmentOffset(preview, 0));
                    if (shapeDraft != null) anchor = anchor.offset(alignmentOffset(shapeDraft.preview(), 0));
                }
            }
            if (shapeDraft == null) sketch.focusNearby();
            shapeDraft = new ShapeDraft(geometry, preview, anchor);
            selectionAnchor = null;
            clearResize(false);
            viewingLocalSite = false;
            editingShape = true;
            BuildingWandClient.setStatus(BuildingWandClient.projectionCount() >= BuildingWandPackets.MAX_PROJECTIONS
                    ? "草稿可编辑 · 投影已满，移除一项后可加入" : "草稿可编辑 · 点击「加入投影」");
        } catch (CommandSyntaxException ex) {
            shapeRejected();
            BuildingWandClient.setStatus(ex.getRawMessage().getString());
        }
    }

    private void insertShapeDraft() {
        if (shapeDraft == null || !BuildingWandClient.canRequestShape()
                || BuildingWandClient.projectionCount() >= BuildingWandPackets.MAX_PROJECTIONS) return;
        var geometry = shapeDraft.geometry();
        selectionAnchor = shapeDraft.anchor();
        insertingDraft = true;
        shapeDelay = -1;
        BuildingWandClient.shape(geometry.shape(), geometry.a(), geometry.b(), geometry.c(), geometry.material(), false);
    }

    void restoreShapeFields(Shape restored, int a, int b, int c, BlockState state) {
        if (currentPage != Page.GEOMETRY) return;
        shape = restored;
        material = state;
        var input = dimensions.computeIfAbsent(shape, ignored -> new Dimensions());
        input.width = Integer.toString(a);
        if (b > 0) input.height = Integer.toString(b);
        if (c > 0) input.depth = Integer.toString(c);
        shapeDelay = -1;
    }

    private BlockPos alignmentOffset(BuildingTool.Preview projection, int angle) {
        var size = projection.size();
        boolean rotated = angle == 90 || angle == 270;
        return new BlockPos((rotated ? size.getZ() : size.getX()) / 2,
                alignment == 2 ? size.getY() / 2 : 0, (rotated ? size.getX() : size.getZ()) / 2);
    }

    private void records() {
        int x = left + 12;
        int width = recordColumnWidth();
        int y = paneTop;
        int col = (width - 4) / 2;
        int other = x + col + 4;
        boolean available = !BuildingWandClient.busy();
        button("取准星 A", x, y + 31, col, 15, () -> BuildingWandClient.corner(true)).active = available;
        button("取准星 B", other, y + 31, width - col - 4, 15, () -> BuildingWandClient.corner(false)).active = available;
        button("输入 A", x, y + 48, col, 15, () -> editCorner(true)).active = available;
        button("输入 B", other, y + 48, width - col - 4, 15, () -> editCorner(false)).active = available;
        button("清空选区", x, y + 65, col, 15, BuildingWandClient::clearSelection).active = available;
        button("交换 A/B", other, y + 65, width - col - 4, 15, BuildingWandClient::swapSelection).active =
                available && BuildingWandClient.first() != null && BuildingWandClient.second() != null;
        field("显示名称", saveTitle, x, y + 84, width, 64, value -> {
            saveTitle = value;
            validateSave();
        }).setHint(Component.literal("显示名称"));
        field("建筑编号", saveName, x, y + 104, width, 32, value -> {
            saveName = value;
            validateSave();
        }).setHint(Component.literal("建筑编号（可留空）"));
        var paper = button(blankInBook ? "取出空白稿纸" : "放入空白稿纸", x, y + 126, col, 17, () -> {
            blankInBook = !blankInBook;
            refresh();
        });
        paper.active = available && (paperCount > 0 || blankInBook);
        paper.setTooltip(Tooltip.create(Component.literal(paperCount > 0 ? "背包内空白稿纸 ×" + paperCount
                : "背包里没有空白稿纸。可用一张纸合成。")));
        save = action("写入稿纸", other, y + 126, width - col - 4, 17, PRIMARY, () -> BuildingWandClient.save(
                saveName.isEmpty() ? "paper_" + UUID.randomUUID().toString().substring(0, 12) : saveName, saveTitle));
        history(x + width + 12, y + 31, panelWidth - 36 - width);
        validateSave();
    }

    private int recordColumnWidth() { return (panelWidth - 36) / 2; }

    private void editCorner(boolean first) {
        BlockPos initial = first ? BuildingWandClient.first() : BuildingWandClient.second();
        minecraft.setScreen(new BuildingPositionScreen(this, initial, at -> BuildingWandClient.setCorner(at, first)));
    }

    private void validateSave() {
        if (save == null) return;
        fieldError = "";
        if (!saveName.isEmpty() && !BuildingTool.validName(saveName)) fieldError = "编号须以小写字母或数字开头。";
        else if (BuildingWandClient.personal().contains(saveName)) fieldError = "这个建筑编号已存在。";
        save.active = blankInBook && paperCount > 0 && !BuildingWandClient.busy()
                && (!saveTitle.isBlank() || !saveName.isEmpty()) && fieldError.isEmpty()
                && BuildingWandClient.first() != null && BuildingWandClient.second() != null;
    }

    private void placementControls() {
        if (viewingLocalSite) return;
        boolean available = !BuildingWandClient.busy();
        int width = contentRight - railLeft;
        int half = (width - 3) / 2;
        int other = railLeft + half + 3;
        int start = paneTop + 31;
        int stride = Math.clamp((artBottom - start) / 6, 12, 18);
        int h = stride - 2;
        if (placementDetails) {
            adjustmentControls(width, start, stride, h, available);
            return;
        }
        String lockKey = BuildingWandClient.LOCK.getTranslatedKeyMessage().getString();
        placementButton(BuildingWandClient.following() ? "锁定位置" : "跟随准星", "切换锁定或跟随准星 · " + lockKey,
                railLeft, start, width, h, BuildingWandClient::toggleFollow).active = available;
        String rotateKey = BuildingWandClient.ROTATE.getTranslatedKeyMessage().getString();
        placementButton("旋转", "旋转 90° · " + rotateKey,
                railLeft, start + stride, half, h, BuildingWandClient::rotate).active = available;
        String mirror = switch (BuildingWandClient.mirror()) {
            case NONE -> "镜像";
            case FRONT_BACK -> "镜像 X";
            case LEFT_RIGHT -> "镜像 Z";
        };
        placementButton(mirror, "切换镜像 · M", other, start + stride, width - half - 3, h,
                BuildingWandClient::cycleMirror).active = available;
        button("坐标", railLeft, start + 2 * stride, half, h,
                () -> minecraft.setScreen(new BuildingPositionScreen(this, BuildingWandClient.anchor(),
                        BuildingWandClient::setAnchor))).active = available;
        button("微调", other, start + 2 * stride, width - half - 3, h, () -> {
            placementDetails = true;
            refresh();
        });
        button("显示设置", railLeft, start + 3 * stride + 3, width, h,
                () -> minecraft.setScreen(new BuildingDisplayScreen(this))).active = available;
    }

    private void adjustmentControls(int width, int start, int stride, int h, boolean available) {
        button("‹ 放置工具", railLeft, start, width, h, () -> { placementDetails = false; refresh(); });
        int gap = 2;
        int col = (width - 3 * gap) / 4;
        int y = start + stride;
        move("←", railLeft, y, col, h, -1, 0, 0);
        move("↑", railLeft + col + gap, y, col, h, 0, 0, -1);
        move("↓", railLeft + 2 * (col + gap), y, col, h, 0, 0, 1);
        move("→", railLeft + 3 * (col + gap), y, width - 3 * (col + gap), h, 1, 0, 0);
        int half = (width - 3) / 2, other = railLeft + half + 3;
        int remainder = width - half - 3;
        placementButton("降低", "降低 Y · PgDn", railLeft, start + 2 * stride, half, h, () -> nudge(0, -1, 0)).active = available;
        placementButton("抬高", "抬高 Y · PgUp", other, start + 2 * stride, remainder, h, () -> nudge(0, 1, 0)).active = available;
        String step = "步长 " + STEPS[stepIndex];
        String label = font.width(step) <= half - 8 ? step : "步 " + STEPS[stepIndex];
        placementButton(label, step + " 格，点击切换", railLeft, start + 3 * stride, half, h, () -> {
            stepIndex = (stepIndex + 1) % STEPS.length;
            refresh();
        });
        placementButton("复位", "恢复初始位置和朝向 · 0", other, start + 3 * stride, remainder, h, this::resetPose).active = available;
        placementButton("冲突标记 " + (showConflicts ? "开" : "关"), "显示或隐藏冲突标记 · C",
                railLeft, start + 4 * stride, width, h, this::toggleConflictMarkers);
        button("再放一份", railLeft, start + 5 * stride, width, h, BuildingWandClient::duplicateProjection)
                .active = available && BuildingWandClient.projectionCount() < BuildingWandPackets.MAX_PROJECTIONS;
    }

    private Button placementButton(String label, String tooltip, int x, int y, int width, int height, Runnable press) {
        var control = button(label, x, y, width, height, press);
        control.setTooltip(Tooltip.create(Component.literal(tooltip)));
        return control;
    }

    private void bookActions() {
        int y = artBottom + 23;
        worldActions(y);
        if (viewingLocalSite) {
            siteActions(y);
            return;
        }
        if (!hasBookProjection()) return;
        boolean available = !BuildingWandClient.busy();
        if (placementState != PlacementState.PLACED) button("复原 F", contentLeft + 62, y, 44, 16, sketch::focusSelected);
        if (BuildingWandClient.preview() == null) {
            button("取出稿纸", contentRight - 128, y, 60, 16, () -> {
                clearPlacementReceipt();
                refresh();
            });
            return;
        }
        action(BuildingWandClient.placing() ? "停止作业" : "取出稿纸", contentRight - 142, y, 60, 16, DANGER, () -> {
            if (BuildingWandClient.placing()) BuildingWandClient.stop();
            else BuildingWandClient.removeInstance(BuildingWandClient.activeId());
        }).active = available || BuildingWandClient.placing();
        String placeLabel = BuildingWandClient.creative()
                ? BuildingWandClient.canReplace() ? "覆盖放置 ⏎" : "确认放置 ⏎"
                : "提交施工 ⏎";
        action(placeLabel, contentRight - 78, y, 78, 16, COMMIT, this::placeFromBook)
                .active = available && BuildingWandClient.placementHeightError().isEmpty();
    }

    private void worldActions(int y) {
        if (BuildingWandClient.preview() != null && !BuildingWandClient.busy()) {
            String key = BuildingWandClient.LOCK.getTranslatedKeyMessage().getString();
            placementButton("去世界跟随", "合书后投影跟随准星 · " + key + " 锁定位置",
                    contentLeft, y, 58, 16, this::followInWorld);
        } else {
            button("查看世界", contentLeft, y, 58, 16, this::onClose);
        }
        if (placementState == PlacementState.PLACED && BuildingWandClient.creative()) {
            var saveBuilt = action("另存实物", contentLeft + 62, y, 60, 16, COMMIT, BuildingWandClient::selectBuilt);
            saveBuilt.active = !BuildingWandClient.busy();
            saveBuilt.setTooltip(Tooltip.create(Component.literal("在世界中改完建筑后，选取最近一次放置的范围并另存。")));
        }
    }

    private void followInWorld() {
        BuildingWandClient.setFollowing(true);
        onClose();
    }

    private boolean showPlacementHistory() {
        return currentPage != Page.GEOMETRY && placementState != PlacementState.NONE && BuildingWandClient.creative();
    }

    private int editActionsWidth() {
        return 2 * EDIT_BUTTON_WIDTH + 3 + (showPlacementHistory() ? PLACEMENT_UNDO_WIDTH + 3 : 0);
    }

    private void editActions() {
        int y = artBottom + 3;
        int x = contentRight - editActionsWidth();
        placementButton("撤销", "撤销上一次投影编辑 · Ctrl+Z", x, y, EDIT_BUTTON_WIDTH, 16,
                () -> BuildingWandClient.editHistory(false)).active = BuildingWandClient.canEditHistory(false);
        placementButton("重做", "重做上一次投影编辑 · Ctrl+Y", x + EDIT_BUTTON_WIDTH + 3, y,
                EDIT_BUTTON_WIDTH, 16, () -> BuildingWandClient.editHistory(true)).active = BuildingWandClient.canEditHistory(true);
        if (showPlacementHistory()) {
            boolean redo = placementState == PlacementState.UNDONE;
            placementButton(redo ? "重做放置" : "撤销放置", "恢复最近一次放置前后的世界方块",
                    contentRight - PLACEMENT_UNDO_WIDTH, y, PLACEMENT_UNDO_WIDTH, 16,
                    () -> BuildingWandClient.history(redo)).active = !BuildingWandClient.busy();
        }
    }

    private void siteActions(int y) {
        button("查看投影", contentRight - 60, y, 60, 16, this::focusPlacementSite);
        if (BuildingWandClient.preview() != null) {
            button("移到此处", contentRight - 124, y, 60, 16, () -> {
                BuildingWandClient.setAnchor(sceneryAnchor);
                if (Objects.equals(sceneryAnchor, BuildingWandClient.anchor())) focusPlacementSite();
            }).active = !BuildingWandClient.busy();
        }
    }

    private void focusPlacementSite() {
        viewingLocalSite = false;
        sketch.focusSelected();
        refresh();
    }

    private void move(String label, int x, int y, int w, int h, int dx, int dy, int dz) {
        var button = button(label, x, y, w, h, () -> nudge(dx, dy, dz));
        button.active = !BuildingWandClient.busy();
        button.setTooltip(Tooltip.create(Component.literal("按住 Shift 左拖画布可平移建筑")));
    }

    private void nudge(int x, int y, int z) {
        int step = STEPS[stepIndex];
        BuildingWandClient.nudge(step * x, step * y, step * z);
    }

    private void resetPose() {
        BuildingWandClient.resetPose(initialAnchor, initialAngle, initialMirror);
    }

    private void toggleConflictMarkers() {
        showConflicts = !showConflicts;
        refresh();
    }

    private void placeFromBook() {
        if (viewingLocalSite || BuildingWandClient.preview() == null || BuildingWandClient.busy()) return;
        if (!BuildingWandClient.creative()) {
            BuildingWandClient.submitConstruction(false, false);
            return;
        }
        if (!BuildingWandClient.canReplace()) {
            BuildingWandClient.place();
            return;
        }
        minecraft.setScreen(new BuildingBookConfirmScreen(confirmed -> {
            minecraft.setScreen(this);
            if (confirmed) BuildingWandClient.replace();
        }, Component.literal("覆盖冲突方块？"), Component.literal(BuildingWandClient.placementCheck()
                + "。继续会替换冲突方块及其内容。"), "覆盖并放置"));
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (resizeDrag != null && event.key() != GLFW.GLFW_KEY_ESCAPE) return true;
        if (currentPage.hasCanvas() && !(getFocused() instanceof EditBox) && event.hasControlDownWithQuirk()) {
            if (event.key() == GLFW.GLFW_KEY_Z || event.key() == GLFW.GLFW_KEY_Y) {
                BuildingWandClient.editHistory(event.key() == GLFW.GLFW_KEY_Y);
                return true;
            }
        }
        if (!currentPage.hasCanvas() || getFocused() instanceof EditBox
                || event.hasControlDownWithQuirk() || event.hasAltDown()) {
            return super.keyPressed(event);
        }
        if (event.key() == GLFW.GLFW_KEY_F && hasScene()) {
            if (viewingLocalSite) focusPlacementSite();
            else if (currentPage == Page.COMBINATION) sketch.reset();
            else sketch.focusSelected();
            return true;
        }
        if (!adjustableProjection()) return super.keyPressed(event);
        if (currentPage == Page.BOOK && event.isConfirmation() && getFocused() == null) {
            placeFromBook();
            return true;
        }
        if (BuildingWandClient.ROTATE.matches(event)) {
            BuildingWandClient.rotate();
            return true;
        }
        if (BuildingWandClient.LOCK.matches(event)) {
            BuildingWandClient.toggleFollow();
            return true;
        }
        switch (event.key()) {
            case GLFW.GLFW_KEY_M -> BuildingWandClient.cycleMirror();
            case GLFW.GLFW_KEY_C -> toggleConflictMarkers();
            case GLFW.GLFW_KEY_0 -> resetPose();
            case GLFW.GLFW_KEY_LEFT -> nudge(-1, 0, 0);
            case GLFW.GLFW_KEY_RIGHT -> nudge(1, 0, 0);
            case GLFW.GLFW_KEY_UP -> nudge(0, 0, -1);
            case GLFW.GLFW_KEY_DOWN -> nudge(0, 0, 1);
            case GLFW.GLFW_KEY_PAGE_UP -> nudge(0, 1, 0);
            case GLFW.GLFW_KEY_PAGE_DOWN -> nudge(0, -1, 0);
            default -> { return super.keyPressed(event); }
        }
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        leatherPanel(graphics, left, top, left + panelWidth, top + panelHeight);
        if (!topCollapsed) graphics.renderItem(codex, left + 9, top + 9);
        if (currentPage.hasCanvas()) {
            drawCanvasPage(graphics, mouseX, mouseY);
        } else if (currentPage == Page.RECORDS) {
            drawRecords(graphics);
        } else {
            line(graphics, "查询施工进度与材料", paneTop + 4, MUTED);
            line(graphics, BuildingWandClient.constructionSummary(), paneTop + 22, ACCENT);
            line(graphics, BuildingWandClient.status(), top + panelHeight - 24, ACCENT);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        if (paperShelfOpen() && draggingPaper && pressedCard != null) {
            pressedCard.draw(graphics, mouseX + 5, mouseY + 5, pressedCard.getWidth(), pressedCard.getHeight(), true);
        }
    }

    private void drawCanvasPage(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(contentLeft - 3, paneTop - 2, contentRight + 3,
                bottomCollapsed ? artBottom + 1 : artBottom + 41, 0xFFECD1A2);
        boolean hover = paperShelfOpen() && draggingPaper && overBook(mouseX, mouseY);
        drawDrawingFrame(graphics, bookTop, artBottom, hover);
        var projection = canvasProjection();
        drawScene(graphics, projection);
        if (currentPage == Page.BOOK && !hasBookProjection() || currentPage == Page.COMBINATION && projection == null
                && BuildingWandClient.projectionCount() == 0) drawEmptyBook(graphics, hover);
        if (!topCollapsed) drawCanvasCaption(graphics, projection);
        if (!leftCollapsed && currentPage == Page.COMBINATION && !compositionPapers && BuildingWandClient.projectionCount() == 0) {
            bookText(graphics, "暂无投影", contentLeft + 2, paneTop + 24, shelfWidth - 4, NOTES);
        }
        if (!rightCollapsed) drawRailCaption(graphics, projection);
        if (!bottomCollapsed) drawCanvasFooter(graphics, projection);
        else if (viewingLocalSite) canvasNotice(graphics, "当前位置 · F 查看投影", artBottom - 15, GREEN_INK);
        else drawCanvasWarning(graphics);
    }

    private PlacedPaper canvasProjection() {
        if (currentPage == Page.GEOMETRY && shapeDraft != null) {
            return new PlacedPaper(0, shapeDraft.preview(), shapeDraft.geometry().shape().label(), shapeDraft.anchor(), 0, Mirror.NONE);
        }
        if (viewingLocalSite) return null;
        if (adjustableProjection()) {
            return new PlacedPaper(BuildingWandClient.activeId(), BuildingWandClient.preview(), BuildingWandClient.name(),
                    BuildingWandClient.anchor(), BuildingWandClient.angle(), BuildingWandClient.mirror());
        }
        if (currentPage == Page.BOOK) return placedPaper;
        if (currentPage == Page.COMBINATION) {
            var entries = BuildingWandClient.parked();
            if (!entries.isEmpty()) {
                var p = entries.getFirst();
                return new PlacedPaper(p.id(), p.preview(), p.name(), p.anchor(), p.angle(), p.mirror());
            }
        }
        return null;
    }

    private void drawScene(GuiGraphics graphics, PlacedPaper projection) {
        BlockPos anchor = projection != null ? projection.anchor : sceneryAnchor;
        if (!viewingLocalSite && projection == null && currentPage == Page.GEOMETRY
                && BuildingWandClient.preview() != null) anchor = BuildingWandClient.anchor();
        if (projection == null || projection == placedPaper) {
            sketch.prepareScene();
            sketch.section(-1);
        } else {
            sketch.prepare(projection.preview, projection.angle, projection.mirror);
            boolean section = currentPage == Page.GEOMETRY && cuttingShape;
            sketch.section(section ? (projection.preview.size().getY() - 1) / 2 : -1);
        }
        boolean showCompanions = currentPage == Page.COMBINATION || currentPage == Page.BOOK && adjustableProjection();
        sketch.companions(showCompanions && projection != null ? companionLayers(anchor, projection.id) : List.of());
        sketch.followPlacement(BuildingWandClient.creative());
        var scenery = sketch.scenery(minecraft.level, anchor);
        sketch.render(graphics, bookLeft + 1, bookTop + 1, artRight - bookLeft - 2, artBottom - bookTop - 2,
                scenery, conflictMarkers(anchor));

        if (scenery.sampled() && !scenery.incomplete() && !scenery.faces().isEmpty()) return;
        String label = !scenery.sampled() ? "附近区块未加载" : scenery.incomplete() ? "周围区块部分加载" : "附近没有方块";
        canvasNotice(graphics, label, bookTop + 4, GREEN_INK);
    }

    private List<BlockPos> conflictMarkers(BlockPos anchor) {
        if (!showConflicts || !adjustableProjection() || anchor == null) return List.of();
        var markers = new ArrayList<BlockPos>();
        for (BlockPos pos : BuildingWandClient.markers()) markers.add(pos.subtract(anchor));
        BlockPos first = BuildingWandClient.firstServerConflict();
        if (first != null && !BuildingWandClient.markers().contains(first)) markers.add(first.subtract(anchor));
        var overlap = BuildingWandClient.assemblyMarker();
        if (overlap != null) markers.add(overlap.subtract(anchor));
        return markers;
    }

    private void drawEmptyBook(GuiGraphics graphics, boolean hover) {
        int centerX = (bookLeft + artRight) / 2;
        int centerY = (bookTop + artBottom) / 2;
        String instruction = hover ? "松开稿纸" : leftCollapsed ? "展开左栏选择稿纸"
                : currentPage == Page.COMBINATION && !compositionPapers ? "从「稿纸」拖入" : "拖入稿纸";
        int textWidth = Math.min(artRight - bookLeft - 10, font.width(instruction)) + 8;
        graphics.fill(centerX - textWidth / 2, centerY - 3, centerX + (textWidth + 1) / 2, centerY + 11, 0xEDF8E4BB);
        drawCentered(graphics, instruction, centerX, centerY, artRight - bookLeft - 10, INK);
    }

    private void drawCanvasCaption(GuiGraphics graphics, PlacedPaper projection) {
        int room = artRight - bookLeft - (showsGroupButton() ? 78 : 43);
        String title = viewingLocalSite ? "当前位置附近" : switch (currentPage) {
            case COMBINATION -> sketch.focusingSelected() && projection != null ? "当前 · " + projection.title
                    : "投影 " + BuildingWandClient.projectionCount() + " · 已选 " + BuildingWandClient.markedCount();
            case GEOMETRY -> projection == null ? "放置点附近" : resizeDraft == null ? dimensionsLabel(projection.preview)
                    : resizeDraft.drawing().size().getX() + "×" + resizeDraft.drawing().size().getY()
                            + "×" + resizeDraft.drawing().size().getZ();
            default -> projection == null ? "放置点附近" : projection.title + " · " + dimensionsLabel(projection.preview);
        };
        bookText(graphics, title, bookLeft + 2, paneTop + 6, room, INK);
    }

    private static String dimensionsLabel(BuildingTool.Preview preview) {
        var size = preview.size();
        return size.getX() + "×" + size.getY() + "×" + size.getZ() + " · " + preview.totalCells() + " 格";
    }

    private void drawRailCaption(GuiGraphics graphics, PlacedPaper projection) {
        int room = contentRight - railLeft - 4;
        if (currentPage == Page.BOOK && (projection != null || viewingLocalSite)) {
            if (adjustableProjection()) {
                String pose = projection.angle + "° · " + (BuildingWandClient.following() ? "跟随准星" : "已锁定");
                bookText(graphics, pose, railLeft + 2, paneTop + 4, room, GREEN_INK);
            }
            if (viewingLocalSite) bookText(graphics, "当前位置", railLeft + 2, paneTop + 4, room, GREEN_INK);
            bookText(graphics, pos(viewingLocalSite ? sceneryAnchor : projection.anchor), railLeft + 2, paneTop + 16, room, NOTES);
        } else if (currentPage == Page.GEOMETRY) {
            int y = paneTop + 6;
            bookText(graphics, shape.usesSelection() ? "宽度" : "半径", railLeft + 1, y, 31, INK);
            if (shape.usesSelection() || shape.cylinder()) {
                y += 19;
                bookText(graphics, "高度", railLeft + 1, y, 31, INK);
            }
            if (shape.usesSelection()) {
                y += 19;
                bookText(graphics, "深度", railLeft + 1, y, 31, INK);
            }
        } else if (currentPage == Page.COMBINATION) {
            bookText(graphics, "组合操作", railLeft + 2, paneTop + 3, room, NOTES);
        }
    }

    private void drawCanvasFooter(GuiGraphics graphics, PlacedPaper projection) {
        int room = contentRight - contentLeft - editActionsWidth() - 8;
        String status = viewingLocalSite ? "已显示当前位置的场景 · 原投影仍在放置点" : BuildingWandClient.status();
        String warning = placementWarning();
        if (currentPage == Page.GEOMETRY && !fieldError.isEmpty()) warning = fieldError;
        if (warning.isEmpty() && status.isBlank() && currentPage == Page.BOOK && projection != null) {
            status = adjustableProjection() ? BuildingWandClient.placementCheck() : "建筑已放置";
        }
        if (status.isBlank() && currentPage == Page.GEOMETRY) {
            status = projection == null ? "点击左栏图形即可预览" : "放置坐标 " + pos(projection.anchor);
        }
        bookText(graphics, warning.isEmpty() ? status : warning, contentLeft + 2, artBottom + 3, room,
                warning.isEmpty() ? GREEN_INK : RED_INK);
        if (hasScene()) {
            String camera = editingCanvasShape()
                    ? "拖面改尺寸 · 空白处旋转 · 滚轮缩放" : "左拖旋转 · 中键平移 · 滚轮缩放";
            String drag = camera + " · Shift 左拖移位 · Ctrl 左拖调高";
            String hint = adjustableProjection() && font.width(drag) <= room ? drag : camera;
            if (sketch.simplified() && font.width(hint + " · 简化预览") <= room) hint += " · 简化预览";
            if (!warning.isEmpty() && !status.isBlank() && !status.equals(warning)) hint = status;
            bookText(graphics, hint, contentLeft + 2, artBottom + 13, room, NOTES);
        }
    }

    private String placementWarning() {
        if (!adjustableProjection()) return "";
        String height = BuildingWandClient.placementHeightError();
        if (!height.isEmpty()) return height;
        if (currentPage == Page.COMBINATION && BuildingWandClient.warnedAssembly()) return BuildingWandClient.status();
        return BuildingWandClient.hasConflicts() ? BuildingWandClient.placementCheck() : "";
    }

    private void drawCanvasWarning(GuiGraphics graphics) {
        String warning = placementWarning();
        if (!warning.isEmpty()) canvasNotice(graphics, warning, artBottom - 15, RED_INK);
    }

    private void canvasNotice(GuiGraphics graphics, String message, int y, int color) {
        int room = artRight - bookLeft - 10;
        int noticeWidth = Math.min(room, font.width(message) + 6);
        graphics.fill(bookLeft + 4, y, bookLeft + 4 + noticeWidth, y + 12, 0xF2F8E4BB);
        bookText(graphics, message, bookLeft + 7, y + 2, noticeWidth - 6, color);
    }

    private void drawRecords(GuiGraphics graphics) {
        int x = left + 12;
        int width = recordColumnWidth();
        int right = x + width + 12;
        int y = paneTop + 3;
        bookText(graphics, "记录建筑", x, y, width, 0xFFF4DEB5);
        bookText(graphics, "放置历史", right, y, width, 0xFFF4DEB5);
        int col = (width - 4) / 2;
        var a = BuildingWandClient.first();
        var b = BuildingWandClient.second();
        bookText(graphics, "A " + pos(a), x, y + 16, col, ACCENT);
        bookText(graphics, "B " + pos(b), x + col + 4, y + 16, width - col - 4, ACCENT);
        bookText(graphics, BuildingWandClient.creative() ? "本维度的直接放置" : "工单可用于选中竣工范围",
                right, y + 16, width, MUTED);
        String detail = a == null || b == null ? "" : dimensionsOfSelection(a, b);
        if (paperCount == 0) detail = "背包里没有空白稿纸";
        bookText(graphics, detail, x, y + 145, width, MUTED);
        String status = fieldError.isEmpty() ? BuildingWandClient.status() : fieldError;
        line(graphics, status, top + panelHeight - 40, fieldError.isEmpty() ? ACCENT : WARNING);
    }

    private static String dimensionsOfSelection(BlockPos a, BlockPos b) {
        var size = BuildingTool.Area.between(a, b).size();
        return "选区 " + size.getX() + "×" + size.getY() + "×" + size.getZ();
    }

    private List<BuildingBookProjection.Layer> companionLayers(BlockPos anchor, int activeId) {
        if (anchor == null) return List.of();
        return BuildingWandClient.parked().stream()
                .filter(p -> p.id() != activeId)
                .map(p -> new BuildingBookProjection.Layer(p.id(), p.preview(), p.anchor().subtract(anchor), p.angle(), p.mirror()))
                .toList();
    }

    private void selectAt(double x, double y) {
        var anchor = BuildingWandClient.anchor();
        if (anchor == null || BuildingWandClient.busy()) return;
        var entries = BuildingWandClient.parked();
        for (int i = entries.size() - 1; i >= 0; i--) {
            var p = entries.get(i);
            var offset = p.anchor().subtract(anchor);
            var size = p.preview().size();
            boolean turned = p.angle() == 90 || p.angle() == 270;
            var point = sketch.point(offset.getX() + (turned ? size.getZ() : size.getX()) / 2F,
                    offset.getY() + size.getY() / 2F, offset.getZ() + (turned ? size.getX() : size.getZ()) / 2F);
            if (point != null && point.hit(x, y, 12)) {
                BuildingWandClient.switchProjection(p.id());
                return;
            }
        }
    }

    private void drawDrawingFrame(GuiGraphics graphics, int y, int bottom, boolean hover) {
        int width = artRight - bookLeft;
        graphics.fill(bookLeft, y, artRight, bottom, hover ? 0xFFDDE0B2 : 0xFFF8E4BB);
        graphics.renderOutline(bookLeft, y, width, bottom - y, hover ? 0xFF607D69 : 0xFFAD875C);
    }

    private void bookText(GuiGraphics graphics, String text, int x, int y, int maxWidth, int color) {
        graphics.drawString(font, font.plainSubstrByWidth(text, Math.max(0, maxWidth)), x, y, color, false);
    }

    private void drawCentered(GuiGraphics graphics, String text, int x, int y, int maxWidth, int color) {
        String visible = font.plainSubstrByWidth(text, Math.max(0, maxWidth));
        graphics.drawString(font, visible, x - font.width(visible) / 2, y, color, false);
    }

    private void line(GuiGraphics graphics, String text, int y, int color) {
        graphics.drawString(font, font.plainSubstrByWidth(text, panelWidth - 24), left + 12, y, color);
    }

    private EditBox field(String name, String value, int x, int y, int w, int limit,
                          java.util.function.Consumer<String> changed) {
        EditBox field = new BuildingBookField(font, x, y, w, 18, Component.literal(name));
        field.setMaxLength(limit);
        field.setValue(value);
        field.setResponder(changed);
        return addRenderableWidget(field);
    }

    private static String pos(BlockPos pos) {
        return pos == null ? "未选" : pos.toShortString();
    }

    private static String label(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        if (path.startsWith("player_buildings/")) return path.substring("player_buildings/".length());
        String suffix = "";
        if (path.endsWith("_acacia")) { path = path.substring(0, path.length() - 7); suffix = " · 金合欢"; }
        if (path.endsWith("_birch")) { path = path.substring(0, path.length() - 6); suffix = " · 白桦"; }
        if (path.endsWith("_spruce")) { path = path.substring(0, path.length() - 7); suffix = " · 云杉"; }
        return switch (path) {
            case "house_cottage_small" -> "小民居";
            case "house_cottage_medium" -> "中型民居";
            case "house_cottage_large" -> "大型民居";
            case "forge" -> "铁匠铺";
            case "stable" -> "马厩";
            case "vilg_1" -> "村庄一";
            case "vilg_2" -> "村庄二";
            case "camp_bandit_small" -> "小营地";
            case "chapel_misty_moon" -> "雾月礼拜堂";
            case "watchtower_stone_large" -> "大型石塔";
            default -> path;
        } + suffix;
    }

    @Override public void onClose() {
        minecraft.setScreen(null);
        BuildingWandClient.showControls();
    }
}
