package com.jgeted.sagadyssey.core.structure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Imports block states from Sponge v2/v3 and Litematica; the library stores native NBT. */
final class BuildingFormats {
    private static final int MAX_SCAN = 4_194_304;

    private BuildingFormats() {}

    static CompoundTag decode(ServerLevel level, String format, CompoundTag tag) throws CommandSyntaxException {
        return switch (format) {
            case "nbt" -> tag;
            case "schem" -> sponge(level, tag.getCompound("Schematic").orElse(tag));
            case "litematic" -> litematic(level, tag);
            default -> throw BuildingTool.error("仅支持 .nbt、.schem 和 .litematic。");
        };
    }

    static CompoundTag encode(String format, BuildingTool.TemplateSource source, String name) throws CommandSyntaxException {
        var size = source.template().getSize();
        if (format.equals("nbt")) {
            var tag = source.template().save(new CompoundTag());
            if (!source.title().isEmpty()) tag.putString("SagadysseyTitle", source.title());
            tag.putIntArray("SagadysseyOffset", components(source.offset()));
            return tag;
        }
        int volume = volume(size.getX(), size.getY(), size.getZ());
        var ids = new LinkedHashMap<BlockState, Integer>();
        ids.put(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
        int[] grid = new int[volume];
        for (var cell : source.cells()) {
            BlockPos at = cell.offset();
            int index = (at.getY() * size.getZ() + at.getZ()) * size.getX() + at.getX();
            grid[index] = ids.computeIfAbsent(cell.state(), ignored -> ids.size());
        }
        int version = SharedConstants.getCurrentVersion().dataVersion().version();
        return switch (format) {
            case "schem" -> encodeSponge(size, source.offset(), ids, grid, version);
            case "litematic" -> encodeLitematic(size, source.offset(), ids, grid, version, name, source.cells().size());
            default -> throw BuildingTool.error("仅支持 .nbt、.schem 和 .litematic。");
        };
    }

    private static CompoundTag encodeSponge(Vec3i size, BlockPos offset, Map<BlockState, Integer> ids,
                                           int[] grid, int dataVersion) {
        var payload = new CompoundTag();
        payload.putInt("Version", 3);
        payload.putInt("DataVersion", dataVersion);
        payload.putShort("Width", (short) size.getX());
        payload.putShort("Height", (short) size.getY());
        payload.putShort("Length", (short) size.getZ());
        payload.putIntArray("Offset", components(offset));
        var blocks = new CompoundTag();
        var palette = new CompoundTag();
        ids.forEach((state, id) -> palette.putInt(stateText(NbtUtils.writeBlockState(state)), id));
        var encoded = new ByteArrayOutputStream(grid.length);
        for (int index : grid) {
            while (index > 127) {
                encoded.write((index & 127) | 128);
                index >>>= 7;
            }
            encoded.write(index);
        }
        blocks.put("Palette", palette);
        blocks.putByteArray("Data", encoded.toByteArray());
        payload.put("Blocks", blocks);
        var root = new CompoundTag();
        root.put("Schematic", payload);
        return root;
    }

    private static CompoundTag encodeLitematic(Vec3i size, BlockPos offset, Map<BlockState, Integer> ids,
                                              int[] grid, int dataVersion, String name, int cells) {
        var root = new CompoundTag();
        root.putInt("Version", 6);
        root.putInt("SubVersion", 1);
        root.putInt("MinecraftDataVersion", dataVersion);
        var metadata = new CompoundTag();
        metadata.putString("Name", name);
        metadata.putString("Author", "Sagadyssey");
        metadata.putInt("RegionCount", 1);
        metadata.putInt("TotalBlocks", cells);
        metadata.putInt("TotalVolume", grid.length);
        metadata.put("EnclosingSize", vector(size));
        root.put("Metadata", metadata);
        var region = new CompoundTag();
        region.put("Position", vector(offset));
        region.put("Size", vector(size));
        var palette = new ListTag();
        ids.keySet().forEach(state -> palette.add(NbtUtils.writeBlockState(state)));
        int bits = bits(palette.size());
        long[] packed = new long[(int) (((long) grid.length * bits + 63) / 64)];
        for (int i = 0; i < grid.length; i++) {
            long bit = (long) i * bits;
            int word = (int) (bit >>> 6);
            int shift = (int) bit & 63;
            packed[word] |= (long) grid[i] << shift;
            if (shift + bits > 64) packed[word + 1] |= (long) grid[i] >>> (64 - shift);
        }
        region.put("BlockStatePalette", palette);
        region.putLongArray("BlockStates", packed);
        var regions = new CompoundTag();
        regions.put(name, region);
        root.put("Regions", regions);
        return root;
    }

    private static CompoundTag vector(Vec3i value) {
        var tag = new CompoundTag();
        tag.putInt("x", value.getX());
        tag.putInt("y", value.getY());
        tag.putInt("z", value.getZ());
        return tag;
    }

    private static int[] components(Vec3i value) {
        return new int[] {value.getX(), value.getY(), value.getZ()};
    }

    private static CompoundTag sponge(ServerLevel level, CompoundTag tag) throws CommandSyntaxException {
        int version = tag.getIntOr("Version", 0);
        if (version != 2 && version != 3) throw BuildingTool.error("仅支持 Sponge Schematic 2 和 3。");
        int w = Short.toUnsignedInt(tag.getShortOr("Width", (short) 0));
        int h = Short.toUnsignedInt(tag.getShortOr("Height", (short) 0));
        int d = Short.toUnsignedInt(tag.getShortOr("Length", (short) 0));
        int volume = volume(w, h, d);
        var data = version == 3 ? tag.getCompoundOrEmpty("Blocks") : tag;
        byte[] encoded = data.getByteArray(version == 3 ? "Data" : "BlockData").orElse(new byte[0]);
        Map<Integer, BlockState> palette = new HashMap<>();
        var registry = level.holderLookup(Registries.BLOCK);
        for (var state : data.getCompoundOrEmpty("Palette").entrySet()) {
            int index = state.getValue().asInt().orElse(-1);
            if (index < 0 || palette.containsKey(index)) throw BuildingTool.error("Sponge 调色板编号无效。");
            palette.put(index, BlockStateParser.parseForBlock(registry, state.getKey(), false).blockState());
        }
        var builder = new NativeBuilder();
        int[] cursor = {0};
        for (int i = 0; i < volume; i++) {
            BlockState state = palette.get(readVarInt(encoded, cursor));
            if (state == null) throw BuildingTool.error("Sponge 蓝图引用了不存在的方块。");
            builder.add(new BlockPos(i % w, i / w / d, i / w % d), state);
        }
        if (cursor[0] != encoded.length) throw BuildingTool.error("Sponge 方块数组长度不符。");
        var result = builder.finish(new Vec3i(w, h, d));
        tag.getIntArray("Offset").filter(a -> a.length == 3).ifPresent(a -> result.putIntArray("SagadysseyOffset", a));
        return result;
    }

    private static int readVarInt(byte[] data, int[] cursor) throws CommandSyntaxException {
        int value = 0;
        for (int shift = 0; shift < 32 && cursor[0] < data.length; shift += 7) {
            int part = Byte.toUnsignedInt(data[cursor[0]++]);
            if (shift == 28 && part > 7) break;
            value |= (part & 127) << shift;
            if ((part & 128) == 0) return value;
        }
        throw BuildingTool.error("Sponge 方块数组不完整或编号过大。");
    }

    private record Region(BlockPos min, int w, int h, int d, int count, List<BlockState> palette, long[] data) {}

    private static CompoundTag litematic(ServerLevel level, CompoundTag tag) throws CommandSyntaxException {
        int version = tag.getIntOr("Version", 0);
        if (version < 4 || version > 7) throw BuildingTool.error("仅支持 Litematica 4–7 的方块数据。");
        var regions = tag.getCompoundOrEmpty("Regions");
        if (regions.isEmpty() || regions.size() > 256) throw BuildingTool.error("蓝图区域数量超出范围。");
        var reader = level.holderLookup(Registries.BLOCK);
        var parts = new ArrayList<Region>();
        BuildingTool.Area enclosing = null;
        int scanned = 0;
        for (String name : regions.keySet().stream().sorted().toList()) {
            var region = regions.getCompoundOrEmpty(name);
            BlockPos start = vector(region.getCompoundOrEmpty("Position"));
            BlockPos signed = vector(region.getCompoundOrEmpty("Size"));
            int w = Math.abs(signed.getX()), h = Math.abs(signed.getY()), d = Math.abs(signed.getZ());
            int count = volume(w, h, d);
            if ((scanned += count) > MAX_SCAN) throw BuildingTool.error("蓝图区域体积过大。");
            BlockPos end = start.offset(signedEnd(signed.getX()), signedEnd(signed.getY()), signedEnd(signed.getZ()));
            var bounds = BuildingTool.Area.between(start, end);
            if (enclosing == null) enclosing = bounds;
            else enclosing = new BuildingTool.Area(
                    new BlockPos(Math.min(enclosing.min().getX(), bounds.min().getX()),
                            Math.min(enclosing.min().getY(), bounds.min().getY()), Math.min(enclosing.min().getZ(), bounds.min().getZ())),
                    new BlockPos(Math.max(enclosing.max().getX(), bounds.max().getX()),
                            Math.max(enclosing.max().getY(), bounds.max().getY()), Math.max(enclosing.max().getZ(), bounds.max().getZ())));
            var palette = new ArrayList<BlockState>();
            var entries = region.getListOrEmpty("BlockStatePalette");
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.getCompoundOrEmpty(i);
                palette.add(BlockStateParser.parseForBlock(reader, stateText(entry), false).blockState());
            }
            if (palette.isEmpty()) throw BuildingTool.error("Litematica 区域没有方块调色板。");
            int bits = bits(palette.size());
            long[] packed = region.getLongArray("BlockStates").orElse(new long[0]);
            if (packed.length != ((long) count * bits + 63) / 64) throw BuildingTool.error("Litematica 方块数组长度不符。");
            parts.add(new Region(bounds.min(), w, h, d, count, palette, packed));
        }
        var size = enclosing.size();
        BuildingTool.validateSize(size);
        var builder = new NativeBuilder();
        for (Region region : parts) {
            int bits = bits(region.palette().size());
            long mask = (1L << bits) - 1;
            BlockPos base = region.min().subtract(enclosing.min());
            for (int i = 0; i < region.count(); i++) {
                long bit = (long) i * bits;
                int word = (int) (bit >>> 6);
                int shift = (int) bit & 63;
                long value = region.data()[word] >>> shift;
                if (shift + bits > 64) value |= region.data()[word + 1] << (64 - shift);
                int index = (int) (value & mask);
                if (index >= region.palette().size()) throw BuildingTool.error("Litematica 方块编号超出调色板。");
                builder.add(base.offset(i % region.w(), i / region.w() / region.d(), i / region.w() % region.d()),
                        region.palette().get(index));
            }
        }
        var result = builder.finish(size);
        result.putIntArray("SagadysseyOffset", new int[] {enclosing.min().getX(), enclosing.min().getY(), enclosing.min().getZ()});
        return result;
    }

