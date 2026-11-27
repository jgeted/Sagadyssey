package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.core.structure.BuildingTool;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix3x2f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/** The paper view uses the same block coordinates and rotation as the world projection. */
final class BuildingBookProjection {
    private static final float DEFAULT_PITCH = .47F;
    private static final Direction[] SIDES = Direction.values();
    private static final int FACE_BUDGET = 12000;
    private static final int GRID = 0x369A724B;
    private static final int EDGE = 0xFF9D7B54;
    private static final int FOOTPRINT = 0xBB356352;
    private static final int CONFLICT = 0xBF9C3728;
    private BuildingTool.Preview preview;
    private int angle;
    private Mirror mirror;
    private float spanX = 1;
    private float spanY = 1;
    private float spanZ = 1;
    private boolean simplified;
    private BuildingBookTerrain.Range range = BuildingBookTerrain.Range.AROUND;
    private final BuildingBookTerrain terrain = new BuildingBookTerrain();
    private List<Face> faces = List.of();
    private List<Quad> drawing = List.of();
    private Frame frame;
    private float yaw;
    private float pitch;
    private float zoom;
    private float panX;
    private float panY;
    private int section = -1;
    private boolean focusSelected;
    private boolean followsPlacement;
    private Camera interactionCamera;
    private Camera fixedCamera;
    private Camera resizeCamera;
    private Resize resize;
    private BlockPos fixedOrigin;
    private BlockPos sceneOrigin;
    private BlockPos sampledShift;
    private BuildingBookTerrain.Scene sourceScene;
    private BuildingBookTerrain.Scene offsetScene;
    private float fixedZoom;
    private int fitWidth = Integer.MAX_VALUE;
    private int fitHeight = Integer.MAX_VALUE;
    private float viewportCoverage = 1;
    private List<Layer> companions = List.of();
    private final HashMap<Integer, BuildingBookProjection> companionMeshes = new HashMap<>();

    record Layer(int id, BuildingTool.Preview preview, BlockPos offset, int angle, Mirror mirror) {}
    record Resize(Vec3i size, BlockPos offset) {}
    record ResizeGrip(Direction side, float dx, float dy) {
        int steps(double mouseX, double mouseY) {
            return (int) Math.round((mouseX * dx + mouseY * dy) / Math.max(.0625F, dx * dx + dy * dy));
        }
    }
    record Point(float x, float y) {
        boolean hit(double mouseX, double mouseY, int radius) {
            return Math.abs(mouseX - x) <= radius && Math.abs(mouseY - y) <= radius;
        }
    }

    record DragPlane(float sin, float cos, float heightScale, float depthScale, float widthScale) {
        BlockPos offset(double dx, double dy, boolean vertical) {
            if (vertical) return new BlockPos(0, (int) Math.round(-dy / Math.max(.25F, heightScale)), 0);
            double across = dx / widthScale;
            double depth = dy / depthScale;
            return new BlockPos((int) Math.round(across * cos + depth * sin), 0,
                    (int) Math.round(depth * cos - across * sin));
        }
    }

    BuildingBookProjection() { reset(); }

    void reset() {
        yaw = .55F;
        pitch = DEFAULT_PITCH;
        zoom = 1;
        panX = panY = 0;
        fixedCamera = null;
        clearResize();
        focusSelected = false;
        frame = null;
    }

    void focusSelected() {
        reset();
        focusSelected = true;
    }

    void focusNearby() {
        range = BuildingBookTerrain.Range.NEAR;
        focusSelected();
    }

    boolean focusingSelected() { return focusSelected; }

    void showAll() {
        if (!focusSelected && fixedCamera == null) return;
        focusSelected = false;
        fixedCamera = null;
        frame = null;
    }

    void viewport(int width, int height, int unfoldedWidth, int unfoldedHeight) {
        int nextWidth = Math.max(1, Math.min(width, unfoldedWidth));
        int nextHeight = Math.max(1, Math.min(height, unfoldedHeight));
        if (fitWidth != nextWidth || fitHeight != nextHeight) frame = null;
        fitWidth = nextWidth;
        fitHeight = nextHeight;
        viewportCoverage = Math.max(1F, Math.max(width / (float) fitWidth, height / (float) fitHeight));
    }

