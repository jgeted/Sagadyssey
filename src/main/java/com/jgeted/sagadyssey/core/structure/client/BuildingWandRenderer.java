package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.structure.BuildingTool;
import com.jgeted.sagadyssey.core.structure.BuildingWandPackets;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShapeRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

@EventBusSubscriber(modid = Sagadyssey.MOD_ID, value = Dist.CLIENT)
public final class BuildingWandRenderer {
    private static final AABB FULL = new AABB(0, 0, 0, 1, 1, 1);
    private static final AABB DETAIL = new AABB(.25, 0, .25, .75, .85, .75);
    private static final Direction[] SIDES = Direction.values();
    private static final int MODEL_LIMIT = 1024;
    private static final int MODEL_RANGE = 32;
    private static final int QUAD_LIMIT = 24_576;
    private static BuildingTool.Preview last;
    private static int lastAngle;
    private static Mirror lastMirror;
    private static int lastMinimum;
    private static int lastMaximum;
    private static int lastMode;
    private static int lastRevision;
    private static net.minecraft.world.level.block.Block lastMaterial;
    private static List<Face> faces = List.of();
    private static List<ModelCell> modelCells = List.of();
    private static final List<BlockModelPart> modelParts = new ArrayList<>();
    private static final List<ModelQuad> cellQuads = new ArrayList<>();
    private static final RandomSource modelRandom = RandomSource.create();

