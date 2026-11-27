package com.jgeted.sagadyssey.npc.ai;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.knowledge.BeliefRecord;
import com.jgeted.sagadyssey.knowledge.DisclosurePolicy;
import com.jgeted.sagadyssey.knowledge.FactKey;
import com.jgeted.sagadyssey.knowledge.KnowledgeSourceKind;
import com.jgeted.sagadyssey.knowledge.KnowledgeStateData;
import com.jgeted.sagadyssey.knowledge.PrecisionBand;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Comparator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 轻量道路偏好器。它不代替原版寻路，只在当前 NPC 附近选一个更接近目标的道路路点。
 */
public final class RoadRoutePlanner {
    // 每次从 2205 个方块降到 867 个；运输者每次重算路径时不会造成明显尖峰。
    private static final int SEARCH_RADIUS = 8;
    private static final int VERTICAL_RADIUS = 3;
    private static final Map<NpcBase, Long> NEXT_OBSERVATION = new WeakHashMap<>();

    private RoadRoutePlanner() { }

    public static BlockPos nextWaypoint(NpcBase npc, BlockPos destination) {
        Level level = npc.level();
        Entity mover = npc.isPassenger() && npc.getVehicle() != null ? npc.getVehicle() : npc;
        BlockPos from = mover.blockPosition();
        double directDistance = from.distSqr(destination);
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        BlockPos water = null;
        boolean observe = level instanceof ServerLevel && npc.getLogisticsStage() > 0
                && level.getGameTime() >= NEXT_OBSERVATION.getOrDefault(npc, 0L);

        for (int x = from.getX() - SEARCH_RADIUS; x <= from.getX() + SEARCH_RADIUS; x++) {
            for (int z = from.getZ() - SEARCH_RADIUS; z <= from.getZ() + SEARCH_RADIUS; z++) {
                for (int y = from.getY() - VERTICAL_RADIUS; y <= from.getY() + VERTICAL_RADIUS; y++) {
                    BlockPos surface = new BlockPos(x, y, z);
                    if (!level.hasChunkAt(surface) || !isRoad(level.getBlockState(surface))) continue;
                    BlockPos stand = surface.above();
                    if (observe && (water == null || surface.distSqr(from) < water.distSqr(from))
                            && level.getFluidState(stand).is(FluidTags.WATER) && FieldworkRoutes.closeEnough(npc, surface)) {
                        water = surface;
                    }
                    if (!hasClearance(level, stand, npc.isPassenger() ? 4 : 2)) continue;

                    double remaining = stand.distSqr(destination);
                    if (remaining >= directDistance - 1.0D) continue;
                    double local = from.distSqr(stand);
                    if (local < 2.0D) continue;

                    // 目标距离为主，小幅惩罚横向绕路，避免为了踩路走极端折线。
                    double score = remaining + local * 0.35D;
                    if (score < bestScore) {
                        bestScore = score;
                        best = stand;
                    }
                }
            }
        }
        if (observe) observeRoad((ServerLevel) level, npc, water);
        return best != null ? best : destination;
    }

    private static void observeRoad(ServerLevel level, NpcBase npc, BlockPos water) {
        long now = level.getGameTime();
        NEXT_OBSERVATION.put(npc, now + 200);
        String dimension = level.dimension().identifier().toString();
        var knowledge = KnowledgeStateData.get(level.getServer());
        var observations = knowledge.beliefsKnownBy(npc.getCharacterId()).stream()
                .filter(belief -> belief.source() == KnowledgeSourceKind.OBSERVATION
                        && belief.key().predicate().equals("road.water") && belief.key().qualifier().startsWith(dimension + "/"))
                .toList();
        if (water != null) {
            String location = dimension + "/" + water.asLong();
            var key = new FactKey(ContainerIds.named("road:" + location), "road.water", location);
            var prior = observations.stream().filter(belief -> belief.key().equals(key)).findFirst().orElse(null);
            if (prior != null && !prior.displayValue().equals("WATER")) {
                knowledge.correct(npc.getCharacterId(), prior.id(), prior.revision(), "WATER",
                        PrecisionBand.CATEGORY, 1, now, 2_400);
            } else if (prior == null || prior.staleAt(now)) {
                knowledge.observe(npc.getCharacterId(), key, "WATER", PrecisionBand.CATEGORY, 1,
                        "亲眼看见路面上有水", now, 2_400, DisclosurePolicy.SHAREABLE);
            }
            return;
        }
        observations.stream().filter(belief -> belief.displayValue().equals("WATER"))
                .sorted(Comparator.comparingLong(BeliefRecord::lastConfirmedAt).reversed())
                .filter(belief -> witnessedDryRoad(level, npc, belief, dimension))
                .findFirst().ifPresent(belief -> knowledge.correct(npc.getCharacterId(), belief.id(), belief.revision(),
                        "CLEAR", PrecisionBand.CATEGORY, 1, now, 2_400));
    }

    private static boolean witnessedDryRoad(ServerLevel level, NpcBase npc, BeliefRecord belief, String dimension) {
        long packed;
        try {
            packed = Long.parseLong(belief.key().qualifier().substring(dimension.length() + 1));
        } catch (NumberFormatException malformed) {
            return false;
        }
        BlockPos road = BlockPos.of(packed);
        return level.hasChunkAt(road) && isRoad(level.getBlockState(road)) && level.getFluidState(road.above()).isEmpty()
                && FieldworkRoutes.closeEnough(npc, road);
    }

    private static boolean isOpen(Level level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.getFluidState(pos).isEmpty();
    }

    private static boolean hasClearance(Level level, BlockPos stand, int height) {
        for (int y = 0; y < height; y++) {
            if (!isOpen(level, stand.above(y))) return false;
        }
        return true;
    }

    private static boolean isRoad(BlockState state) {
        return state.is(Blocks.DIRT_PATH)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.COBBLESTONE)
                || state.is(Blocks.MOSSY_COBBLESTONE)
                || state.is(Blocks.STONE_BRICKS)
                || state.is(Blocks.MUD_BRICKS)
                || state.is(Blocks.BRICKS)
                || state.is(BlockTags.PLANKS);
    }
}
