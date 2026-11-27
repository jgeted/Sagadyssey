package com.jgeted.sagadyssey.core.command;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.core.structure.BlueprintWork;
import com.jgeted.sagadyssey.core.structure.BuildingTool;
import com.jgeted.sagadyssey.core.structure.BuildingSelection;
import com.jgeted.sagadyssey.core.structure.BuildingTool.Area;
import com.jgeted.sagadyssey.core.structure.BuildingTool.Shape;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.blocks.BlockStateArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Building tool for creative players with the existing structure-command authority. */
public final class BuildingCommand {
    private static final String PREFIX = "/saga build ";
    private static final int PAGE_SIZE = 12;

    private BuildingCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext buildContext) {
        var root = Commands.literal("build").requires(source -> MinecraftApi.hasPermission(source, 2));
        root.executes(ctx -> help(ctx.getSource())).then(Commands.literal("help").executes(ctx -> help(ctx.getSource())));
        root.then(positionCommand("pos1", true)).then(positionCommand("pos2", false));
        root.then(Commands.literal("selection").executes(ctx -> showSelection(ctx.getSource())));
        root.then(Commands.literal("save").then(Commands.argument("name", StringArgumentType.word())
                .executes(BuildingCommand::save)));
        var templates = Commands.argument("template", IdentifierArgument.id()).suggests((ctx, builder) -> {
            var source = ctx.getSource();
            var names = new ArrayList<>(BuildingTool.builtin(source.getLevel()));
            if (source.getEntity() instanceof ServerPlayer player) names.addAll(BuildingTool.saved(player, source.getLevel()));
            return SharedSuggestionProvider.suggest(names, builder);
        });
        var location = Commands.argument("at", BlockPosArgument.blockPos())
                .executes(ctx -> place(ctx, 0))
                .then(Commands.argument("angle", IntegerArgumentType.integer(0, 270))
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(List.of("0", "90", "180", "270"), builder))
                        .executes(ctx -> place(ctx, IntegerArgumentType.getInteger(ctx, "angle"))));
        root.then(Commands.literal("place").then(templates.then(location)));
        root.then(Commands.literal("assign").then(Commands.argument("worker", EntityArgument.entity())
                .then(Commands.argument("template", IdentifierArgument.id())
                        .then(Commands.argument("at", BlockPosArgument.blockPos())
                                .executes(ctx -> assign(ctx, 0))
                                .then(Commands.argument("angle", IntegerArgumentType.integer(0, 270))
                                        .executes(ctx -> assign(ctx, IntegerArgumentType.getInteger(ctx, "angle"))))))));
        root.then(workStatus("workstatus", false)).then(workStatus("cancelwork", true));
        root.then(Commands.literal("worksupply").then(Commands.argument("worker", EntityArgument.entity())
                .then(Commands.argument("warehouse", StringArgumentType.word()).executes(ctx -> {
                    var source = ctx.getSource();
                    var warehouse = uuid(ctx, "warehouse", "仓库");
                    BlueprintWork.bindWarehouse(builder(source), worker(ctx), warehouse);
                    source.sendSuccess(() -> Component.literal("已绑定领料仓库。调拨时将重新核对材料权利。"), false);
                    return 1;
                }))));
        root.then(Commands.literal("registerwork").then(Commands.argument("worker", EntityArgument.entity())
                .then(Commands.argument("settlement", StringArgumentType.word()).executes(ctx -> {
                    var source = ctx.getSource();
                    var id = BlueprintWork.registerCompletedSite(builder(source), worker(ctx), uuid(ctx, "settlement", "聚落"));
                    source.sendSuccess(() -> Component.literal("已核验并登记工单建筑 " + id), false);
                    return 1;
                }))));
        root.then(Commands.literal("share").then(Commands.argument("name", StringArgumentType.word())
                .then(Commands.argument("recipient", EntityArgument.player()).executes(ctx -> {
                    var source = ctx.getSource();
                    var id = BuildingTool.share(builder(source), EntityArgument.getPlayer(ctx, "recipient"),
                            StringArgumentType.getString(ctx, "name"));
                    source.sendSuccess(() -> Component.literal("已分享只读蓝图版本 " + id), false);
                    return 1;
                }))));
        root.then(Commands.literal("revoke").then(Commands.argument("recipient", EntityArgument.player())
                .then(Commands.argument("revision", IdentifierArgument.id()).executes(ctx -> {
                    var source = ctx.getSource();
                    BuildingTool.revoke(builder(source), EntityArgument.getPlayer(ctx, "recipient"),
                            IdentifierArgument.getId(ctx, "revision"));
                    source.sendSuccess(() -> Component.literal("已撤销共享版本。"), false);
                    return 1;
                }))));
        root.then(Commands.literal("import").then(Commands.argument("name", StringArgumentType.word())
                .executes(ctx -> importBlueprint(ctx, "nbt"))
                .then(Commands.literal("schem").executes(ctx -> importBlueprint(ctx, "schem")))
                .then(Commands.literal("litematic").executes(ctx -> importBlueprint(ctx, "litematic")))));
        root.then(Commands.literal("export").then(Commands.argument("template", IdentifierArgument.id())
                .then(Commands.argument("name", StringArgumentType.word())
                        .executes(ctx -> exportBlueprint(ctx, "nbt"))
                        .then(Commands.literal("schem").executes(ctx -> exportBlueprint(ctx, "schem")))
                        .then(Commands.literal("litematic").executes(ctx -> exportBlueprint(ctx, "litematic"))))));
        root.then(Commands.literal("rename").then(Commands.argument("from", StringArgumentType.word())
                .then(Commands.argument("to", StringArgumentType.word()).executes(ctx -> {
                    var source = ctx.getSource();
                    BuildingTool.renameTemplate(builder(source), StringArgumentType.getString(ctx, "from"),
                            StringArgumentType.getString(ctx, "to"));
                    source.sendSuccess(() -> Component.literal("模板编号已更新。"), false);
                    return 1;
                }))));
        root.then(Commands.literal("archive").then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
            var source = ctx.getSource();
            var path = BuildingTool.archiveTemplate(builder(source), StringArgumentType.getString(ctx, "name"));
            source.sendSuccess(() -> Component.literal("模板已归档至 " + path), false);
            return 1;
        })));
        root.then(Commands.literal("archived").executes(ctx -> {
            var source = ctx.getSource();
            var revisions = BuildingTool.archived(builder(source));
            source.sendSuccess(() -> Component.literal("归档模板共 " + revisions.size() + " 件。"), false);
            for (String revision : revisions) suggest(source, revision, PREFIX + "restore " + revision + " ");
            return revisions.size();
        }));
        root.then(Commands.literal("restore").then(Commands.argument("revision", StringArgumentType.word())
                .then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
                    var source = ctx.getSource();
                    BuildingTool.restoreTemplate(builder(source), StringArgumentType.getString(ctx, "revision"),
                            StringArgumentType.getString(ctx, "name"));
                    source.sendSuccess(() -> Component.literal("已从归档恢复模板。"), false);
                    return 1;
                }))));
        root.then(Commands.literal("list").executes(ctx -> list(ctx.getSource(), false, 1))
                .then(listCommand("mine", false)).then(listCommand("builtin", true)));
        root.then(shapeCommands(buildContext));
        dispatcher.register(Commands.literal("saga").then(root));
    }

    private static int assign(CommandContext<CommandSourceStack> ctx, int angle) throws CommandSyntaxException {
        var source = ctx.getSource();
        int cells = BlueprintWork.assign(builder(source), worker(ctx), IdentifierArgument.getId(ctx, "template"),
                BlockPosArgument.getBlockPos(ctx, "at"), angle);
        source.sendSuccess(() -> Component.literal("已分配 " + cells + " 格蓝图工单。工人使用自己有权耗用的材料。"), false);
        return cells;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> workStatus(String name, boolean cancel) {
        return Commands.literal(name).then(Commands.argument("worker", EntityArgument.entity()).executes(ctx -> {
            var source = ctx.getSource();
            String status = BlueprintWork.status(builder(source), worker(ctx), cancel);
            source.sendSuccess(() -> Component.literal(status), false);
            return 1;
        }));
    }

    private static NpcBase worker(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (EntityArgument.getEntity(ctx, "worker") instanceof NpcBase npc) return npc;
        throw error("目标不是可分配工单的 NPC。");
    }

    private static java.util.UUID uuid(CommandContext<CommandSourceStack> ctx, String argument, String kind)
            throws CommandSyntaxException {
        try {
            return java.util.UUID.fromString(StringArgumentType.getString(ctx, argument));
        } catch (IllegalArgumentException ex) {
            throw error(kind + " ID 无效。");
        }
    }

    private static int importBlueprint(CommandContext<CommandSourceStack> ctx, String format) throws CommandSyntaxException {
        var source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        int count = BuildingTool.importBlueprint(builder(source), name, format);
        source.sendSuccess(() -> Component.literal("已导入 " + name + "，共 " + count + " 格。"
                + (format.equals("nbt") ? "" : "已合并为一个模板，保留方块状态；实体和方块实体数据未导入。")), false);
        return count;
    }

    private static int exportBlueprint(CommandContext<CommandSourceStack> ctx, String format) throws CommandSyntaxException {
        var source = ctx.getSource();
        var path = BuildingTool.exportBlueprint(builder(source), IdentifierArgument.getId(ctx, "template").toString(),
                StringArgumentType.getString(ctx, "name"), format);
        source.sendSuccess(() -> Component.literal("已导出至 " + path
                + (format.equals("nbt") ? "" : "，仅包含结构方块状态。")), false);
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> positionCommand(String literal, boolean first) {
        return Commands.literal(literal).executes(ctx -> {
            var source = ctx.getSource();
            var player = builder(source);
            var hit = player.pick(48, 0, false);
            if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) {
                throw error("未瞄准方块。请瞄准方块或输入明确坐标。");
            }
            return select(source, player, block.getBlockPos(), first);
        }).then(Commands.argument("at", BlockPosArgument.blockPos()).executes(ctx ->
                select(ctx.getSource(), builder(ctx.getSource()), BlockPosArgument.getBlockPos(ctx, "at"), first)));
    }

    private static int select(CommandSourceStack source, ServerPlayer player, BlockPos at, boolean first)
            throws CommandSyntaxException {
        var selection = BuildingSelection.set(player, source.getLevel(), at, first);
        source.sendSuccess(() -> Component.literal((first ? "选点 1" : "选点 2") + " 已设在 " + at.toShortString()), false);
        if (selection.first() != null && selection.second() != null) showSelection(source);
        return 1;
    }

    private static int showSelection(CommandSourceStack source) throws CommandSyntaxException {
        Area area = area(source, builder(source));
        var s = area.size();
        source.sendSuccess(() -> Component.literal("选区 " + area.min().toShortString() + " → "
                + area.max().toShortString() + "，宽×高×深 " + s.getX() + "×" + s.getY() + "×" + s.getZ()), false);
        return 1;
    }

    private static int save(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        var player = builder(source);
        String name = StringArgumentType.getString(ctx, "name");
        int count = BuildingTool.saveOnPaper(player, source.getLevel(), area(source, player), name, "");
        source.sendSuccess(() -> Component.literal("已保存 " + name + "，共 " + count + " 个建筑方块。"), false);
        return count;
    }

    private static int place(CommandContext<CommandSourceStack> ctx, int angle) throws CommandSyntaxException {
        var source = ctx.getSource();
        var player = builder(source);
        var id = IdentifierArgument.getId(ctx, "template");
        var corner = BlockPosArgument.getBlockPos(ctx, "at");
        int count = BuildingTool.place(player, source.getLevel(), id, corner, angle);
        source.sendSuccess(() -> Component.literal("已放置 " + id.getPath() + "，顺时针 " + angle + "°，"
                + count + " 个建筑方块。起点 " + corner.toShortString()), false);
        return count;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> listCommand(String name, boolean builtin) {
        return Commands.literal(name).executes(ctx -> list(ctx.getSource(), builtin, 1))
                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                        .executes(ctx -> list(ctx.getSource(), builtin, IntegerArgumentType.getInteger(ctx, "page"))));
    }

    private static int list(CommandSourceStack source, boolean builtin, int page) throws CommandSyntaxException {
        var player = builder(source);
        List<String> templates = builtin ? BuildingTool.builtin(source.getLevel()) : BuildingTool.saved(player, source.getLevel());
        int pages = Math.max(1, (templates.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page > pages) throw error("建筑列表只有 " + pages + " 页。");
        source.sendSuccess(() -> Component.literal((builtin ? "内置模板" : "我的建筑") + "，共 "
                + templates.size() + " 件 · 第 " + page + "/" + pages + " 页"), false);
        int offset = (page - 1) * PAGE_SIZE;
        for (String template : templates.subList(offset, Math.min(offset + PAGE_SIZE, templates.size()))) {
            suggest(source, template, PREFIX + "place " + template + " ");
        }
        if (page < pages) suggest(source, "下一页 →", PREFIX + "list " + (builtin ? "builtin " : "mine ") + (page + 1));
        return templates.size();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> shapeCommands(CommandBuildContext buildContext) {
        var root = Commands.literal("shape");
        for (Shape shape : Shape.values()) {
            var material = Commands.argument("block", BlockStateArgument.block(buildContext));
            if (shape.usesSelection()) {
                material.executes(ctx -> shape(ctx, shape, null, 0, 0));
            } else {
                var center = Commands.argument("at", BlockPosArgument.blockPos());
                var radius = Commands.argument("radius", IntegerArgumentType.integer(1, BuildingTool.MAX_RADIUS));
                if (shape.cylinder()) {
                    radius.then(Commands.argument("height", IntegerArgumentType.integer(1, BuildingTool.MAX_SPAN))
                            .executes(ctx -> roundShape(ctx, shape, IntegerArgumentType.getInteger(ctx, "height"))));
                } else {
                    radius.executes(ctx -> roundShape(ctx, shape, 0));
                }
                material.then(center.then(radius));
            }
            root.then(Commands.literal(shape.name().toLowerCase(Locale.ROOT)).then(material));
        }
        return root;
    }

    private static int roundShape(CommandContext<CommandSourceStack> ctx, Shape shape, int height) throws CommandSyntaxException {
        return shape(ctx, shape, BlockPosArgument.getBlockPos(ctx, "at"), IntegerArgumentType.getInteger(ctx, "radius"), height);
    }

    private static int shape(CommandContext<CommandSourceStack> ctx, Shape shape, BlockPos at, int radius, int height)
            throws CommandSyntaxException {
        var source = ctx.getSource();
        var player = builder(source);
        Area selection = shape.usesSelection() ? area(source, player) : null;
        int count = BuildingTool.shape(source.getLevel(), shape, selection, at, radius, height,
                BlockStateArgument.getBlock(ctx, "block").getState());
        source.sendSuccess(() -> Component.literal("已建造 " + count + " 格。"), false);
        return count;
    }

    private static Area area(CommandSourceStack source, ServerPlayer player) throws CommandSyntaxException {
        return BuildingSelection.get(player, source.getLevel()).area();
    }

    private static int help(CommandSourceStack source) throws CommandSyntaxException {
        builder(source);
        suggest(source, "选区 · pos1 / pos2（准星或坐标）", PREFIX + "pos1");
        suggest(source, "保存 · save <建筑名>", PREFIX + "save ");
        suggest(source, "建筑库 · list mine / list builtin", PREFIX + "list builtin");
        suggest(source, "放置 · place <模板> <x y z> [0/90/180/270]", PREFIX + "place ");
        suggest(source, "蓝图导入 · import <编号> [schem/litematic]", PREFIX + "import ");
        suggest(source, "蓝图导出 · export <模板> <文件编号> [schem/litematic]", PREFIX + "export ");
        suggest(source, "个人模板 · rename <原编号> <新编号> / archive <编号>", PREFIX + "rename ");
        suggest(source, "归档恢复 · archived / restore <版本> <新编号>", PREFIX + "archived");
        suggest(source, "共享版本 · share <编号> <接收者> / revoke <接收者> <版本>", PREFIX + "share ");
        suggest(source, "工单 · assign <工人> <模板> <坐标> [角度] / workstatus / cancelwork", PREFIX + "assign ");
        suggest(source, "工单领料 · worksupply <工人> <仓库ID>", PREFIX + "worksupply ");
        suggest(source, "完工登记 · registerwork <工人> <聚落ID>", PREFIX + "registerwork ");
        suggest(source, "几何 · shape box / hbox / sphere / hsphere / cylinder / hcylinder / hemisphere / hhemisphere",
                PREFIX + "shape ");
        return 1;
    }

    private static void suggest(CommandSourceStack source, String label, String command) {
        source.sendSuccess(() -> Component.literal(label).withStyle(style ->
                style.withClickEvent(new ClickEvent.SuggestCommand(command))), false);
    }

    private static ServerPlayer builder(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!player.isCreative()) throw error("建筑工具需要创造模式。");
        return player;
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }
}