    private BuildingWandRenderer() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent.AfterEntities event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || !BuildingWandPackets.holding(mc.player)) {
            return;
        }
        var preview = BuildingWandClient.preview();
        var anchor = BuildingWandClient.anchor();
        var pose = event.getPoseStack();
        Vec3 camera = event.getLevelRenderState().cameraRenderState.pos;
        for (var inactive : BuildingWandClient.parked()) {
            if (inactive.mode() == 2 || inactive.anchor() == null) continue;
            var at = inactive.anchor();
            var size = inactive.preview().size();
            boolean turned = inactive.angle() == 90 || inactive.angle() == 270;
            pose.pushPose();
            pose.translate(at.getX() - camera.x, at.getY() - camera.y, at.getZ() - camera.z);
            outline(mc, pose, new AABB(0, inactive.minLayer(), 0, turned ? size.getZ() : size.getX(),
                    inactive.maxLayer() + 1, turned ? size.getX() : size.getZ()), 0xC08A9EAB);
            pose.popPose();
        }
        if (preview != null && anchor != null) {
            projection(event, mc, preview, anchor);
            return;
        }
        last = null;
        faces = List.of();
        modelCells = List.of();
        if (BuildingWandClient.first() != null || BuildingWandClient.second() != null) {
            var a = BuildingWandClient.first();
            var b = BuildingWandClient.second();
            selection(event, mc, a == null ? b : a, b == null ? a : b);
        }
    }

    private static void projection(RenderLevelStageEvent.AfterEntities event, Minecraft mc,
                                   BuildingTool.Preview preview, BlockPos anchor) {
        int angle = BuildingWandClient.angle();
        int mode = BuildingWandClient.displayMode();
        if (mode == 2) return;
        int minimum = BuildingWandClient.minLayer();
        int maximum = BuildingWandClient.maxLayer();
        Mirror mirror = BuildingWandClient.mirror();
        int revision = BuildingWandClient.displayRevision();
        boolean differences = mode == 3;
        boolean textured = mode == 4;
        var materialFilter = BuildingWandClient.displayMaterial();
        if (mode != 1 && (last != preview || lastAngle != angle || lastMirror != mirror || mode != lastMode
                || minimum != lastMinimum || maximum != lastMaximum || (revision != lastRevision && differences)
                || materialFilter != lastMaterial)) {
            var models = new ArrayList<ModelCell>();
            faces = mesh(preview, angle, mirror, minimum, maximum, materialFilter, differences, mc.level, anchor, models, textured);
            modelCells = models;
            last = preview;
            lastAngle = angle;
            lastMirror = mirror;
            lastMinimum = minimum;
            lastMaximum = maximum;
            lastMode = mode;
            lastRevision = revision;
            lastMaterial = materialFilter;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 camera = event.getLevelRenderState().cameraRenderState.pos;
        pose.pushPose();
        pose.translate(anchor.getX() - camera.x, anchor.getY() - camera.y, anchor.getZ() - camera.z);
        var buffers = mc.renderBuffers().bufferSource();
        if (mode != 1) {
            Set<Long> texturedCells = textured ? renderModels(mc, pose, anchor, camera) : Set.of();
            var surface = RenderTypes.debugQuads();
            var vertex = buffers.getBuffer(surface);
            var matrix = pose.last().pose();
            int alpha = BuildingWandClient.opacity() << 24;
            for (Face face : faces) {
                if (textured && texturedCells.contains(face.cell())) continue;
                for (int i = 0; i < face.xyz().length; i += 3) {
                    vertex.addVertex(matrix, face.xyz()[i], face.xyz()[i + 1], face.xyz()[i + 2])
                            .setColor(alpha | (face.color() & 0xFFFFFF));
                }
            }
            buffers.endBatch(surface);
        }
        boolean swapped = angle == 90 || angle == 270;
        double x = swapped ? preview.size().getZ() : preview.size().getX();
        double z = swapped ? preview.size().getX() : preview.size().getZ();
        boolean conflict = BuildingWandClient.hasConflicts();
        outline(mc, pose, new AABB(0, minimum, 0, x, maximum + 1, z), conflict ? 0xFFFF594A : 0xD06CEBD8);
        outline(mc, pose, new AABB(0, 0, 0, .28, .28, .28), 0xFFFFCD76);
        if (conflict) conflictMarkers(mc, pose, anchor);
        pose.popPose();
    }

    private record ModelCell(BlockPos at, BlockState state, int occluded) {}
    private record ModelQuad(BakedQuad quad, int color) {}

    private static Set<Long> renderModels(Minecraft mc, PoseStack pose, BlockPos anchor, Vec3 camera) {
        var level = mc.level;
        if (level == null) return Set.of();
        var buffer = mc.renderBuffers().bufferSource();
        var type = RenderTypes.translucentMovingBlock();
        var vertex = buffer.getBuffer(type);
        var displayed = new HashSet<Long>();
        var dispatcher = mc.getBlockRenderer();
        var missing = mc.getModelManager().getMissingBlockStateModel();
        float alpha = BuildingWandClient.opacity() / 255.0F;
        int remaining = QUAD_LIMIT;
        for (var cell : modelCells) {
            if (displayed.size() >= MODEL_LIMIT || remaining <= 0) break;
            var world = anchor.offset(cell.at());
            if (camera.distanceToSqr(Vec3.atCenterOf(world)) > MODEL_RANGE * MODEL_RANGE || !level.hasChunkAt(world)) continue;
            if (cell.state().getRenderShape() == RenderShape.INVISIBLE) continue;
            try {
                var model = dispatcher.getBlockModel(cell.state());
                if (model == missing) continue;
                modelParts.clear();
                cellQuads.clear();
                modelRandom.setSeed(cell.state().getSeed(world));
                model.collectParts(level, world, cell.state(), modelRandom, modelParts);
                for (var part : modelParts) {
                    for (Direction face : SIDES) {
                        if ((cell.occluded() & (1 << face.ordinal())) == 0) {
                            appendQuads(mc, part.getQuads(face), cell.state(), world);
                        }
                    }
                    appendQuads(mc, part.getQuads(null), cell.state(), world);
                }
            } catch (RuntimeException ex) {
                continue;
            }
            if (cellQuads.isEmpty() || cellQuads.size() > remaining) continue;
            pose.pushPose();
            pose.translate(cell.at().getX(), cell.at().getY(), cell.at().getZ());
            for (var modelQuad : cellQuads) {
                int color = modelQuad.color();
                vertex.putBulkData(pose.last(), modelQuad.quad(), (color >> 16 & 255) / 255.0F,
                        (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F, alpha,
                        LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            }
            pose.popPose();
            remaining -= cellQuads.size();
            displayed.add(cell.at().asLong());
        }
        buffer.endBatch(type);
        return displayed;
    }

    private static void appendQuads(Minecraft mc, List<BakedQuad> quads, BlockState state, BlockPos world) {
        for (var quad : quads) {
            if (cellQuads.size() > QUAD_LIMIT) return;
            int color = quad.isTinted() ? mc.getBlockColors().getColor(state, mc.level, world, quad.tintIndex()) : 0xFFFFFF;
            cellQuads.add(new ModelQuad(quad, color));
        }
    }

    private static void conflictMarkers(Minecraft mc, PoseStack pose, BlockPos anchor) {
        var buffers = mc.renderBuffers().bufferSource();
        var type = RenderTypes.lines();
        var vertex = buffers.getBuffer(type);
        for (BlockPos at : BuildingWandClient.markers()) mark(pose, vertex, anchor, at);
        BlockPos first = BuildingWandClient.firstServerConflict();
        if (first != null) mark(pose, vertex, anchor, first);
        buffers.endBatch(type);
    }

    private static void mark(PoseStack pose, VertexConsumer vertex, BlockPos anchor, BlockPos at) {
        BlockPos offset = at.subtract(anchor);
        if (offset.getY() < BuildingWandClient.minLayer() || offset.getY() > BuildingWandClient.maxLayer()) return;
        ShapeRenderer.renderShape(pose, vertex, Shapes.create(FULL.inflate(.025)), offset.getX(), offset.getY(),
                offset.getZ(), 0xFFFF594A, 2);
    }

    private static void selection(RenderLevelStageEvent.AfterEntities event, Minecraft mc, BlockPos a, BlockPos b) {
        var area = BuildingTool.Area.between(a, b);
        var size = area.size();
        Vec3 camera = event.getLevelRenderState().cameraRenderState.pos;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(area.min().getX() - camera.x, area.min().getY() - camera.y, area.min().getZ() - camera.z);
        outline(mc, pose, new AABB(0, 0, 0, size.getX(), size.getY(), size.getZ()), 0xE0FFCD76);
        selectionCorner(mc, pose, BuildingWandClient.first(), area.min(), 0xFF6CEBD8);
        selectionCorner(mc, pose, BuildingWandClient.second(), area.min(), 0xFFFF9976);
        pose.popPose();
    }

    private static void selectionCorner(Minecraft mc, PoseStack pose, BlockPos at, BlockPos origin, int color) {
        if (at == null) return;
        BlockPos offset = at.subtract(origin);
        outline(mc, pose, FULL.move(offset.getX(), offset.getY(), offset.getZ()).inflate(.025), color);
    }

    private static void outline(Minecraft mc, PoseStack pose, AABB bounds, int color) {
        var buffers = mc.renderBuffers().bufferSource();
        var type = RenderTypes.lines();
        ShapeRenderer.renderShape(pose, buffers.getBuffer(type), Shapes.create(bounds), 0, 0, 0, color, 1);
        buffers.endBatch(type);
    }

    private record Face(long cell, float[] xyz, int color) {}
    private record Material(List<AABB> boxes, int color) {
        boolean full() { return boxes.size() == 1 && boxes.getFirst().equals(FULL); }
    }
    private record Piece(BlockPos at, Material material, BlockState state) {}

    private static List<Face> mesh(BuildingTool.Preview preview, int angle, Mirror mirror, int minimum, int maximum,
                                   net.minecraft.world.level.block.Block filter, boolean differences,
                                   net.minecraft.client.multiplayer.ClientLevel level, BlockPos anchor,
                                   List<ModelCell> models, boolean textured) {
        var pieces = new ArrayList<Piece>(preview.cells().size());
        var opaque = new HashSet<Long>();
        Map<net.minecraft.world.level.block.state.BlockState, Material> materials = new HashMap<>();
        var turn = switch (angle) {
            case 90 -> net.minecraft.world.level.block.Rotation.CLOCKWISE_90;
            case 180 -> net.minecraft.world.level.block.Rotation.CLOCKWISE_180;
            case 270 -> net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90;
            default -> net.minecraft.world.level.block.Rotation.NONE;
        };
        for (var cell : preview.cells()) {
            if (cell.offset().getY() < minimum || cell.offset().getY() > maximum) continue;
            if (filter != null && !cell.state().is(filter)) continue;
            var at = BuildingTool.transformOffset(cell.offset(), preview.size(), angle, mirror);
            var rotated = BuildingTool.transformState(cell.state(), mirror, turn);
            var material = materials.computeIfAbsent(rotated, state -> {
                try {
                    var boxes = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
                    int color = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
                    return new Material(boxes.isEmpty() ? List.of(DETAIL) : boxes, color);
                } catch (RuntimeException ignored) {
                    return new Material(List.of(FULL), 0xB0C4C4);
                }
            });
            if (differences) {
                var target = anchor.offset(at);
                int color = 0xFFFFCD76;
                if (level != null && level.hasChunkAt(target)) {
                    var existing = level.getBlockState(target);
                    if (existing.equals(rotated) && !existing.hasBlockEntity()) continue;
                    color = BuildingTool.conflicts(existing, rotated) ? 0xFFFF594A : 0xFF6CEBD8;
                }
                material = new Material(material.boxes(), color);
            }
            pieces.add(new Piece(at, material, rotated));
            if (material.full()) opaque.add(at.asLong());
        }
        var result = new ArrayList<Face>();
        for (var piece : pieces) {
            int occluded = 0;
            if (piece.material().full()) {
                for (Direction side : SIDES) {
                    if (adjacent(opaque, piece.at(), side)) occluded |= 1 << side.ordinal();
                }
            }
            for (AABB box : piece.material().boxes()) {
                for (Direction side : SIDES) {
                    if ((occluded & (1 << side.ordinal())) != 0) continue;
                    result.add(face(piece.at(), box, side, piece.material().color()));
                }
            }
            if (textured && occluded != (1 << SIDES.length) - 1) {
                models.add(new ModelCell(piece.at(), piece.state(), occluded));
            }
        }
        return result;
    }

    private static boolean adjacent(Set<Long> opaque, BlockPos at, Direction side) {
        return opaque.contains(BlockPos.asLong(at.getX() + side.getStepX(), at.getY() + side.getStepY(),
                at.getZ() + side.getStepZ()));
    }

    private static Face face(BlockPos at, AABB box, Direction side, int base) {
        float x = (float) (box.minX + at.getX()), X = (float) (box.maxX + at.getX());
        float y = (float) (box.minY + at.getY()), Y = (float) (box.maxY + at.getY());
        float z = (float) (box.minZ + at.getZ()), Z = (float) (box.maxZ + at.getZ());
        float[] vertices = switch (side) {
            case DOWN -> new float[]{x,y,z, X,y,z, X,y,Z, x,y,Z};
            case UP -> new float[]{x,Y,Z, X,Y,Z, X,Y,z, x,Y,z};
            case NORTH -> new float[]{X,y,z, x,y,z, x,Y,z, X,Y,z};
            case SOUTH -> new float[]{x,y,Z, X,y,Z, X,Y,Z, x,Y,Z};
            case WEST -> new float[]{x,y,z, x,y,Z, x,Y,Z, x,Y,z};
            case EAST -> new float[]{X,y,Z, X,y,z, X,Y,z, X,Y,Z};
        };
        int shade = side == Direction.UP ? 16 : side == Direction.DOWN ? -12 : 0;
        int r = ((base >> 16 & 255) + 64) / 2 + shade;
        int g = Math.min(255, ((base >> 8 & 255) + 234) / 2 + shade);
        int b = ((base & 255) + 222) / 2 + shade;
        return new Face(at.asLong(), vertices, 0x66000000 | (r << 16) | (g << 8) | b);
    }
}
