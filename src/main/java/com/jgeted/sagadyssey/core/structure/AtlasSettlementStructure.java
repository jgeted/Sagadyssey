package com.jgeted.sagadyssey.core.structure;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;

import java.util.Arrays;
import java.util.Optional;

public final class AtlasSettlementStructure extends Structure {
    public static final MapCodec<AtlasSettlementStructure> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            settingsCodec(instance), Identifier.CODEC.fieldOf("layout").forGetter(structure -> structure.id)
    ).apply(instance, AtlasSettlementStructure::new));
    private static final int GRID = 5;
    private static final int FOUNDATION = 6;
    private final Identifier id;

    private AtlasSettlementStructure(StructureSettings settings, Identifier id) {
        super(settings);
        this.id = id;
    }

    @Override
    public Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var layout = AtlasSettlementLayout.forStructure(id);
        if (layout == null || context.chunkGenerator() instanceof FlatLevelSource) return Optional.empty();
        var rotation = Rotation.getRandom(context.random());
        var center = new BlockPos(context.chunkPos().getMiddleBlockX(), 0, context.chunkPos().getMiddleBlockZ());
        var assumedBiome=context.biomeSource().getNoiseBiome(net.minecraft.core.QuartPos.fromBlock(center.getX()),
                net.minecraft.core.QuartPos.fromBlock(context.chunkGenerator().getSeaLevel()),
                net.minecraft.core.QuartPos.fromBlock(center.getZ()),context.randomState().sampler());
        if(!context.validBiome().test(assumedBiome))return Optional.empty();
        var corner = AtlasSettlementLayout.corner(center, rotation, layout.width(), layout.depth());
        if(nearExistingFoundingArea(context,layout,corner,rotation))return Optional.empty();
        int[] land = new int[GRID * GRID];
        int count = 0;
        int wet = 0;
        for (int x = 0; x < GRID; x++) for (int z = 0; z < GRID; z++) {
            var local = new BlockPos(x * (layout.width() - 1) / (GRID - 1), 0,
                    z * (layout.depth() - 1) / (GRID - 1));
            var point = corner.offset(local.rotate(rotation));
            int floor = height(context, point, Heightmap.Types.OCEAN_FLOOR_WG);
            int surface = floor<=context.chunkGenerator().getSeaLevel()
                    ?height(context, point, Heightmap.Types.WORLD_SURFACE_WG):floor;
            if (surface > floor) {
                if (!layout.waterEdge()) return Optional.empty();
                wet++;
            } else land[count++] = floor;
        }
        if (count < 10 || layout.waterEdge() && wet == 0) return Optional.empty();
        Arrays.sort(land, 0, count);
        int ground = land[count / 2];
        var biome=context.biomeSource().getNoiseBiome(net.minecraft.core.QuartPos.fromBlock(center.getX()),
                net.minecraft.core.QuartPos.fromBlock(ground),net.minecraft.core.QuartPos.fromBlock(center.getZ()),context.randomState().sampler());
        if(!context.validBiome().test(biome))return Optional.empty();
        if (ground - land[0] > FOUNDATION || land[count - 1] - ground > layout.relief()) return Optional.empty();
        int templateY = ground - FOUNDATION;
        if (templateY < context.heightAccessor().getMinY()) return Optional.empty();
        var origin = corner.atY(templateY);
        var pool = context.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL)
                .getOrThrow(ResourceKey.create(Registries.TEMPLATE_POOL, id)).value();
        var manager = context.structureTemplateManager();
        var element = pool.getRandomTemplate(context.random());
        var bounds = element.getBoundingBox(manager, origin, rotation);
        if (bounds.maxY() >= context.heightAccessor().getMaxY() + 1) return Optional.empty();
        return Optional.of(new GenerationStub(center.atY(ground), builder -> builder.addPiece(
                new PoolElementStructurePiece(manager, element, origin, element.getGroundLevelDelta(),
                        rotation, bounds, LiquidSettings.IGNORE_WATERLOGGING))));
    }

    private static int height(GenerationContext context, BlockPos point, Heightmap.Types map) {
        return context.chunkGenerator().getFirstOccupiedHeight(point.getX(), point.getZ(), map,
                context.heightAccessor(), context.randomState());
    }

    private static final String[] COTTAGE_SETS={"house_cottage_small","house_cottage_medium","house_cottage_large","forge","stable"};

    /** Leave room for existing generators without moving or replacing their starts. */
    private static boolean nearExistingFoundingArea(GenerationContext context, AtlasSettlementLayout layout,BlockPos origin,Rotation rotation) {
        var registry=context.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        var center=context.chunkPos();
        int radius=(Math.max(layout.width(),layout.depth())+31)/32;
        if(hasCandidate(registry,"dartmoor_a",context.seed(),center.x,center.z,radius+2))return true;
        for(var set:java.util.List.of("vilg_1","vilg_2"))
            if(hasCandidate(registry,set,context.seed(),center.x,center.z,5))return true;
        // The dense legacy individual cottages only need clearance around
        // physical admission points. Combining entire-city rectangles would
        // reject almost every large plot independently of its real geometry.
        for(var local:java.util.stream.Stream.concat(layout.beds().stream(),layout.stores().stream()).toList()){
            var p=AtlasSettlementLayout.pos(local).rotate(rotation).offset(origin);
            for(var set:COTTAGE_SETS)if(hasCandidate(registry,set,context.seed(),p.getX()>>4,p.getZ()>>4,1))return true;
        }
        return false;
    }

    private static boolean hasCandidate(net.minecraft.core.Registry<StructureSet> registry,String name,long seed,int x,int z,int radius) {
        var found=registry.get(ResourceKey.create(Registries.STRUCTURE_SET,Identifier.fromNamespaceAndPath("sagadyssey",name)));
        if(found.isEmpty() || !(found.get().value().placement() instanceof RandomSpreadStructurePlacement spread))return false;
        int spacing=spread.spacing();
        for(int rx=Math.floorDiv(x-radius,spacing);rx<=Math.floorDiv(x+radius,spacing);rx++)
            for(int rz=Math.floorDiv(z-radius,spacing);rz<=Math.floorDiv(z+radius,spacing);rz++){
                var candidate=spread.getPotentialStructureChunk(seed,rx*spacing,rz*spacing);
                if(Math.abs(candidate.x-x)<=radius && Math.abs(candidate.z-z)<=radius)return true;
            }
        return false;
    }

    @Override
    public StructureType<?> type() { return SagadysseyStructures.ATLAS_TYPE.get(); }
}
