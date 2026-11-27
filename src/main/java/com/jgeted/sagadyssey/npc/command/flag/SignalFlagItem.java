package com.jgeted.sagadyssey.npc.command.flag;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

public final class SignalFlagItem extends Item {
    public enum Kind { FIELD, JOINT, FORMATION }
    private final Kind kind;

    public SignalFlagItem(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
    }

    boolean joint() { return kind == Kind.JOINT; }
    boolean formation() { return kind == Kind.FORMATION; }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server) {
            try {
                var signals = SquadSignals.get(server.level().getServer());
                var session = signals.access(server);
                if (formation()) SignalFlagControls.openFormation(session);
                else SignalFlagControls.open(signals, session, joint());
            } catch (IllegalArgumentException ex) {
                SquadSignals.fail(server, ex);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (formation()) return InteractionResult.PASS;
        if (context.getPlayer() instanceof ServerPlayer player) {
            try {
                var signals = SquadSignals.get(player.level().getServer());
                var session = signals.access(player);
                if (context.getClickedFace() != Direction.UP) throw SquadSignals.problem("请对准地面上表面");
                if (joint()) signals.mark(session, context.getClickedPos().above());
                else if (session.action == SignalTactic.Action.FOLLOW) {
                    throw SquadSignals.problem("在白旗面板中确认跟随");
                } else signals.single(session, context.getClickedPos().above());
            } catch (IllegalArgumentException ex) {
                SquadSignals.fail(player, ex);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flags) {
        tooltip.accept(Component.translatable(switch (kind) {
            case JOINT -> "item.sagadyssey.joint_signal_flag.select";
            case FIELD -> "item.sagadyssey.field_signal_flag.select";
            case FORMATION -> "item.sagadyssey.formation_signal_flag.select";
        }));
        tooltip.accept(Component.translatable("item.sagadyssey.signal_flag.menu"));
    }
}
