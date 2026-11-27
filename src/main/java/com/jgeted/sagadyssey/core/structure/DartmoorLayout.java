package com.jgeted.sagadyssey.core.structure;

import com.jgeted.sagadyssey.social.life.NpcSleepSafety;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import java.util.ArrayList;
import java.util.List;

/** A01–A05 from the sealed atlas, with explicit functional points. All positions are template local. */
public final class DartmoorLayout {
    public static final Identifier STRUCTURE = Identifier.parse("sagadyssey:dartmoor_a");
    public static final Identifier TEMPLATE = Identifier.parse("sagadyssey:dartmoor_a_v1");
    public static final int WIDTH = 80, DEPTH = 64, GROUND = 7;
    public static final int OPENING_RATIONS = 28;
    public static final BlockPos RAW = point(18, 22), PANTRY = point(52, 16), WOOD = point(28, 40),
            PUBLIC = point(60, 43), INTAKE = point(61, 43), BENCH = point(16, 20), FURNACE = point(18, 21),
            OVERFLOW = point(62, 43);
    public static final List<BlockPos> BEDS = List.of(point(12, 20), point(50, 22), point(34, 42));
    public static final List<BlockPos> SPAWNS = List.of(point(17, 25), point(46, 24), point(29, 37));
    public static final List<BlockPos> FARM = farm(11, 17, 5, 9);
    public static final BlockPos WORK_MIN = point(61, 47), WORK_MAX = point(77, 60).above(4);
    private static final List<BlockPos> ROUTE_LIGHT = List.of(point(17, 25), point(46, 24), point(29, 37), point(35, 32), point(63, 37));

    public record Plot(String key, String use, BlockPos position) { }
    public static final List<Plot> PLOTS = List.of(
            new Plot("a01","house",point(11,19)), new Plot("a02","house",point(27,39)),
            new Plot("a03","house",point(52,23)), new Plot("a04","house",point(8,39)),
            new Plot("a05","workshop",point(58,38)));

    private DartmoorLayout() { }

    public static BlockPos point(int x,int z) { return new BlockPos(x, GROUND+1, z); }
    public static boolean matches(NaturalVillageBuilding building) { return TEMPLATE.toString().equals(building.templateId()); }
    public static List<BlockPos> farm(int x0,int x1,int z0,int z1) {
        var points = new ArrayList<BlockPos>();
        for (int x=x0;x<=x1;x+=2) for (int z=z0;z<=z1;z+=2) points.add(point(x,z));
        return List.copyOf(points);
    }

    /** Failure leaves the actual placed structure on record and starts no people. */
    static String admission(ServerLevel level, NaturalVillageBuilding building, boolean initializing) {
        for (var relative : BEDS) {
            var at = NaturalVillageLayout.at(building,relative);
            if (!NpcSleepSafety.shelteredBed(level,at) || level.getBlockState(at).getValue(BedBlock.OCCUPIED))
                return "A：床位缺失、已占用、上方敞开或无实际方块光";
        }
        for (var relative : ROUTE_LIGHT) {
            var at = NaturalVillageLayout.at(building,relative);
            if (!level.hasChunkAt(at) || level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,at)<1)
                return "A：夜间通路的照明尚未就绪";
        }
        for (var plot : PLOTS) {
            var at=NaturalVillageLayout.at(building,plot.position());
            if(!level.hasChunkAt(at) || level.getBlockState(at).isAir())
                return "A：等待五处原布局建筑实际放置";
        }
        for (var relative : FARM) {
            var at = NaturalVillageLayout.at(building,relative);
            if (!level.getBlockState(at).is(Blocks.CARROTS)) return "A：缺少实物起步作物";
        }
        if (initializing) {
            var at = NaturalVillageLayout.at(building,PANTRY);
            if (!(level.getBlockEntity(at) instanceof Container pantry)) return "A：家庭粮仓未就绪";
            var stack = pantry.getItem(0);
            if (!stack.is(Items.CARROT) || stack.getCount()<OPENING_RATIONS) return "A：合法初始口粮不足";
        }
        return null;
    }
}
