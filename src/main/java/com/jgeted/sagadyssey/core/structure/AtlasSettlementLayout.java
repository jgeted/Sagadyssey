package com.jgeted.sagadyssey.core.structure;

import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Immutable layout v1 manifests exported from the sealed exhibition world. */
public record AtlasSettlementLayout(String id, String name, String type, String use,
                                    int width, int depth, boolean waterEdge, int relief,
                                    List<int[]> beds, List<int[]> spawns, List<int[]> stores,
                                    List<int[]> crops, List<int[]> lamps, List<Plot> plots, List<Door> doors,
                                    int[] workshopBench) {
    public record Plot(String id, String category, int[] witness, String witnessBlock) {}
    public record Door(int[] door,int[] inside,int[] outside,int[] min,int[] max) {}

    private static final Map<String, AtlasSettlementLayout> LAYOUTS = load();

    private static Map<String, AtlasSettlementLayout> load() {
        try (var stream = AtlasSettlementLayout.class.getResourceAsStream("/sagadyssey/atlas-settlements-v1.json")) {
            if (stream == null) throw new IllegalStateException("Missing atlas-settlements-v1.json");
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                var rows = new Gson().fromJson(reader, AtlasSettlementLayout[].class);
                var map = Arrays.stream(rows).collect(Collectors.toUnmodifiableMap(AtlasSettlementLayout::id, Function.identity()));
                if (map.size() != 18 || map.values().stream().anyMatch(row -> row.beds.size() != row.spawns.size()
                        || row.beds.size() > 3 || row.residential() && row.stores.size() < 4
                        || row.width > 224 || row.depth > 224 || row.plots.isEmpty())) {
                    throw new IllegalStateException("Invalid atlas-settlements-v1 manifest");
                }
                return map;
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static AtlasSettlementLayout forStructure(Identifier structure) {
        return structure == null ? null : LAYOUTS.get(structure.toString());
    }

    public static AtlasSettlementLayout forBuilding(NaturalVillageBuilding building) {
        return LAYOUTS.get(building.structureId());
    }

    public static boolean supportsTemplate(String template) {
        return template.endsWith("_v1") && LAYOUTS.containsKey(template.substring(0, template.length() - 3));
    }

    public static List<AtlasSettlementLayout> all() {
        return LAYOUTS.values().stream().sorted(java.util.Comparator.comparing(AtlasSettlementLayout::id)).toList();
    }

    public String template() { return id + "_v1"; }
    public boolean residential() { return !beds.isEmpty(); }
    public boolean farming() { return !crops.isEmpty(); }
    public boolean fishing() { return "fishing".equals(use); }
    public int pantryTarget(int residents) { return (fishing()?2:12)*residents; }
    public int radius() { return (int)Math.ceil(Math.hypot(width, depth)/2)+8; }

    public static BlockPos pos(int[] coord) { return new BlockPos(coord[0], coord[1], coord[2]); }

    public static BlockPos at(NaturalVillageBuilding b, int[] coord) {
        return pos(coord).rotate(b.rotation()).offset(b.buildingOrigin());
    }

    public static BlockPos corner(BlockPos center, Rotation rotation, int width, int depth) {
        return center.subtract(new BlockPos(width / 2, 0, depth / 2).rotate(rotation));
    }

    public record Shore(BlockPos stand, BlockPos water) {}

    public static Shore fishingShore(ServerLevel level, NaturalVillageBuilding building, AtlasSettlementLayout layout) {
        var start=at(building,layout.spawns().getFirst());
        var center=building.settlementCenter().atY(start.getY());
        int radius=layout.radius();
        for(var column:BlockPos.withinManhattan(start,72,0,72)) {
            if(column.distSqr(center)>radius*radius || !level.hasChunkAt(column))continue;
            int surface=level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column.getX(),column.getZ());
            var stand=column.atY(surface);
            if(!level.getBlockState(stand).getCollisionShape(level,stand).isEmpty()
                    || !level.getBlockState(stand.above()).getCollisionShape(level,stand.above()).isEmpty()
                    || !level.getFluidState(stand).isEmpty()
                    || !level.getBlockState(stand.below()).isFaceSturdy(level,stand.below(),Direction.UP)) continue;
            for(var side:Direction.Plane.HORIZONTAL) {
                var water=stand.relative(side);
                if(com.jgeted.sagadyssey.social.industry.common.NaturalIndustrySources.fishingWater(level,water))
                    return new Shore(stand.immutable(),water);
                if(com.jgeted.sagadyssey.social.industry.common.NaturalIndustrySources.fishingWater(level,water.below()))
                    return new Shore(stand.immutable(),water.below());
            }
        }
        return null;
    }
}