    BlockPos terrainAt(double x, double y) {
        var camera = interactionCamera;
        if (frame == null || camera == null || sceneOrigin == null) return null;
        Face closest = null;
        float depth = Float.NEGATIVE_INFINITY;
        for (var face : frame.scenery.faces()) {
            if (face.side != Direction.UP) continue;
            float candidate = camera.depth(face.x, face.y, face.z);
            if (candidate > depth && camera.face(face).contains(x, y)) {
                closest = face;
                depth = candidate;
            }
        }
        if (closest == null) return null;
        double across = (x - camera.x) / camera.scale;
        double along = ((y - camera.y) / camera.scale + (closest.y - camera.cy) * camera.cosPitch) / camera.sinPitch;
        return sceneOrigin.offset(BlockPos.containing(
                camera.cx + across * camera.cosYaw + along * camera.sinYaw, closest.y,
                camera.cz - across * camera.sinYaw + along * camera.cosYaw));
    }

    ResizeGrip resizeGrip(double x, double y) {
        var camera = interactionCamera;
        if (camera == null || preview == null) return null;
        float top = section < 0 ? spanY : Math.min(spanY, section + 1);
        for (var side : SIDES) {
            if (!camera.visible(side)) continue;
            Quad face = camera.face(face(0, 0, 0, spanX, top, spanZ, side, 0, false));
            if (face.contains(x, y)) {
                return new ResizeGrip(side, camera.screenX(side.getStepX(), side.getStepZ()) - camera.screenX(0, 0),
                        camera.screenY(side.getStepX(), side.getStepY(), side.getStepZ()) - camera.screenY(0, 0, 0));
            }
        }
        return null;
    }

    void resizeTo(Resize next) {
        if (next.equals(resize)) return;
        if (resizeCamera == null) resizeCamera = interactionCamera;
        resize = next;
        frame = null;
    }

    void clearResize() {
        if (resize == null) return;
        resize = null;
        resizeCamera = null;
        frame = null;
    }

    void pan(double dx, double dy) {
        panX += (float) dx;
        panY += (float) dy;
    }

    void holdPosition(BlockPos origin) {
        if (interactionCamera == null) return;
        fixedCamera = interactionCamera;
        fixedOrigin = origin;
        fixedZoom = zoom;
    }

    void followPlacement(boolean follow) {
        followsPlacement = follow;
        if (follow && fixedCamera != null) {
            fixedCamera = null;
            frame = null;
        }
    }

    void section(int layer) {
        if (section == layer) return;
        section = layer;
        frame = null;
        if (preview != null) rebuildMesh();
    }

    DragPlane dragPlane() {
        var camera = interactionCamera;
        if (camera == null) return null;
        return new DragPlane(camera.sinYaw, camera.cosYaw, camera.scale * camera.cosPitch,
                camera.scale * Math.max(.17F, camera.sinPitch), camera.scale);
    }

    Point point(float x, float y, float z) {
        var camera = interactionCamera;
        return camera == null ? null : new Point(camera.screenX(x, z), camera.screenY(x, y, z));
    }

    void companions(List<Layer> layers) {
        if (companions.equals(layers)) return;
        companions = List.copyOf(layers);
        companionMeshes.keySet().removeIf(id -> companions.stream().noneMatch(layer -> layer.id == id));
        frame = null;
    }

    void orbit(double dx, double dy, int height) {
        yaw = (yaw - (float) dx * .012F) % (2 * (float) Math.PI);
        pitch = Math.clamp(pitch + (float) (dy * Math.PI / Math.max(260, height * 2.5)), .04F, 1.53F);
    }

    void zoom(double scroll) {
        zoom = Math.clamp(zoom * (float) Math.pow(1.16, scroll), .55F, 3.0F);
    }

    void prepareScene() {
        if (preview == null) return;
        preview = null;
        spanX = spanY = spanZ = 1;
        simplified = false;
        faces = List.of();
        frame = null;
    }

    void prepare(BuildingTool.Preview next, int nextAngle, Mirror nextMirror) {
        if (next == preview && nextAngle == angle && nextMirror == mirror) return;
        preview = next;
        angle = nextAngle;
        mirror = nextMirror;
        boolean turned = angle == 90 || angle == 270;
        spanX = turned ? preview.size().getZ() : preview.size().getX();
        spanY = preview.size().getY();
        spanZ = turned ? preview.size().getX() : preview.size().getZ();
        rebuildMesh();
        frame = null;
    }

