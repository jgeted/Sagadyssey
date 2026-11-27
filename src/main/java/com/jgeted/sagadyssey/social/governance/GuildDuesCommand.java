package com.jgeted.sagadyssey.social.governance;

import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.InstitutionKind;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.UUID;

@EventBusSubscriber(modid = "sagadyssey")
public final class GuildDuesCommand {
    private GuildDuesCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var list = Commands.literal("dues").executes(context -> {
            var player = context.getSource().getPlayerOrException();
            var person = CharacterRegistry.currentId(player);
            if (person == null || !player.isAlive()) return 0;
            var ledger = GovernanceLedgerData.get(player.level().getServer());
            var own = ledger.obligationsOf(SubjectRef.character(person), player.level().getGameTime()).stream()
                    .filter(assessment -> assessment.type() == LevyType.GUILD_DUES && assessment.status().payable()).toList();
            for (var assessment : own) {
                var request = ledger.deferral(assessment.id());
                context.getSource().sendSuccess(() -> Component.literal("会费 " + assessment.id() + "，尚欠 "
                        + assessment.outstanding() + "，到期刻 " + assessment.dueAt()
                        + (request == null ? "" : "，申请状态 " + request.status())), false);
            }
            return own.size();
        });
        var days = Commands.argument("days", IntegerArgumentType.integer(1, 7))
                .executes(context -> change(context, true, IntegerArgumentType.getInteger(context, "days"), false));
        var approve = Commands.argument("approve", BoolArgumentType.bool())
                .executes(context -> change(context, false, 0, BoolArgumentType.getBool(context, "approve")));
        var request = Commands.literal("dues-request").then(Commands.argument("assessment", StringArgumentType.word()).then(days));
        var decide = Commands.literal("dues-decide").then(Commands.argument("assessment", StringArgumentType.word()).then(approve));
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("guild")
                .then(list).then(request).then(decide)));
    }

    private static int change(CommandContext<CommandSourceStack> context, boolean request, int days, boolean approve)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        UUID person = CharacterRegistry.currentId(player);
        long now = player.level().getGameTime();
        var server = player.level().getServer();
        try {
            if (person == null || !player.isAlive()) throw new IllegalStateException("需要有效人物");
            UUID id = UUID.fromString(StringArgumentType.getString(context, "assessment"));
            var ledger = GovernanceLedgerData.get(server);
            var assessment = ledger.assessment(id);
            if (assessment == null || assessment.type() != LevyType.GUILD_DUES || !assessment.status().payable())
                throw new IllegalStateException("找不到待处理的会费");
            var institutions = InstitutionData.get(server);
            var guild = institutions.institution(assessment.institutionId());
            var settlement = SettlementRegistryData.get(server).byId(assessment.settlementId());
            if (guild == null || !guild.active() || guild.kind() != InstitutionKind.CRAFT_GUILD
                    || !assessment.settlementId().equals(guild.settlementId()) || settlement == null
                    || !settlement.dimension().equals(player.level().dimension().identifier().toString())
                    || player.blockPosition().distSqr(settlement.center()) > (double) settlement.radius() * settlement.radius()
                    || institutions.membership(guild.id(), assessment.debtor()) == null)
                throw new IllegalStateException("请在有效会籍所在的本地行会办理");
            LevyDeferral result;
            if (request) {
                if (!assessment.debtor().equals(SubjectRef.character(person)))
                    throw new IllegalStateException("只有会费本人可以申请");
                result = ledger.requestDeferral(assessment, Math.max(now, assessment.dueAt()) + days * 24_000L, now);
            } else {
                var scope = OfficeAuthority.ASSESS_DUES;
                var claims = institutions.jurisdiction(settlement.id(), scope, now);
                if (!institutions.authority(SubjectRef.character(person), guild.id(), scope, now).allowed()
                        || institutions.jurisdictionContested(settlement.id(), scope, now)
                        || !claims.isEmpty() && !claims.getFirst().institutionId().equals(guild.id()))
                    throw new IllegalStateException("当前没有核准缓缴的权限");
                result = ledger.decideDeferral(assessment, person, approve, now);
            }
            context.getSource().sendSuccess(() -> Component.literal(switch (result.status()) {
                case REQUESTED -> "已登记缓缴申请，原到期日继续生效。";
                case APPROVED -> "缓缴已核准，新到期刻 " + result.proposedDue() + "。";
                case DECLINED -> "申请未获核准，按原期限办理。";
            }), false);
            return 1;
        } catch (IllegalArgumentException | IllegalStateException error) {
            context.getSource().sendFailure(Component.literal(error.getMessage()));
            return 0;
        }
    }
}
