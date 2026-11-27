package com.jgeted.sagadyssey.core.structure.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Mirror;

import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.PAPER;
import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.PRIMARY;

final class BuildingDisplayScreen extends BuildingBookScreen {
    private static final String[] MODES = {"显示方块", "仅边框", "隐藏", "仅差异", "方块纹理"};
    private final Screen parent;
    private final int lastLayer;
    private int mode = BuildingWandClient.displayMode();
    private int opacity = BuildingWandClient.opacity();
    private Mirror mirror = BuildingWandClient.mirror();
    private EditBox low;
    private EditBox high;
    private String error = "";

    BuildingDisplayScreen(Screen parent) {
        super(Component.literal("投影显示"));
        this.parent = parent;
        lastLayer = BuildingWandClient.preview().size().getY() - 1;
    }

    @Override protected void init() {
        int x = width / 2 - 128;
        int y = height / 2 - 47;
        String initialLow = low == null ? Integer.toString(BuildingWandClient.minLayer()) : low.getValue();
        String initialHigh = high == null ? Integer.toString(BuildingWandClient.maxLayer()) : high.getValue();
        low = number("最低层", x, y, initialLow);
        high = number("最高层", x + 82, y, initialHigh);
        button("全部层", x + 164, y, 92, 20, () -> {
            low.setValue("0");
            high.setValue(Integer.toString(lastLayer));
        });
        control(Component.literal(MODES[mode]), x, y + 28, 117, 20, PAPER, false, button -> {
            mode = (mode + 1) % MODES.length;
            button.setMessage(Component.literal(MODES[mode]));
        });
        control(opacityText(), x + 125, y + 28, 131, 20, PAPER, false, button -> {
            opacity = opacity >= 204 ? 51 : opacity + 51;
            button.setMessage(opacityText());
        });
        control(mirrorText(), x, y + 53, 117, 20, PAPER, false, button -> {
            mirror = switch (mirror) {
                case NONE -> Mirror.FRONT_BACK;
                case FRONT_BACK -> Mirror.LEFT_RIGHT;
                case LEFT_RIGHT -> Mirror.NONE;
            };
            button.setMessage(mirrorText());
        });
        int materialsWidth = BuildingWandClient.creative() ? 61 : 131;
        button("方块清单", x + 125, y + 53, materialsWidth, 20, () -> minecraft.setScreen(new BuildingMaterialsScreen(this)));
        if (BuildingWandClient.creative()) {
            control(continuousText(), x + 191, y + 53, 65, 20, PAPER, false, button -> {
                BuildingWandClient.toggleKeepProjection();
                button.setMessage(continuousText());
            });
        }
        action("应用", x, y + 95, 54, 20, PRIMARY, this::apply);
        button("存草稿", x + 59, y + 95, 62, 20, () -> {
            onClose();
            BuildingWandClient.saveDraft();
        }).active = !BuildingWandClient.busy();
        if (BuildingWandClient.templateProjection()) {
            button("切换收藏", x + 126, y + 95, 65, 20, () -> {
                onClose();
                BuildingWandClient.favorite();
            }).active = !BuildingWandClient.busy();
        }
        button("返回", x + 196, y + 95, 60, 20, this::onClose);
    }

    private EditBox number(String name, int x, int y, String value) {
        var field = new BuildingBookField(font, x, y, 74, 20, Component.literal(name));
        field.setMaxLength(4);
        field.setFilter(text -> text.matches("[0-9]*"));
        field.setValue(value);
        return addRenderableWidget(field);
    }

    private Component opacityText() {
        return Component.literal("不透明度 " + opacity * 100 / 255 + "%");
    }

    private Component continuousText() {
        return Component.literal(BuildingWandClient.keepProjection() ? "连放 ✓" : "连续放置");
    }

    private Component mirrorText() {
        return Component.literal(switch (mirror) {
            case NONE -> "镜像：关";
            case FRONT_BACK -> "镜像：局部 X";
            case LEFT_RIGHT -> "镜像：局部 Z";
        });
    }

    private void apply() {
        try {
            int minimum = Integer.parseInt(low.getValue());
            int maximum = Integer.parseInt(high.getValue());
            if (minimum < 0 || maximum < minimum || maximum > lastLayer) throw new NumberFormatException();
            BuildingWandClient.display(minimum, maximum, mode, opacity, mirror);
            onClose();
        } catch (NumberFormatException ex) {
            error = "请输入 0–" + lastLayer + " 内按顺序排列的层号。";
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = width / 2 - 128;
        int y = height / 2 - 47;
        leatherPanel(graphics, x - 12, y - 48, x + 268, y + 126);
        graphics.drawCenteredString(font, title, width / 2, y - 37, 0xFFFFFFFF);
        graphics.drawString(font, "最低层", x, y - 12, 0xFF69D9D4);
        graphics.drawString(font, "最高层", x + 82, y - 12, 0xFF69D9D4);
        if (!BuildingWandClient.sourceOffset().equals(net.minecraft.core.BlockPos.ZERO)) {
            graphics.drawString(font, "源文件偏移 " + BuildingWandClient.sourceOffset().toShortString(),
                    x, y - 24, 0xFFA8BCCA);
        }
        String hint = switch (mode) {
            case 3 -> "青：缺块  红：冲突  黄：未知 · 大型投影抽样";
            case 4 -> "可见范围内最多显示 1024 个模型，其余保留简化外形。";
            default -> "层号从投影底部 0 开始，放置仍包含完整建筑。";
        };
        graphics.drawString(font, error.isEmpty() ? hint : error,
                x, y + 77, error.isEmpty() ? 0xFFEFF3F6 : 0xFFFFB5A8);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