    private void rebuildMesh() {
        int step = preview.cells().size() > FACE_BUDGET ? 2 : 1;
        faces = mesh(step);
        while (faces.size() > FACE_BUDGET) {
            step *= 2;
            faces = mesh(step);
        }
        simplified = step > 1 || preview.cells().size() < preview.totalCells();
    }

    boolean simplified() { return simplified; }

    BuildingBookTerrain.Range range() { return range; }

    void nextRange() {
        range = range.next();
        zoom = 1;
        panX = panY = 0;
        fixedCamera = null;
    }

    BuildingBookTerrain.Scene scenery(ClientLevel level, BlockPos anchor) {
        if (!java.util.Objects.equals(sceneOrigin, anchor)) {
            if (followsPlacement) {
                panX = panY = 0;
                frame = null;
            } else if (fixedCamera != null) frame = null;
        }
        sceneOrigin = anchor;
        if (anchor == null) return BuildingBookTerrain.Scene.EMPTY;
        int x0 = 0, z0 = 0, x1 = (int) spanX, z1 = (int) spanZ;
        for (var part : companions) {
            if (focusSelected) break;
            var size = part.preview.size();
            boolean turned = part.angle == 90 || part.angle == 270;
            x0 = Math.min(x0, Math.max(-1024, part.offset.getX()));
            z0 = Math.min(z0, Math.max(-1024, part.offset.getZ()));
            x1 = Math.max(x1, Math.min(1024, part.offset.getX() + (turned ? size.getZ() : size.getX())));
            z1 = Math.max(z1, Math.min(1024, part.offset.getZ() + (turned ? size.getX() : size.getZ())));
        }
        var plane = dragPlane();
        if (plane != null && (panX != 0 || panY != 0)) {
            var focus = plane.offset(-panX, -panY, false);
            int size = Math.max(x1 - x0, z1 - z0);
            int dx = Math.clamp(focus.getX(), -size - 96, size + 96);
            int dz = Math.clamp(focus.getZ(), -size - 96, size + 96);
            x0 += dx;
            z0 += dz;
            x1 += dx;
            z1 += dz;
        }
        var shift = new BlockPos(x0, 0, z0);
        float coverage = viewportCoverage / Math.min(1F, zoom);
        var sampled = terrain.read(level, anchor.offset(shift), x1 - x0, z1 - z0, range, coverage);
        if (shift.equals(BlockPos.ZERO)) return sampled;
        if (sourceScene != sampled || !shift.equals(sampledShift)) {
            sourceScene = sampled;
            sampledShift = shift;
            offsetScene = new BuildingBookTerrain.Scene(sampled.faces().stream().map(face -> face.shift(shift)).toList(),
                    sampled.groundBelow(), sampled.groundAbove(), sampled.sampled(), sampled.incomplete());
        }
        return offsetScene;
    }

    private List<Face> mesh(int step) {
        var colors = new HashMap<BlockState, Integer>();
        var cells = new Long2IntOpenHashMap();
        for (var cell : preview.cells()) {
            if (cell.state().isAir()) continue;
            var p = BuildingTool.transformOffset(cell.offset(), preview.size(), angle, mirror);
            if (section >= 0 && p.getY() > section) continue;
            long key = BlockPos.asLong(p.getX() / step * step, p.getY() / step * step, p.getZ() / step * step);
            int color = colors.computeIfAbsent(cell.state(), BuildingBookProjection::paperColor);
            cells.putIfAbsent(key, color);
        }
        var mesh = new ArrayList<Face>();
        for (var cell : cells.long2IntEntrySet()) {
            var p = BlockPos.of(cell.getLongKey());
            int x = p.getX(), y = p.getY(), z = p.getZ();
            float x1 = Math.min(x + step, spanX), y1 = Math.min(y + step, spanY), z1 = Math.min(z + step, spanZ);
            if (section >= 0) y1 = Math.min(y1, section + 1);
            for (var side : SIDES) {
                if (side == Direction.DOWN) continue;
                if (cells.containsKey(BlockPos.asLong(x + step * side.getStepX(), y + step * side.getStepY(),
                        z + step * side.getStepZ()))) continue;
                mesh.add(face(x, y, z, x1, y1, z1, side, shade(cell.getIntValue(), side), false));
            }
        }
        return mesh;
    }

