package com.jgeted.sagadyssey.core.structure;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import java.util.Arrays;
import java.util.Optional;

/** Bounded valley-floor placement that uses the native single-pool piece and registration callback. */
public final class DartmoorStructure extends Structure {
    public static final MapCodec<DartmoorStructure> CODEC = simpleCodec(DartmoorStructure::new);
    private static final int[] X = {1, 14, 28, 40, 51, 65, 78}, Z = {1, 12, 23, 32, 42, 52, 62};

    public DartmoorStructure(StructureSettings settings) { super(settings); }

    @Override public Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        if (context.chunkGenerator() instanceof FlatLevelSource) return Optional.empty();
        var rotation = Rotation.getRandom(context.random());
        var settings = new StructurePlaceSettings().setRotation(rotation);
        var center = new BlockPos(context.chunkPos().getMiddleBlockX(), 0, context.chunkPos().getMiddleBlockZ());
        var origin = center.subtract(StructureTemplate.calculateRelativePosition(settings,
                new BlockPos(DartmoorLayout.WIDTH/2,0,DartmoorLayout.DEPTH/2)));
        var heights = new int[X.length*Z.length];
        int sample = 0;
        for (int x : X) for (int z : Z) {
            var point = origin.offset(StructureTemplate.calculateRelativePosition(settings,new BlockPos(x,0,z)));
            int bed = height(context, point, Heightmap.Types.OCEAN_FLOOR_WG);
            int surface = height(context, point, Heightmap.Types.WORLD_SURFACE_WG);
            if (surface > bed) return Optional.empty();
            heights[sample++] = surface;
        }
        Arrays.sort(heights);
        int ground = heights[heights.length/2];
        if (ground < context.heightAccessor().getMinY()+DartmoorLayout.GROUND+1) return Optional.empty();
        if (ground-heights[0] > 7 || heights[heights.length-1]-ground > 6) return Optional.empty();
        var at = origin.atY(ground-DartmoorLayout.GROUND);
        var pool = context.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL)
                .getOrThrow(ResourceKey.create(Registries.TEMPLATE_POOL,DartmoorLayout.STRUCTURE)).value();
        var element = pool.getRandomTemplate(context.random());
        var manager = context.structureTemplateManager();
        var bounds = element.getBoundingBox(manager,at,rotation);
        if (bounds.maxY() >= context.heightAccessor().getMaxY()+1) return Optional.empty();
        return Optional.of(new GenerationStub(center.atY(ground),
                builder -> builder.addPiece(new PoolElementStructurePiece(manager,element,at,
                        element.getGroundLevelDelta(),rotation,bounds,LiquidSettings.IGNORE_WATERLOGGING))));
    }

    private static int height(GenerationContext context, BlockPos point, Heightmap.Types map) {
        return context.chunkGenerator().getFirstOccupiedHeight(point.getX(),point.getZ(),map,
                context.heightAccessor(),context.randomState());
    }

    @Override public StructureType<?> type() { return SagadysseyStructures.DARTMOOR_TYPE.get(); }
}
