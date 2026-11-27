package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Locale;
import java.util.UUID;

@EventBusSubscriber(modid = "sagadyssey")
public final class ResidentIntroductionCommand {
    private ResidentIntroductionCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var destination = Commands.argument("destination", StringArgumentType.word()).suggests((context, builder) -> {
            var level = context.getSource().getLevel();
            var server = context.getSource().getServer();
            String dimension = level.dimension().identifier().toString();
            var registry = SettlementRegistryData.get(server);
            String prefix = builder.getRemainingLowerCase();
            ResidentIntroduction.sites(server).stream()
                    .filter(site -> site.dimension().equals(dimension)
                            && context.getSource().getPosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(site.buildingOrigin()))
                                <= 256 * 256 && site.settlementId().toString().startsWith(prefix))
                    .map(site -> registry.byId(site.settlementId())).filter(java.util.Objects::nonNull)
                    .distinct().limit(20).forEach(site -> builder.suggest(site.id().toString(), Component.literal(site.name())));
            return builder.buildFuture();
        }).executes(context -> {
            var source = context.getSource();
            var player = source.getPlayerOrException();
            try {
                var applicant = npc(context, "resident");
                String state = ResidentIntroduction.offer(player, applicant, id(context, "destination"));
                Component message = Component.translatable("household.sagadyssey.introduction." + state.toLowerCase(Locale.ROOT));
                if (state.equals("WAITING")) {
                    message = message.copy().withStyle(style -> style.withClickEvent(new ClickEvent.SuggestCommand(
                            "/saga household present-introduction " + applicant.getCharacterId() + " ")));
                }
                Component result = message;
                source.sendSuccess(() -> result, false);
                return 1;
            } catch (IllegalStateException | IllegalArgumentException error) {
                source.sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var offer = Commands.literal("introduce-worker").then(Commands.argument("resident", EntityArgument.entity()).then(destination));
        var head = Commands.argument("head", EntityArgument.entity()).executes(context -> {
            var source = context.getSource();
            try {
                boolean admitted = ResidentIntroduction.confirm(source.getPlayerOrException(), id(context, "applicant"), npc(context, "head"));
                source.sendSuccess(() -> Component.translatable("household.sagadyssey.introduction."
                        + (admitted ? "admitted" : "released")), false);
                return 1;
            } catch (IllegalStateException | IllegalArgumentException error) {
                source.sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var present = Commands.literal("present-introduction").then(Commands.argument("applicant", StringArgumentType.word()).then(head));
        var pledgeHost = Commands.argument("host", EntityArgument.entity())
                .then(Commands.argument("maximum", IntegerArgumentType.integer(1, 4)).executes(c -> guarantee(c, GuaranteeAction.PLEDGE)));
        var pledge = Commands.literal("pledge-provisions").then(Commands.argument("applicant", StringArgumentType.word()).then(pledgeHost));
        var deliver = Commands.literal("deliver-provisions").then(Commands.argument("applicant", StringArgumentType.word())
                .then(Commands.argument("host", EntityArgument.entity()).executes(c -> guarantee(c, GuaranteeAction.DELIVER))));
        var withdraw = Commands.literal("withdraw-provisions").then(Commands.argument("applicant", StringArgumentType.word())
                .then(Commands.argument("host", EntityArgument.entity()).executes(c -> guarantee(c, GuaranteeAction.WITHDRAW))));
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("household")
                .then(offer).then(present).then(pledge).then(deliver).then(withdraw)
                .then(trial("invite-paid-work-trial", "paid_trial_invited",
                        (player, applicant, host) -> ResidentIntroduction.confirm(player, applicant, host, true)))
                .then(trial("invite-work-trial", "trial_invited", ResidentWorkTrial::invite))
                .then(trial("inspect-work-trial", "trial_observed", ResidentWorkTrial::inspect))
                .then(trial("confirm-work-trial", "trial_verified", ResidentWorkTrial::verify))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> trial(String command, String reply, TrialAction action) {
        return Commands.literal(command).then(Commands.argument("applicant", StringArgumentType.word())
                .then(Commands.argument("participant", EntityArgument.entity()).executes(context -> {
                    var source = context.getSource();
                    try {
                        action.perform(source.getPlayerOrException(), id(context, "applicant"), npc(context, "participant"));
                        source.sendSuccess(() -> Component.translatable("household.sagadyssey.introduction." + reply), false);
                        return 1;
                    } catch (IllegalStateException | IllegalArgumentException error) {
                        source.sendFailure(Component.literal(error.getMessage()));
                        return 0;
                    }
                })));
    }

    @FunctionalInterface
    private interface TrialAction {
        void perform(net.minecraft.server.level.ServerPlayer player, UUID applicant, NpcBase participant);
    }

    private enum GuaranteeAction { PLEDGE, DELIVER, WITHDRAW }

    private static int guarantee(CommandContext<CommandSourceStack> context, GuaranteeAction action) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        try {
            UUID applicant = id(context, "applicant");
            var host = npc(context, "host");
            Component result = switch (action) {
                case PLEDGE -> {
                    int maximum = IntegerArgumentType.getInteger(context, "maximum");
                    ResidentProvisionGuarantee.pledge(player, applicant, host, maximum);
                    yield Component.translatable("household.sagadyssey.introduction.pledged", maximum);
                }
                case DELIVER -> {
                    int delivered = ResidentProvisionGuarantee.deliver(player, applicant, host);
                    yield Component.translatable("household.sagadyssey.introduction.provisions_delivered", delivered);
                }
                case WITHDRAW -> {
                    ResidentProvisionGuarantee.withdraw(player, applicant, host);
                    yield Component.translatable("household.sagadyssey.introduction.pledge_withdrawn");
                }
            };
            source.sendSuccess(() -> result, false);
            return 1;
        } catch (IllegalStateException | IllegalArgumentException error) {
            source.sendFailure(Component.literal(error.getMessage()));
            return 0;
        }
    }

    private static UUID id(CommandContext<CommandSourceStack> context, String argument) {
        return UUID.fromString(StringArgumentType.getString(context, argument));
    }

    private static NpcBase npc(CommandContext<CommandSourceStack> context, String argument) throws CommandSyntaxException {
        if (EntityArgument.getEntity(context, argument) instanceof NpcBase npc) return npc;
        throw new IllegalArgumentException("需要实际在场的 NPC");
    }
}