    private static int paperColor(BlockState state) {
        try {
            int base = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
            if (base != 0) {
                int r = (6 * 211 + 3 * (base >> 16 & 255)) / 9;
                int g = (6 * 179 + 3 * (base >> 8 & 255)) / 9;
                int b = (6 * 131 + 3 * (base & 255)) / 9;
                return r << 16 | g << 8 | b;
            }
        } catch (RuntimeException ignored) {
            // Some block map colors require a world.
        }
        return 0xC2A478;
    }

    static int shade(int color, Direction side) {
        int light = side == Direction.UP ? 21 : side.getAxis() == Direction.Axis.X ? 0 : -19;
        return 0xFF000000 | Math.clamp((color >> 16 & 255) + light, 0, 255) << 16
                | Math.clamp((color >> 8 & 255) + light, 0, 255) << 8
                | Math.clamp((color & 255) + light, 0, 255);
    }

    void render(GuiGraphics graphics, int x, int y, int width, int height, BuildingBookTerrain.Scene scenery,
                List<BlockPos> conflicts) {
        if (width < 1 || height < 1) return;
        var next = new Frame(x, y, width, height, yaw, pitch, zoom, panX, panY, range, scenery, List.copyOf(conflicts));
        if (!next.equals(frame)) {
            frame = next;
            drawing = project(next);
        }
        graphics.enableScissor(x, y, x + width, y + height);
        var clip = graphics.peekScissorStack();
        graphics.submitGuiElementRenderState(new PaperMesh(new Matrix3x2f(graphics.pose()), clip, drawing));
        graphics.disableScissor();
    }

    private List<Quad> project(Frame frame) {
        float minX = 0, minY = 0, minZ = 0;
        float maxX = spanX, maxY = spanY, maxZ = spanZ;
        for (var layer : companions) {
            var mesh = companionMeshes.computeIfAbsent(layer.id, ignored -> new BuildingBookProjection());
            mesh.prepare(layer.preview, layer.angle, layer.mirror);
            if (!focusSelected) {
                minX = Math.min(minX, layer.offset.getX());
                minY = Math.min(minY, layer.offset.getY());
                minZ = Math.min(minZ, layer.offset.getZ());
                maxX = Math.max(maxX, layer.offset.getX() + mesh.spanX);
                maxY = Math.max(maxY, layer.offset.getY() + mesh.spanY);
                maxZ = Math.max(maxZ, layer.offset.getZ() + mesh.spanZ);
            }
        }
        float footprint = (float) Math.hypot(maxX - minX, maxZ - minZ);
        minY = Math.min(minY, -frame.scenery.groundBelow());
        maxY = Math.max(maxY, frame.scenery.groundAbove());
        float extent = (float) Math.hypot(maxY - minY, footprint);
        float sinYaw = (float) Math.sin(frame.yaw), cosYaw = (float) Math.cos(frame.yaw);
        float sinPitch = (float) Math.sin(frame.pitch), cosPitch = (float) Math.cos(frame.pitch);
        int framedWidth = Math.min(frame.width, fitWidth), framedHeight = Math.min(frame.height, fitHeight);
        float scale = Math.min(framedWidth * .92F / footprint, framedHeight / extent);
        int framingMargin = preview == null ? Math.max(8, frame.range.framingMargin) : frame.range.framingMargin;
        if (!frame.scenery.faces().isEmpty() && framingMargin > 0) {
            float margin = 2F * framingMargin;
            float across = (float) Math.hypot(maxX - minX + margin, maxZ - minZ + margin);
            float vertical = (maxY - minY) * (float) Math.cos(DEFAULT_PITCH)
                    + across * (float) Math.sin(DEFAULT_PITCH);
            scale = Math.min(scale, Math.min(framedWidth * .92F / across, framedHeight * .92F / vertical));
        }
        var change = fixedCamera == null || sceneOrigin == null ? BlockPos.ZERO : sceneOrigin.subtract(fixedOrigin);
        if (fixedCamera != null) scale = fixedCamera.scale / fixedZoom;
        var camera = resizeCamera != null ? resizeCamera
                : new Camera(frame.x + frame.width / 2F + frame.panX, frame.y + frame.height / 2F + frame.panY,
                fixedCamera == null ? (minX + maxX) / 2 : fixedCamera.cx - change.getX(),
                fixedCamera == null ? (minY + maxY) / 2 : fixedCamera.cy - change.getY(),
                fixedCamera == null ? (minZ + maxZ) / 2 : fixedCamera.cz - change.getZ(),
                scale * frame.zoom, sinYaw, cosYaw, sinPitch, cosPitch);
        interactionCamera = camera;
        var result = new ArrayList<Quad>();
        if (frame.scenery.faces().isEmpty()) drawGrid(camera, footprint, result);
        var visible = new ArrayList<Projected>(faces.size() + frame.scenery.faces().size());
        collectFaces(camera, visible, frame.scenery.faces());
        for (var layer : companions) {
            for (var face : companionMeshes.get(layer.id).faces) {
                if (!camera.visible(face.side)) continue;
                var shifted = face.shift(layer.offset);
                visible.add(new Projected(camera.depth(shifted.x, shifted.y, shifted.z), shifted));
            }
        }
        if (resize == null) collectFaces(camera, visible, faces);
        else for (var face : faces) {
            if (!camera.visible(face.side)) continue;
            var resized = resizeFace(face);
            visible.add(new Projected(camera.depth(resized.x, resized.y, resized.z), resized));
        }
        visible.sort(Comparator.comparingDouble(Projected::depth));
        for (var entry : visible) {
            Quad quad = camera.face(entry.face);
            if (!entry.face.terrain && camera.scale >= 2.15F && faces.size() < 6500) {
                result.add(quad.withColor(EDGE));
                result.add(quad.inset(Math.max(.7F, 1 - .36F / camera.scale)));
            } else {
                result.add(quad);
            }
        }
        if (preview != null && resize == null) drawFootprint(camera, result);
        for (var p : frame.conflicts) {
            for (var side : SIDES) {
                if (!camera.visible(side)) continue;
                var face = face(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1,
                        side, CONFLICT, false);
                result.add(camera.face(face));
            }
        }
        return result;
    }

