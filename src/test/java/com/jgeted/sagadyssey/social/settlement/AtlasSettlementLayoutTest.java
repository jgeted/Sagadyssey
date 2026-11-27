package com.jgeted.sagadyssey.social.settlement;

import com.jgeted.sagadyssey.core.structure.AtlasSettlementLayout;
import com.jgeted.sagadyssey.core.structure.NaturalVillageBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class AtlasSettlementLayoutTest {
    @Test
    void allManifestsHaveRealBlocksAtTheirDeclaredCoordinates() throws Exception {
        var layouts=AtlasSettlementLayout.all();
        assertEquals(18,layouts.size());
        for(var layout:layouts){
            var file="/data/sagadyssey/structure/"+Identifier.parse(layout.template()).getPath()+".nbt";
            try(var stream=getClass().getResourceAsStream(file)){
                assertNotNull(stream,file);
                var nbt=NbtIo.readCompressed(stream,NbtAccounter.unlimitedHeap());
                var palette=nbt.getListOrEmpty("palette");
                var indexed=new HashMap<BlockPos,String>();
                var stock=new HashSet<BlockPos>();
                for(var raw:nbt.getListOrEmpty("blocks")){
                    var entry=(net.minecraft.nbt.CompoundTag)raw;
                    var coordinate=entry.getListOrEmpty("pos");
                    var point=new BlockPos(coordinate.getIntOr(0,-1),coordinate.getIntOr(1,-1),coordinate.getIntOr(2,-1));
                    var name=palette.getCompoundOrEmpty(entry.getIntOr("state",-1)).getStringOr("Name","");
                    assertNull(indexed.put(point,name),layout.id()+" duplicate cell "+point);
                    if(entry.contains("nbt"))stock.add(point);
                }
                for(var plot:layout.plots()) assertEquals(plot.witnessBlock(),indexed.get(AtlasSettlementLayout.pos(plot.witness())),plot.id());
                for(var bed:layout.beds()) assertTrue(indexed.get(AtlasSettlementLayout.pos(bed)).endsWith("_bed"),layout.id());
                for(var stand:layout.spawns()) assertEquals("minecraft:air",indexed.getOrDefault(AtlasSettlementLayout.pos(stand),"minecraft:air"),layout.id());
                for(var store:layout.stores()) assertEquals("minecraft:barrel",indexed.get(AtlasSettlementLayout.pos(store)),layout.id());
                for(var crop:layout.crops()){
                    var at=AtlasSettlementLayout.pos(crop);
                    assertEquals("minecraft:farmland",indexed.get(at.below()),layout.id());
                    assertEquals("minecraft:carrots",indexed.get(at),layout.id());
                }
                assertEquals(layout.residential()?1:0,stock.size(),layout.id());
                if(layout.residential())assertTrue(stock.contains(AtlasSettlementLayout.pos(layout.stores().get(1))),layout.id());
                assertTrue(nbt.getListOrEmpty("entities").isEmpty(),layout.id());
            }
        }
    }

    @Test
    void preservesStructureIdentityAndTransformForAllRotations() {
        var layouts=AtlasSettlementLayout.all();
        for(var layout:layouts){
            var id=Identifier.parse(layout.id());
            assertTrue(NaturalVillageBuilding.supportsTemplate(id,layout.template()));
            assertFalse(NaturalVillageBuilding.supportsTemplate(NaturalVillageBuilding.SUPPORTED,layout.template()));
            assertFalse(NaturalVillageBuilding.supportsTemplate(id,layouts.get((layouts.indexOf(layout)+1)%layouts.size()).template()));
            var ids=new HashSet<java.util.UUID>();
            var buildingKeys=new HashSet<String>();
            var center=new BlockPos(-120,65,760);
            for(var rotation:Rotation.values()){
                var origin=AtlasSettlementLayout.corner(center,rotation,layout.width(),layout.depth());
                var building=new NaturalVillageBuilding("minecraft:overworld",layout.id(),new BlockPos(-128,0,752),center,
                        layout.template(),origin,rotation);
                assertEquals(center,AtlasSettlementLayout.at(building,new int[]{layout.width()/2,0,layout.depth()/2}));
                ids.add(building.settlementId());buildingKeys.add(building.buildingKey());
            }
            assertEquals(1,ids.size());
            assertEquals(4,buildingKeys.size());
        }
    }
}
