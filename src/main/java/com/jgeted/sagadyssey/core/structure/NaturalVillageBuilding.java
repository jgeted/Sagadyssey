package com.jgeted.sagadyssey.core.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Rotation;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** One physical building inside one natural structure instance, not one chunk callback. */
public record NaturalVillageBuilding(String dimension, String structureId, BlockPos startChunkOrigin,
                                     BlockPos settlementCenter, String templateId,
                                     BlockPos buildingOrigin, Rotation rotation) {
    public static final Identifier SUPPORTED = Identifier.parse("sagadyssey:vilg_2");

    public static boolean supportsStructure(Identifier id) {
        return SUPPORTED.equals(id) || DartmoorLayout.STRUCTURE.equals(id) || AtlasSettlementLayout.forStructure(id) != null;
    }

    public static boolean supportsTemplate(Identifier structure, String template) {
        var atlas = AtlasSettlementLayout.forStructure(structure);
        if (atlas != null) return atlas.template().equals(template);
        return supportsStructure(structure) && NaturalVillageLayout.supportedTemplate(template)
                && !AtlasSettlementLayout.supportsTemplate(template)
                && DartmoorLayout.STRUCTURE.equals(structure) == DartmoorLayout.TEMPLATE.toString().equals(template);
    }

    public NaturalVillageBuilding {
        Identifier.parse(dimension);
        if (!supportsTemplate(Identifier.parse(structureId), templateId)) {
            throw new IllegalArgumentException("Unsupported natural structure/template pair");
        }
        startChunkOrigin = startChunkOrigin.immutable();
        if (startChunkOrigin.getY() != 0 || (startChunkOrigin.getX() & 15) != 0
                || (startChunkOrigin.getZ() & 15) != 0) {
            throw new IllegalArgumentException("Structure identity uses its start chunk minimum X/Z and Y=0");
        }
        settlementCenter = settlementCenter.immutable();
        buildingOrigin = buildingOrigin.immutable();
        Objects.requireNonNull(rotation);
    }

    private String structureKey() {
        return dimension + "|" + structureId + "|" + startChunkOrigin.asLong();
    }

    public UUID settlementId() {
        return UUID.nameUUIDFromBytes(("natural-village:v1|" + structureKey()).getBytes(StandardCharsets.UTF_8));
    }

    public String buildingKey() {
        return "natural-building:v1|" + structureKey() + "|" + templateId
                + "|" + buildingOrigin.asLong() + "|" + rotation.name();
    }
}