    private Face resizeFace(Face source) {
        var target = resize.size;
        var offset = resize.offset;
        float sx = target.getX() / spanX, sy = target.getY() / spanY, sz = target.getZ() / spanZ;
        var points = source.points.clone();
        for (int i = 0; i < points.length; i += 3) {
            points[i] = points[i] * sx + offset.getX();
            points[i + 1] = points[i + 1] * sy + offset.getY();
            points[i + 2] = points[i + 2] * sz + offset.getZ();
        }
        return new Face(points, source.x * sx + offset.getX(), source.y * sy + offset.getY(),
                source.z * sz + offset.getZ(), source.side, source.color, false);
    }

    private static void collectFaces(Camera camera, List<Projected> visible, List<Face> source) {
        for (var face : source) {
            if (camera.visible(face.side)) visible.add(new Projected(camera.depth(face.x, face.y, face.z), face));
        }
    }

    private void drawGrid(Camera camera, float footprint, List<Quad> result) {
        float interval = Math.max(1, footprint / 15), extent = interval * 10;
        float x = spanX / 2, z = spanZ / 2;
        for (int i = -10; i <= 10; i++) {
            float u = i * interval;
            result.add(camera.line(x + u, 0, z - extent, x + u, 0, z + extent, GRID));
            result.add(camera.line(x - extent, 0, z + u, x + extent, 0, z + u, GRID));
        }
    }

    private void drawFootprint(Camera camera, List<Quad> result) {
        float x = spanX, z = spanZ;
        result.add(camera.line(0, 0, 0, x, 0, 0, FOOTPRINT));
        result.add(camera.line(x, 0, 0, x, 0, z, FOOTPRINT));
        result.add(camera.line(x, 0, z, 0, 0, z, FOOTPRINT));
        result.add(camera.line(0, 0, z, 0, 0, 0, FOOTPRINT));
    }

    static Face face(float x, float y, float z, float x1, float y1, float z1, Direction side, int color, boolean terrain) {
        float[] points = switch (side) {
            case DOWN -> new float[]{x,y,z, x1,y,z, x1,y,z1, x,y,z1};
            case UP -> new float[]{x,y1,z1, x1,y1,z1, x1,y1,z, x,y1,z};
            case NORTH -> new float[]{x1,y,z, x,y,z, x,y1,z, x1,y1,z};
            case SOUTH -> new float[]{x,y,z1, x1,y,z1, x1,y1,z1, x,y1,z1};
            case WEST -> new float[]{x,y,z, x,y,z1, x,y1,z1, x,y1,z};
            case EAST -> new float[]{x1,y,z1, x1,y,z, x1,y1,z, x1,y1,z1};
        };
        return new Face(points, (points[0] + points[6]) / 2, (points[1] + points[7]) / 2,
                (points[2] + points[8]) / 2, side, color, terrain);
    }

