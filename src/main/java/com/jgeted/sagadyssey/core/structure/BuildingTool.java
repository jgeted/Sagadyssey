package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.Sagadyssey;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Native structure files and bounded creative-mode edits. */
public final class BuildingTool {
    public static final int MAX_SPAN = 1024;
    public static final int MAX_RADIUS = (MAX_SPAN - 1) / 2;
    static final int MAX_CAPTURE_VOLUME = 4_194_304;
    public static final int MAX_BLOCKS = 65_536;
    private static final int MAX_PREVIEW_SAMPLES = 16_384;
    public static final int MAX_SHAPE_BLOCKS = 1_048_576;
    private static final String PRIVATE_PATH = "player_buildings/";
    private static final String RESOURCE_PATH = "structure/";
    private static final String SHARED_NAMESPACE = "sagadyssey_shared";
    private static final String SUFFIX = ".nbt";
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
    private static final Set<String> DECORATION_DATA = Set.of("minecraft:sign", "minecraft:hanging_sign", "minecraft:banner");

    private BuildingTool() {}

    public record Area(BlockPos min, BlockPos max) {
        public static Area between(BlockPos a, BlockPos b) {
            return new Area(new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                    Math.min(a.getZ(), b.getZ())), new BlockPos(Math.max(a.getX(), b.getX()),
                    Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ())));
        }

        public Vec3i size() {
            return max.subtract(min).offset(1, 1, 1);
        }
    }

    public enum Shape {
        BOX("实心长方体"), HBOX("空心长方体"), SPHERE("实心球体"), HSPHERE("空心球体"),
        CYLINDER("实心圆柱"), HCYLINDER("空心圆柱"), HEMISPHERE("实心半球"), HHEMISPHERE("空心半球");

        private final String label;

        Shape(String label) { this.label = label; }

        public String label() { return label; }
        public boolean usesSelection() { return this == BOX || this == HBOX; }
        public boolean cylinder() { return this == CYLINDER || this == HCYLINDER; }
        public boolean hemisphere() { return this == HEMISPHERE || this == HHEMISPHERE; }
        public boolean hollow() { return this == HBOX || this == HSPHERE || this == HCYLINDER || this == HHEMISPHERE; }

        public int maxRadius(int dimensionHeight) {
            if (cylinder()) return MAX_RADIUS;
            return Math.min(MAX_RADIUS, hemisphere() ? dimensionHeight - 1 : (dimensionHeight - 1) / 2);
        }
    }

    public record Cell(BlockPos offset, BlockState state, CompoundTag decoration) {
        public Cell(BlockPos offset, BlockState state) {
            this(offset, state, null);
        }
    }

    public record MaterialCount(Block block, int count) {}

    public record Preview(Vec3i size, List<Cell> cells, int totalCells, List<MaterialCount> materials) {
        public Preview(Vec3i size, List<Cell> cells) {
            this(size, cells, cells.size(), tally(cells));
        }
    }

    private static List<MaterialCount> tally(List<Cell> cells) {
        var totals = new LinkedHashMap<Block, Integer>();
        for (Cell cell : cells) totals.merge(cell.state().getBlock(), 1, Integer::sum);
        return totals.entrySet().stream().map(e -> new MaterialCount(e.getKey(), e.getValue())).toList();
    }

    /** Box takes width, height and depth; round shapes take radius and optional cylinder height. */
    public record ShapeSpec(Shape shape, int widthOrRadius, int height, int depth, BlockState state) {
        public Vec3i size() throws CommandSyntaxException {
            validateMaterial(state);
            if (shape.usesSelection()) {
                var size = new Vec3i(widthOrRadius, height, depth);
                validateSize(size);
                return size;
            }
            if (!between(widthOrRadius, 1, MAX_RADIUS) || shape.cylinder() && !between(height, 1, MAX_SPAN)) {
                throw error("半径为 1–" + MAX_RADIUS + " 格，圆柱高度为 1–" + MAX_SPAN + " 格。");
            }
            int diameter = widthOrRadius * 2 + 1;
            int vertical = shape.cylinder() ? height : shape.hemisphere() ? widthOrRadius + 1 : diameter;
            return new Vec3i(diameter, vertical, diameter);
        }

        BuildingGeometry.Layout layout() throws CommandSyntaxException {
            return BuildingGeometry.raster(shape, size(), widthOrRadius);
        }
    }

    public static Preview previewShape(ShapeSpec spec) throws CommandSyntaxException {
        return preview(spec.layout(), spec.state());
    }

    static Preview preview(BuildingGeometry.Layout layout, BlockState state) {
        int total = layout.cells().size();
        int samples = total <= MAX_BLOCKS ? total : MAX_PREVIEW_SAMPLES;
        var cells = new ArrayList<Cell>(samples);
        for (int i = 0; i < samples; i++) {
            int index = (int) ((long) i * total / samples);
            if (total > samples) {
                int end = (int) ((long) (i + 1) * total / samples);
                index += Math.floorMod(i * 0x9E3779B9 >>> 16, end - index);
            }
            cells.add(new Cell(layout.offset(index), state));
        }
        return new Preview(layout.size(), cells, total, List.of(new MaterialCount(state.getBlock(), total)));
    }

    static Vec3i rotatedSize(Vec3i size, int angle) {
        if (angle == 90 || angle == 270) return new Vec3i(size.getZ(), size.getY(), size.getX());
        return size;
    }

    public static Rotation rotation(int angle) throws CommandSyntaxException {
        return switch (angle) {
            case 0 -> Rotation.NONE;
            case 90 -> Rotation.CLOCKWISE_90;
            case 180 -> Rotation.CLOCKWISE_180;
            case 270 -> Rotation.COUNTERCLOCKWISE_90;
            default -> throw error("旋转角度可选 0、90、180 或 270。");
        };
    }

    public static BlockPos rotateOffset(BlockPos offset, Vec3i size, int angle) {
        int x = offset.getX(), y = offset.getY(), z = offset.getZ();
        return switch (angle) {
            case 90 -> new BlockPos(size.getZ() - 1 - z, y, x);
            case 180 -> new BlockPos(size.getX() - 1 - x, y, size.getZ() - 1 - z);
            case 270 -> new BlockPos(z, y, size.getX() - 1 - x);
            default -> offset;
        };
    }

    public static BlockPos transformOffset(BlockPos offset, Vec3i size, int angle, Mirror mirror) {
        BlockPos mirrored = switch (mirror) {
            case NONE -> offset;
            case FRONT_BACK -> new BlockPos(size.getX() - 1 - offset.getX(), offset.getY(), offset.getZ());
            case LEFT_RIGHT -> new BlockPos(offset.getX(), offset.getY(), size.getZ() - 1 - offset.getZ());
        };
        return rotateOffset(mirrored, size, angle);
    }

    public static BlockState transformState(BlockState state, Mirror mirror, Rotation rotation) {
        if (mirror == Mirror.NONE || state.getBlock().getClass() != StairBlock.class) {
            return state.mirror(mirror).rotate(rotation);
        }
        StairsShape mirrored = switch (state.getValue(StairBlock.SHAPE)) {
            case STRAIGHT -> StairsShape.STRAIGHT;
            case INNER_LEFT -> StairsShape.INNER_RIGHT;
            case INNER_RIGHT -> StairsShape.INNER_LEFT;
            case OUTER_LEFT -> StairsShape.OUTER_RIGHT;
            case OUTER_RIGHT -> StairsShape.OUTER_LEFT;
        };
        return state.setValue(StairBlock.FACING, rotation.rotate(mirror.mirror(state.getValue(StairBlock.FACING))))
                .setValue(StairBlock.SHAPE, mirrored);
    }

    static Area footprint(BlockPos corner, Vec3i size) {
        return new Area(corner, corner.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1));
    }

    public static List<String> builtin(ServerLevel level) {
        return level.getServer().getResourceManager().listResources("structure", id ->
                        id.getNamespace().equals(Sagadyssey.MOD_ID) && id.getPath().endsWith(SUFFIX))
                .keySet().stream().map(id -> id.getPath().substring(RESOURCE_PATH.length(),
                        id.getPath().length() - SUFFIX.length()))
                .filter(path -> !path.startsWith(PRIVATE_PATH))
                .map(path -> Sagadyssey.MOD_ID + ":" + path).sorted().toList();
    }

    public static List<String> saved(ServerPlayer player, ServerLevel level) {
        Path folder = generatedFile(level, ownId(player, "example")).getParent();
        if (!Files.isDirectory(folder)) return List.of();
        try (var paths = Files.list(folder)) {
            return paths.filter(Files::isRegularFile).map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(SUFFIX))
                    .map(name -> name.substring(0, name.length() - SUFFIX.length()))
                    .filter(name -> NAME.matcher(name).matches()).sorted().toList();
        } catch (IOException ex) {
            Sagadyssey.LOGGER.warn("Unable to list player buildings for {}", player.getUUID(), ex);
            return List.of();
        }
    }

    public static int save(ServerPlayer player, ServerLevel level, Area area, String name) throws CommandSyntaxException {
        return save(player, level, area, name, "");
    }

    public static int saveOnPaper(ServerPlayer player, ServerLevel level, Area area, String name, String title)
            throws CommandSyntaxException {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var paper = inventory.getItem(i);
            if (!paper.is(com.jgeted.sagadyssey.registry.ModItems.BLANK_BUILDING_PAPER.get())) continue;
            int count = save(player, level, area, name, title);
            paper.shrink(1);
            inventory.setChanged();
            BuildingLibrary.rememberPaper(player, name, title);
            return count;
        }
        throw error("背包里需要一张空白稿纸。");
    }

    static int save(ServerPlayer player, ServerLevel level, Area area, String name, String title)
            throws CommandSyntaxException {
        if (!validName(name)) throw error("建筑名使用 1–32 个小写字母、数字、下划线或短横线，并以字母或数字开头。");
        validateArea(level, area);
        Vec3i size = area.size();
        if ((long) size.getX() * size.getY() * size.getZ() > MAX_CAPTURE_VOLUME) {
            throw error("保存选区最多扫描 " + MAX_CAPTURE_VOLUME + " 格，请缩小选区。");
        }
        Identifier id = ownId(player, name);
        Path destination = generatedFile(level, id);
        if (Files.exists(destination)) throw error("同名建筑已存在，请换一个名字。");

        var template = new StructureTemplate();
        template.fillFromWorld(level, area.min(), size, false,
                List.of(Blocks.AIR, Blocks.CAVE_AIR, Blocks.VOID_AIR, Blocks.STRUCTURE_VOID));
        var data = normalize(level, template.getSize(), template.save(new CompoundTag()));
        if (!title.isBlank()) data.tag().putString("SagadysseyTitle", title.strip());
        try {
            writeTemplate(destination, data.tag());
        } catch (FileAlreadyExistsException ex) {
            throw error("同名建筑已存在，请换一个名字。");
        } catch (IOException ex) {
            Sagadyssey.LOGGER.warn("Unable to save building {}", id, ex);
            throw error("写入建筑文件失败。请检查存档目录权限和磁盘空间。");
        }
        level.getStructureManager().remove(id);
        return data.cells().size();
    }

    public static boolean validName(String name) {
        return NAME.matcher(name).matches();
    }

    public static String displayTitle(String title) {
        return title.codePoints().filter(cp -> !Character.isISOControl(cp)).limit(32)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static final long MAX_IMPORT_BYTES = 16 * 1024 * 1024;

    public static int importBlueprint(ServerPlayer player, String name, String format) throws CommandSyntaxException {
        if (!validName(name)) throw error("导入编号无效。");
        if (!List.of("nbt", "schem", "litematic").contains(format)) throw error("不支持该蓝图格式。");
        var level = player.level();
        var id = ownId(player, name);
        var destination = generatedFile(level, id);
        var folder = exchangeFolder(player, "import");
        try {
            Path file = folder.resolve(name + "." + format);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw error("请把 " + file.getFileName() + " 放入 " + folder + "。");
            }
            if (Files.size(file) > MAX_IMPORT_BYTES) throw error("NBT 文件最大为 16 MiB。");
            var data = BuildingFormats.decode(level, format,
                    NbtIo.readCompressed(file, NbtAccounter.create(64 * 1024 * 1024)));
            var dimensions = data.getListOrEmpty("size");
            Vec3i size = new Vec3i(dimensions.getIntOr(0, 0), dimensions.getIntOr(1, 0), dimensions.getIntOr(2, 0));
            validateSize(size);
            var normalized = normalize(level, size, data);
            writeTemplate(destination, normalized.tag());
            level.getStructureManager().remove(id);
            return normalized.cells().size();
        } catch (FileAlreadyExistsException ex) {
            throw error("同名建筑已存在，请换一个编号。");
        } catch (IOException | RuntimeException ex) {
            Sagadyssey.LOGGER.warn("Unable to import building {}", id, ex);
            throw error("无法读取或保存蓝图，请检查文件格式与权限。");
        }
    }

    public static Path exportBlueprint(ServerPlayer player, String templateName, String name, String format)
            throws CommandSyntaxException {
        if (!validName(name)) throw error("导出编号无效。");
        if (!List.of("nbt", "schem", "litematic").contains(format)) throw error("不支持该蓝图格式。");
        var id = Identifier.tryParse(templateName);
        if (id == null) throw error("模板编号无效。");
        if (isShared(id)) throw error("共享版本只提供预览和建造权限。请向作者索取源文件。");
        var source = loadTemplate(player, player.level(), id);
        Path file = exchangeFolder(player, "export").resolve(name + "." + format);
        try {
            writeTemplate(file, BuildingFormats.encode(format, source, name));
            return file;
        } catch (FileAlreadyExistsException ex) {
            throw error("同名导出文件已存在。");
        } catch (IOException ex) {
            throw error("无法写入导出目录。");
        }
    }

    public static void renameTemplate(ServerPlayer player, String from, String to) throws CommandSyntaxException {
        if (!validName(from) || !validName(to) || from.equals(to)) throw error("请填写两个不同的合法模板编号。");
        var level = player.level();
        var source = ownId(player, from);
        var destination = ownId(player, to);
        try {
            Files.move(generatedFile(level, source), generatedFile(level, destination));
        } catch (FileAlreadyExistsException ex) {
            throw error("目标编号已存在。");
        } catch (IOException ex) {
            throw error("无法改名，请检查原模板及存档权限。");
        }
        level.getStructureManager().remove(source);
        level.getStructureManager().remove(destination);
        BuildingLibrary.renamePaper(player, from, to);
    }

    public static Path archiveTemplate(ServerPlayer player, String name) throws CommandSyntaxException {
        if (!validName(name)) throw error("模板编号无效。");
        var level = player.level();
        var id = ownId(player, name);
        Path destination = exchangeFolder(player, "archive").resolve(name + "-" + java.util.UUID.randomUUID() + SUFFIX);
        try {
            Files.move(generatedFile(level, id), destination);
        } catch (IOException ex) {
            throw error("无法归档模板，请检查原模板及存档权限。");
        }
        level.getStructureManager().remove(id);
        BuildingLibrary.renamePaper(player, name, null);
        return destination;
    }

    public static List<String> archived(ServerPlayer player) throws CommandSyntaxException {
        try (var files = Files.list(exchangeFolder(player, "archive"))) {
            return files.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    .map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(SUFFIX))
                    .map(name -> name.substring(0, name.length() - SUFFIX.length()))
                    .filter(BuildingTool::validArchiveId).sorted().limit(256).toList();
        } catch (IOException ex) {
            throw error("无法读取模板归档。");
        }
    }

    public static void restoreTemplate(ServerPlayer player, String revision, String name) throws CommandSyntaxException {
        if (!validArchiveId(revision) || !validName(name)) throw error("归档版本或新模板编号无效。");
        var level = player.level();
        var id = ownId(player, name);
        try {
            var source = exchangeFolder(player, "archive").resolve(revision + SUFFIX);
            var tag = BuildingFormats.decode(level, "nbt", readBlueprintFile(source));
            var dimensions = tag.getListOrEmpty("size");
            var size = new Vec3i(dimensions.getIntOr(0, 0), dimensions.getIntOr(1, 0), dimensions.getIntOr(2, 0));
            validateSize(size);
            var restored = normalize(level, size, tag).tag();
            writeTemplate(generatedFile(level, id), restored);
            BuildingLibrary.rememberPaper(player, name, restored.getStringOr("SagadysseyTitle", ""));
        } catch (FileAlreadyExistsException ex) {
            throw error("目标模板编号已存在，请填写其他编号。");
        } catch (IOException | RuntimeException ex) {
            throw error("无法恢复该归档版本。");
        }
        level.getStructureManager().remove(id);
    }

    private static boolean validArchiveId(String revision) {
        return revision.length() > 37 && validName(revision.substring(0, revision.length() - 37))
                && revision.substring(revision.length() - 37).matches("-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }

    private static Path exchangeFolder(ServerPlayer player, String direction) throws CommandSyntaxException {
        return exchangeFolder(player.level(), player.getUUID(), direction);
    }

    private static Path exchangeFolder(ServerLevel level, java.util.UUID account, String direction) throws CommandSyntaxException {
        Path root = level.getServer().getWorldPath(LevelResource.ROOT);
        Path folder = root.resolve("sagadyssey-blueprints").resolve(account.toString()).resolve(direction);
        try {
            Files.createDirectories(folder);
            Path resolved = folder.toRealPath();
            if (!resolved.equals(root.toRealPath().resolve(root.relativize(folder)))) {
                throw error("蓝图目录必须位于当前存档对应账号下。");
            }
            return resolved;
        } catch (IOException ex) {
            throw error("无法访问蓝图交换目录。");
        }
    }

    public static Identifier share(ServerPlayer sender, ServerPlayer recipient, String name) throws CommandSyntaxException {
        if (!validName(name) || sender.getUUID().equals(recipient.getUUID())) throw error("请选择个人模板和其他在线玩家。");
        var source = loadTemplate(sender, sender.level(), Identifier.withDefaultNamespace(name));
        String revision = java.util.UUID.randomUUID().toString();
        Path folder = exchangeFolder(sender.level(), recipient.getUUID(), "shared");
        try (var files = Files.list(folder)) {
            if (files.limit(128).count() >= 128) throw error("该玩家的共享蓝图库已满。");
            var tag = BuildingFormats.encode("nbt", source, name);
            if (source.title().isBlank()) tag.putString("SagadysseyTitle", name);
            tag.putString("SharedBy", sender.getUUID().toString());
            writeTemplate(folder.resolve(revision + SUFFIX), tag);
        } catch (IOException ex) {
            throw error("无法保存共享蓝图。");
        }
        return Identifier.fromNamespaceAndPath(SHARED_NAMESPACE, revision);
    }

    public static void revoke(ServerPlayer sender, ServerPlayer recipient, Identifier id) throws CommandSyntaxException {
        var file = sharedFile(recipient, id);
        try {
            if (!readBlueprintFile(file).getStringOr("SharedBy", "").equals(sender.getUUID().toString())) {
                throw error("只有分享者可以撤销该授权。");
            }
            Files.delete(file);
        } catch (IOException ex) {
            throw error("找不到共享版本或无法撤销授权。");
        }
    }

    public static List<String> shared(ServerPlayer player) {
        try (var files = Files.list(exchangeFolder(player, "shared"))) {
            return files.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    .map(file -> file.getFileName().toString()).filter(name -> name.endsWith(SUFFIX))
                    .map(name -> Identifier.tryBuild(SHARED_NAMESPACE, name.substring(0, name.length() - SUFFIX.length())))
                    .filter(id -> id != null && isShared(id)).map(Identifier::toString).sorted().limit(128).toList();
        } catch (IOException | CommandSyntaxException ex) {
            return List.of();
        }
    }

    static boolean isShared(Identifier id) {
        return id.getNamespace().equals(SHARED_NAMESPACE)
                && id.getPath().matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }

    private static Path sharedFile(ServerPlayer recipient, Identifier id) throws CommandSyntaxException {
        if (!isShared(id)) throw error("共享版本编号无效。");
        return exchangeFolder(recipient, "shared").resolve(id.getPath() + SUFFIX);
    }

    private static CompoundTag readBlueprintFile(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_IMPORT_BYTES) {
            throw new IOException("Missing or oversized blueprint");
        }
        return NbtIo.readCompressed(file, NbtAccounter.create(64 * 1024 * 1024));
    }

    static void checkSharedAccess(ServerPlayer player, Identifier id) throws CommandSyntaxException {
        if (isShared(id) && !Files.isRegularFile(sharedFile(player, id), LinkOption.NOFOLLOW_LINKS)) {
            throw error("该共享版本的授权已撤销。");
        }
    }

    private static void writeTemplate(Path destination, CompoundTag tag) throws IOException {
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), ".building-", ".tmp");
        try {
            NbtIo.writeCompressed(tag, temporary);
            Files.move(temporary, destination);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static int place(ServerPlayer player, ServerLevel level, Identifier request, BlockPos corner, int angle)
            throws CommandSyntaxException {
        var placement = prepare(level, loadTemplate(player, level, request), corner, angle, false);
        validateArea(level, placement.area());
        for (Cell cell : placement.cells()) {
            BlockPos at = placement.position(cell);
            if (conflicts(level.getBlockState(at), placement.state(cell))) throw occupied(at);
        }
        placement.write(level);
        return placement.cells().size();
    }

    static TemplateSource loadTemplate(ServerPlayer player, ServerLevel level, Identifier request)
            throws CommandSyntaxException {
        if (isShared(request)) {
            try {
                var tag = readBlueprintFile(sharedFile(player, request));
                var loaded = new StructureTemplate();
                loaded.load(level.holderLookup(Registries.BLOCK), tag);
                validateSize(loaded.getSize());
                var data = normalize(level, loaded.getSize(), tag);
                loaded.load(level.holderLookup(Registries.BLOCK), data.tag());
                return new TemplateSource(loaded, data.cells(), displayTitle(tag.getStringOr("SagadysseyTitle", "")),
                        sourceOffset(tag));
            } catch (IOException | RuntimeException ex) {
                throw error("共享版本无法读取，或你没有该版本的授权。");
            }
        }
        var loaded = template(player, level, request);
        var data = normalize(level, loaded.getSize(), loaded.save(new CompoundTag()));
        var template = new StructureTemplate();
        template.load(level.holderLookup(Registries.BLOCK), data.tag());
        String title = "";
        BlockPos offset = BlockPos.ZERO;
        if (request.getNamespace().equals("minecraft") && validName(request.getPath())) {
            Path file = generatedFile(level, ownId(player, request.getPath()));
            try {
                var extras = NbtIo.readCompressed(file, NbtAccounter.create(64 * 1024 * 1024));
                title = extras.getStringOr("SagadysseyTitle", "");
                offset = sourceOffset(extras);
            } catch (IOException ignored) {
                // Older templates have no display name.
            }
        }
        return new TemplateSource(template, data.cells(), title, offset);
    }

    private static BlockPos sourceOffset(CompoundTag tag) {
        return tag.getIntArray("SagadysseyOffset").filter(a -> a.length == 3)
                .map(a -> new BlockPos(a[0], a[1], a[2])).orElse(BlockPos.ZERO);
    }

    record TemplateSource(StructureTemplate template, List<Cell> cells, String title, BlockPos offset) {
        TemplateSource(StructureTemplate template, List<Cell> cells) { this(template, cells, "", BlockPos.ZERO); }

        String revision() {
            var data = template.save(new CompoundTag());
            data.putIntArray("SagadysseyOffset", new int[] {offset.getX(), offset.getY(), offset.getZ()});
            try {
                var bytes = data.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
            } catch (java.security.NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    static TemplateSource replaceMaterial(ServerLevel level, TemplateSource source, Block from, Block to)
            throws CommandSyntaxException {
        validateMaterial(from.defaultBlockState());
        validateMaterial(to.defaultBlockState());
        if (from == to) throw error("请选择不同的替换方块。");
        var tag = source.template().save(new CompoundTag());
        var palette = tag.getListOrEmpty("palette");
        var blocks = level.holderLookup(Registries.BLOCK);
        int changed = 0;
        for (int i = 0; i < palette.size(); i++) {
            var state = NbtUtils.readBlockState(blocks, palette.getCompoundOrEmpty(i));
            if (!state.is(from)) continue;
            validateMaterial(state);
            BlockState replaced = to.defaultBlockState();
            for (Property<?> property : state.getProperties()) {
                if (!replaced.hasProperty(property)) throw error("目标材料不能保留属性 " + property.getName() + "。");
                replaced = copyProperty(state, replaced, property);
            }
            palette.set(i, NbtUtils.writeBlockState(replaced));
            changed++;
        }
        if (changed == 0) throw error("蓝图中没有这种材料。");
        var data = normalize(level, source.template().getSize(), tag);
        var template = new StructureTemplate();
        template.load(blocks, data.tag());
        return new TemplateSource(template, data.cells(), source.title(), source.offset());
    }

    private static <T extends Comparable<T>> BlockState copyProperty(BlockState from, BlockState to, Property<T> property) {
        return to.setValue(property, from.getValue(property));
    }

    static TemplatePlacement prepare(ServerLevel level, TemplateSource source, BlockPos corner, int angle,
                                     boolean replace) throws CommandSyntaxException {
        return prepare(level, source, corner, angle, Mirror.NONE, replace);
    }

    static TemplatePlacement prepare(ServerLevel level, TemplateSource source, BlockPos corner, int angle,
                                     Mirror mirror, boolean replace) throws CommandSyntaxException {
        var template = source.template();
        Rotation rotation = rotation(angle);
        var settings = new StructurePlaceSettings().setRotation(rotation).setMirror(mirror).setIgnoreEntities(true)
                .addProcessor(BlockIgnoreProcessor.STRUCTURE_AND_AIR);
        Vec3i size = template.getSize();
        if ((long) size.getX() * size.getY() * size.getZ() > MAX_CAPTURE_VOLUME) {
            // Vanilla's final neighbour pass creates a voxel array for the entire footprint.
            settings.setKnownShape(true);
        }
        if (replace) settings.setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING);
        BoundingBox relative = template.getBoundingBox(settings, BlockPos.ZERO);
        BlockPos origin = corner.offset(-relative.minX(), -relative.minY(), -relative.minZ());
        BoundingBox bounds = template.getBoundingBox(settings, origin);
        Area area = new Area(new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()),
                new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ()));
        validateBounds(level, area);
        return new TemplatePlacement(template, settings, origin, area, source.cells());
    }

    record TemplatePlacement(StructureTemplate template, StructurePlaceSettings settings, BlockPos origin,
                             Area area, List<Cell> cells) {
        BlockPos position(Cell cell) {
            return StructureTemplate.calculateRelativePosition(settings, cell.offset()).offset(origin);
        }

        BlockState state(Cell cell) {
            return transformState(cell.state(), settings.getMirror(), settings.getRotation());
        }

        void write(ServerLevel level) throws CommandSyntaxException {
            if (!template.placeInWorld(level, origin, origin, settings, RandomSource.create(), Block.UPDATE_ALL)) {
                throw error("游戏引擎未能放置建筑。");
            }
        }
    }

    public static int shape(ServerLevel level, Shape shape, Area selection, BlockPos center, int radius, int height,
                            BlockState state) throws CommandSyntaxException {
        var spec = shape.usesSelection()
                ? new ShapeSpec(shape, selection.size().getX(), selection.size().getY(), selection.size().getZ(), state)
                : new ShapeSpec(shape, radius, height, 0, state);
        BlockPos corner = shape.usesSelection() ? selection.min()
                : center.offset(-radius, shape.cylinder() || shape.hemisphere() ? 0 : -radius, -radius);
        var size = spec.size();
        validateArea(level, footprint(corner, size));
        var layout = spec.layout();
        if (layout.cells().size() > MAX_BLOCKS) {
            throw error("大图形请用建筑工具分批放置，命令一次最多 " + MAX_BLOCKS + " 格。");
        }
        var changes = new ArrayList<BlockPos>();
        for (int i = 0; i < layout.cells().size(); i++) {
            BlockPos p = corner.offset(layout.offset(i));
            BlockState existing = level.getBlockState(p);
            if (existing.equals(state)) continue;
            if (conflicts(existing, state)) throw occupied(p);
            changes.add(p);
        }
        int written = 0;
        for (BlockPos p : changes) {
            if (level.setBlock(p, state, Block.UPDATE_ALL)) written++;
        }
        return written;
    }

    public static void validateMaterial(BlockState state) throws CommandSyntaxException {
        if (state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty() || editorBlock(state)) {
            throw error("几何图形请选择普通实物方块，例如 minecraft:stone_bricks。");
        }
    }

    private static boolean between(int value, int min, int max) {
        return value >= min && value <= max;
    }

    public static boolean conflicts(BlockState existing, BlockState planned) {
        return !existing.isAir() && (!existing.equals(planned) || existing.hasBlockEntity());
    }

    static boolean canResumeBlock(BlockState state) {
        return state.isAir() || (state.getFluidState().isEmpty()
                && !(state.getBlock() instanceof net.minecraft.world.level.block.FallingBlock)
                && !state.isSignalSource()
                && (BuildingDecoration.supports(state) || state.getBlock().getClass() == StairBlock.class
                || (!state.hasBlockEntity()
                && state.getProperties().stream().allMatch(property -> property == net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
                        || property == net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
                        || property == net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                && state.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO))));
    }

    private static Identifier resolve(ServerPlayer player, ServerLevel level, Identifier request) throws CommandSyntaxException {
        if (request.getNamespace().equals("minecraft") && NAME.matcher(request.getPath()).matches()) {
            return ownId(player, request.getPath());
        }
        if (builtin(level).contains(request.toString())) return request;
        throw error("请输入自己的建筑名，或从 /saga build list builtin 选择内置模板。");
    }

    private static StructureTemplate template(ServerPlayer player, ServerLevel level, Identifier request)
            throws CommandSyntaxException {
        var id = resolve(player, level, request);
        var template = level.getStructureManager().get(id).orElseThrow(() -> error("找不到建筑 " + request.getPath() + "。"));
        validateSize(template.getSize());
        return template;
    }

    private static Identifier ownId(ServerPlayer player, String name) {
        return Identifier.fromNamespaceAndPath(Sagadyssey.MOD_ID, PRIVATE_PATH + player.getUUID() + "/" + name);
    }

    private static Path generatedFile(ServerLevel level, Identifier id) {
        return level.getStructureManager().createAndValidatePathToGeneratedStructure(id, SUFFIX);
    }

    static void validateArea(ServerLevel level, Area area) throws CommandSyntaxException {
        validateBounds(level, area);
        for (int x = area.min().getX() >> 4; x <= area.max().getX() >> 4; x++) {
            for (int z = area.min().getZ() >> 4; z <= area.max().getZ() >> 4; z++) {
                if (!level.hasChunkAt(new BlockPos(x << 4, area.min().getY(), z << 4))) {
                    throw error("保存选区或命令目标含未加载区块。大型投影请使用建筑工具放置。");
                }
            }
        }
    }

    static void validateBounds(ServerLevel level, Area area) throws CommandSyntaxException {
        String heightError = placementHeightError(level, area.min().getY(), area.size().getY());
        if (!heightError.isEmpty()) throw error(heightError);
        for (BlockPos corner : List.of(area.min(), area.max())) {
            if (!level.isInWorldBounds(corner) || !level.getWorldBorder().isWithinBounds(corner)) {
                throw error("选区或目标超出世界边界。");
            }
        }
        validateSize(area.size());
    }

    public static String placementHeightError(LevelHeightAccessor level, int baseY, int height) {
        long topY = (long) baseY + height - 1;
        return baseY < level.getMinY() || topY > level.getMaxY()
                ? "目标 Y " + baseY + "～" + topY + " 超出建造范围 " + level.getMinY() + "～" + level.getMaxY() + "。"
                : "";
    }

    static void validateSize(Vec3i size) throws CommandSyntaxException {
        if (!between(size.getX(), 1, MAX_SPAN) || !between(size.getY(), 1, MAX_SPAN)
                || !between(size.getZ(), 1, MAX_SPAN)) {
            throw error("选区或图形的宽、高、深各为 1–" + MAX_SPAN + " 格。");
        }
    }

    static CommandSyntaxException occupied(BlockPos p) {
        return error("目标被占用。冲突坐标 " + p.toShortString());
    }

    private record NativeData(CompoundTag tag, List<Cell> cells) {}

    private static NativeData normalize(ServerLevel level, Vec3i size, CompoundTag data) throws CommandSyntaxException {
        ListTag palette = data.getList("palette").orElseGet(() -> data.getListOrEmpty("palettes").getListOrEmpty(0));
        var blocks = level.holderLookup(Registries.BLOCK);
        var states = new ArrayList<BlockState>(palette.size());
        for (int i = 0; i < palette.size(); i++) {
            var entry = palette.getCompoundOrEmpty(i);
            var id = Identifier.tryParse(entry.getStringOr("Name", ""));
            if (id == null || blocks.get(net.minecraft.resources.ResourceKey.create(Registries.BLOCK, id)).isEmpty()) {
                throw error("模板含未注册的方块：" + entry.getStringOr("Name", "未知"));
            }
            states.add(NbtUtils.readBlockState(blocks, entry));
        }
        var filtered = new ListTag();
        var occupied = new ArrayList<Cell>();
        var unique = new HashSet<BlockPos>();
        ListTag original = data.getListOrEmpty("blocks");
        for (int i = 0; i < original.size(); i++) {
            CompoundTag block = original.getCompoundOrEmpty(i);
            int index = block.getIntOr("state", -1);
            if (index < 0 || index >= states.size()) throw error("模板中的方块状态无效。");
            var state = states.get(index);
            if (state.isAir() || editorBlock(state)) continue;
            var p = block.getListOrEmpty("pos");
            if (p.size() != 3) throw error("模板中的方块坐标无效。");
            var position = new BlockPos(p.getIntOr(0, -1), p.getIntOr(1, -1), p.getIntOr(2, -1));
            if (position.getX() < 0 || position.getX() >= size.getX()
                    || position.getY() < 0 || position.getY() >= size.getY()
                    || position.getZ() < 0 || position.getZ() >= size.getZ() || !unique.add(position)) {
                throw error("模板包含越界或重复的方块坐标。");
            }
            CompoundTag decoration = block.getCompoundOrEmpty("nbt");
            if (DECORATION_DATA.contains(decoration.getStringOr("id", ""))) {
                clearClickActions(decoration);
            } else {
                block.remove("nbt");
                decoration = null;
            }
            filtered.add(block);
            occupied.add(new Cell(position, state, decoration));
            if (occupied.size() > MAX_BLOCKS) throw error("建筑过大，一次最多保存或放置 " + MAX_BLOCKS + " 格。");
        }
        if (occupied.isEmpty()) throw error("选区或模板里没有可保存或可放置的建筑方块。");
        data.remove("palettes");
        data.put("palette", palette);
        data.put("blocks", filtered);
        data.put("entities", new ListTag());
        return new NativeData(data, occupied);
    }

    private static void clearClickActions(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            compound.remove("click_event");
            compound.remove("clickEvent");
            for (String key : compound.keySet()) clearClickActions(compound.get(key));
        } else if (tag instanceof ListTag list) {
            for (Tag item : list) clearClickActions(item);
        }
    }

    static boolean editorBlock(BlockState state) {
        return state.is(Blocks.STRUCTURE_VOID) || state.is(Blocks.STRUCTURE_BLOCK) || state.is(Blocks.JIGSAW)
                || state.is(Blocks.COMMAND_BLOCK) || state.is(Blocks.CHAIN_COMMAND_BLOCK)
                || state.is(Blocks.REPEATING_COMMAND_BLOCK);
    }

    static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }
}
