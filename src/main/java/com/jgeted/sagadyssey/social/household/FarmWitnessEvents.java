package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.knowledge.DisclosurePolicy;
import com.jgeted.sagadyssey.knowledge.FactKey;
import com.jgeted.sagadyssey.knowledge.KnowledgeStateData;
import com.jgeted.sagadyssey.knowledge.PrecisionBand;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkDiscovery;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** A witnessed vanilla incident can become a local report once the ground actually changes. */
@EventBusSubscriber(modid = "sagadyssey")
public final class FarmWitnessEvents {
    private static final Map<MinecraftServer, List<Pending>> PENDING = new WeakHashMap<>();

    private FarmWitnessEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void trample(BlockEvent.FarmlandTrampleEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof Animal livestock)
                || !level.getBlockState(event.getPos()).is(Blocks.FARMLAND)) return;
        var server = level.getServer();
        var position = event.getPos().immutable();
        var homes = HouseholdData.get(server);
        var witnesses = level.getEntitiesOfClass(NpcBase.class, new AABB(position).inflate(5), npc ->
                npc.isAlive() && !npc.isSleeping() && npc.getProfession() == NpcProfession.FARMER
                        && npc.hasWorkZone() && FieldworkDiscovery.allowed(npc, position.above())
                        && FieldworkRoutes.closeEnough(npc, position) && npc.hasLineOfSight(livestock)
                        && homes.forMember(npc.getCharacterId()) != null).stream()
                .limit(8).map(NpcBase::getCharacterId).toList();
        if (witnesses.isEmpty()) return;
        var queue = PENDING.computeIfAbsent(server, ignored -> new ArrayList<>());
        if (queue.size() < 64) queue.add(new Pending(level, position, livestock.getUUID(), level.getGameTime(), witnesses));
    }

    @SubscribeEvent
    public static void confirm(ServerTickEvent.Post event) {
        var entries = PENDING.remove(event.getServer());
        if (entries == null) return;
        for (var incident : entries) {
            var level = incident.level();
            var position = incident.position();
            if (!level.hasChunkAt(position) || !level.getBlockState(position).is(Blocks.DIRT)
                    || level.getGameTime() > incident.tick() + 1) continue;
            var eventId = ContainerIds.named("field-trampled:" + level.dimension().identifier() + ":"
                    + position.asLong() + ":" + incident.animal() + ":" + incident.tick());
            var key = new FactKey(eventId, "farm.trample", "");
            var knowledge = KnowledgeStateData.get(event.getServer());
            for (UUID witness : incident.witnesses()) {
                knowledge.observe(witness, key, "TRAMPLED", PrecisionBand.CATEGORY, 1,
                        "亲眼看见牲畜和被踩坏的田地", level.getGameTime(), 24_000, DisclosurePolicy.SHAREABLE);
            }
        }
    }

    private record Pending(ServerLevel level, BlockPos position, UUID animal, long tick, List<UUID> witnesses) {}
}
