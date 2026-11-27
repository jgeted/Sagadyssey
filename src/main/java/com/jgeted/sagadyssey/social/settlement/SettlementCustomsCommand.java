package com.jgeted.sagadyssey.social.settlement;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Locale;
import java.util.UUID;

@EventBusSubscriber(modid = "sagadyssey")
public final class SettlementCustomsCommand {
    private SettlementCustomsCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var day = Commands.argument("day", IntegerArgumentType.integer(1, 7)).executes(context -> {
            var source = context.getSource();
            var server = source.getServer();
            try {
                UUID settlement = UUID.fromString(StringArgumentType.getString(context, "settlement"));
                var era = SettlementCustomsData.Era.valueOf(StringArgumentType.getString(context, "era")
                        .toUpperCase(Locale.ROOT));
                if (SettlementRegistryData.get(server).byId(settlement) == null) {
                    source.sendFailure(Component.literal("没有此聚落登记。"));
                    return 0;
                }
                var customs = new SettlementCustomsData.Customs(era,
                        IntegerArgumentType.getInteger(context, "day") - 1, 2_000, 11_000);
                if (!SettlementCustomsData.get(server).bind(settlement, customs)) {
                    source.sendFailure(Component.literal("已有地方规则。变更需要明确迁移原配置。"));
                    return 0;
                }
                source.sendSuccess(() -> Component.literal("已登记聚落年代和集日。"), false);
                return 1;
            } catch (IllegalArgumentException error) {
                source.sendFailure(Component.literal("请输入聚落编号及 ENGLAND_1300 或 ENGLAND_AFTER_1351。"));
                return 0;
            }
        });
        var bind = Commands.literal("bind").requires(source -> MinecraftApi.hasPermission(source, 2))
                .then(Commands.argument("settlement", StringArgumentType.word())
                        .then(Commands.argument("era", StringArgumentType.word()).then(day)));
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("customs").then(bind)));
    }
}
