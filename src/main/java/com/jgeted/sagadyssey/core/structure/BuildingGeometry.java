package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.core.structure.BuildingTool.Shape;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;

/** A block-centred raster shared by projection, commands, and placement. */
final class BuildingGeometry {
    private BuildingGeometry() {}

    record Layout(Vec3i size, IntArrayList cells) {
        BlockPos offset(int index) {
            return decode(cells.getInt(index), size);
        }
    }

    static BlockPos decode(int cell, Vec3i size) {
        int row = cell / size.getX();
        return new BlockPos(cell % size.getX(), row / size.getZ(), row % size.getZ());
    }

    static Layout raster(Shape shape, Vec3i size, int radius) throws CommandSyntaxException {
        var cells = new IntArrayList();
        int width = size.getX();
        int height = size.getY();
        int depth = size.getZ();
        // Round to the nearest block edge. Integer arithmetic makes opposite quadrants identical.
        int limit = (2 * radius + 1) * (2 * radius + 1);
        for (int y = 0; y < height; y++) {
            int dy = shape.cylinder() ? 0 : shape.hemisphere() ? y : y - radius;
            for (int z = 0; z < depth; z++) {
                int row = (y * depth + z) * width;
                if (shape.usesSelection()) {
                    if (shape == Shape.BOX || y == 0 || y == height - 1 || z == 0 || z == depth - 1) {
                        span(cells, row, 0, width - 1);
                    } else {
                        span(cells, row, 0, 0);
                        if (width > 1) span(cells, row, width - 1, width - 1);
                    }
                    continue;
                }
                int dz = z - radius;
                int outside = halfWidth(limit, dy, dz);
                if (outside < 0) continue;
                if (!shape.hollow()) {
                    span(cells, row, radius - outside, radius + outside);
                    continue;
                }
                // Remove cells whose horizontal neighbours (and, for domes, vertical ones)
                // are all inside. The hollow cylinder and hollow hemisphere are open at the base.
                int inner = Math.min(outside - 1, halfWidth(limit, dy, Math.abs(dz) + 1));
                if (!shape.cylinder()) {
                    inner = Math.min(inner, halfWidth(limit, Math.abs(dy) + 1, dz));
                }
                if (inner < 0) {
                    span(cells, row, radius - outside, radius + outside);
                } else {
                    span(cells, row, radius - outside, radius - inner - 1);
                    span(cells, row, radius + inner + 1, radius + outside);
                }
            }
        }
        return new Layout(size, cells);
    }

    private static int halfWidth(int limit, int y, int z) {
        int remaining = limit - 4 * (y * y + z * z);
        return remaining < 0 ? -1 : (int) Math.sqrt(remaining) / 2;
    }

    private static void span(IntArrayList cells, int row, int from, int to) throws CommandSyntaxException {
        if (cells.size() + to - from + 1 > BuildingTool.MAX_SHAPE_BLOCKS) {
            throw BuildingTool.error("图形最多包含 " + BuildingTool.MAX_SHAPE_BLOCKS + " 格，请缩小尺寸或改用空心图形。");
        }
        for (int x = from; x <= to; x++) cells.add(row + x);
    }
}
