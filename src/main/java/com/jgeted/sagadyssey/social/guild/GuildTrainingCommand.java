package com.jgeted.sagadyssey.social.guild;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.UUID;

@EventBusSubscriber(modid = "sagadyssey")
public final class GuildTrainingCommand {
    private GuildTrainingCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var guildName = Commands.argument("name", StringArgumentType.greedyString()).executes(c -> {
            var player = c.getSource().getPlayerOrException();
            try {
                var guild = GuildTrainingService.found(player, id(c, "settlement"), BlockPosArgument.getLoadedBlockPos(c, "treasury"),
                        StringArgumentType.getString(c, "name"));
                c.getSource().sendSuccess(() -> Component.literal("行会已登记 " + guild.id()), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                c.getSource().sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var found = Commands.literal("found").then(Commands.argument("settlement", StringArgumentType.word())
                .then(Commands.argument("treasury", BlockPosArgument.blockPos()).then(guildName)));
        var recruit = Commands.argument("student", EntityArgument.entity()).executes(c -> {
            try {
                GuildTrainingService.enrollApprentice(c.getSource().getPlayerOrException(), id(c, "guild"), npc(c, "student"));
                c.getSource().sendSuccess(() -> Component.literal("学徒已登记，可以安排一次当面教学商议。"), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                c.getSource().sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var enroll = Commands.literal("enroll-apprentice").then(Commands.argument("guild", StringArgumentType.word()).then(recruit));
        var evidence = Commands.argument("order", StringArgumentType.word()).executes(c -> {
            try {
                var mentor = GuildTrainingService.recognizeMentor(c.getSource().getPlayerOrException(), id(c, "guild"),
                        npc(c, "mentor"), id(c, "order"));
                c.getSource().sendSuccess(() -> Component.literal("已凭实际成品登记师傅资质 " + mentor.id()), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                c.getSource().sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var recognize = Commands.literal("recognize-mentor").then(Commands.argument("guild", StringArgumentType.word())
                .then(Commands.argument("mentor", EntityArgument.entity()).then(evidence)));
        var practice = Commands.argument("practice", StringArgumentType.word()).executes(c -> {
            var player = c.getSource().getPlayerOrException();
            try {
                var session = GuildTrainingService.propose(player, id(c, "guild"), npc(c, "mentor"), npc(c, "student"),
                        id(c, "guided"), id(c, "practice"));
                c.getSource().sendSuccess(() -> Component.literal("已提出培训安排 " + session.id()
                        + "。师徒当面谈妥后才会开工。"), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                c.getSource().sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var propose = Commands.literal("train").then(Commands.argument("guild", StringArgumentType.word())
                .then(Commands.argument("mentor", EntityArgument.entity())
                        .then(Commands.argument("student", EntityArgument.entity())
                                .then(Commands.argument("guided", StringArgumentType.word()).then(practice)))));
        var learner = Commands.argument("student", EntityArgument.entity()).executes(c -> {
            var player = c.getSource().getPlayerOrException();
            try {
                var qualification = GuildTrainingService.certify(player, id(c, "training"), npc(c, "student"));
                c.getSource().sendSuccess(() -> Component.literal("已登记实际教学与独立制作的资质 " + qualification.id()), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                c.getSource().sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var certify = Commands.literal("certify-training").then(Commands.argument("training", StringArgumentType.word()).then(learner));
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("guild")
                .then(found).then(enroll).then(recognize).then(propose).then(certify)));
    }

    private static UUID id(CommandContext<CommandSourceStack> context, String name) {
        return UUID.fromString(StringArgumentType.getString(context, name));
    }

    private static NpcBase npc(CommandContext<CommandSourceStack> context, String name) throws CommandSyntaxException {
        if (EntityArgument.getEntity(context, name) instanceof NpcBase npc) return npc;
        throw new IllegalArgumentException("师傅与学徒需要是实际在场的 NPC");
    }
}
