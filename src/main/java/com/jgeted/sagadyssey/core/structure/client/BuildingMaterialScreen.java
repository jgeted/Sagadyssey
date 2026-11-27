package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.core.structure.BuildingTool;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.PAPER;
import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.PRIMARY;

final class BuildingMaterialScreen extends BuildingBookScreen {
    private final Screen parent;
    private final Consumer<BlockState> apply;
    private final BlockState current;
    private String id;
    private String error = "";

    BuildingMaterialScreen(Screen parent, BlockState current, Consumer<BlockState> apply) {
        super(Component.literal("选择几何材料"));
        this.parent = parent;
        this.current = current;
        this.apply = apply;
        id = BuiltInRegistries.BLOCK.getKey(current.getBlock()).toString();
    }

    @Override protected void init() {
        int x = width / 2 - 135;
        int y = height / 2 - 53;
        var field = new BuildingBookField(font, x, y, 270, 20, Component.literal("方块编号"));
        field.setMaxLength(100);
        field.setValue(id);
        field.setResponder(value -> id = value);
        addRenderableWidget(field);
        int i = 0;
        for (var block : new net.minecraft.world.level.block.Block[] {
                Blocks.STONE_BRICKS, Blocks.OAK_PLANKS, Blocks.GLASS, Blocks.COBBLESTONE, Blocks.STONE}) {
            control(block.getName(), x + i++ * 55, y + 26, 50, 20, PAPER, false,
                    ignored -> select(block.defaultBlockState()));
        }
        button("取手持方块", x, y + 52, 131, 20, () -> select(BuildingWandClient.materialFromHand()));
        button("取准星方块", x + 139, y + 52, 131, 20, () -> select(BuildingWandClient.materialFromTarget()));
        action("应用编号", x, y + 99, 131, 20, PRIMARY, this::selectId);
        button("返回", x + 139, y + 99, 131, 20, this::onClose);
    }

    private void selectId() {
        Identifier key = Identifier.tryParse(id.strip());
        var block = key == null ? null : BuiltInRegistries.BLOCK.getValue(key);
        if (block == null || !key.equals(BuiltInRegistries.BLOCK.getKey(block))) {
            error = "找不到该方块编号。";
            return;
        }
        select(block == current.getBlock() ? current : block.defaultBlockState());
    }

    private void select(BlockState state) {
        if (state == null) {
            error = "未找到可取用的方块。";
            return;
        }
        try {
            BuildingTool.validateMaterial(state);
            onClose();
            apply.accept(state);
        } catch (CommandSyntaxException ex) {
            error = ex.getRawMessage().getString();
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = width / 2 - 135;
        int y = height / 2 - 53;
        leatherPanel(graphics, x - 12, y - 44, x + 282, y + 131);
        graphics.drawCenteredString(font, title, width / 2, y - 32, 0xFFFFFFFF);
        graphics.drawString(font, font.plainSubstrByWidth(error, 270), width / 2 - 135, y + 79, 0xFFFFB5A8);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
