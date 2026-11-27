package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.core.structure.BuildingTool.MaterialCount;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Comparator;
import java.util.List;

final class BuildingMaterialsScreen extends BuildingBookScreen {
    private final Screen parent;
    private final List<MaterialCount> materials;
    private final boolean replace;
    private final int total;
    private int page;
    private int pageSize;

    BuildingMaterialsScreen(Screen parent) {
        super(Component.literal("蓝图方块清单"));
        this.parent = parent;
        var preview = BuildingWandClient.preview();
        total = preview.totalCells();
        replace = BuildingWandClient.templateProjection();
        materials = preview.materials().stream().sorted(Comparator.comparingInt(MaterialCount::count).reversed()).toList();
    }

    @Override protected void init() {
        pageSize = Math.max(1, (height - 100) / 15);
        page = Math.min(page, maxPage());
        int x = width / 2 - 130;
        int y = height - 36;
        button("上一页", x, y, 64, 20, () -> change(-1)).active = page > 0;
        button("下一页", x + 70, y, 64, 20, () -> change(1)).active = page < maxPage();
        button("返回", x + 194, y, 66, 20, this::onClose);
        int start = page * pageSize;
        for (int i = 0; i < pageSize && start + i < materials.size(); i++) {
            var entry = materials.get(start + i);
            boolean selected = entry.block() == BuildingWandClient.displayMaterial();
            button(selected ? "取消筛选" : "仅看", x + 151, 51 + i * 15, 53, 14, () -> {
                BuildingWandClient.filterMaterial(selected ? null : entry.block());
                rebuildWidgets();
            });
            if (replace) {
                button("替换", x + 208, 51 + i * 15, 50, 14, () -> minecraft.setScreen(
                        new BuildingMaterialScreen(this, entry.block().defaultBlockState(), target -> {
                            minecraft.setScreen(parent);
                            BuildingWandClient.replaceMaterial(entry.block(), target.getBlock());
                        })));
            }
        }
    }

    private int maxPage() {
        return Math.max(0, (materials.size() - 1) / pageSize);
    }

    private void change(int delta) {
        page += delta;
        rebuildWidgets();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        leatherPanel(graphics, width / 2 - 143, 5, width / 2 + 143, height - 6);
        graphics.drawCenteredString(font, title, width / 2, 14, 0xFFFFFFFF);
        graphics.drawCenteredString(font, total + " 格 · " + materials.size() + " 种 · 按结构方块统计",
                width / 2, 31, 0xFFA8BCCA);
        int x = width / 2 - 130;
        int start = page * pageSize;
        for (int i = 0; i < pageSize && start + i < materials.size(); i++) {
            var entry = materials.get(start + i);
            int y = 54 + i * 15;
            graphics.drawString(font, font.plainSubstrByWidth(entry.block().getName().getString(), 105),
                    x, y, 0xFFFFFFFF);
            String count = Integer.toString(entry.count());
            graphics.drawString(font, count, x + 144 - font.width(count), y, 0xFF69D9D4);
        }
        graphics.drawString(font, (page + 1) + "/" + (maxPage() + 1), x + 144, height - 30, 0xFFA8BCCA);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