    private static BlockPos vector(CompoundTag tag) throws CommandSyntaxException {
        var vector = new BlockPos(tag.getIntOr("x", Integer.MIN_VALUE), tag.getIntOr("y", Integer.MIN_VALUE),
                tag.getIntOr("z", Integer.MIN_VALUE));
        if (Math.abs((long) vector.getX()) > 30_000_000 || Math.abs((long) vector.getY()) > 30_000_000
                || Math.abs((long) vector.getZ()) > 30_000_000) throw BuildingTool.error("蓝图坐标无效。");
        return vector;
    }

    private static int signedEnd(int size) { return size > 0 ? size - 1 : size + 1; }
    private static int bits(int count) { return Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(count - 1)); }

    private static int volume(int w, int h, int d) throws CommandSyntaxException {
        BuildingTool.validateSize(new Vec3i(w, h, d));
        long volume = (long) w * h * d;
        if (volume > MAX_SCAN) throw BuildingTool.error("导入或导出最多扫描 " + MAX_SCAN + " 格。");
        return (int) volume;
    }

    private static String stateText(CompoundTag tag) {
        var properties = tag.getCompoundOrEmpty("Properties");
        String name = tag.getStringOr("Name", "");
        if (properties.isEmpty()) return name;
        return name + "[" + properties.keySet().stream().sorted()
                .map(key -> key + "=" + properties.getStringOr(key, "")).collect(java.util.stream.Collectors.joining(",")) + "]";
    }

    private static final class NativeBuilder {
        private final Map<BlockPos, BlockState> cells = new LinkedHashMap<>();

        void add(BlockPos at, BlockState state) throws CommandSyntaxException {
            if (state.isAir() || BuildingTool.editorBlock(state)) return;
            BlockState previous = cells.putIfAbsent(at, state);
            if (previous != null && !previous.equals(state)) throw BuildingTool.error("蓝图有重叠区域且方块不同。");
            if (cells.size() > BuildingTool.MAX_BLOCKS) throw BuildingTool.error("模板超过 " + BuildingTool.MAX_BLOCKS + " 格。");
        }

        CompoundTag finish(Vec3i size) {
            var tag = new CompoundTag();
            var palette = new ListTag();
            var blocks = new ListTag();
            var indices = new HashMap<BlockState, Integer>();
            for (var cell : cells.entrySet()) {
                int state = indices.computeIfAbsent(cell.getValue(), block -> {
                    int index = palette.size();
                    palette.add(NbtUtils.writeBlockState(block));
                    return index;
                });
                var row = new CompoundTag();
                row.putInt("state", state);
                row.put("pos", xyz(cell.getKey()));
                blocks.add(row);
            }
            tag.put("size", xyz(size));
            tag.put("palette", palette);
            tag.put("blocks", blocks);
            tag.put("entities", new ListTag());
            tag.putInt("DataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
            return tag;
        }
    }

    private static ListTag xyz(Vec3i at) {
        var list = new ListTag();
        list.add(IntTag.valueOf(at.getX()));
        list.add(IntTag.valueOf(at.getY()));
        list.add(IntTag.valueOf(at.getZ()));
        return list;
    }
}
