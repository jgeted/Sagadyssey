package com.jgeted.sagadyssey.social.production;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.settlement.SettlementCustomsData;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.UUID;

@EventBusSubscriber(modid = "sagadyssey")
public final class MarketPickupCommand {
    private MarketPickupCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var worker = Commands.argument("smith", EntityArgument.entity()).executes(context -> {
            var player = context.getSource().getPlayerOrException();
            try {
                if (!(EntityArgument.getEntity(context, "smith") instanceof NpcBase smith))
                    throw new IllegalArgumentException("请找原订单的铁匠");
                var meeting = book(player, smith, UUID.fromString(StringArgumentType.getString(context, "order")));
                context.getSource().sendSuccess(() -> Component.literal("已约在下一集日核对原订单，集期为每周第 "
                        + meeting.marketDay() + " 日。"), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                context.getSource().sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var pickup = Commands.literal("pickup").then(Commands.argument("order", StringArgumentType.word()).then(worker));
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("market").then(pickup)));
    }

    private static MarketPickup book(ServerPlayer buyer, NpcBase smith, UUID id) {
        UUID person = CharacterRegistry.currentId(buyer);
        var server = buyer.level().getServer();
        if (person == null || !buyer.isAlive() || buyer.isSpectator() || !smith.isAlive() || smith.isSleeping()
                || smith.getProfession() != NpcProfession.BLACKSMITH || smith.getTarget() != null
                || buyer.level() != smith.level() || buyer.distanceToSqr(smith) > 36
                || !buyer.hasLineOfSight(smith) || !smith.hasLineOfSight(buyer)
                || !SocialLanguageData.get(server).canConverse(person, smith.getCharacterId()))
            throw new IllegalStateException("请当面与原铁匠商议");
        var orders = ProductionOrderData.get(server);
        var order = orders.byId(id).orElseThrow(() -> new IllegalStateException("找不到本人可约的订单"));
        var owner = SubjectRef.character(person);
        if (!order.issuer().equals(owner) || !order.outputOwner().equals(owner)
                || !smith.getCharacterId().equals(order.assignedWorkerId()) || order.workstationPosition() == null
                || !buyer.level().dimension().identifier().toString().equals(order.workstationDimension()))
            throw new IllegalStateException("找不到本人可约的订单");
        var settlement = SettlementRegistryData.get(server).nearest(order.workstationDimension(), order.workstationPosition(), 128);
        var customs = settlement == null ? null : SettlementCustomsData.get(server).forSettlement(settlement.id());
        if (customs == null || settlement.center().distSqr(order.workstationPosition()) > (double) settlement.radius() * settlement.radius()
                || buyer.blockPosition().distSqr(settlement.center()) > (double) settlement.radius() * settlement.radius())
            throw new IllegalStateException("这个工地没有登记可约的本地集日");
        long now = buyer.level().getGameTime();
        long day = now / 24_000;
        int advance = Math.floorMod(customs.marketDay() - Math.floorMod(day, 7), 7);
        long next = day + (advance == 0 ? 7 : advance);
        return orders.reservePickup(order, new MarketPickup(id, settlement.id(), now, next));
    }
}
