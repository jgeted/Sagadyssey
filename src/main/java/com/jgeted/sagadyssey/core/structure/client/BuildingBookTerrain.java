package com.jgeted.sagadyssey.core.structure.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jgeted.sagadyssey.core.structure.client.BuildingBookProjection.Face;
import static com.jgeted.sagadyssey.core.structure.client.BuildingBookProjection.face;
import static com.jgeted.sagadyssey.core.structure.client.BuildingBookProjection.shade;

/** A bounded cutout of the loaded client world in the projection's local coordinates. */
final class BuildingBookTerrain {
    private static final Direction[] SIDES = Direction.values();
    private static final int COLUMN_BUDGET = 40;
    private static final int COLUMN_HEIGHT = 18;
    private static final int MAX_MARGIN = 512;
    private static final long REFRESH_NANOS = 500_000_000L;

    enum Range {
        NEAR("近景", 8, 0),
        AROUND("周边", 32, 18),
        WIDE("广域", 64, 42);

        final String label;
        final int padding;
        final int framingMargin;

        Range(String label, int padding, int framingMargin) {
            this.label = label;
            this.padding = padding;
            this.framingMargin = framingMargin;
        }

        Range next() {
            return switch (this) {
                case NEAR -> AROUND;
                case AROUND -> WIDE;
                case WIDE -> NEAR;
            };
        }
    }

    record Scene(List<Face> faces, int groundBelow, int groundAbove, boolean sampled, boolean incomplete) {
        static final Scene EMPTY = new Scene(List.of(), 0, 0, false, true);
    }

    private record Column(LevelChunk chunk, int x, int z, int surface) {}
    private record Cell(int color, int top) {}

    private ClientLevel level;
    private BlockPos anchor;
    private int width;
    private int depth;
    private int padding;
    private long nextRefresh;
    private Map<BlockPos, Cell> previous = Map.of();
    private Scene scene = Scene.EMPTY;

    Scene read(ClientLevel world, BlockPos origin, int wide, int deep, Range range, float coverage) {
        if (world == null || origin == null) return Scene.EMPTY;
        int span = Math.max(wide, deep);
        int baseMargin = Math.max(range.padding, Math.clamp((span + 3) / 4, 8, 24));
        int margin = Math.clamp((int) Math.ceil((span * .5F + baseMargin) * coverage - span * .5F),
                baseMargin, MAX_MARGIN);
        long now = System.nanoTime();
        boolean boundsChanged = wide != width || deep != depth || margin != padding;
        if (world == level && origin.equals(anchor) && !boundsChanged && now - nextRefresh < 0) return scene;
        level = world;
        anchor = origin;
        width = wide;
        depth = deep;
        padding = margin;
        nextRefresh = now + REFRESH_NANOS;
        int minimumStep = Math.ceilDiv(span + margin * 2, COLUMN_BUDGET);
        int step = Integer.highestOneBit(minimumStep - 1) * 2;
        if (step == 0) step = 1;
        int xEnd = width + margin, zEnd = depth + margin;
        // Keep sampling points tied to world coordinates as the projection moves.
        int xStart = -margin - Math.floorMod(anchor.getX() - margin, step);
        int zStart = -margin - Math.floorMod(anchor.getZ() - margin, step);
        Column center = column(anchor.getX() + width / 2, anchor.getZ() + depth / 2);
        int groundOffset = center == null || center.surface < level.getMinY() ? 0 : center.surface + 1 - anchor.getY();
        int groundBelow = Math.max(0, -groundOffset);
        int groundAbove = Math.max(0, groundOffset);
        boolean incomplete = false, sampled = false;
        var data = new HashMap<BlockPos, Cell>();
        var colors = new HashMap<BlockState, Integer>();
        var pos = new BlockPos.MutableBlockPos();

        for (int x = xStart; x < xEnd; x += step) {
            for (int z = zStart; z < zEnd; z += step) {
                int wx = anchor.getX() + x, wz = anchor.getZ() + z;
                Column column = sampleColumn(wx, wz, Math.min(step, xEnd - x), Math.min(step, zEnd - z));
                if (column == null) {
                    incomplete = true;
                    continue;
                }
                sampled = true;
                if (column.surface < level.getMinY()) continue;
                int surface = column.surface - anchor.getY();
                int top = Math.floorDiv(surface, step) * step;
                int start = Math.max(Math.min(0, top) - 2 * step, top - (COLUMN_HEIGHT - 1) * step);
                for (int y = start; y <= top; y += step) {
                    int wy = anchor.getY() + (y == top ? surface : y);
                    if (wy < level.getMinY() || wy > level.getMaxY()) continue;
                    var state = column.chunk.getBlockState(pos.set(column.x, wy, column.z));
                    if (state.isAir()) continue;
                    int color = colors.computeIfAbsent(state, block -> terrainColor(block, pos));
                    data.put(new BlockPos(x, y, z), new Cell(color, y == top ? surface + 1 : y + step));
                }
            }
        }

        if (boundsChanged || !data.equals(previous) || groundBelow != scene.groundBelow || groundAbove != scene.groundAbove
                || sampled != scene.sampled || incomplete != scene.incomplete) {
            scene = new Scene(mesh(data, step, xEnd, zEnd), groundBelow, groundAbove, sampled, incomplete);
            previous = data;
        }
        return scene;
    }

    private Column column(int x, int z) {
        var chunk = level.getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
        return chunk == null ? null : new Column(chunk, x, z, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
    }

    private Column sampleColumn(int x, int z, int wide, int deep) {
        Column best = column(x + wide / 2, z + deep / 2);
        if (best == null || wide == 1 && deep == 1) return best;
        // Prefer recognizable raised landmarks. Keep the center's color on level ground.
        int xSamples = Math.min(4, wide), zSamples = Math.min(4, deep);
        for (int i = 0; i < xSamples; i++) {
            int sx = x + i * (wide - 1) / Math.max(1, xSamples - 1);
            for (int j = 0; j < zSamples; j++) {
                int sz = z + j * (deep - 1) / Math.max(1, zSamples - 1);
                Column candidate = column(sx, sz);
                if (candidate == null) return null;
                if (candidate.surface > best.surface) best = candidate;
            }
        }
        return best;
    }

    private int terrainColor(BlockState state, BlockPos pos) {
        int mapColor;
        try {
            mapColor = state.getMapColor(level, pos).col;
        } catch (RuntimeException ignored) {
            mapColor = 0;
        }
        if (mapColor == 0) return 0xAAAA8C;
        int r = (2 * (mapColor >> 16 & 255) + 3 * 181) / 5;
        int g = (2 * (mapColor >> 8 & 255) + 3 * 176) / 5;
        int b = (2 * (mapColor & 255) + 3 * 150) / 5;
        return r << 16 | g << 8 | b;
    }

    private List<Face> mesh(Map<BlockPos, Cell> data, int step, int xEnd, int zEnd) {
        var result = new ArrayList<Face>();
        for (var cell : data.entrySet()) {
            var p = cell.getKey();
            Cell block = cell.getValue();
            int x = p.getX(), y = p.getY(), z = p.getZ();
            for (var side : SIDES) {
                if (side == Direction.DOWN) continue;
                Cell adjacent = data.get(p.relative(side, step));
                if (adjacent != null && (side == Direction.UP || adjacent.top >= block.top)) continue;
                int bottom = adjacent == null ? y : adjacent.top;
                result.add(face(x, bottom, z, Math.min(x + step, xEnd), block.top, Math.min(z + step, zEnd), side,
                        shade(block.color, side), true));
            }
        }
        return List.copyOf(result);
    }

}
