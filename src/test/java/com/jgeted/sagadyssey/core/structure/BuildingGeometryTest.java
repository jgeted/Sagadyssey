package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.core.structure.BuildingTool.Shape;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class BuildingGeometryTest {
    @Test
    void a1024By1024PlaneFitsAndRotatesWithoutLosingCells() throws Exception {
        var size = new Vec3i(1024, 1, 1024);
        var plane = BuildingGeometry.raster(Shape.BOX, size, 0);
        assertEquals(1_048_576, plane.cells().size());
        assertEquals(new BlockPos(1023, 0, 1023), plane.offset(1_048_575));
        assertEquals(new BlockPos(0, 0, 1023), BuildingTool.rotateOffset(plane.offset(1_048_575), size, 90));
        assertThrows(CommandSyntaxException.class,
                () -> BuildingGeometry.raster(Shape.BOX, new Vec3i(1024, 2, 1024), 0));
    }

    @Test
    void cylinderHasWideTipsAndTheSameSymmetricSectionOnEveryLayer() throws Exception {
        var cells = positions(Shape.CYLINDER, 5, 3);
        // The previous circle had one block at each cardinal tip at this radius.
        assertTrue(cells.contains(new BlockPos(3, 0, 0)));
        assertTrue(cells.contains(new BlockPos(7, 0, 0)));
        assertFalse(cells.contains(new BlockPos(2, 0, 0)));
        for (BlockPos p : cells) {
            assertTrue(cells.contains(new BlockPos(10 - p.getX(), 2 - p.getY(), p.getZ())));
            assertTrue(cells.contains(new BlockPos(p.getZ(), p.getY(), p.getX())));
        }
    }

    @Test
    void hemisphereHasAFlatBaseAndHollowVariantHasAnOpenBottom() throws Exception {
        var solid = positions(Shape.HEMISPHERE, 5, 6);
        var shell = positions(Shape.HHEMISPHERE, 5, 6);
        assertTrue(solid.contains(new BlockPos(5, 0, 5)));
        assertFalse(shell.contains(new BlockPos(5, 0, 5)));
        assertTrue(shell.contains(new BlockPos(5, 5, 5)));
        assertTrue(shell.contains(new BlockPos(5, 0, 0)));
        assertTrue(solid.containsAll(shell));
        assertEquals(5, solid.stream().mapToInt(BlockPos::getY).max().orElseThrow());
    }

    private static Set<BlockPos> positions(Shape shape, int radius, int height) throws Exception {
        int diameter = radius * 2 + 1;
        var layout = BuildingGeometry.raster(shape, new Vec3i(diameter, height, diameter), radius);
        return IntStream.range(0, layout.cells().size()).mapToObj(layout::offset).collect(Collectors.toSet());
    }
}