    record Face(float[] points, float x, float y, float z, Direction side, int color, boolean terrain) {
        Face shift(BlockPos offset) {
            float dx = offset.getX(), dy = offset.getY(), dz = offset.getZ();
            float[] shifted = points.clone();
            for (int i = 0; i < shifted.length; i += 3) {
                shifted[i] += dx;
                shifted[i + 1] += dy;
                shifted[i + 2] += dz;
            }
            return new Face(shifted, x + dx, y + dy, z + dz, side, color, terrain);
        }
    }
    private record Projected(float depth, Face face) {}
    private record Frame(int x, int y, int width, int height, float yaw, float pitch, float zoom, float panX, float panY,
                         BuildingBookTerrain.Range range, BuildingBookTerrain.Scene scenery, List<BlockPos> conflicts) {}

    private record Camera(float x, float y, float cx, float cy, float cz, float scale, float sinYaw, float cosYaw,
                          float sinPitch, float cosPitch) {
        boolean visible(Direction side) {
            return (side.getStepX() * sinYaw + side.getStepZ() * cosYaw) * cosPitch + side.getStepY() * sinPitch > .001F;
        }

        float depth(float px, float py, float pz) {
            return (px * sinYaw + pz * cosYaw) * cosPitch + py * sinPitch;
        }

        float screenX(float px, float pz) {
            return x + ((px - cx) * cosYaw - (pz - cz) * sinYaw) * scale;
        }

        float screenY(float px, float py, float pz) {
            return y + (((px - cx) * sinYaw + (pz - cz) * cosYaw) * sinPitch - (py - cy) * cosPitch) * scale;
        }

        Quad face(Face face) {
            float[] p = face.points;
            float[] screen = new float[8];
            for (int i = 0; i < 4; i++) {
                int j = i * 3;
                screen[i * 2] = screenX(p[j], p[j + 2]);
                screen[i * 2 + 1] = screenY(p[j], p[j + 1], p[j + 2]);
            }
            return new Quad(screen, face.color);
        }

        Quad line(float x1, float y1, float z1, float x2, float y2, float z2, int color) {
            float a = screenX(x1, z1), b = screenY(x1, y1, z1);
            float c = screenX(x2, z2), d = screenY(x2, y2, z2);
            float length = Math.max(.01F, (float) Math.hypot(d - b, c - a));
            float u = (d - b) * .35F / length, v = (a - c) * .35F / length;
            return new Quad(new float[]{a-u,b-v, a+u,b+v, c+u,d+v, c-u,d-v}, color);
        }
    }

    private record Quad(float[] points, int color) {
        boolean contains(double x, double y) {
            boolean positive = false;
            boolean negative = false;
            for (int i = 0; i < 8; i += 2) {
                int next = (i + 2) % 8;
                double dx = points[next] - points[i], dy = points[next + 1] - points[i + 1];
                double side = dx * (y - points[i + 1]) - dy * (x - points[i]);
                positive |= side > 0;
                negative |= side < 0;
                if (positive && negative) return false;
            }
            return positive || negative;
        }

        Quad withColor(int value) { return new Quad(points, value); }

        Quad inset(float ratio) {
            float x = (points[0] + points[4]) / 2, y = (points[1] + points[5]) / 2;
            float[] smaller = new float[8];
            for (int i = 0; i < 8; i += 2) {
                smaller[i] = x + (points[i] - x) * ratio;
                smaller[i + 1] = y + (points[i + 1] - y) * ratio;
            }
            return new Quad(smaller, color);
        }
    }

    private record PaperMesh(Matrix3x2f pose, ScreenRectangle scissorArea, List<Quad> quads) implements GuiElementRenderState {
        @Override public ScreenRectangle bounds() { return scissorArea; }
        @Override public RenderPipeline pipeline() { return RenderPipelines.GUI; }
        @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
        @Override public void buildVertices(VertexConsumer consumer) {
            for (var quad : quads) {
                for (int i = 0; i < 8; i += 2) {
                    consumer.addVertexWith2DPose(pose, quad.points[i], quad.points[i + 1]).setColor(quad.color);
                }
            }
        }
    }
}
