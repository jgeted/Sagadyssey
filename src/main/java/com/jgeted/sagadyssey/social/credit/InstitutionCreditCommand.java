package com.jgeted.sagadyssey.social.credit;

import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Locale;
import java.util.UUID;

@EventBusSubscriber(modid = "sagadyssey")
public final class InstitutionCreditCommand {
    private InstitutionCreditCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var root = Commands.literal("credit");
        var treasury = Commands.argument("treasury", BlockPosArgument.blockPos())
                .executes(context -> safe(context, () -> offer(context)));
        var purpose = Commands.argument("purpose", StringArgumentType.word()).suggests((context, builder) -> {
            for (var value : CreditPurpose.values()) {
                String name = value.name().toLowerCase(Locale.ROOT);
                if (name.startsWith(builder.getRemainingLowerCase())) builder.suggest(name);
            }
            return builder.buildFuture();
        }).then(treasury);
        var borrower = Commands.argument("borrower", StringArgumentType.word()).suggests((context, builder) -> {
            if (context.getSource().getEntity() instanceof ServerPlayer officer) {
                for (var player : officer.level().players()) {
                    var name = player.getGameProfile().name();
                    if (player != officer && player.distanceToSqr(officer) <= 16
                            && name.toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase())) builder.suggest(name);
                }
            }
            return builder.buildFuture();
        }).then(Commands.argument("emeralds", IntegerArgumentType.integer(1, 64))
                .then(Commands.argument("days", IntegerArgumentType.integer(1, 30)).then(purpose)));
        var institution = Commands.argument("institution", StringArgumentType.word()).suggests((context, builder) -> {
            if (context.getSource().getEntity() instanceof ServerPlayer player) {
                UUID current = ReligionService.currentCharacter(player);
                var server = player.level().getServer();
                var institutions = InstitutionData.get(server);
                long now = server.overworld().getGameTime();
                if (current != null) for (var record : institutions.institutions()) {
                    String value = record.id().toString();
                    if (value.startsWith(builder.getRemainingLowerCase())
                            && institutions.authority(SubjectRef.character(current), record.id(), OfficeAuthority.MANAGE_TREASURY, now).allowed())
                        builder.suggest(value, Component.literal(record.name()));
                }
            }
            return builder.buildFuture();
        }).then(borrower);
        root.then(Commands.literal("offer").then(institution));
        root.then(Commands.literal("mine").executes(context -> safe(context, () -> {
            var player = context.getSource().getPlayerOrException();
            UUID person = ReligionService.currentCharacter(player);
            if (person == null) throw new IllegalStateException("须由原人物查阅借款");
            var server = player.level().getServer();
            var ids = CreditLedgerData.get(server).institutionCreditIds(person, server.overworld().getGameTime());
            if (ids.isEmpty()) context.getSource().sendSuccess(() -> Component.literal("没有你参与的机构借款"), false);
            for (UUID id : ids) {
                context.getSource().sendSuccess(() -> Component.literal("[查看借款] " + id)
                        .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/saga credit inspect " + id))), false);
            }
        })));
        root.then(Commands.literal("inspect").then(Commands.argument("loan", StringArgumentType.word())
                .executes(context -> safe(context, () -> inspect(context)))));
        root.then(Commands.literal("accept").then(Commands.argument("loan", StringArgumentType.word())
                .executes(context -> safe(context, () -> {
                    UUID loan = InstitutionCredit.accept(context.getSource().getPlayerOrException(), uuid(context, "loan"));
                    context.getSource().sendSuccess(() -> Component.literal("机构借款已登记。借款编号 " + loan), false);
                }))));
        root.then(Commands.literal("cancel").then(Commands.argument("loan", StringArgumentType.word())
                .executes(context -> safe(context, () -> {
                    InstitutionCredit.cancel(context.getSource().getPlayerOrException(), uuid(context, "loan"));
                    context.getSource().sendSuccess(() -> Component.literal("已撤回尚未发放的报价"), false);
                }))));
        var officer = Commands.argument("officer", EntityArgument.entity()).executes(context -> safe(context, () -> {
            if (!(EntityArgument.getEntity(context, "officer") instanceof LivingEntity representative))
                throw new IllegalArgumentException("请选择财库执事");
            UUID receipt = InstitutionCredit.repay(context.getSource().getPlayerOrException(), uuid(context, "loan"), representative);
            context.getSource().sendSuccess(() -> Component.literal("原财库收到还款。回执 " + receipt), false);
        }));
        root.then(Commands.literal("repay").then(Commands.argument("loan", StringArgumentType.word()).then(officer)));
        event.getDispatcher().register(Commands.literal("saga").then(root));
    }

    private static void offer(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var officer = context.getSource().getPlayerOrException();
        String query = StringArgumentType.getString(context, "borrower");
        var borrower = officer.level().players().stream()
                .filter(player -> player.getUUID().toString().equalsIgnoreCase(query) || player.getGameProfile().name().equalsIgnoreCase(query))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("找不到同一维度的原借款人"));
        var loan = InstitutionCredit.offer(officer, borrower, uuid(context, "institution"),
                BlockPosArgument.getLoadedBlockPos(context, "treasury"),
                IntegerArgumentType.getInteger(context, "emeralds"), IntegerArgumentType.getInteger(context, "days"),
                CreditPurpose.valueOf(StringArgumentType.getString(context, "purpose").toUpperCase(Locale.ROOT)));
        borrower.sendSystemMessage(Component.literal("收到机构借款报价。点击查看 " + loan.principal() + " 颗绿宝石的条款")
                .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/saga credit inspect " + loan.id()))));
        context.getSource().sendSuccess(() -> Component.literal("已提出报价，等待借款人确认。点击复制报价编号 " + loan.id())
                .withStyle(style -> style.withClickEvent(new ClickEvent.CopyToClipboard(loan.id().toString()))), false);
    }

    private static void inspect(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        var server = player.level().getServer();
        var loan = InstitutionCredit.inspect(player, uuid(context, "loan"));
        var institution = InstitutionData.get(server).institution(loan.institution());
        String name = institution == null ? loan.institution().toString() : institution.name();
        var credits = CreditLedgerData.get(server);
        long now = server.overworld().getGameTime();
        credits.reviewDue(now);
        var agreement = credits.agreement(loan.id());
        var position = loan.position();
        context.getSource().sendSuccess(() -> Component.literal(name + " · 本金 " + loan.principal() + " 颗绿宝石 · "
                + loan.days() + " 游戏日 · 用途 " + loan.purpose().name()
                + (agreement == null ? " · 报价到期刻 " + loan.offerUntil()
                : " · 未偿 " + agreement.outstandingEmeralds() + " · 还款到期刻 " + agreement.dueAt())), false);
        context.getSource().sendSuccess(() -> Component.literal("原财库 " + position.toShortString()
                + " · " + loan.dimension() + (loan.pending() == null ? "" : " · 实物交接待核对")), false);
        if (agreement == null && loan.borrower().equals(ReligionService.currentCharacter(player))
                && (loan.pending() != null || now < loan.offerUntil())) {
            context.getSource().sendSuccess(() -> Component.literal("[接受报价]")
                    .withStyle(style -> style.withClickEvent(new ClickEvent.SuggestCommand("/saga credit accept " + loan.id()))), false);
        }
    }

    private static UUID uuid(CommandContext<CommandSourceStack> c, String name) {
        return UUID.fromString(StringArgumentType.getString(c, name));
    }

    @FunctionalInterface private interface Action { void run() throws CommandSyntaxException; }

    private static int safe(CommandContext<CommandSourceStack> context, Action action) throws CommandSyntaxException {
        try {
            action.run();
            return 1;
        } catch (IllegalArgumentException | IllegalStateException failure) {
            context.getSource().sendFailure(Component.literal(failure.getMessage()));
            return 0;
        }
    }
}
